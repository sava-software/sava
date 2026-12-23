package software.sava.core.accounts;

import org.bouncycastle.crypto.CipherParameters;
import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.signers.MLDSASigner;
import software.sava.core.crypto.Hash;
import software.sava.core.tx.SignatureScheme;
import software.sava.core.tx.SignerKey;

import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

import static java.nio.charset.StandardCharsets.US_ASCII;

final class MlDsa44Signer implements Signer {

  private static final int SEED_LENGTH = 32;
  private static final int MAX_CONTEXT_LENGTH = 255;
  private static final byte V2_VERSION_BYTE = (byte) 0x82;

  private static final byte[] KEY_DERIVATION_DOMAIN = "solana-ml-dsa-44-key-derive-v1".getBytes(US_ASCII);

  private final SignerKey key;
  private final CipherParameters signingKey;

  private MlDsa44Signer(final MLDSAPrivateKeyParameters privateKey, final CipherParameters signingKey) {
    this.key = SignerKey.find(SignatureScheme.ML_DSA_44, privateKey.getPublicKey());
    this.signingKey = signingKey;
  }

  private static MLDSAPrivateKeyParameters derivePrivateKey(final byte[] seed) {
    if (seed.length != SEED_LENGTH) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 seed is %d bytes, not %d.", SEED_LENGTH, seed.length
      ));
    }
    return derivePrivateKey(Hash.sha256Digest(), seed);
  }

  // The key generation seed is as secret as the key, and a digest keeps its last output until it is
  // reused, so both are cleared. Package-private so that a test can pass in a digest and see its reset.
  static MLDSAPrivateKeyParameters derivePrivateKey(final MessageDigest sha256, final byte[] seed) {
    sha256.update(KEY_DERIVATION_DOMAIN);
    final byte[] keyGenerationSeed = sha256.digest(seed);
    try {
      return new MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_44, keyGenerationSeed);
    } finally {
      sha256.reset();
      Arrays.fill(keyGenerationSeed, (byte) 0);
    }
  }

  static MlDsa44Signer createSigner(final byte[] seed, final SecureRandom secureRandom) {
    final var privateKey = derivePrivateKey(seed);
    return new MlDsa44Signer(privateKey, new ParametersWithRandom(privateKey, secureRandom));
  }

  static MlDsa44Signer createDeterministicSigner(final byte[] seed) {
    final var privateKey = derivePrivateKey(seed);
    return new MlDsa44Signer(privateKey, privateKey);
  }

  static void requireV2Message(final byte[] message, final int offset, final int length) {
    if (length <= 0) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 signer signs only v2 messages, not one of %d bytes.", length
      ));
    }
    if (message[offset] != V2_VERSION_BYTE) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 signer signs only v2 messages, not one that starts with 0x%02x.", message[offset]
      ));
    }
  }

  // FIPS 204 encodes the context's length in one byte, so a longer context would silently wrap around.
  static void requireContextAndRange(final byte[] context, final byte[] message, final int offset, final int length) {
    if (context.length > MAX_CONTEXT_LENGTH) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 context is at most %d bytes, not %d.", MAX_CONTEXT_LENGTH, context.length
      ));
    }
    Objects.checkFromIndexSize(offset, length, message.length);
  }

  byte[] sign(final byte[] context, final byte[] message, final int offset, final int length) {
    requireContextAndRange(context, message, offset, length);
    // Threads may share this signer, and an MLDSASigner holds the state of one message.
    final var signer = new MLDSASigner();
    signer.init(true, new ParametersWithContext(signingKey, context));
    signer.update(message, offset, length);
    try {
      return signer.generateSignature();
    } catch (final CryptoException e) {
      throw new RuntimeException(e);
    }
  }

  @Override
  public PublicKey publicKey() {
    return key.address();
  }

  @Override
  @SuppressWarnings("removal") // Required implementation of the retained interface method.
  public PrivateKey privateKey() {
    throw new UnsupportedOperationException("An ML-DSA-44 signer has no java.security.PrivateKey.");
  }

  @Override
  public SignatureScheme scheme() {
    return SignatureScheme.ML_DSA_44;
  }

  @Override
  public SignerKey key() {
    return key;
  }

  @Override
  public Signer createDedicatedSigner() {
    return this;
  }

  @Override
  public int sign(final byte[] message, final int msgOffset, final int msgLen, final int outPos) {
    final byte[] signature = sign(message, msgOffset, msgLen);
    System.arraycopy(signature, 0, message, outPos, signature.length);
    return outPos + signature.length;
  }

  @Override
  public byte[] sign(final byte[] message, final int msgOffset, final int msgLen) {
    requireV2Message(message, msgOffset, msgLen);
    return sign(key.address().toByteArray(), message, msgOffset, msgLen);
  }

  @Override
  public byte[] sign(final byte[] message) {
    return sign(message, 0, message.length);
  }
}
