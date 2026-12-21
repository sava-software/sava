package software.sava.core.accounts;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import software.sava.core.accounts.pbkdf.EncryptionEnvelope;
import software.sava.core.accounts.pbkdf.KeyDerivation;
import software.sava.core.accounts.pbkdf.PBKDFEncryption;
import software.sava.core.crypto.ed25519.Ed25519Util;
import software.sava.core.encoding.Base58;
import software.sava.core.tx.SignatureScheme;
import software.sava.core.tx.SignerKey;

import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import java.util.Properties;

import static software.sava.core.crypto.SunCrypto.SECURE_RANDOM;

public interface Signer {

  int KEY_LENGTH = 32;

  static byte[] generatePrivateKeyBytes() {
    final var privateKey = new byte[Signer.KEY_LENGTH];
    SECURE_RANDOM.nextBytes(privateKey);
    return privateKey;
  }

  /// Checks that `expectedPublicKey` is exactly the 32-byte Ed25519 public key of the private
  /// key in the first 32 bytes of `privateKey`. Bytes of `privateKey` after the first 32 are
  /// ignored, and neither array is changed.
  ///
  /// @throws NullPointerException      if `privateKey` or `expectedPublicKey` is null
  /// @throws IndexOutOfBoundsException if `privateKey` is shorter than 32 bytes
  /// @throws IllegalStateException     if `expectedPublicKey` is not the derived key
  static void validateKeyPair(final byte[] privateKey, final byte[] expectedPublicKey) {
    Objects.requireNonNull(expectedPublicKey, "'expectedPublicKey' cannot be null");
    final byte[] publicKey = new byte[Signer.KEY_LENGTH];
    Ed25519.generatePublicKey(privateKey, 0, publicKey, 0);
    if (!Arrays.equals(expectedPublicKey, publicKey)) {
      throw new IllegalStateException("Expected public key does not match the derived public key " + Base58.encode(publicKey));
    }
    if (!Ed25519.validatePublicKeyFull(publicKey, 0)) {
      throw new IllegalStateException("Invalid public key " + Base58.encode(publicKey));
    }
  }

  /// Checks that bytes 32 to 63 of `keyPair` are the Ed25519 public key of the private key in
  /// its first 32 bytes. Bytes after the first 64 are ignored, and `keyPair` is not changed.
  ///
  /// @throws NullPointerException           if `keyPair` is null
  /// @throws ArrayIndexOutOfBoundsException if `keyPair` is shorter than 64 bytes
  /// @throws IllegalStateException          if the public half is not the derived key
  static void validateKeyPair(final byte[] keyPair) {
    final byte[] publicKey = new byte[Signer.KEY_LENGTH];
    final byte[] privateKey = Arrays.copyOfRange(keyPair, 0, Signer.KEY_LENGTH);
    try {
      Ed25519Util.generatePublicKey(privateKey, publicKey);
    } finally {
      Arrays.fill(privateKey, (byte) 0);
    }
    if (!Ed25519.validatePublicKeyFull(publicKey, 0)) {
      throw new IllegalStateException("Invalid public key " + Base58.encode(publicKey));
    }
    if (!Arrays.equals(keyPair, KEY_LENGTH, KEY_LENGTH << 1, publicKey, 0, KEY_LENGTH)) {
      throw new IllegalStateException("Expected public key does not match the derived public key " + Base58.encode(publicKey));
    }
  }

  /// A new random private key followed by its public key, 64 bytes. The array returned is the
  /// caller's to clear.
  static byte[] generatePrivateKeyPairBytes() {
    final byte[] privateKey = generatePrivateKeyBytes();
    try {
      return createKeyPairBytesFromPrivateKey(privateKey);
    } finally {
      Arrays.fill(privateKey, (byte) 0);
    }
  }

  /// A new 64-byte array on every call: the private key in the first 32 bytes of `privateKey`,
  /// then its public key. Bytes of `privateKey` after the first 32 are ignored, and `privateKey`
  /// is not changed. The array returned is the caller's to clear.
  ///
  /// @throws IllegalArgumentException if `privateKey` is null or shorter than 32 bytes
  static byte[] createKeyPairBytesFromPrivateKey(final byte[] privateKey) {
    final byte[] keyPair = new byte[Signer.KEY_LENGTH << 1];
    try {
      Ed25519Util.generatePublicKey(privateKey, 0, keyPair, Signer.KEY_LENGTH);
      System.arraycopy(privateKey, 0, keyPair, 0, Signer.KEY_LENGTH);
      validateKeyPair(keyPair);
      return keyPair;
    } catch (final Throwable refused) {
      Arrays.fill(keyPair, (byte) 0);
      throw refused;
    }
  }

  /// The signer of the private key in the first 32 bytes of `privateKey`. Bytes after the first
  /// 32 are ignored. `privateKey` is copied: it is not changed, and changing it afterwards does
  /// not change the signer.
  ///
  /// @throws NullPointerException     if `privateKey` is null
  /// @throws IllegalArgumentException if `privateKey` is shorter than 32 bytes
  static Signer createFromPrivateKey(final byte[] privateKey) {
    if (privateKey.length < KEY_LENGTH) {
      throw new IllegalArgumentException(
          "Private key needs " + KEY_LENGTH + " bytes, but only " + privateKey.length + " are available."
      );
    }
    final byte[] copiedPrivateKey = Arrays.copyOfRange(privateKey, 0, Signer.KEY_LENGTH);
    try {
      final byte[] publicKey = new byte[Signer.KEY_LENGTH];
      Ed25519Util.generatePublicKey(copiedPrivateKey, 0, publicKey, 0);
      validateKeyPair(copiedPrivateKey, publicKey);
      return new KeyPairSigner(publicKey, copiedPrivateKey);
    } finally {
      Arrays.fill(copiedPrivateKey, (byte) 0);
    }
  }

  /// The signer of the key pair in the first 64 bytes of `keyPair`, the private key then its
  /// public key, checked as [#validateKeyPair(byte\[\], byte\[\])] checks. Bytes after the first
  /// 64 are ignored. A `keyPair` of 32 to 63 bytes has its public half padded with zero bytes
  /// before the check: its signer is returned when the bytes of the public key that it has are
  /// right and those it lacks are zeros, and it is refused as a mismatch otherwise.
  ///
  /// @throws NullPointerException           if `keyPair` is null
  /// @throws ArrayIndexOutOfBoundsException if `keyPair` is shorter than 32 bytes
  /// @throws IllegalStateException          if the public half is not the private key's public key
  static Signer createFromKeyPair(final byte[] keyPair) {
    final var privateKey = Arrays.copyOfRange(keyPair, 0, Signer.KEY_LENGTH);
    try {
      final var publicKey = Arrays.copyOfRange(keyPair, Signer.KEY_LENGTH, Signer.KEY_LENGTH << 1);
      validateKeyPair(privateKey, publicKey);
      return new KeyPairSigner(publicKey, privateKey);
    } finally {
      Arrays.fill(privateKey, (byte) 0);
    }
  }

  /// The signer of the private key in the first 32 bytes of `privateKey`, whose public key
  /// `publicKey` must be, checked as [#validateKeyPair(byte\[\], byte\[\])] checks.
  static Signer createFromKeyPair(final byte[] publicKey, final byte[] privateKey) {
    validateKeyPair(privateKey, publicKey);
    final var copiedPrivateKey = Arrays.copyOfRange(privateKey, 0, Signer.KEY_LENGTH);
    try {
      return new KeyPairSigner(Arrays.copyOfRange(publicKey, 0, Signer.KEY_LENGTH), copiedPrivateKey);
    } finally {
      Arrays.fill(copiedPrivateKey, (byte) 0);
    }
  }

  static Signer createFromKeyPair(final PublicKey publicKey, final PrivateKey privateKey) {
    return new KeyPairSigner(publicKey, privateKey);
  }

  /// The ML-DSA-44 signer of the key SIMD-0759 has wallets derive from `seed`, so that a seed
  /// gives the same address in each of them, signing with fresh randomness. `seed` is neither kept
  /// nor changed.
  ///
  /// Its [#publicKey()] is the typed signer address at the canonical bump. It signs v2 messages
  /// only, with that address as the FIPS 204 context, and refuses any other message with
  /// [IllegalArgumentException], writing nothing.
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  static Signer createMlDsa44Signer(final byte[] seed) {
    return createMlDsa44Signer(seed, SECURE_RANDOM);
  }

  /// As [#createMlDsa44Signer(byte\[\])], but the signer draws the randomness of each signature
  /// from `secureRandom`, on the thread that signs.
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  static Signer createMlDsa44Signer(final byte[] seed, final SecureRandom secureRandom) {
    return MlDsa44.createSigner(seed, secureRandom);
  }

  /// As [#createMlDsa44Signer(byte\[\])], but the signer gives one message the same signature
  /// every time.
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  static Signer createDeterministicMlDsa44Signer(final byte[] seed) {
    return MlDsa44.createDeterministicSigner(seed);
  }

  /// Encrypts `key` with `password`: a 32-byte private key, with the public key it derives as
  /// the envelope's associated data, or a 64-byte key pair, with its public half. The associated
  /// data is not encrypted, and a key file states it in the clear.
  ///
  /// A 64-byte `key` is first checked by [#validateKeyPair(byte\[\])]. A key whose second half
  /// is not the public key of its first is refused there, a pair with its public half first
  /// among them, which would otherwise be sealed with its private key as the associated data.
  ///
  /// @throws NullPointerException     if `key` or `kdf` is null
  /// @throws IllegalArgumentException if `key` is neither 32 nor 64 bytes, or if `password` is
  ///                                  null, empty or all NUL characters
  /// @throws IllegalStateException    if `key` is 64 bytes and [#validateKeyPair(byte\[\])] refuses it
  static EncryptionEnvelope encryptKey(final byte[] key, final char[] password, final KeyDerivation kdf) {
    final byte[] publicKey;
    if (key.length == KEY_LENGTH) {
      publicKey = new byte[Signer.KEY_LENGTH];
      Ed25519Util.generatePublicKey(key, 0, publicKey, 0);
    } else if (key.length == KEY_LENGTH << 1) {
      validateKeyPair(key);
      publicKey = Arrays.copyOfRange(key, Signer.KEY_LENGTH, Signer.KEY_LENGTH << 1);
    } else {
      throw new IllegalArgumentException("Invalid secret key or key pair length");
    }
    return PBKDFEncryption.encrypt(password, SECURE_RANDOM, key, kdf, publicKey);
  }

  static Signer fromProperties(final String prefix, final Properties properties, final char[] password) {
    final var resolvedPrefix = prefix == null || prefix.isBlank()
        ? ""
        : prefix.endsWith(".") ? prefix : prefix + ".";
    if (password == null || password.length == 0) {
      throw new IllegalArgumentException("A password is required to decrypt an encrypted key file.");
    }
    final PublicKey publicKey;
    final var pubKeyValue = properties.getProperty(resolvedPrefix + "pubKey");
    if (pubKeyValue == null || pubKeyValue.isBlank()) {
      final var aadValue = properties.getProperty(resolvedPrefix + "aad");
      if (aadValue == null || aadValue.isBlank()) {
        throw new IllegalArgumentException(String.format("The public key must be provided by %spubKey or %saad", resolvedPrefix, resolvedPrefix));
      }
      publicKey = PublicKey.fromBase64Encoded(aadValue.strip());
    } else {
      publicKey = PublicKey.fromBase58Encoded(pubKeyValue.strip());
    }
    final var secret = PBKDFEncryption.decrypt(resolvedPrefix, properties, password, publicKey.toByteArray());
    try {
      final Signer signer;
      if (secret.length == KEY_LENGTH) {
        signer = Signer.createFromPrivateKey(secret);
      } else if (secret.length == KEY_LENGTH << 1) {
        signer = Signer.createFromKeyPair(secret);
      } else {
        throw new IllegalArgumentException("Invalid private key or key pair length");
      }
      if (!publicKey.equals(signer.publicKey())) {
        throw new IllegalStateException(String.format("[expected=%s] != [derived=%s]", publicKey, signer.publicKey()));
      }
      return signer;
    } finally {
      Arrays.fill(secret, (byte) 0);
    }
  }

  static Signer fromProperties(final Properties properties, final char[] password) {
    return fromProperties(null, properties, password);
  }

  PublicKey publicKey();

  /// @throws UnsupportedOperationException if this is not an Ed25519 signer
  /// @deprecated only an Ed25519 signer has a [PrivateKey] to return. Keep the key a signer
  ///             is created from instead of reading it back.
  @Deprecated(forRemoval = true)
  PrivateKey privateKey();

  SignatureScheme scheme();

  SignerKey key();

  Signer createDedicatedSigner();

  int sign(final byte[] message,
           final int msgOffset,
           final int msgLen,
           final int outPos);

  byte[] sign(final byte[] message, final int msgOffset, final int msgLen);

  byte[] sign(final byte[] message);
}
