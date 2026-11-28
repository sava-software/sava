package software.sava.core.crypto.ed25519;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.jupiter.api.Test;
import software.sava.core.crypto.Hash;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/// What the public `Ed25519Util` methods do with arrays that are short, long or shared between
/// the private key and the output, and what the seven-argument derivation leaves in its
/// caller's digest and scratch arrays.
final class Ed25519UtilOutOfContractTests {

  private static final HexFormat HEX = HexFormat.of();

  private static final String BASE_POINT =
      "5866666666666666666666666666666666666666666666666666666666666666";
  // y = 2, the smallest y that does not decompress: (y^2 - 1) / (d y^2 + 1) is not a square
  private static final String OFF_CURVE_Y2 =
      "0200000000000000000000000000000000000000000000000000000000000000";

  private static final byte SENTINEL = (byte) 0xA5;

  /// RFC 8032 section 5.1.5 step 2: the low 32 bytes with the three low bits and bit 255
  /// cleared and bit 254 set.
  private static byte[] clamp(final byte[] digest) {
    final byte[] scalar = Arrays.copyOf(digest, 32);
    scalar[0] &= (byte) 0xF8;
    scalar[31] &= (byte) 0x7F;
    scalar[31] |= (byte) 0x40;
    return scalar;
  }

  private static byte[] sha512(final byte[]... parts) {
    final var digest = Hash.sha512Digest();
    for (final byte[] part : parts) {
      digest.update(part);
    }
    return digest.digest();
  }

  private static byte[] filled(final int length) {
    final byte[] bytes = new byte[length];
    Arrays.fill(bytes, SENTINEL);
    return bytes;
  }

  private static byte[] seed(final long randomSeed) {
    final byte[] seed = new byte[32];
    new Random(randomSeed).nextBytes(seed);
    return seed;
  }

  private static byte[] bouncyCastleKey(final byte[] seed) {
    final byte[] key = new byte[32];
    Ed25519.generatePublicKey(seed, 0, key, 0);
    return key;
  }

  // ---------------------------------------------------------------- isNotOnCurve

  @Test
  void isNotOnCurveThrowsOnAnArrayShorterThan32Bytes() {
    // unpack25519 indexes n[0] .. n[31] unconditionally; there is no length check
    for (final int length : new int[]{0, 1, 16, 31}) {
      final byte[] p = new byte[length];
      assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Ed25519Util.isNotOnCurve(p), "length " + length);
    }
  }

  @Test
  void isNotOnCurveReadsOnlyTheFirst32Bytes() {
    final var random = new Random(0x1E46);
    for (final var hex : new String[]{BASE_POINT, OFF_CURVE_Y2}) {
      final byte[] point = HEX.parseHex(hex);
      final boolean verdict = Ed25519Util.isNotOnCurve(point);
      for (final int extra : new int[]{1, 7, 32, 33}) {
        final byte[] longer = Arrays.copyOf(point, 32 + extra);
        random.nextBytes(longer);
        System.arraycopy(point, 0, longer, 0, 32);
        assertEquals(verdict, Ed25519Util.isNotOnCurve(longer), () -> HEX.formatHex(longer));
        Arrays.fill(longer, 32, longer.length, (byte) 0xFF);
        assertEquals(verdict, Ed25519Util.isNotOnCurve(longer), () -> HEX.formatHex(longer));
      }
    }
    assertFalse(Ed25519Util.isNotOnCurve(HEX.parseHex(BASE_POINT)));
    assertTrue(Ed25519Util.isNotOnCurve(HEX.parseHex(OFF_CURVE_Y2)));
  }

  @Test
  void isNotOnCurveThrowsNullPointerExceptionOnNull() {
    assertThrowsExactly(NullPointerException.class, () -> Ed25519Util.isNotOnCurve(null));
  }

  @Test
  void isNotOnCurveDoesNotModifyItsInput() {
    final var random = new Random(0x1E47);
    for (final int length : new int[]{32, 40}) {
      for (int i = 0; i < 64; ++i) {
        final byte[] p = new byte[length];
        random.nextBytes(p);
        final byte[] before = p.clone();
        Ed25519Util.isNotOnCurve(p);
        assertArrayEquals(before, p);
      }
    }
  }

  // ---------------------------------------------------------------- generatePublicKey: seed

  @Test
  void aSeedShorterThan32BytesThrowsBeforeAnythingIsWritten() {
    // MessageDigest.update(input, offset, 32) checks input.length - offset < 32 first and
    // throws IllegalArgumentException("Input buffer too short"); nothing has run yet
    final byte[] shortSeed = new byte[31];
    final byte[] out = filled(32);
    assertThrowsExactly(IllegalArgumentException.class, () -> Ed25519Util.generatePublicKey(shortSeed, out));
    assertArrayEquals(filled(32), out);

    final byte[] seedArray = new byte[40];
    final byte[] outAtOffset = filled(40);
    assertThrowsExactly(IllegalArgumentException.class, () -> Ed25519Util.generatePublicKey(seedArray, 9, outAtOffset, 4));
    assertArrayEquals(filled(40), outAtOffset);

    // the seven-argument form leaves the scratch buffers and the digest untouched too
    final var digest = Hash.sha512Digest();
    final byte[] mutablePublicKey = filled(32);
    final byte[] mutableKeyPair = filled(64);
    assertThrowsExactly(IllegalArgumentException.class, () -> Ed25519Util.generatePublicKey(
        digest, seedArray, 9, out, 0, mutablePublicKey, mutableKeyPair
    ));
    assertArrayEquals(filled(32), out);
    assertArrayEquals(filled(32), mutablePublicKey);
    assertArrayEquals(filled(64), mutableKeyPair);
    assertArrayEquals(sha512(), digest.digest(), "the digest must still be empty");
  }

  @Test
  void aLongerSeedArrayUsesOnly32BytesFromTheOffset() {
    final byte[] seed = seed(0x5EED1);
    final byte[] expected = bouncyCastleKey(seed);
    final var random = new Random(0x5EED2);

    final byte[] longer = new byte[48];
    random.nextBytes(longer);
    System.arraycopy(seed, 0, longer, 0, 32);
    final byte[] out = new byte[32];
    Ed25519Util.generatePublicKey(longer, out);
    assertArrayEquals(expected, out);

    final byte[] surrounded = new byte[5 + 32 + 11];
    random.nextBytes(surrounded);
    System.arraycopy(seed, 0, surrounded, 5, 32);
    Arrays.fill(out, (byte) 0);
    Ed25519Util.generatePublicKey(surrounded, 5, out, 0);
    assertArrayEquals(expected, out);
  }

  // ---------------------------------------------------------------- generatePublicKey: output

  @Test
  void anOutputShorterThan32BytesThrows() {
    final byte[] seed = seed(0x0A7);
    assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Ed25519Util.generatePublicKey(seed, new byte[31]));
    assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Ed25519Util.generatePublicKey(seed, 0, new byte[40], 20));
  }

  @Test
  void seedAndOutputInTheSameArrayAtDisjointRanges() {
    final byte[] seed = seed(0xA11A5);
    final byte[] expected = bouncyCastleKey(seed);

    final byte[] seedFirst = new byte[64];
    System.arraycopy(seed, 0, seedFirst, 0, 32);
    Ed25519Util.generatePublicKey(seedFirst, 0, seedFirst, 32);
    assertArrayEquals(seed, Arrays.copyOf(seedFirst, 32));
    assertArrayEquals(expected, Arrays.copyOfRange(seedFirst, 32, 64));

    final byte[] keyFirst = new byte[64];
    System.arraycopy(seed, 0, keyFirst, 32, 32);
    Ed25519Util.generatePublicKey(keyFirst, 32, keyFirst, 0);
    assertArrayEquals(expected, Arrays.copyOf(keyFirst, 32));
    assertArrayEquals(seed, Arrays.copyOfRange(keyFirst, 32, 64));
  }

  @Test
  void seedAndOutputAtTheSameOffsetYieldTheKeyOfTheOriginalSeed() {
    // the seed is consumed by MessageDigest.update before any output byte is written, so
    // aliasing it with the output overwrites the seed with the correct key
    final byte[] seed = seed(0xA11A6);
    final byte[] expected = bouncyCastleKey(seed);

    final byte[] buffer = seed.clone();
    Ed25519Util.generatePublicKey(buffer, buffer);
    assertArrayEquals(expected, buffer);

    final byte[] atOffset = new byte[3 + 32 + 2];
    System.arraycopy(seed, 0, atOffset, 3, 32);
    Ed25519Util.generatePublicKey(atOffset, 3, atOffset, 3);
    assertArrayEquals(expected, Arrays.copyOfRange(atOffset, 3, 35));

    // a partial overlap behaves the same way, for the same reason
    final byte[] overlapping = new byte[48];
    System.arraycopy(seed, 0, overlapping, 0, 32);
    Ed25519Util.generatePublicKey(overlapping, 0, overlapping, 16);
    assertArrayEquals(Arrays.copyOf(seed, 16), Arrays.copyOf(overlapping, 16));
    assertArrayEquals(expected, Arrays.copyOfRange(overlapping, 16, 48));

    // and with the output in front of the seed it overlaps
    final byte[] outputFirst = new byte[48];
    System.arraycopy(seed, 0, outputFirst, 16, 32);
    Ed25519Util.generatePublicKey(outputFirst, 16, outputFirst, 0);
    assertArrayEquals(expected, Arrays.copyOf(outputFirst, 32));
    assertArrayEquals(Arrays.copyOfRange(seed, 16, 32), Arrays.copyOfRange(outputFirst, 32, 48));
  }

  // ---------------------------------------------------------------- seven-argument overload

  @Test
  void scratchBuffersHoldTheDigestAndTheClampedScalarAndTheDigestIsReusable() {
    final var digest = Hash.sha512Digest();
    final byte[] mutablePublicKey = new byte[32];
    final byte[] mutableKeyPair = new byte[64];
    final byte[] out = new byte[32];

    final byte[] seed = seed(0x5C2A7);
    Ed25519Util.generatePublicKey(digest, seed, 0, out, 0, mutablePublicKey, mutableKeyPair);
    final byte[] h = sha512(seed);
    assertArrayEquals(h, mutableKeyPair, "mutableKeyPair holds the full SHA-512 of the seed");
    assertArrayEquals(clamp(h), mutablePublicKey, "mutablePublicKey holds the clamped scalar");
    assertArrayEquals(bouncyCastleKey(seed), out);
    // the clamp differs from the raw digest bytes for this seed, so the assertion above
    // could not pass on an unclamped copy
    assertFalse(Arrays.equals(Arrays.copyOf(h, 32), mutablePublicKey));

    // digest(...) reset the digest, so the next call needs no reset
    final byte[] seed2 = seed(0x5C2A8);
    Ed25519Util.generatePublicKey(digest, seed2, 0, out, 0, mutablePublicKey, mutableKeyPair);
    assertArrayEquals(bouncyCastleKey(seed2), out);
    assertArrayEquals(sha512(seed2), mutableKeyPair);
    assertArrayEquals(sha512(), digest.digest(), "the digest is empty after a call");
  }
}
