package software.sava.rpc.json.http.client;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.logging.Level;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/// Response body decoding is the first thing that touches bytes off the wire, and
/// `sava-rpc/build.gradle.kts` states the threat model plainly: "a compromised or
/// buggy provider". These drive [JsonHttpClient#readBody] directly with hostile
/// and malformed responses rather than through a live server.
final class JsonHttpClientBodyTests {

  private static byte[] ascii(final String s) {
    return s.getBytes(StandardCharsets.US_ASCII);
  }

  private static byte[] gzip(final byte[] raw) {
    final var out = new ByteArrayOutputStream();
    try (final var gzipOut = new GZIPOutputStream(out)) {
      gzipOut.write(raw);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  @Test
  void plainByteArrayBodyIsPassedThroughUntouched() {
    final byte[] body = ascii("{\"jsonrpc\":\"2.0\"}");
    final byte[] read = JsonHttpClient.readBody(StubHttpResponse.of(body));
    assertSame(body, read, "an unencoded body should not be copied");
  }

  @Test
  void nullBodyReadsAsNull() {
    assertNull(JsonHttpClient.readBody(StubHttpResponse.of(null)));
  }

  @Test
  void emptyGzipBodyBehaviourDependsOnItsRepresentation() {
    final byte[] empty = new byte[0];
    // an empty body with a gzip header is not a valid gzip stream; the length
    // check has to come first or this would throw
    assertSame(empty, JsonHttpClient.readBody(StubHttpResponse.of(empty, "Content-Encoding", "gzip")));
    // The published stream path still attempts gzip decoding for the same empty
    // wire body. A differential fuzzer must account for this existing difference.
    assertThrows(UncheckedIOException.class, () -> JsonHttpClient.readBody(
        StubHttpResponse.of(new ByteArrayInputStream(empty), "Content-Encoding", "gzip"))
    );
  }

  @Test
  void gzippedByteArrayBodyIsInflated() {
    final byte[] raw = ascii("{\"result\":[1,2,3]}");
    final var response = StubHttpResponse.of(gzip(raw), "Content-Encoding", "gzip");
    assertArrayEquals(raw, JsonHttpClient.readBody(response));
  }

  /// Header values are matched with equalsIgnoreCase, and HTTP header names are
  /// case insensitive too.
  @Test
  void gzipDetectionIsCaseInsensitive() {
    final byte[] raw = ascii("{\"ok\":true}");
    for (final String name : new String[]{"Content-Encoding", "content-encoding", "CONTENT-ENCODING"}) {
      for (final String value : new String[]{"gzip", "GZIP", "GzIp"}) {
        assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(gzip(raw), name, value)),
            name + ": " + value
        );
      }
    }
  }

  /// A proxy can append encodings; gzip anywhere in the list must be honoured.
  @Test
  void gzipIsFoundAmongMultipleEncodingHeaders() {
    final byte[] raw = ascii("{\"ok\":true}");
    assertArrayEquals(raw, JsonHttpClient.readBody(
        StubHttpResponse.of(gzip(raw), "Content-Encoding", "identity", "Content-Encoding", "gzip"))
    );
  }

  /// The same list folded into one field value, which an intermediary may do (RFC 9110 §8.4),
  /// must read like the two field lines above: the JDK hands it over as one value, gzip counts
  /// in any position, its legacy alias `x-gzip` counts too (§8.4.1.3), and the optional
  /// whitespace around each element is not significant. A list without an exact `gzip` or
  /// `x-gzip` element must not inflate, whatever else it carries.
  @Test
  void gzipIsFoundInAFoldedEncodingList() {
    final byte[] raw = ascii("{\"ok\":true}");
    final byte[] compressed = gzip(raw);
    for (final String list : new String[]{
        "identity, gzip", " GZIP ,identity", "identity,\tgzip", "gzip,", ",gzip", "gzip , br", "identity,,gzip",
        "x-gzip", " X-GZIP ", "identity, x-gzip", "X-gZiP,br"}) {
      assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(compressed, "Content-Encoding", list)), list);
      assertArrayEquals(raw, JsonHttpClient.readBody(
          StubHttpResponse.of(new ByteArrayInputStream(compressed), "Content-Encoding", list)), list
      );
    }
    for (final String list : new String[]{
        "identity, br", "gzipx, identity", "identity, agzip", "gzi,p", ",", " , ", "", "gzap", "GZIQ, br",
        "xxgzip", "y-gzip", "x-gzi", "-gzip", "xx-gzip", "x-gzipx", "x- gzip", "x-brot", "x-gzap"}) {
      assertSame(raw, JsonHttpClient.readBody(StubHttpResponse.of(raw, "Content-Encoding", list)), list);
    }
  }

  @Test
  void nonGzipEncodingsLeaveTheBodyAlone() {
    final byte[] body = ascii("{\"ok\":true}");
    for (final String encoding : new String[]{"identity", "deflate", "br", "compress", ""}) {
      assertSame(body, JsonHttpClient.readBody(StubHttpResponse.of(body, "Content-Encoding", encoding)), encoding);
    }
  }

  @Test
  void inputStreamBodyIsReadFully() {
    final byte[] raw = ascii("{\"result\":\"streamed\"}");
    final InputStream stream = new ByteArrayInputStream(raw);
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(stream)));
  }

  @Test
  void gzippedInputStreamBodyIsInflated() {
    final byte[] raw = ascii("{\"result\":\"streamed and squeezed\"}");
    final InputStream stream = new ByteArrayInputStream(gzip(raw));
    assertArrayEquals(raw, JsonHttpClient.readBody(
        StubHttpResponse.of(stream, "Content-Encoding", "gzip"))
    );
  }

  @Test
  void nullInputStreamReadsAsNull() {
    assertNull(JsonHttpClient.readBody(StubHttpResponse.of((InputStream) null)));
  }

  /// The Solana RPC server does not send Content-Length, so the gzip path falls
  /// back to a 4096 byte buffer. That is a capacity hint only — a response an
  /// order of magnitude larger must still come back whole.
  @Test
  void largeGzippedStreamInflatesFullyWithoutContentLength() {
    final byte[] raw = new byte[1 << 20];
    new Random(42).nextBytes(raw);
    final InputStream stream = new ByteArrayInputStream(gzip(raw));
    assertArrayEquals(raw, JsonHttpClient.readBody(
        StubHttpResponse.of(stream, "Content-Encoding", "gzip"))
    );
  }

  @Test
  void contentLengthIsOnlyASizeHint() {
    final byte[] raw = ascii("{\"result\":\"a body much longer than the declared length\"}");
    final var gzipped = gzip(raw);
    // deliberately wrong, but small and positive: correctness must not depend on it
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(
        new ByteArrayInputStream(gzipped), "Content-Encoding", "gzip", "Content-Length", "1"))
    );
  }

  @Test
  void malformedContentLengthIsDiagnosedBeforeUsingTheSafeFallback() {
    final byte[] raw = ascii("{\"result\":\"decoded despite the bad size hint\"}");
    final var response = StubHttpResponse.of(
        (InputStream) new ByteArrayInputStream(gzip(raw)),
        "Content-Encoding", "gzip", "Content-Length", "not-a-number"
    );
    final var decoded = new byte[1][];

    final var records = TestLogs.capture(JsonHttpClient.class, Level.FINE,
        () -> decoded[0] = JsonHttpClient.readBody(response)
    );

    assertArrayEquals(raw, decoded[0], "an invalid allocation hint must not prevent decoding");
    final var diagnostics = records.stream()
        .filter(record -> "Ignoring unparseable Content-Length from {0}".equals(record.getMessage()))
        .toList();
    assertEquals(1, diagnostics.size(), "the malformed header should produce one diagnostic");
    final var diagnostic = diagnostics.getFirst();
    assertEquals(Level.FINE, diagnostic.getLevel());
    assertArrayEquals(new Object[]{response.uri()}, diagnostic.getParameters());
  }

  @Test
  void unsupportedBodyTypeIsRejected() {
    final var ex = assertThrows(IllegalArgumentException.class,
        () -> JsonHttpClient.readBody(StubHttpResponse.of("a String body"))
    );
    assertTrue(ex.getMessage().contains("Unsupported response body type"), ex.getMessage());
    assertTrue(ex.getMessage().contains("String"), ex.getMessage());
  }

  @Test
  void readHttpResponseReturnsItsAlreadyReadBody() {
    final byte[] alreadyRead = ascii("{\"cached\":true}");
    // the wrapped response carries a different body, which must be ignored
    final var wrapped = new ReadHttpResponse<>(StubHttpResponse.of(ascii("ignored")), alreadyRead);
    assertSame(alreadyRead, JsonHttpClient.readBody(wrapped));
  }

  /// A provider claiming gzip and sending plaintext must fail, not be silently
  /// passed through as if it had parsed.
  @Test
  void gzipHeaderOnAPlainBodyFails() {
    final var ex = assertThrows(UncheckedIOException.class, () -> JsonHttpClient.readBody(
        StubHttpResponse.of(ascii("{\"not\":\"compressed\"}"), "Content-Encoding", "gzip"))
    );
    assertInstanceOf(java.util.zip.ZipException.class, ex.getCause());
  }

  /// [java.util.zip.GZIPInputStream] drops whatever follows a complete member when it does not
  /// start another member -- padding, a stray byte, a member with a bad magic -- and reports a
  /// clean end of stream, so both routes return the first member and throw nothing. Pinned so
  /// the silence is a recorded choice rather than an accident; the fuzz target cannot reach this
  /// shape because it only ever generates whole members.
  @Test
  void bytesAfterACompleteGzipMemberThatStartNoMemberAreDroppedSilently() {
    final byte[] raw = ascii("{\"result\":[1,2,3]}");
    final byte[] member = gzip(raw);
    final byte[] badMagicTail = {0x1e, (byte) 0x8b, 8, 0, 0, 0, 0, 0, 0, 0};
    final byte[] body = Arrays.copyOf(member, member.length + badMagicTail.length);
    System.arraycopy(badMagicTail, 0, body, member.length, badMagicTail.length);
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(body, "Content-Encoding", "gzip")));
    assertArrayEquals(raw, JsonHttpClient.readBody(
        StubHttpResponse.of(new ByteArrayInputStream(body), "Content-Encoding", "gzip"))
    );
  }

  private static byte[] concat(final byte[] first, final byte[] second) {
    final byte[] joined = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, joined, first.length, second.length);
    return joined;
  }

  /// A stream that hands over one byte per read, however many were asked for. It reports what
  /// remains because the JDK's gzip reader may ask before it looks for a following member
  /// (see [JsonHttpClientBodyFuzz]).
  private static InputStream oneByteAtATime(final byte[] bytes) {
    final var remaining = new ByteArrayInputStream(bytes);
    return new InputStream() {
      @Override
      public int read() {
        return remaining.read();
      }

      @Override
      public int read(final byte[] buffer, final int offset, final int length) {
        return length == 0 ? 0 : remaining.read(buffer, offset, 1);
      }

      @Override
      public int available() {
        return remaining.available();
      }
    };
  }

  /// A gzip body may be several members back to back (RFC 1952, section 2.2), and an empty
  /// payload is still a member. Both routes return the members' payloads joined.
  @Test
  void concatenatedGzipMembersDecodeToTheirJoinedPayloads() {
    final byte[] head = ascii("{\"result\":[1,2,");
    final byte[] tail = ascii("3]}");
    final byte[] empty = new byte[0];
    for (final byte[][] members : new byte[][][]{{head, tail}, {empty, tail}, {head, empty}}) {
      final byte[] body = concat(gzip(members[0]), gzip(members[1]));
      final byte[] joined = concat(members[0], members[1]);
      assertArrayEquals(joined, JsonHttpClient.readBody(StubHttpResponse.of(body, "Content-Encoding", "gzip")));
      assertArrayEquals(joined, JsonHttpClient.readBody(
          StubHttpResponse.of(new ByteArrayInputStream(body), "Content-Encoding", "gzip"))
      );
    }
  }

  /// A stream may return fewer bytes than a read asked for. One byte per read is the extreme:
  /// a plain body, a gzip member and two concatenated members still come back whole.
  @Test
  void aStreamThatReturnsOneByteAtATimeIsReadFully() {
    final byte[] raw = ascii("{\"result\":\"one byte at a time\"}");
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(oneByteAtATime(raw))));
    assertArrayEquals(raw, JsonHttpClient.readBody(
        StubHttpResponse.of(oneByteAtATime(gzip(raw)), "Content-Encoding", "gzip"))
    );
    assertArrayEquals(concat(raw, raw), JsonHttpClient.readBody(
        StubHttpResponse.of(oneByteAtATime(concat(gzip(raw), gzip(raw))), "Content-Encoding", "gzip"))
    );
  }

  @Test
  void truncatedGzipStreamFails() {
    final byte[] full = gzip(ascii("{\"result\":\"a body that gets cut off part way through\"}"));
    final byte[] truncated = Arrays.copyOf(full, full.length / 2);
    assertThrows(UncheckedIOException.class, () -> JsonHttpClient.readBody(
        StubHttpResponse.of(truncated, "Content-Encoding", "gzip"))
    );
    assertThrows(UncheckedIOException.class, () -> JsonHttpClient.readBody(
        StubHttpResponse.of(new ByteArrayInputStream(truncated), "Content-Encoding", "gzip"))
    );
  }

  @Test
  void garbageGzipBodyFails() {
    final byte[] garbage = new byte[512];
    new Random(7).nextBytes(garbage);
    assertThrows(UncheckedIOException.class, () -> JsonHttpClient.readBody(
        StubHttpResponse.of(garbage, "Content-Encoding", "gzip"))
    );
  }

  /// Content-Length is server controlled, unrelated to the bytes actually sent,
  /// and feeds a [java.util.zip.GZIPInputStream] buffer that is allocated eagerly.
  /// Unclamped it let a provider size a client-side allocation at will —
  /// `Content-Length: 200000000` against a 31 byte body allocated 200MB, and
  /// large enough values were an OutOfMemoryError. Values past int range narrowed
  /// to a negative or zero buffer and escaped as a raw IllegalArgumentException
  /// rather than the UncheckedIOException the rest of this path throws.
  ///
  /// Every one of these now decodes normally. The values below are safe to run
  /// precisely because they are clamped; before the fix the first two threw and
  /// anything large enough to matter could not be executed at all.
  @Test
  void hostileContentLengthIsClamped() {
    final byte[] raw = ascii("{\"ok\":true}");
    final String[] hostile = {
        "2147483648",           // 2^31, narrowed to Integer.MIN_VALUE
        "4294967296",           // 2^32, narrowed to exactly 0
        "9223372036854775807",  // Long.MAX_VALUE
        "600000000",            // in int range, but overflowed the output sizing
        "200000000",            // in int range, and used to allocate 200MB
        "-1",                   // negative
        "0",                    // zero
        "not-a-number",         // unparseable, must not throw NumberFormatException
        "",                     // empty
    };
    for (final String contentLength : hostile) {
      assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(
              new ByteArrayInputStream(gzip(raw)),
              "Content-Encoding", "gzip", "Content-Length", contentLength
          )),
          "Content-Length: " + contentLength
      );
    }
  }

  /// A plausible Content-Length still has to produce a correct body — the clamp
  /// must not have turned the hint into a cap on what can be read.
  @Test
  void clampingDoesNotTruncateLargeBodies() {
    final byte[] raw = new byte[4 << 20];
    new Random(11).nextBytes(raw);
    final var gzipped = gzip(raw);
    // honest length, well past MAX_GZIP_BUFFER
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(
            new ByteArrayInputStream(gzipped),
            "Content-Encoding", "gzip", "Content-Length", Integer.toString(gzipped.length)
        ))
    );
  }

  /// The equivalent byte[] path sizes from the array itself, so the same hostile
  /// header is harmless there. This is what the stream path should look like.
  @Test
  void hostileContentLengthIsHarmlessOnTheByteArrayPath() {
    final byte[] raw = ascii("{\"ok\":true}");
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(
        gzip(raw), "Content-Encoding", "gzip", "Content-Length", "2147483648"))
    );
  }

  /// A body already in memory knows its compressed length exactly, but its inflate buffer is
  /// clamped to the same band as the stream path's: below the floor, unchanged inside it, and
  /// capped above it, so an 8 MiB compressed body does not add an 8 MiB buffer to the 8 MiB it
  /// already holds.
  @Test
  void theInMemoryInflateBufferIsClampedLikeTheStreamPath() {
    assertEquals(4_096, JsonHttpClient.gzipBufferSize(10));
    assertEquals(4_096, JsonHttpClient.gzipBufferSize(4_096));
    assertEquals(4_097, JsonHttpClient.gzipBufferSize(4_097));
    assertEquals(1 << 20, JsonHttpClient.gzipBufferSize(1 << 20));
    assertEquals(1 << 20, JsonHttpClient.gzipBufferSize((1 << 20) + 1));
    assertEquals(1 << 20, JsonHttpClient.gzipBufferSize(8 << 20));
  }

  /// An incompressible body larger than the buffer cap still inflates back to the original:
  /// the cap bounds the chunk size, never the output.
  @Test
  void aCompressedBodyLargerThanTheBufferCapStillInflatesCompletely() {
    final byte[] raw = new byte[3 << 20];
    new java.util.Random(7).nextBytes(raw);
    final byte[] compressed = gzip(raw);
    assertTrue(compressed.length > (1 << 20), "the fixture must exceed the cap to exercise it");
    assertArrayEquals(raw, JsonHttpClient.readBody(StubHttpResponse.of(compressed, "Content-Encoding", "gzip")));
  }
}
