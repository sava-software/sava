package software.sava.core.accounts;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import software.sava.core.crypto.Hash;
import software.sava.core.crypto.ed25519.Ed25519Util;

import java.math.BigInteger;
import java.security.InvalidKeyException;
import java.security.Signature;
import java.security.SignatureException;
import java.security.interfaces.EdECPublicKey;
import java.util.Arrays;
import java.util.HexFormat;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;

/// Pins what the two `PublicKey.verifySignature` families do today on malformed and
/// small-order input. Neither accepts the same set as the Solana runtime, and they do not
/// agree with each other; nothing pinned that before.
///
/// - **Raw-key overloads** (`byte[] publicKey`, and the instance methods): BouncyCastle.
///   `new Ed25519PublicKeyParameters(key, off)` runs `validatePublicKeyPartialExport`, which
///   rejects y in {0, 1, p - 1}, every non-canonical y, both order-8 y values, and any y that
///   does not decompress, by throwing a bare `IllegalArgumentException("invalid public key")`
///   before the signature is looked at. A signature that is not 64 bytes returns `false`;
///   a `null` one throws `NullPointerException` from `signature.length`. `S >= L` and a
///   non-canonical R return `false`.
/// - **`java.security.PublicKey` overloads**: JCA `Signature.getInstance("Ed25519")`, SunEC
///   unless another provider is installed ahead of it (asserted below). `toJavaPublicKey`
///   validates nothing, so every 32-byte input converts; a bad key fails at `initVerify` with
///   `InvalidKeyException`, a bad signature at `verify` with `SignatureException`, and both
///   reach the caller wrapped in a plain `RuntimeException`. Verification is cofactorless
///   (`[S]B == R + [k]A`, compared affinely) and small-order keys are accepted.
///
/// The JDK message texts, from `EdDSAOperations` and `Ed25519Operations` in JDK 25, are in
/// comments only; the assertions pin the types.
final class SignatureVerificationEdgeCaseTests {

  private static final HexFormat HEX = HexFormat.of();

  private static final BigInteger P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19));
  private static final BigInteger D = BigInteger.valueOf(-121665)
      .multiply(BigInteger.valueOf(121666).modInverse(P))
      .mod(P);
  private static final BigInteger SQRT_M1 = BigInteger.TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
  // the order of the prime subgroup, 2^252 + 27742317777372353535851937790883648493
  private static final BigInteger L = BigInteger.TWO.pow(252)
      .add(new BigInteger("27742317777372353535851937790883648493"));

  // RFC 8032 section 7.1, test 2
  private static byte[] seed() {
    return HEX.parseHex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb");
  }

  private static byte[] message() {
    return "sava pins verification".getBytes(US_ASCII);
  }

  // the eight torsion points, curve25519-dalek's EIGHT_TORSION_COMPRESSED
  private static final String[] SMALL_ORDER_KEYS = {
      "0100000000000000000000000000000000000000000000000000000000000000",
      "0000000000000000000000000000000000000000000000000000000000000000",
      "0000000000000000000000000000000000000000000000000000000000000080",
      "ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
      "c7176a703d4dd84fba3c0b760d10670f2a2053fa2c39ccc64ec7fd7792ac037a",
      "c7176a703d4dd84fba3c0b760d10670f2a2053fa2c39ccc64ec7fd7792ac03fa",
      "26e8958fc2b227b045c3f489f2ef98f0d5dfac05d3c63339b13802886d53fc05",
      "26e8958fc2b227b045c3f489f2ef98f0d5dfac05d3c63339b13802886d53fc85"
  };

  // ---------------------------------------------------------------- helpers

  private static byte[] honestPublicKey() {
    final byte[] publicKey = new byte[32];
    Ed25519.generatePublicKey(seed(), 0, publicKey, 0);
    return publicKey;
  }

  private static byte[] honestSignature(final byte[] message) {
    final byte[] signature = new byte[64];
    Ed25519.sign(seed(), 0, message, 0, message.length, signature, 0);
    return signature;
  }

  private static boolean rawVerify(final byte[] publicKey, final byte[] message, final byte[] signature) {
    return PublicKey.verifySignature(publicKey, 0, message, 0, message.length, signature);
  }

  private static boolean jdkVerify(final byte[] publicKey, final byte[] message, final byte[] signature) {
    return PublicKey.verifySignature(PublicKey.toJavaPublicKey(publicKey), message, signature);
  }

  /// The JDK family wraps every checked failure in a plain RuntimeException.
  private static void assertWrapped(final Class<? extends Throwable> cause, final Executable executable) {
    final var e = assertThrowsExactly(RuntimeException.class, executable);
    assertNotNull(e.getCause());
    assertSame(cause, e.getCause().getClass(), () -> "cause: " + e.getCause());
  }

  private static byte[] toLittleEndian32(final BigInteger value) {
    assertTrue(value.signum() >= 0 && value.bitLength() <= 256, value::toString);
    final byte[] le = new byte[32];
    for (int i = 0; i < 32; ++i) {
      le[i] = (byte) value.shiftRight(i << 3).intValue();
    }
    return le;
  }

  private static BigInteger fromLittleEndian(final byte[] le, final int offset, final int length) {
    final byte[] be = new byte[length];
    for (int i = 0; i < length; ++i) {
      be[i] = le[offset + length - 1 - i];
    }
    return new BigInteger(1, be);
  }

  /// The secret scalar a of RFC 8032 section 5.1.5: the clamped low half of SHA-512(seed).
  private static BigInteger clampedScalar(final byte[] seed) {
    final byte[] h = Hash.sha512Digest().digest(seed);
    h[0] &= (byte) 0xF8;
    h[31] &= (byte) 0x7F;
    h[31] |= (byte) 0x40;
    return fromLittleEndian(h, 0, 32);
  }

  /// k = SHA-512(R || A || M) mod L, as both verifiers compute it for pure Ed25519.
  private static BigInteger challenge(final byte[] r, final byte[] a, final byte[] message) {
    final var digest = Hash.sha512Digest();
    digest.update(r);
    digest.update(a);
    digest.update(message);
    return fromLittleEndian(digest.digest(), 0, 64).mod(L);
  }

  private static byte[] signature(final byte[] r, final BigInteger s) {
    final byte[] signature = Arrays.copyOf(r, 64);
    System.arraycopy(toLittleEndian32(s), 0, signature, 32, 32);
    return signature;
  }

  private static BigInteger[] add(final BigInteger[] p, final BigInteger[] q) {
    final var x1x2 = p[0].multiply(q[0]);
    final var y1y2 = p[1].multiply(q[1]);
    final var dxxyy = D.multiply(x1x2).multiply(y1y2).mod(P);
    final var x3 = p[0].multiply(q[1]).add(p[1].multiply(q[0]))
        .multiply(BigInteger.ONE.add(dxxyy).modInverse(P)).mod(P);
    final var y3 = y1y2.add(x1x2)
        .multiply(BigInteger.ONE.subtract(dxxyy).mod(P).modInverse(P)).mod(P);
    return new BigInteger[]{x3, y3};
  }

  private static BigInteger[] decodePoint(final byte[] encoded) {
    final boolean xOdd = (encoded[31] & 0x80) != 0;
    final byte[] masked = encoded.clone();
    masked[31] &= 0x7F;
    final var y = fromLittleEndian(masked, 0, 32);
    final var yy = y.multiply(y).mod(P);
    final var xx = yy.subtract(BigInteger.ONE)
        .multiply(D.multiply(yy).add(BigInteger.ONE).modInverse(P)).mod(P);
    var x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
    if (!x.multiply(x).mod(P).equals(xx)) {
      x = x.multiply(SQRT_M1).mod(P);
    }
    assertEquals(xx, x.multiply(x).mod(P), "fixture must decompress");
    if (x.testBit(0) != xOdd) {
      x = P.subtract(x).mod(P);
    }
    return new BigInteger[]{x, y};
  }

  /// The order of a small-order point: the least n in 1..8 with [n]A = identity.
  private static int smallOrder(final byte[] encoded) {
    final var a = decodePoint(encoded);
    var acc = a;
    for (int n = 1; n <= 8; ++n) {
      if (acc[0].signum() == 0 && acc[1].equals(BigInteger.ONE)) {
        return n;
      }
      acc = add(acc, a);
    }
    return fail("not a small-order point: " + HEX.formatHex(encoded));
  }

  private static byte[] encodeY(final BigInteger y) {
    return toLittleEndian32(y);
  }

  // ---------------------------------------------------------------- preconditions

  @Test
  void theJdkFamilyRunsOnSunEc() throws Exception {
    // the java.security.PublicKey overloads call Signature.getInstance("Ed25519") with no
    // provider, so what they accept is whatever provider is first; everything below pins SunEC
    assertEquals("SunEC", Signature.getInstance("Ed25519").getProvider().getName());
  }

  @Test
  void anHonestSignatureVerifiesInBothFamilies() {
    final byte[] publicKey = honestPublicKey();
    final byte[] signature = honestSignature(message());
    assertTrue(rawVerify(publicKey, message(), signature));
    assertTrue(jdkVerify(publicKey, message(), signature));
    assertTrue(PublicKey.createPubKey(publicKey).verifySignature(message(), signature));
  }

  // ---------------------------------------------------------------- signature shape

  @Test
  void aSignatureOf63Or65BytesIsFalseForBouncyCastleAndAnExceptionForTheJdk() {
    final byte[] publicKey = honestPublicKey();
    final byte[] signature = honestSignature(message());
    for (final int length : new int[]{63, 65}) {
      final byte[] wrongLength = Arrays.copyOf(signature, length);
      assertFalse(rawVerify(publicKey, message(), wrongLength), "length " + length);
      // "signature length invalid"
      assertWrapped(SignatureException.class, () -> jdkVerify(publicKey, message(), wrongLength));
    }
  }

  @Test
  void aNullSignatureIsANullPointerExceptionForBouncyCastleAndAWrappedExceptionForTheJdk() {
    final byte[] publicKey = honestPublicKey();
    // Ed25519Signer's buffer reads signature.length unguarded
    assertThrowsExactly(NullPointerException.class, () -> rawVerify(publicKey, message(), null));
    // "signature was null"
    assertWrapped(SignatureException.class, () -> jdkVerify(publicKey, message(), null));
  }

  // ---------------------------------------------------------------- public key

  @Test
  void theAllZeroKeyThrowsForBouncyCastleAndVerifiesNormallyForTheJdk() {
    // Surprising for a boolean API: PublicKey.NONE.verifySignature(...) throws rather than
    // returning false, because the raw-key path validates the key in a constructor
    final byte[] none = PublicKey.NONE.toByteArray().clone();
    final byte[] signature = honestSignature(message());
    assertThrowsExactly(IllegalArgumentException.class, () -> PublicKey.NONE.verifySignature(message(), signature));
    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(none, message(), signature));

    final var javaKey = assertInstanceOf(EdECPublicKey.class, PublicKey.NONE.toJavaPublicKey());
    assertEquals(BigInteger.ZERO, javaKey.getPoint().getY());
    assertFalse(PublicKey.verifySignature(javaKey, message(), signature));
  }

  @Test
  void smallOrderKeysThrowForBouncyCastleAndAreAcceptedByTheJdkWhenTheEquationHolds() {
    // Surprising: with R = identity and S = 0 the JDK's cofactorless equation reads
    // identity == identity + [k]A, which holds whenever k mod ord(A) == 0. That signature
    // was made by nobody. For the identity key the condition is k mod 1 == 0, true of every
    // message; one accepting message is pinned for it, and one accepting and one rejecting
    // message for each other key. The Solana runtime rejects small-order keys; BouncyCastle
    // rejects them before reading the signature.
    final byte[] identityR = encodeY(BigInteger.ONE);
    final byte[] forged = signature(identityR, BigInteger.ZERO);
    final byte[] honest = honestSignature(message());

    for (final var hex : SMALL_ORDER_KEYS) {
      final byte[] key = HEX.parseHex(hex);
      assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(key, message(), honest), hex);
      assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(key, message(), forged), hex);
      assertThrowsExactly(IllegalArgumentException.class, () -> PublicKey.createPubKey(key).verifySignature(message(), forged), hex);

      assertFalse(jdkVerify(key, message(), honest), hex);

      final int order = smallOrder(key);
      int accepting = -1;
      int rejecting = -1;
      for (int counter = 0; counter < 256 && (accepting < 0 || (order > 1 && rejecting < 0)); ++counter) {
        final byte[] message = ("small order " + counter).getBytes(US_ASCII);
        final boolean holds = challenge(identityR, key, message).mod(BigInteger.valueOf(order)).signum() == 0;
        if (holds && accepting < 0) {
          accepting = counter;
          assertTrue(jdkVerify(key, message, forged), () -> hex + " order " + order + " " + new String(message, US_ASCII));
        } else if (!holds && rejecting < 0) {
          rejecting = counter;
          assertFalse(jdkVerify(key, message, forged), () -> hex + " order " + order + " " + new String(message, US_ASCII));
        }
      }
      assertTrue(accepting >= 0, hex);
      assertTrue(order == 1 || rejecting >= 0, hex);
    }

    // the key is judged before the signature: a malformed signature does not change the
    // BouncyCastle outcome for a small-order key
    final byte[] smallOrderKey = HEX.parseHex(SMALL_ORDER_KEYS[4]);
    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(smallOrderKey, message(), null));
    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(smallOrderKey, message(), Arrays.copyOf(honest, 63)));

    // the orders the fixture covers, by the independent model
    assertArrayEquals(
        new int[]{1, 4, 4, 2, 8, 8, 8, 8},
        Arrays.stream(SMALL_ORDER_KEYS).mapToInt(hex -> smallOrder(HEX.parseHex(hex))).toArray()
    );
  }

  @Test
  void aNonCanonicalKeyThrowsInBothFamiliesButAtDifferentPoints() {
    // y = p + 3: reduced, y = 3 decompresses to a point of large order (not one of the eight)
    final var y = P.add(BigInteger.valueOf(3));
    final byte[] key = encodeY(y);
    assertFalse(Ed25519Util.isNotOnCurve(key), "precondition: the reduced point is on the curve");
    final byte[] signature = honestSignature(message());

    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(key, message(), signature));

    // toJavaPublicKey keeps y unreduced and does not validate; initVerify then refuses it
    final var javaKey = assertInstanceOf(EdECPublicKey.class, PublicKey.toJavaPublicKey(key));
    assertEquals(y, javaKey.getPoint().getY());
    // "y value is too large"
    assertWrapped(InvalidKeyException.class, () -> PublicKey.verifySignature(javaKey, message(), signature));
  }

  @Test
  void anOffCurveKeyThrowsInBothFamilies() {
    final byte[] key = encodeY(BigInteger.TWO);
    assertTrue(Ed25519Util.isNotOnCurve(key), "precondition: y = 2 does not decompress");
    final byte[] signature = honestSignature(message());

    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(key, message(), signature));

    final var javaKey = assertInstanceOf(EdECPublicKey.class, PublicKey.toJavaPublicKey(key));
    // "Invalid point"
    assertWrapped(InvalidKeyException.class, () -> PublicKey.verifySignature(javaKey, message(), signature));

    // the key is judged before the signature in both families
    assertThrowsExactly(IllegalArgumentException.class, () -> rawVerify(key, message(), null));
    assertWrapped(InvalidKeyException.class, () -> PublicKey.verifySignature(javaKey, message(), null));
  }

  // ---------------------------------------------------------------- signature content

  @Test
  void anSNotBelowTheGroupOrderIsFalseForBouncyCastleAndAnExceptionForTheJdk() {
    final byte[] publicKey = honestPublicKey();
    final byte[] signature = honestSignature(message());
    final var s = fromLittleEndian(signature, 32, 32);
    assertTrue(s.compareTo(L) < 0);
    // S + L satisfies the verification equation for any verifier that reduces S mod L
    final byte[] malleated = signature(Arrays.copyOf(signature, 32), s.add(L));

    assertFalse(rawVerify(publicKey, message(), malleated));
    // "s is too large"
    assertWrapped(SignatureException.class, () -> jdkVerify(publicKey, message(), malleated));
  }

  @Test
  void aNonCanonicalRIsRejectedByBothFamilies() {
    // R = p + 1 reduces to the identity, and S = k * a mod L with k over these R bytes makes
    // [S]B == R + [k]A hold for a verifier that reduced R; both refuse the encoding instead
    final byte[] publicKey = honestPublicKey();
    final byte[] r = encodeY(P.add(BigInteger.ONE));
    final var s = challenge(r, publicKey, message()).multiply(clampedScalar(seed())).mod(L);
    final byte[] signature = signature(r, s);

    assertFalse(rawVerify(publicKey, message(), signature));
    // "y value is too large"
    assertWrapped(SignatureException.class, () -> jdkVerify(publicKey, message(), signature));
  }

  @Test
  void anIdentityRWithAMatchingSIsAcceptedByBothFamilies() {
    // Surprising, and a divergence from the Solana runtime, which rejects a small-order R:
    // R = 01 00..00 (the canonical identity) with S = k * a mod L satisfies the equation
    // exactly, and neither BouncyCastle nor SunEC checks R's order. Anyone holding the secret
    // scalar can produce it; it is a second valid signature of the same message.
    final byte[] publicKey = honestPublicKey();
    final byte[] r = encodeY(BigInteger.ONE);
    final var s = challenge(r, publicKey, message()).multiply(clampedScalar(seed())).mod(L);
    final byte[] signature = signature(r, s);
    assertFalse(Arrays.equals(honestSignature(message()), signature));

    assertTrue(rawVerify(publicKey, message(), signature));
    assertTrue(jdkVerify(publicKey, message(), signature));
    assertTrue(PublicKey.createPubKey(publicKey).verifySignature(message(), signature));
  }
}
