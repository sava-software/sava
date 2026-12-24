package software.sava.core.accounts;

import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import software.sava.core.accounts.pbkdf.EncryptionEnvelope;
import software.sava.core.accounts.pbkdf.KeyDerivation;
import software.sava.core.accounts.pbkdf.PBKDFEncryption;
import software.sava.core.crypto.SunCrypto;
import software.sava.core.tx.SignatureScheme;
import software.sava.core.tx.SignerKey;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Properties;

/// ML-DSA-44 (FIPS 204) signing and verification, with the keys and signer addresses that SIMD-0759
/// defines.
public final class MlDsa44 {

  /// Creates an ML-DSA-44 signer from a 32-byte secret seed. The key is derived as SIMD-0759
  /// specifies, so wallets that follow it get the same address from the same seed. Each signature
  /// uses fresh randomness. `seed` is not kept or modified.
  ///
  /// [Signer#publicKey()] is the typed signer address, at the canonical bump. The signer's own `sign`
  /// methods accept only v2 transaction messages, and use that address as the FIPS 204 context. They
  /// reject any other message with an [IllegalArgumentException] and write nothing. To sign other
  /// data, use [#sign].
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  public static Signer createSigner(final byte[] seed) {
    return createSigner(seed, SunCrypto.SECURE_RANDOM);
  }

  /// Like [#createSigner(byte\[\])], but the randomness for each signature comes from `secureRandom`,
  /// which is called on the thread that signs.
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  public static Signer createSigner(final byte[] seed, final SecureRandom secureRandom) {
    return MlDsa44Signer.createSigner(seed, secureRandom);
  }

  /// Like [#createSigner(byte\[\])], but signing the same message again gives the same signature.
  ///
  /// @throws IllegalArgumentException if `seed` is not 32 bytes
  public static Signer createDeterministicSigner(final byte[] seed) {
    return MlDsa44Signer.createDeterministicSigner(seed);
  }

  /// Encrypts `seed` with `password`, for a key file that [Signer#fromProperties] can load. The
  /// signer's address is the envelope's associated data, which is not encrypted.
  ///
  /// @throws NullPointerException     if `seed` or `kdf` is null
  /// @throws IllegalArgumentException if `seed` is not 32 bytes, or if `password` is null, empty or
  ///                                  all NUL characters
  public static EncryptionEnvelope encryptSeed(final byte[] seed, final char[] password, final KeyDerivation kdf) {
    final var address = createSigner(seed).publicKey();
    final var envelope = PBKDFEncryption.encrypt(password, SunCrypto.SECURE_RANDOM, seed, kdf, address.toByteArray());
    return new EncryptionEnvelope(
        envelope.keyDerivation(), envelope.aad(), envelope.salt(), envelope.iv(), envelope.cipherText(),
        SignatureScheme.ML_DSA_44
    );
  }

  /// Like [Signer#fromProperties(String, Properties, char\[\])], but only for ML-DSA-44 key files. A
  /// file without a `signatureScheme` is read as ML-DSA-44.
  ///
  /// @throws IllegalArgumentException also if the file names another scheme
  public static Signer fromProperties(final String prefix, final Properties properties, final char[] password) {
    final var resolvedPrefix = prefix == null || prefix.isBlank()
        ? ""
        : prefix.endsWith(".") ? prefix : prefix + ".";
    final var schemeProperty = resolvedPrefix + "signatureScheme";
    final var scheme = properties.getProperty(schemeProperty);
    if (scheme != null && !scheme.isBlank() && !scheme.strip().equals(SignatureScheme.ML_DSA_44.name())) {
      throw new IllegalArgumentException(
          String.format("'%s' must be %s, not %s.", schemeProperty, SignatureScheme.ML_DSA_44, scheme.strip()));
    }
    final var named = new Properties(properties);
    named.setProperty(schemeProperty, SignatureScheme.ML_DSA_44.name());
    return Signer.fromProperties(prefix, named, password);
  }

  public static Signer fromProperties(final Properties properties, final char[] password) {
    return fromProperties(null, properties, password);
  }

  /// Signs any data, not only transactions. `context` is the FIPS 204 context, a label that says what
  /// the signature is for, such as `example.com login`. A signature only verifies with the context it
  /// was made with.
  ///
  /// Do not use the signer's own address as the context. Transactions use it, so signing a v2 message
  /// with it produces a valid transaction signature.
  ///
  /// Whether signatures are randomised depends on how `signer` was created.
  ///
  /// @param signer  an ML-DSA-44 signer created by sava
  /// @param context up to 255 bytes, or empty
  /// @throws IllegalArgumentException  if `signer` is not an ML-DSA-44 signer created by sava, or
  ///                                   `context` is longer than 255 bytes
  /// @throws IndexOutOfBoundsException if `offset` and `length` are not within `message`
  public static byte[] sign(final Signer signer,
                            final byte[] context,
                            final byte[] message,
                            final int offset,
                            final int length) {
    if (signer instanceof final MlDsa44Signer mlDsa44Signer) {
      return mlDsa44Signer.sign(context, message, offset, length);
    }
    throw new IllegalArgumentException(
        "An ML-DSA-44 signer that sava created is required, not a " + signer.getClass().getName() + '.');
  }

  /// Checks a signature of any data, such as one that [#sign] made. `context` must be the one the
  /// signature was made with.
  ///
  /// The result does not depend on the key's address. If you know the signer by address, also check
  /// that it equals [SignerKey#address()].
  ///
  /// @return `false` if the signature is not valid, or is not the length of an ML-DSA-44 signature
  /// @throws IllegalArgumentException  if `key` is not an ML-DSA-44 key, or `context` is longer than
  ///                                   255 bytes
  /// @throws IndexOutOfBoundsException if `offset` and `length` are not within `message`
  public static boolean verify(final SignerKey key,
                               final byte[] context,
                               final byte[] message,
                               final int offset,
                               final int length,
                               final byte[] signature) {
    requireMlDsa44(key);
    MlDsa44Signer.requireContextAndRange(context, message, offset, length);
    final var publicKey = new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, key.publicKey());
    final var verifier = new MLDSASigner();
    verifier.init(false, new ParametersWithContext(publicKey, context));
    verifier.update(message, offset, length);
    return verifier.verifySignature(signature);
  }

  /// Computes the 64-byte FIPS 204 `mu` of a v2 message, for a signing service that does not accept a
  /// context, such as a cloud KMS. The service signs `mu` instead of the message. The context is the
  /// address of `key`, as transactions require.
  ///
  /// @throws IllegalArgumentException  if `key` is not an ML-DSA-44 key, or the message is not a v2
  ///                                   message
  /// @throws IndexOutOfBoundsException if `offset` and `length` are not within `message`
  public static byte[] externalMu(final SignerKey key, final byte[] message, final int offset, final int length) {
    requireMlDsa44(key);
    MlDsa44Signer.requireV2Message(message, offset, length);
    return externalMu(key, key.address().toByteArray(), message, offset, length);
  }

  /// Computes the 64-byte FIPS 204 `mu` of any data with a context of your choice, for a key held by a
  /// signing service. Signing it gives a signature like the one [#sign] makes, and the same warning
  /// about the context applies.
  ///
  /// @throws IllegalArgumentException  if `key` is not an ML-DSA-44 key, or `context` is longer than
  ///                                   255 bytes
  /// @throws IndexOutOfBoundsException if `offset` and `length` are not within `message`
  public static byte[] externalMu(final SignerKey key,
                                  final byte[] context,
                                  final byte[] message,
                                  final int offset,
                                  final int length) {
    requireMlDsa44(key);
    MlDsa44Signer.requireContextAndRange(context, message, offset, length);
    final var shake256 = shake256Digest();
    shake256.update(key.publicKey());
    shake256.update(shake256.digest());
    shake256.update((byte) 0); // pure ML-DSA, not the pre-hashed variant
    shake256.update((byte) context.length);
    shake256.update(context);
    shake256.update(message, offset, length);
    return shake256.digest();
  }

  private static void requireMlDsa44(final SignerKey key) {
    if (key.scheme() != SignatureScheme.ML_DSA_44) {
      throw new IllegalArgumentException(String.format("An ML-DSA-44 key is required, not %s.", key.scheme()));
    }
  }

  private static MessageDigest shake256Digest() {
    try {
      return MessageDigest.getInstance("SHAKE256-512", SunCrypto.SUN_SECURITY_PROVIDER);
    } catch (final NoSuchAlgorithmException e) {
      throw new RuntimeException("Unable to find SHAKE256-512", e);
    }
  }

  private MlDsa44() {
  }
}
