package software.sava.core.accounts;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import software.sava.core.encoding.Base58;

import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.interfaces.EdECPrivateKey;
import java.util.Arrays;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What [Signer]'s static methods do with a private key, a public key or a key pair that is null,
/// too short, too long or the wrong one. These are behaviours a caller can observe and none is
/// guessable from a signature: which inputs are refused and with what, which are accepted with
/// their extra bytes ignored, and which are accepted after being padded with zeros.
final class SignerOutOfContractTests {

  // RFC 8032, section 7.1, TEST 1.
  private static final byte[] PRIVATE_KEY = HexFormat.of().parseHex(
      "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
  private static final byte[] PUBLIC_KEY = HexFormat.of().parseHex(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
  private static final String PUBLIC_KEY_BASE58 = "FVen3X669xLzsi6N2V91DoiyzHzg1uAgqiT8jZ9nS96Z";
  private static final byte[] EMPTY_MESSAGE_SIGNATURE = HexFormat.of().parseHex(
      "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b");
  // RFC 8032, section 7.1, TEST 2: a valid public key of another private key.
  private static final byte[] OTHER_PUBLIC_KEY = HexFormat.of().parseHex(
      "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c");

  /// How a mismatch refusal begins; the derived public key follows, in Base58, and nothing else.
  private static final String MISMATCH = "Expected public key does not match the derived public key ";

  private static byte[] keyPair() {
    final byte[] keyPair = Arrays.copyOf(PRIVATE_KEY, 64);
    System.arraycopy(PUBLIC_KEY, 0, keyPair, 32, 32);
    return keyPair;
  }

  /// `source` cut or extended to `length`; the bytes added are `0xAA`, so that an implementation
  /// reading past the first 32 would see them.
  private static byte[] resized(final byte[] source, final int length) {
    final byte[] resized = Arrays.copyOf(source, length);
    for (int i = source.length; i < length; ++i) {
      resized[i] = (byte) 0xAA;
    }
    return resized;
  }

  private interface KeyPairCheck {

    void check(byte[] privateKey, byte[] publicKey);
  }

  private static byte[] concat(final byte[] first, final byte[] second) {
    final byte[] joined = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, joined, first.length, second.length);
    return joined;
  }

  /// [Signer#validateKeyPair(byte\[\], byte\[\])] and [Signer#createFromKeyPair(byte\[\], byte\[\])],
  /// which validates the caller's arrays before it copies them, refuse the same inputs alike.
  private static final KeyPairCheck[] SPLIT_KEY_PAIR_CHECKS = {
      Signer::validateKeyPair,
      (privateKey, publicKey) -> Signer.createFromKeyPair(publicKey, privateKey)
  };

  @Test
  void aNullPrivateKeyIsRefused() {
    for (final var check : SPLIT_KEY_PAIR_CHECKS) {
      assertThrowsExactly(NullPointerException.class, () -> check.check(null, PUBLIC_KEY));
    }
  }

  @Test
  void aPrivateKeyShorterThan32BytesIsRefused() {
    for (final var check : SPLIT_KEY_PAIR_CHECKS) {
      for (final int length : new int[]{0, 1, 31}) {
        final byte[] privateKey = Arrays.copyOf(PRIVATE_KEY, length);
        assertThrowsExactly(IndexOutOfBoundsException.class, () -> check.check(privateKey, PUBLIC_KEY));
        assertArrayEquals(Arrays.copyOf(PRIVATE_KEY, length), privateKey);
      }
    }
  }

  @Test
  void onlyTheFirst32BytesOfASplitPrivateKeyAreRead() {
    for (final int length : new int[]{33, 64}) {
      final byte[] privateKey = resized(PRIVATE_KEY, length);
      assertDoesNotThrow(() -> Signer.validateKeyPair(privateKey, PUBLIC_KEY));
      final var signer = Signer.createFromKeyPair(PUBLIC_KEY, privateKey);
      assertArrayEquals(PUBLIC_KEY, signer.publicKey().toByteArray());
      assertArrayEquals(EMPTY_MESSAGE_SIGNATURE, signer.sign(new byte[0]));
      assertArrayEquals(resized(PRIVATE_KEY, length), privateKey);
    }
  }

  /// The public key must be exactly the 32 derived bytes: a prefix of them, or those bytes
  /// followed by others, is a mismatch like any other key. The message names the derived key
  /// and not the one given, and both of the caller's arrays are left as they were.
  @Test
  void aPublicKeyOfAnotherLengthOrValueIsAMismatch() {
    final byte[][] publicKeys = {
        new byte[0], Arrays.copyOf(PUBLIC_KEY, 31), resized(PUBLIC_KEY, 33), resized(PUBLIC_KEY, 64),
        resized(PUBLIC_KEY, 65), OTHER_PUBLIC_KEY
    };
    for (final var check : SPLIT_KEY_PAIR_CHECKS) {
      for (final byte[] publicKey : publicKeys) {
        for (final int privateKeyLength : new int[]{32, 33, 64}) {
          final byte[] privateKey = resized(PRIVATE_KEY, privateKeyLength);
          final byte[] given = publicKey.clone();
          final var refused = assertThrowsExactly(IllegalStateException.class, () -> check.check(privateKey, given));
          assertEquals(MISMATCH + PUBLIC_KEY_BASE58, refused.getMessage());
          assertArrayEquals(resized(PRIVATE_KEY, privateKeyLength), privateKey);
          assertArrayEquals(publicKey, given);
        }
      }
      // a null public key is refused as null, not as a mismatch
      final var nullPublicKey = assertThrowsExactly(NullPointerException.class, () -> check.check(PRIVATE_KEY, null));
      assertEquals("'expectedPublicKey' cannot be null", nullPublicKey.getMessage());
    }
  }

  /// A caller who has the two keys in the wrong order hands over the private key where the
  /// public key belongs: as two arrays swapped, as a pair with its public half first, or as the
  /// whole pair given for the public key. The refusal names the key derived from the bytes given
  /// as the private key, and nothing of what was given as the public one.
  @Test
  void aPrivateKeyGivenAsThePublicKeyIsNotQuotedInTheRefusal() {
    // the key that the public key's bytes derive when they are read as a private key
    final byte[] ofPublicKey = new byte[32];
    Ed25519.generatePublicKey(PUBLIC_KEY, 0, ofPublicKey, 0);
    final String swapped = MISMATCH + Base58.encode(ofPublicKey);
    final byte[] publicHalfFirst = concat(PUBLIC_KEY, PRIVATE_KEY);

    assertMismatch(swapped, () -> Signer.validateKeyPair(PUBLIC_KEY, PRIVATE_KEY));
    assertMismatch(swapped, () -> Signer.createFromKeyPair(PRIVATE_KEY, PUBLIC_KEY));
    assertMismatch(swapped, () -> Signer.validateKeyPair(publicHalfFirst));
    assertMismatch(swapped, () -> Signer.createFromKeyPair(publicHalfFirst));
    assertMismatch(MISMATCH + PUBLIC_KEY_BASE58, () -> Signer.validateKeyPair(PRIVATE_KEY, keyPair()));
    assertMismatch(MISMATCH + PUBLIC_KEY_BASE58, () -> Signer.createFromKeyPair(keyPair(), PRIVATE_KEY));
  }

  private static void assertMismatch(final String message, final Executable call) {
    final var refused = assertThrowsExactly(IllegalStateException.class, call);
    assertEquals(message, refused.getMessage());
    assertNull(refused.getCause());
    assertEquals(0, refused.getSuppressed().length);
  }

  @Test
  void aKeyPairShorterThan64BytesIsNotAValidKeyPair() {
    assertThrowsExactly(NullPointerException.class, () -> Signer.validateKeyPair(null));
    for (final int length : new int[]{0, 31, 32, 63}) {
      final byte[] keyPair = Arrays.copyOf(keyPair(), length);
      assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Signer.validateKeyPair(keyPair));
      assertArrayEquals(Arrays.copyOf(keyPair(), length), keyPair);
    }
  }

  @Test
  void bytesAfterTheFirst64OfAKeyPairAreIgnored() {
    final byte[] keyPair = resized(keyPair(), 65);
    assertDoesNotThrow(() -> Signer.validateKeyPair(keyPair));
    final var signer = Signer.createFromKeyPair(keyPair);
    assertArrayEquals(PUBLIC_KEY, signer.publicKey().toByteArray());
    assertArrayEquals(EMPTY_MESSAGE_SIGNATURE, signer.sign(new byte[0]));
    assertArrayEquals(resized(keyPair(), 65), keyPair);
  }

  @Test
  void theKeyPairBytesOfANullOrShortPrivateKeyAreRefused() {
    assertThrowsExactly(IllegalArgumentException.class, () -> Signer.createKeyPairBytesFromPrivateKey(null));
    for (final int length : new int[]{0, 31}) {
      final byte[] privateKey = Arrays.copyOf(PRIVATE_KEY, length);
      assertThrowsExactly(IllegalArgumentException.class, () -> Signer.createKeyPairBytesFromPrivateKey(privateKey));
    }
  }

  @Test
  void theKeyPairBytesAreANewArrayOfTheFirst32BytesAndTheirPublicKey() {
    for (final int length : new int[]{32, 33, 64}) {
      final byte[] privateKey = resized(PRIVATE_KEY, length);
      final byte[] keyPair = Signer.createKeyPairBytesFromPrivateKey(privateKey);
      assertArrayEquals(keyPair(), keyPair);
      assertArrayEquals(resized(PRIVATE_KEY, length), privateKey);
      Arrays.fill(privateKey, (byte) 0x55);
      assertArrayEquals(keyPair(), keyPair);
    }

    // a new array on every call: an earlier result is not the later one, and is not written again
    final byte[] first = Signer.createKeyPairBytesFromPrivateKey(PRIVATE_KEY);
    final byte[] second = Signer.createKeyPairBytesFromPrivateKey(new byte[32]);
    assertNotSame(first, second);
    assertArrayEquals(keyPair(), first);
    Arrays.fill(second, (byte) 0x55);
    assertArrayEquals(keyPair(), first);
    assertNotSame(Signer.generatePrivateKeyPairBytes(), Signer.generatePrivateKeyPairBytes());
  }

  /// The caller's array is read twice, for the public half and then for the private half. One
  /// changed in between must not give a pair whose halves belong to different keys. The class
  /// loader changes it as `Scalar25519` loads, which is first used once the private key is hashed.
  @Test
  void aPrivateKeyChangedWhileItsKeyPairBytesAreMadeIsRefused() throws Exception {
    final byte[] privateKey = PRIVATE_KEY.clone();
    final URL[] classPath = {
        Signer.class.getProtectionDomain().getCodeSource().getLocation(),
        Ed25519.class.getProtectionDomain().getCodeSource().getLocation()
    };
    // no parent: on the module path even the platform loader finds the Signer already loaded
    try (final var loader = new URLClassLoader(classPath, null) {
      @Override
      protected Class<?> findClass(final String name) throws ClassNotFoundException {
        if (name.equals("software.sava.core.crypto.ed25519.Scalar25519")) {
          privateKey[0] ^= 1;
        }
        return super.findClass(name);
      }
    }) {
      final var createKeyPairBytes = loader.loadClass(Signer.class.getName())
          .getMethod("createKeyPairBytesFromPrivateKey", byte[].class);

      final var refusal = assertThrowsExactly(
          InvocationTargetException.class, () -> createKeyPairBytes.invoke(null, (Object) privateKey)).getCause();

      final byte[] changedPublicKey = new byte[32];
      Ed25519.generatePublicKey(privateKey, 0, changedPublicKey, 0);
      assertEquals(IllegalStateException.class, refusal.getClass());
      assertEquals(MISMATCH + Base58.encode(changedPublicKey), refusal.getMessage());
    }
  }

  /// A private key of any length below 32 bytes is refused, the empty array included. The
  /// exception gives the length and carries none of the bytes, in its message or otherwise.
  /// Padded with zero bytes to 32 it would be a key the caller never had: for an empty array,
  /// the key of 32 zero bytes, which anyone can compute.
  @Test
  void aPrivateKeyShorterThan32BytesMakesNoSigner() {
    assertThrowsExactly(NullPointerException.class, () -> Signer.createFromPrivateKey(null));
    for (final int length : new int[]{0, 31}) {
      final byte[] privateKey = Arrays.copyOf(PRIVATE_KEY, length);
      final var refused = assertThrowsExactly(IllegalArgumentException.class, () -> Signer.createFromPrivateKey(privateKey));
      assertEquals("Private key needs 32 bytes, but only " + length + " are available.", refused.getMessage());
      assertNull(refused.getCause());
      assertEquals(0, refused.getSuppressed().length);
      assertArrayEquals(Arrays.copyOf(PRIVATE_KEY, length), privateKey);
    }
    // 32 zero bytes are a private key like any other when the caller hands over all 32 of them
    assertEquals(
        "4zvwRjXUKGfvwnParsHAS3HuSVzV5cA4McphgmoCtajS",
        Signer.createFromPrivateKey(new byte[32]).publicKey().toBase58()
    );
  }

  @Test
  void onlyTheFirst32BytesOfAPrivateKeyAreRead() {
    for (final int length : new int[]{32, 33, 64}) {
      final byte[] privateKey = resized(PRIVATE_KEY, length);
      final var signer = Signer.createFromPrivateKey(privateKey);
      assertArrayEquals(PUBLIC_KEY, signer.publicKey().toByteArray());
      assertArrayEquals(EMPTY_MESSAGE_SIGNATURE, signer.sign(new byte[0]));
      assertArrayEquals(resized(PRIVATE_KEY, length), privateKey);
    }
  }

  /// A key pair shorter than 32 bytes throws while its public half is copied. From 32 to 63
  /// bytes the public half is padded with zeros before the check, so the pair is a mismatch when
  /// a byte it lacks is not zero in the public key, as here.
  @Test
  void aKeyPairCutShortOfANonZeroByteOfItsPublicKeyMakesNoSigner() {
    assertThrowsExactly(NullPointerException.class, () -> Signer.createFromKeyPair((byte[]) null));
    for (final int length : new int[]{0, 31}) {
      final byte[] keyPair = Arrays.copyOf(keyPair(), length);
      assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Signer.createFromKeyPair(keyPair));
    }
    // no byte of this public key is zero, so every length from 32 to 63 lacks a non-zero byte
    for (final int length : new int[]{32, 63}) {
      final byte[] keyPair = Arrays.copyOf(keyPair(), length);
      final var refused = assertThrowsExactly(
          IllegalStateException.class, () -> Signer.createFromKeyPair(keyPair), length + " bytes");
      assertEquals(MISMATCH + PUBLIC_KEY_BASE58, refused.getMessage());
      assertArrayEquals(Arrays.copyOf(keyPair(), length), keyPair);
    }
  }

  /// The padding is not a refusal: a key pair cut short only of zero bytes of its public key,
  /// with the bytes it has right, is the whole pair again once padded, and its signer is returned. The public key of this private
  /// key ends in a zero byte, so its pair is accepted at 63 bytes; the stricter
  /// [Signer#validateKeyPair(byte\[\])] refuses the same 63 bytes.
  @Test
  void aKeyPairCutShortOnlyOfZeroBytesOfItsPublicKeyMakesItsSigner() {
    final byte[] privateKey = new byte[32];
    privateKey[0] = 0x4a;
    final byte[] publicKey = new byte[32];
    Ed25519.generatePublicKey(privateKey, 0, publicKey, 0);
    assertEquals("6745500eda4ab1ad47d2ce855c4a9f4604f89abca2a4561cf0d9ccaacb0c0700", HexFormat.of().formatHex(publicKey));
    final byte[] keyPair = Arrays.copyOf(privateKey, 63);
    System.arraycopy(publicKey, 0, keyPair, 32, 31);

    final var signer = Signer.createFromKeyPair(keyPair);
    assertArrayEquals(publicKey, signer.publicKey().toByteArray());
    final byte[] message = {1, 2, 3};
    assertTrue(Ed25519.verify(signer.sign(message), 0, publicKey, 0, message, 0, message.length));

    assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Signer.validateKeyPair(keyPair));

    // the bytes of the public key that the pair does have must still be right
    final byte[] wrongPrefix = keyPair.clone();
    wrongPrefix[32] ^= 1;
    assertThrowsExactly(IllegalStateException.class, () -> Signer.createFromKeyPair(wrongPrefix));
  }

  @Test
  void aSignerIsIndependentOfTheArraysItWasCreatedFrom() {
    final byte[] privateKey = PRIVATE_KEY.clone();
    final byte[] publicKey = PUBLIC_KEY.clone();
    final byte[] keyPair = keyPair();
    final byte[] splitPrivateKey = PRIVATE_KEY.clone();

    final Signer[] signers = {
        Signer.createFromPrivateKey(privateKey),
        Signer.createFromKeyPair(keyPair),
        Signer.createFromKeyPair(publicKey, splitPrivateKey)
    };
    assertArrayEquals(PRIVATE_KEY, privateKey);
    assertArrayEquals(keyPair(), keyPair);
    assertArrayEquals(PUBLIC_KEY, publicKey);
    assertArrayEquals(PRIVATE_KEY, splitPrivateKey);

    Arrays.fill(privateKey, (byte) 0x55);
    Arrays.fill(keyPair, (byte) 0x55);
    Arrays.fill(publicKey, (byte) 0x55);
    Arrays.fill(splitPrivateKey, (byte) 0x55);
    for (final var signer : signers) {
      assertArrayEquals(PUBLIC_KEY, signer.publicKey().toByteArray());
      assertEquals(PUBLIC_KEY_BASE58, signer.publicKey().toBase58());
      assertArrayEquals(EMPTY_MESSAGE_SIGNATURE, signer.sign(new byte[0]));
      // the key object the signer hands out, and a signer made from it later, still have the key
      assertArrayEquals(PRIVATE_KEY, ((EdECPrivateKey) signer.privateKey()).getBytes().orElseThrow());
      assertArrayEquals(EMPTY_MESSAGE_SIGNATURE, signer.createDedicatedSigner().sign(new byte[0]));
    }
  }

  @Test
  void validatingAKeyPairLeavesItAsItWas() {
    final byte[] keyPair = keyPair();
    Signer.validateKeyPair(keyPair);
    assertArrayEquals(keyPair(), keyPair);

    final byte[] privateKey = PRIVATE_KEY.clone();
    final byte[] publicKey = PUBLIC_KEY.clone();
    Signer.validateKeyPair(privateKey, publicKey);
    assertArrayEquals(PRIVATE_KEY, privateKey);
    assertArrayEquals(PUBLIC_KEY, publicKey);
  }
}
