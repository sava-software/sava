package software.sava.core.borsh;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.token.AccountState;
import software.sava.core.encoding.ByteUtil;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// One-dimension vector, fixed array, checked, and Optional coverage for the reference
/// Borsh families — String, PublicKey, 128/256-bit integers, Borsh-typed, and enums;
/// BorshTests covers the matrix families.
final class BorshReferenceVectorTests {

  private static byte[] dirty(final int length) {
    final byte[] data = new byte[length];
    Arrays.fill(data, (byte) 0xAA);
    return data;
  }

  private static PublicKey key(final int fill) {
    final byte[] bytes = new byte[PublicKey.PUBLIC_KEY_LENGTH];
    Arrays.fill(bytes, (byte) fill);
    return PublicKey.createPubKey(bytes);
  }

  record TestStruct(long a, int b) implements Borsh {

    static final int BYTES = Long.BYTES + Integer.BYTES;

    static TestStruct read(final byte[] data, final int offset) {
      return new TestStruct(ByteUtil.getInt64LE(data, offset), ByteUtil.getInt32LE(data, offset + Long.BYTES));
    }

    @Override
    public int l() {
      return BYTES;
    }

    @Override
    public int write(final byte[] data, final int offset) {
      ByteUtil.putInt64LE(data, offset, a);
      ByteUtil.putInt32LE(data, offset + Long.BYTES, b);
      return BYTES;
    }
  }

  @Test
  void stringFamily() {
    assertEquals("", Borsh.readString(new byte[Integer.BYTES], 0));
    final byte[] single = dirty(Integer.BYTES + 4);
    assertEquals(Integer.BYTES + 4, Borsh.write("meow", single, 0));
    assertEquals("meow", Borsh.readString(single, 0));
    assertEquals("meow", Borsh.string(single, 0));

    final var strings = new String[]{"", "hello", "Café ☕"};
    int expectedLen = Integer.BYTES;
    for (final var s : strings) {
      expectedLen += Integer.BYTES + s.getBytes(UTF_8).length;
    }
    assertEquals(expectedLen, Borsh.lenVector(strings));
    assertEquals(expectedLen - Integer.BYTES, Borsh.lenArray(strings));

    final byte[] data = dirty(expectedLen);
    assertEquals(expectedLen, Borsh.writeVector(strings, data, 0));
    assertEquals(strings.length, ByteUtil.getInt32LE(data, 0));
    assertArrayEquals(strings, Borsh.readStringVector(data, 0));

    final var result = new String[strings.length];
    assertEquals(expectedLen - Integer.BYTES, Borsh.readArray(result, data, Integer.BYTES));
    assertArrayEquals(strings, result);

    final byte[] arrayData = dirty(expectedLen - Integer.BYTES);
    assertEquals(arrayData.length, Borsh.writeArray(strings, arrayData, 0));
    assertEquals(arrayData.length, Borsh.writeArrayChecked(strings, strings.length, arrayData, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(strings, 2, arrayData, 0));
    assertArrayEquals(Arrays.copyOfRange(data, Integer.BYTES, data.length), arrayData);

    assertEquals(1, Borsh.lenOptional((String) null));
    assertEquals(Integer.BYTES + 5 + 1, Borsh.lenOptional("hello"));

    assertNull(Borsh.getBytes((String) null));
    assertNull(Borsh.getBytes("  "));
    assertArrayEquals("hello".getBytes(UTF_8), Borsh.getBytes("hello"));
    final byte[][] all = Borsh.getBytes(new String[]{"a", null, "bc"});
    assertEquals(3, all.length);
    assertArrayEquals("a".getBytes(UTF_8), all[0]);
    assertNull(all[1]);
    assertArrayEquals("bc".getBytes(UTF_8), all[2]);
  }

  @Test
  void malformedUtf8StringsAreRejected() {
    // Rust String and Borsh strings require valid UTF-8; Java's replacement-character
    // decoding must not turn a different byte sequence into an apparently valid value.
    final byte[] scalar = {1, 0, 0, 0, (byte) 0x80};
    final var scalarFailure = assertThrows(
        IllegalArgumentException.class,
        () -> Borsh.readString(scalar, 0)
    );
    assertEquals(IllegalArgumentException.class, scalarFailure.getClass());
    assertEquals("Invalid UTF-8 Borsh string.", scalarFailure.getMessage());

    final byte[] vector = {1, 0, 0, 0, 1, 0, 0, 0, (byte) 0x80};
    final var vectorFailure = assertThrows(
        IllegalArgumentException.class,
        () -> Borsh.readStringVector(vector, 0)
    );
    assertEquals(IllegalArgumentException.class, vectorFailure.getClass());
    assertEquals("Invalid UTF-8 Borsh string.", vectorFailure.getMessage());
  }

  @Test
  void malformedStringMatrixIsRejectedBeforeCursorCanDesynchronize() {
    // These bytes formerly decoded as U+FFFD; the reader then reconstructed the cursor
    // from their expanded encoding and reached the later "PWNED" bytes as a fabricated row.
    // Strict decoding is the observable rejection; the reader also no longer derives a
    // wire cursor by re-encoding parsed values.
    final byte[] data = {
        2, 0, 0, 0,
        2, 0, 0, 0,
        1, 0, 0, 0, (byte) 0x80,
        1, 0, 0, 0, (byte) 0x80,
        (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x7F,
        1, 0, 0, 0,
        5, 0, 0, 0, 'P', 'W', 'N', 'E', 'D'
    };

    final var failure = assertThrows(
        IllegalArgumentException.class,
        () -> Borsh.readMultiDimensionStringVector(data, 0)
    );
    assertEquals(IllegalArgumentException.class, failure.getClass());
    assertEquals("Invalid UTF-8 Borsh string.", failure.getMessage());
  }

  @Test
  void malformedUtf16StringsAreRejectedBeforeWriting() {
    // Java permits unpaired surrogates, but Rust String does not. Encoding with replacement
    // would silently serialize a question mark as different application data.
    final String splitPair = "GOLD \uD83E\uDD47".substring(0, 6);
    for (final String malformed : new String[]{"\uD800", "\uDC00", "\uDFFF", "\uD800A", splitPair}) {
      final var getBytesFailure = assertThrows(
          IllegalArgumentException.class,
          () -> Borsh.getBytes(malformed)
      );
      assertEquals(IllegalArgumentException.class, getBytesFailure.getClass());
      assertEquals("Unpaired UTF-16 surrogate in Borsh string.", getBytesFailure.getMessage());

      final var lenFailure = assertThrows(
          IllegalArgumentException.class,
          () -> Borsh.len(malformed)
      );
      assertEquals(IllegalArgumentException.class, lenFailure.getClass());
      assertEquals("Unpaired UTF-16 surrogate in Borsh string.", lenFailure.getMessage());

      final var writeFailure = assertThrows(
          IllegalArgumentException.class,
          () -> Borsh.write(malformed, new byte[32], 0)
      );
      assertEquals(IllegalArgumentException.class, writeFailure.getClass());
      assertEquals("Unpaired UTF-16 surrogate in Borsh string.", writeFailure.getMessage());
    }
  }

  private static byte[] borshString(final byte[] utf8) {
    final byte[] data = new byte[Integer.BYTES + utf8.length];
    ByteUtil.putInt32LE(data, 0, utf8.length);
    System.arraycopy(utf8, 0, data, Integer.BYTES, utf8.length);
    return data;
  }

  /// `String::from_utf8` rejects more than a lone continuation byte. These representative
  /// malformed forms catch several ways a decoder can be too permissive while still rejecting
  /// `0x80`.
  @Test
  void representativeMalformedUtf8ClassesAreRejected() {
    final var malformed = Map.of(
        "lone continuation", new byte[]{(byte) 0x80},
        "overlong two byte", new byte[]{(byte) 0xC0, (byte) 0x80},
        "overlong three byte", new byte[]{(byte) 0xE0, (byte) 0x80, (byte) 0x80},
        "overlong four byte", new byte[]{(byte) 0xF0, (byte) 0x80, (byte) 0x80, (byte) 0x80},
        "CESU-8 surrogate", new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0x80},
        "five byte lead", new byte[]{(byte) 0xF8, (byte) 0x88, (byte) 0x80, (byte) 0x80, (byte) 0x80},
        "above U+10FFFF", new byte[]{(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80},
        "truncated sequence", new byte[]{(byte) 0xE2, (byte) 0x82}
    );

    malformed.forEach((name, utf8) -> {
      final byte[] data = borshString(utf8);
      final var failure = assertThrows(
          IllegalArgumentException.class,
          () -> Borsh.readString(data, 0),
          () -> name + " must be rejected"
      );
      assertEquals(IllegalArgumentException.class, failure.getClass(), name);
      assertEquals("Invalid UTF-8 Borsh string.", failure.getMessage(), name);
    });
  }

  /// U+FFFD is exactly what the previous lossy decoder emitted for malformed input, so a
  /// replacement-character-sniffing rejection would look like a tightening while actually
  /// refusing a legitimate scalar Rust writes without complaint.
  @Test
  void validUtf8CarryingTheReplacementCharacterIsAccepted() {
    final String value = "before � after";
    final byte[] utf8 = value.getBytes(UTF_8);
    assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBF, (byte) 0xBD}, "�".getBytes(UTF_8));

    assertEquals(value, Borsh.readString(borshString(utf8), 0));
    assertArrayEquals(utf8, Borsh.getBytes(value));
    assertEquals(Integer.BYTES + utf8.length, Borsh.len(value));
  }

  /// Rust strings contain Unicode scalar values, and Java's canonical UTF-8 encoder gives the
  /// wire length for each one. This exhaustively pins the writer's accepted scalar domain and
  /// its size calculation; malformed UTF-8 rejection is covered separately.
  @Test
  void everyUnicodeScalarHasCanonicalUtf8Length() {
    int checked = 0;
    for (int codePoint = 0; codePoint <= Character.MAX_CODE_POINT; ++codePoint) {
      if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
        continue; // not scalar values; rejected by the writer
      }
      final var value = new String(Character.toChars(codePoint));
      final int wireLength = value.getBytes(UTF_8).length;
      final int cp = codePoint;
      assertEquals(
          wireLength,
          Borsh.len(value) - Integer.BYTES,
          () -> "recomputed length differs from the wire for U+" + Integer.toHexString(cp)
      );
      ++checked;
    }
    assertEquals(Character.MAX_CODE_POINT + 1 - 2048, checked, "every scalar value was covered");

    // Spot-check the encoding-width boundaries through the real reader.
    for (final int codePoint : new int[]{0, 0x7F, 0x80, 0x7FF, 0x800, 0xFFFF, 0x10000, 0x10FFFF}) {
      final var value = new String(Character.toChars(codePoint));
      assertEquals(value, Borsh.readString(borshString(value.getBytes(UTF_8)), 0));
    }
  }

  /// Multi-byte rows verify vector-of-vectors framing across the UTF-8 width boundaries.
  @Test
  void multiByteStringMatrixRoundTrips() {
    final var matrix = new String[][]{
        {"", "a"},
        {"Café ☕", "GOLD 🥇"},
        {"�", "ｆｕｌｌｗｉｄｔｈ"}
    };
    final byte[] data = dirty(Borsh.lenVector(matrix));
    assertEquals(data.length, Borsh.writeVector(matrix, data, 0));

    final var reread = Borsh.readMultiDimensionStringVector(data, 0);
    assertEquals(matrix.length, reread.length);
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], reread[i], "row " + i);
    }
  }

  @Test
  void validSurrogatePairRoundTripsAsCanonicalUtf8() {
    final String value = "GOLD \uD83E\uDD47";
    final byte[] utf8 = value.getBytes(UTF_8);
    final byte[] data = new byte[Integer.BYTES + utf8.length];

    assertArrayEquals(utf8, Borsh.getBytes(value));
    assertEquals(data.length, Borsh.len(value));
    assertEquals(data.length, Borsh.write(value, data, 0));
    assertArrayEquals(utf8, Arrays.copyOfRange(data, Integer.BYTES, data.length));
    assertEquals(value, Borsh.readString(data, 0));
  }

  @Test
  void stringMatrixFamily() {
    final var matrix = new String[][]{{"a", "bb"}, {"ccc", ""}};
    int rows = 0;
    for (final var row : matrix) {
      rows += Borsh.lenVector(row);
    }
    assertEquals(Integer.BYTES + rows, Borsh.lenVector(matrix));

    // vector of vectors: outer count, then each row is its own vector
    final byte[] vector = dirty(Borsh.lenVector(matrix));
    assertEquals(vector.length, Borsh.writeVector(matrix, vector, 0));
    assertEquals(matrix.length, ByteUtil.getInt32LE(vector, 0));
    final var reread = Borsh.readMultiDimensionStringVector(vector, 0);
    assertEquals(matrix.length, reread.length);
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], reread[i]);
    }

    // vector of fixed arrays: outer count, then rows without their own prefixes
    int arrayLen = 0;
    for (final var row : matrix) {
      for (final var s : row) {
        arrayLen += Integer.BYTES + s.getBytes(UTF_8).length;
      }
    }
    assertEquals(arrayLen, Borsh.lenArray(matrix));
    assertEquals(Integer.BYTES + arrayLen, Borsh.lenVectorArray(matrix));
    assertEquals(
        Borsh.lenVector(matrix) - (Integer.BYTES * matrix.length),
        Borsh.lenVectorArray(matrix),
        "fixed rows omit each row's vector prefix"
    );
    final byte[] vectorArray = dirty(Borsh.lenVectorArray(matrix));
    assertEquals(vectorArray.length, Borsh.writeVectorArray(matrix, vectorArray, 0));
    final var rereadArray = Borsh.readMultiDimensionStringVectorArray(2, vectorArray, 0);
    assertEquals(matrix.length, rereadArray.length);
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], rereadArray[i]);
    }
    final byte[] checked = dirty(vectorArray.length);
    assertEquals(checked.length, Borsh.writeVectorArrayChecked(matrix, 2, checked, 0));
    assertArrayEquals(vectorArray, checked);
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeVectorArrayChecked(matrix, 3, checked, 0));

    final byte[] array = dirty(2 + arrayLen);
    assertEquals(arrayLen, Borsh.writeArray(matrix, array, 2));
    final var arrayResult = new String[2][2];
    assertEquals(arrayLen, Borsh.readArray(arrayResult, array, 2));
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], arrayResult[i]);
    }
    assertEquals(arrayLen, Borsh.writeArrayChecked(matrix, 2, array, 2));
    assertEquals(arrayLen, Borsh.writeArrayChecked(matrix, 2, 2, array, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 1, array, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 3, 2, array, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 2, 1, array, 2));
  }

  @Test
  void publicKeyFamily() {
    final var vec = new PublicKey[]{key(1), key(2), key(3)};
    final int payload = vec.length * PublicKey.PUBLIC_KEY_LENGTH;
    assertEquals(Integer.BYTES + payload, Borsh.lenVector(vec));
    assertEquals(payload, Borsh.lenArray(vec));

    final byte[] data = dirty(Integer.BYTES + payload);
    assertEquals(Integer.BYTES + payload, Borsh.writeVector(vec, data, 0));
    assertEquals(vec.length, ByteUtil.getInt32LE(data, 0));
    assertArrayEquals(vec, Borsh.readPublicKeyVector(data, 0));
    final var result = new PublicKey[vec.length];
    assertEquals(payload, Borsh.readArray(result, data, Integer.BYTES));
    assertArrayEquals(vec, result);

    final byte[] arrayData = dirty(payload);
    assertEquals(payload, Borsh.writeArray(vec, arrayData, 0));
    assertEquals(payload, Borsh.writeArrayChecked(vec, vec.length, arrayData, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(vec, 2, arrayData, 0));

    final byte[] optional = dirty(1 + PublicKey.PUBLIC_KEY_LENGTH);
    assertEquals(1, Borsh.writeOptional((PublicKey) null, optional, 0));
    assertEquals(0, optional[0]);
    assertEquals(33, Borsh.writeOptional(key(4), optional, 0));
    assertEquals(1, optional[0]);
    assertEquals(key(4), PublicKey.readPubKey(optional, 1));
    assertEquals(1, Borsh.lenOptional((PublicKey) null));
    assertEquals(33, Borsh.lenOptional(key(4)));
  }

  @Test
  void bigInteger128Family() {
    final var vec = new BigInteger[]{
        BigInteger.valueOf(-1),
        BigInteger.ZERO,
        BigInteger.ONE.shiftLeft(100),
        BigInteger.valueOf(Long.MAX_VALUE)
    };
    final int payload = vec.length * 16;
    assertEquals(Integer.BYTES + payload, Borsh.len128Vector(vec));
    assertEquals(payload, Borsh.len128Array(vec));

    final byte[] data = dirty(Integer.BYTES + payload);
    assertEquals(Integer.BYTES + payload, Borsh.write128Vector(vec, data, 0));
    assertEquals(vec.length, ByteUtil.getInt32LE(data, 0));
    assertArrayEquals(vec, Borsh.read128Vector(data, 0));
    final var result = new BigInteger[vec.length];
    assertEquals(payload, Borsh.read128Array(result, data, Integer.BYTES));
    assertArrayEquals(vec, result);

    final byte[] arrayData = dirty(payload);
    assertEquals(payload, Borsh.write128Array(vec, arrayData, 0));
    assertEquals(payload, Borsh.write128ArrayChecked(vec, vec.length, arrayData, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write128ArrayChecked(vec, 3, arrayData, 0));

    final byte[] optional = dirty(17);
    assertEquals(1, Borsh.write128Optional(null, optional, 0));
    assertEquals(0, optional[0]);
    assertEquals(17, Borsh.write128Optional(BigInteger.TEN, optional, 0));
    assertEquals(BigInteger.TEN, ByteUtil.getInt128LE(optional, 1));
    assertEquals(1, Borsh.len128Optional(null));
    assertEquals(17, Borsh.len128Optional(BigInteger.TEN));
    assertEquals(16, Borsh.write128(BigInteger.TWO, optional, 1));
  }

  @Test
  void bigInteger256Family() {
    final var vec = new BigInteger[]{
        BigInteger.valueOf(-2),
        BigInteger.ONE.shiftLeft(200),
        BigInteger.valueOf(7)
    };
    final int payload = vec.length * 32;
    assertEquals(Integer.BYTES + payload, Borsh.len256Vector(vec));
    assertEquals(payload, Borsh.len256Array(vec));

    final byte[] data = dirty(Integer.BYTES + payload);
    assertEquals(Integer.BYTES + payload, Borsh.write256Vector(vec, data, 0));
    assertEquals(vec.length, ByteUtil.getInt32LE(data, 0));
    assertArrayEquals(vec, Borsh.read256Vector(data, 0));
    final var result = new BigInteger[vec.length];
    assertEquals(payload, Borsh.read256Array(result, data, Integer.BYTES));
    assertArrayEquals(vec, result);

    final byte[] arrayData = dirty(payload);
    assertEquals(payload, Borsh.write256Array(vec, arrayData, 0));
    assertEquals(payload, Borsh.write256ArrayChecked(vec, vec.length, arrayData, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write256ArrayChecked(vec, 1, arrayData, 0));

    final byte[] optional = dirty(33);
    assertEquals(1, Borsh.write256Optional(null, optional, 0));
    assertEquals(0, optional[0]);
    assertEquals(33, Borsh.write256Optional(BigInteger.TEN, optional, 0));
    assertEquals(BigInteger.TEN, ByteUtil.getInt256LE(optional, 1));
    assertEquals(1, Borsh.len256Optional(null));
    assertEquals(33, Borsh.len256Optional(BigInteger.TEN));
    assertEquals(32, Borsh.write256(BigInteger.TWO, optional, 1));
  }

  @Test
  void borshTypedFamily() {
    final var vec = new TestStruct[]{
        new TestStruct(Long.MIN_VALUE, -1),
        new TestStruct(0L, 0),
        new TestStruct(Long.MAX_VALUE, Integer.MAX_VALUE)
    };
    final int payload = vec.length * TestStruct.BYTES;
    assertEquals(TestStruct.BYTES, Borsh.len(vec[0]));
    assertEquals(Integer.BYTES + payload, Borsh.lenVector(vec));
    assertEquals(payload, Borsh.lenArray(vec));

    final byte[] data = dirty(Integer.BYTES + payload);
    assertEquals(Integer.BYTES + payload, Borsh.writeVector(vec, data, 0));
    assertEquals(vec.length, ByteUtil.getInt32LE(data, 0));
    assertArrayEquals(vec, Borsh.readVector(TestStruct.class, TestStruct::read, data, 0));
    final var result = new TestStruct[vec.length];
    assertEquals(payload, Borsh.readArray(result, TestStruct::read, data, Integer.BYTES));
    assertArrayEquals(vec, result);

    final byte[] arrayData = dirty(payload);
    assertEquals(payload, Borsh.writeArray(vec, arrayData, 0));
    assertEquals(payload, Borsh.writeArrayChecked(vec, vec.length, arrayData, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(vec, 2, arrayData, 0));
    assertEquals(TestStruct.BYTES, Borsh.write(vec[0], arrayData, 0));

    final byte[] optional = dirty(1 + TestStruct.BYTES);
    assertEquals(1, Borsh.writeOptional((Borsh) null, optional, 0));
    assertEquals(0, optional[0]);
    assertEquals(1 + TestStruct.BYTES, Borsh.writeOptional(vec[2], optional, 0));
    assertEquals(vec[2], TestStruct.read(optional, 1));
    assertEquals(1, Borsh.lenOptional((Borsh) null));
    assertEquals(1 + TestStruct.BYTES, Borsh.lenOptional(vec[2]));

    // matrix shapes
    final var matrix = new TestStruct[][]{{vec[0], vec[1]}, {vec[2], vec[0]}};
    final int matrixPayload = 4 * TestStruct.BYTES;
    assertEquals(matrixPayload, Borsh.lenArray(matrix));
    assertEquals(Integer.BYTES + matrixPayload + (2 * Integer.BYTES), Borsh.lenVector(matrix));
    assertEquals(Integer.BYTES + matrixPayload, Borsh.lenVectorArray(matrix));

    final byte[] vector = dirty(Borsh.lenVector(matrix));
    assertEquals(vector.length, Borsh.writeVector(matrix, vector, 0));
    final var rereadVector = Borsh.readMultiDimensionVector(TestStruct.class, TestStruct::read, vector, 0);
    assertEquals(matrix.length, rereadVector.length);
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], rereadVector[i]);
    }

    final byte[] vectorArray = dirty(Borsh.lenVectorArray(matrix));
    assertEquals(vectorArray.length, Borsh.writeVectorArray(matrix, vectorArray, 0));
    final var rereadVectorArray = Borsh.readMultiDimensionVectorArray(TestStruct.class, TestStruct::read, 2, vectorArray, 0);
    assertEquals(matrix.length, rereadVectorArray.length);
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], rereadVectorArray[i]);
    }
    final byte[] vectorArrayChecked = dirty(vectorArray.length);
    assertEquals(vectorArray.length, Borsh.writeVectorArrayChecked(matrix, 2, vectorArrayChecked, 0));
    assertArrayEquals(vectorArray, vectorArrayChecked);
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeVectorArrayChecked(matrix, 1, vectorArrayChecked, 0));

    final byte[] matrixArray = dirty(2 + matrixPayload);
    assertEquals(matrixPayload, Borsh.writeArray(matrix, matrixArray, 2));
    final var matrixResult = new TestStruct[2][2];
    assertEquals(matrixPayload, Borsh.readArray(matrixResult, TestStruct::read, matrixArray, 2));
    for (int i = 0; i < matrix.length; ++i) {
      assertArrayEquals(matrix[i], matrixResult[i]);
    }
    assertEquals(matrixPayload, Borsh.writeArrayChecked(matrix, 2, matrixArray, 2));
    assertEquals(matrixPayload, Borsh.writeArrayChecked(matrix, 2, 2, matrixArray, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 3, matrixArray, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 1, 2, matrixArray, 2));
  }

  @Test
  void enumFamily() {
    final byte[] data = {(byte) AccountState.Frozen.ordinal()};
    assertEquals(AccountState.Frozen, Borsh.read(AccountState.values(), data, 0));
    data[0] = (byte) 200;
    assertThrows(ArrayIndexOutOfBoundsException.class, () -> Borsh.read(AccountState.values(), data, 0));

    record BorshEnumImpl(int ordinal) implements Borsh.Enum {
    }
    final var impl = new BorshEnumImpl(3);
    assertEquals(1, impl.l());
    final byte[] out = dirty(2);
    assertEquals(1, impl.write(out, 1));
    assertEquals(3, out[1]);
  }

  @Test
  void bigIntegerMatrixChecked() {
    final var matrix = new BigInteger[][]{
        {BigInteger.ONE, BigInteger.TWO, BigInteger.TEN},
        {BigInteger.valueOf(-1), BigInteger.ZERO, BigInteger.valueOf(7)}
    };

    final int payload128 = 6 * 16;
    final byte[] array128 = dirty(2 + payload128);
    assertEquals(payload128, Borsh.write128Array(matrix, array128, 2));
    final byte[] checked128 = dirty(array128.length);
    assertEquals(payload128, Borsh.write128ArrayChecked(matrix, 3, checked128, 2));
    assertArrayEquals(array128, checked128);
    assertEquals(payload128, Borsh.write128ArrayChecked(matrix, 2, 3, checked128, 2));
    assertArrayEquals(array128, checked128);
    assertThrows(IllegalArgumentException.class, () -> Borsh.write128ArrayChecked(matrix, 2, checked128, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write128ArrayChecked(matrix, 1, 3, checked128, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write128ArrayChecked(matrix, 2, 2, checked128, 2));
    final var read128 = new BigInteger[2][3];
    assertEquals(payload128, Borsh.read128Array(read128, array128, 2));
    assertTrue(Arrays.deepEquals(matrix, read128));

    final byte[] vectorArray128 = dirty(3 + Integer.BYTES + payload128);
    assertEquals(Integer.BYTES + payload128, Borsh.write128VectorArray(matrix, vectorArray128, 3));
    final byte[] checkedVectorArray128 = dirty(vectorArray128.length);
    assertEquals(Integer.BYTES + payload128, Borsh.write128VectorArrayChecked(matrix, 3, checkedVectorArray128, 3));
    assertArrayEquals(vectorArray128, checkedVectorArray128);
    assertThrows(IllegalArgumentException.class, () -> Borsh.write128VectorArrayChecked(matrix, 2, checkedVectorArray128, 3));
    final byte[] vector128 = dirty(3 + Borsh.len128Vector(matrix));
    assertEquals(Borsh.len128Vector(matrix), Borsh.write128Vector(matrix, vector128, 3));

    final int payload256 = 6 * 32;
    final byte[] array256 = dirty(2 + payload256);
    assertEquals(payload256, Borsh.write256Array(matrix, array256, 2));
    final byte[] checked256 = dirty(array256.length);
    assertEquals(payload256, Borsh.write256ArrayChecked(matrix, 3, checked256, 2));
    assertArrayEquals(array256, checked256);
    assertEquals(payload256, Borsh.write256ArrayChecked(matrix, 2, 3, checked256, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write256ArrayChecked(matrix, 2, checked256, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write256ArrayChecked(matrix, 1, 3, checked256, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.write256ArrayChecked(matrix, 2, 2, checked256, 2));
    final var read256 = new BigInteger[2][3];
    assertEquals(payload256, Borsh.read256Array(read256, array256, 2));
    assertTrue(Arrays.deepEquals(matrix, read256));

    final byte[] vectorArray256 = dirty(3 + Integer.BYTES + payload256);
    assertEquals(Integer.BYTES + payload256, Borsh.write256VectorArray(matrix, vectorArray256, 3));
    final byte[] checkedVectorArray256 = dirty(vectorArray256.length);
    assertEquals(Integer.BYTES + payload256, Borsh.write256VectorArrayChecked(matrix, 3, checkedVectorArray256, 3));
    assertArrayEquals(vectorArray256, checkedVectorArray256);
    assertThrows(IllegalArgumentException.class, () -> Borsh.write256VectorArrayChecked(matrix, 2, checkedVectorArray256, 3));
    final byte[] vector256 = dirty(3 + Borsh.len256Vector(matrix));
    assertEquals(Borsh.len256Vector(matrix), Borsh.write256Vector(matrix, vector256, 3));
  }

  @Test
  void publicKeyMatrixChecked() {
    final var matrix = new PublicKey[][]{{key(1), key(2), key(3)}, {key(4), key(5), key(6)}};
    final int payload = 6 * PublicKey.PUBLIC_KEY_LENGTH;

    final byte[] array = dirty(2 + payload);
    assertEquals(payload, Borsh.writeArray(matrix, array, 2));
    final byte[] checked = dirty(array.length);
    assertEquals(payload, Borsh.writeArrayChecked(matrix, 3, checked, 2));
    assertArrayEquals(array, checked);
    assertEquals(payload, Borsh.writeArrayChecked(matrix, 2, 3, checked, 2));
    assertArrayEquals(array, checked);
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 2, checked, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 1, 3, checked, 2));
    assertThrows(IllegalArgumentException.class, () -> Borsh.writeArrayChecked(matrix, 2, 2, checked, 2));

    final byte[] vectorArray = dirty(3 + Integer.BYTES + payload);
    assertEquals(Integer.BYTES + payload, Borsh.writeVectorArray(matrix, vectorArray, 3));
    assertEquals(2, ByteUtil.getInt32LE(vectorArray, 3));
    final byte[] vector = dirty(3 + Borsh.lenVector(matrix));
    assertEquals(Borsh.lenVector(matrix), Borsh.writeVector(matrix, vector, 3));
  }

  @Test
  void matrixWritersReturnConsumedLengthAtNonZeroOffsets() {
    final var strings = new String[][]{{"a", "bb"}, {"ccc", ""}};
    final byte[] stringVector = dirty(3 + Borsh.lenVector(strings));
    assertEquals(Borsh.lenVector(strings), Borsh.writeVector(strings, stringVector, 3));
    assertEquals(
        Borsh.lenVectorArray(strings) + (Integer.BYTES * strings.length),
        Borsh.lenVector(strings)
    );
    final byte[] stringArray = dirty(2 + Borsh.lenArray(strings));
    assertEquals(Borsh.lenArray(strings), Borsh.writeArray(strings, stringArray, 2));
    final byte[] stringVectorArray = dirty(3 + Borsh.lenVectorArray(strings));
    assertEquals(Borsh.lenVectorArray(strings), Borsh.writeVectorArray(strings, stringVectorArray, 3));

    final var structs = new TestStruct[][]{
        {new TestStruct(1L, 2), new TestStruct(3L, 4)},
        {new TestStruct(5L, 6), new TestStruct(7L, 8)}
    };
    final byte[] structVector = dirty(3 + Borsh.lenVector(structs));
    assertEquals(Borsh.lenVector(structs), Borsh.writeVector(structs, structVector, 3));
    final byte[] structArray = dirty(2 + Borsh.lenArray(structs));
    assertEquals(Borsh.lenArray(structs), Borsh.writeArray(structs, structArray, 2));
    final byte[] structVectorArray = dirty(3 + Borsh.lenVectorArray(structs));
    assertEquals(Borsh.lenVectorArray(structs), Borsh.writeVectorArray(structs, structVectorArray, 3));
  }

  @Test
  void fixedRowVectorBoundsAreExact() {
    // room for exactly two rows of three elements; a claim of three rows must be rejected
    // by the length validation itself
    final byte[] keyData = new byte[Integer.BYTES + 6 * PublicKey.PUBLIC_KEY_LENGTH];
    ByteUtil.putInt32LE(keyData, 0, 3);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionPublicKeyVectorArray(3, keyData, 0));
    ByteUtil.putInt32LE(keyData, 0, 2);
    assertEquals(2, Borsh.readMultiDimensionPublicKeyVectorArray(3, keyData, 0).length);

    final byte[] data128 = new byte[Integer.BYTES + 6 * 16];
    ByteUtil.putInt32LE(data128, 0, 3);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimension128VectorArray(3, data128, 0));

    final byte[] data256 = new byte[Integer.BYTES + 6 * 32];
    ByteUtil.putInt32LE(data256, 0, 3);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimension256VectorArray(3, data256, 0));

    // string rows need at least a u32 prefix per element
    final byte[] stringData = new byte[Integer.BYTES + 6 * Integer.BYTES];
    ByteUtil.putInt32LE(stringData, 0, 3);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionStringVectorArray(3, stringData, 0));

    // Borsh-typed rows are bounded by at least one byte per element
    final byte[] structData = new byte[Integer.BYTES + 4];
    ByteUtil.putInt32LE(structData, 0, 3);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionVectorArray(TestStruct.class, TestStruct::read, 3, structData, 0));
  }

  @Test
  void corruptReferenceVectorLengthsAreRejectedBeforeAllocation() {
    final byte[] data = new byte[Integer.BYTES + 8];
    ByteUtil.putInt32LE(data, 0, Integer.MAX_VALUE);
    assertThrows(IllegalArgumentException.class, () -> Borsh.readStringVector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionStringVector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionStringVectorArray(2, data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readPublicKeyVector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionPublicKeyVector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionPublicKeyVectorArray(2, data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.read128Vector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.read256Vector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimension128Vector(data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimension256VectorArray(2, data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readVector(TestStruct.class, TestStruct::read, data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionVector(TestStruct.class, TestStruct::read, data, 0));
    assertThrows(IllegalArgumentException.class, () -> Borsh.readMultiDimensionVectorArray(TestStruct.class, TestStruct::read, 2, data, 0));
  }

  @Test
  void aZeroCountThatEndsTheBufferIsAnEmptyVector() {
    final byte[] data = dirty(3 + Integer.BYTES);
    ByteUtil.putInt32LE(data, 3, 0);
    assertEquals(0, Borsh.readStringVector(data, 3).length);
    assertEquals(0, Borsh.read128Vector(data, 3).length);
    assertEquals(0, Borsh.read256Vector(data, 3).length);
    assertEquals(0, Borsh.readPublicKeyVector(data, 3).length);
    assertEquals(0, Borsh.readVector(TestStruct.class, TestStruct::read, data, 3).length);
    assertEquals(0, Borsh.readMultiDimensionStringVector(data, 3).length);
    assertEquals(0, Borsh.readMultiDimensionVectorArray(TestStruct.class, TestStruct::read, 2, data, 3).length);
  }
}
