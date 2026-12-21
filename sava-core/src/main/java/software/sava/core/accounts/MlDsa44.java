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

import static java.nio.charset.StandardCharsets.US_ASCII;

/// ML-DSA-44 (FIPS 204) as SIMD-0759 gives it to typed signers. A typed signer's address is a
/// program derived address of the System Program over its public key.
final class MlDsa44 implements Signer {

  private static final int SEED_LENGTH = 32;

  private static final byte[] KEY_DERIVATION_DOMAIN = "solana-ml-dsa-44-key-derive-v1".getBytes(US_ASCII);
  private static final byte V2_VERSION_BYTE = (byte) 0x82;

  private final SignerKey key;
  private final CipherParameters signingParameters;

  private MlDsa44(final MLDSAPrivateKeyParameters privateKey, final CipherParameters signingKey) {
    this.key = SignerKey.find(SignatureScheme.ML_DSA_44, privateKey.getPublicKey());
    this.signingParameters = new ParametersWithContext(signingKey, key.address().toByteArray());
  }

  private static MLDSAPrivateKeyParameters derivePrivateKey(final byte[] seed) {
    if (seed.length != SEED_LENGTH) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 seed is %d bytes, not %d.", SEED_LENGTH, seed.length
      ));
    }
    return derivePrivateKey(Hash.sha256Digest(), seed);
  }

  // The key generation seed is as secret as the key, and a digest holds its last output until it
  // is used again. Package-private for its test: a reset cannot be seen through a digest made here.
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

  static MlDsa44 createSigner(final byte[] seed, final SecureRandom secureRandom) {
    final var privateKey = derivePrivateKey(seed);
    return new MlDsa44(privateKey, new ParametersWithRandom(privateKey, secureRandom));
  }

  static MlDsa44 createDeterministicSigner(final byte[] seed) {
    final var privateKey = derivePrivateKey(seed);
    return new MlDsa44(privateKey, privateKey);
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
    if (message[msgOffset] != V2_VERSION_BYTE) {
      throw new IllegalArgumentException(String.format(
          "An ML-DSA-44 signer signs only v2 messages, not one that starts with 0x%02x.", message[msgOffset]
      ));
    }
    // Threads share a signer, which is its own dedicated signer; an engine holds per-message state.
    final var signer = new MLDSASigner();
    signer.init(true, signingParameters);
    signer.update(message, msgOffset, msgLen);
    try {
      return signer.generateSignature();
    } catch (final CryptoException e) {
      throw new RuntimeException(e);
    }
  }

  @Override
  public byte[] sign(final byte[] message) {
    return sign(message, 0, message.length);
  }
}
