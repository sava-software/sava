package software.sava.core.accounts;

import org.bouncycastle.crypto.CryptoServiceConstraintsException;
import org.bouncycastle.crypto.CryptoServicesConstraints;
import org.bouncycastle.crypto.CryptoServicesRegistrar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import software.sava.core.accounts.pbkdf.KeyDerivation;

import javax.crypto.SecretKeyFactory;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

/// Which derivation of the public key [Signer] runs where. Both give the same key, so no result
/// tells them apart, but BouncyCastle asks its policy before it hashes and sava's own derivation
/// does not ask: under a policy that refuses SHA-512 a call that derives with BouncyCastle is
/// refused. That policy is JVM-wide state, hence [Isolated].
@Isolated
final class SignerDerivationPolicyTests {

  // RFC 8032, section 7.1, TEST 1.
  private static final byte[] PRIVATE_KEY = HexFormat.of().parseHex(
      "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
  private static final byte[] PUBLIC_KEY = HexFormat.of().parseHex(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");

  private static final CryptoServicesConstraints REFUSE_SHA512 = service -> {
    if ("SHA-512".equals(service.getServiceName())) {
      throw new CryptoServiceConstraintsException("SHA-512 is refused");
    }
  };

  /// [Signer#createFromPrivateKey] derives with sava's own derivation and then has
  /// [Signer#validateKeyPair(byte\[\], byte\[\])] derive again with BouncyCastle.
  @Test
  void aBouncyCastlePolicyThatRefusesSha512RefusesCreateFromPrivateKey() {
    final var installed = CryptoServicesRegistrar.getServicesConstraints();
    CryptoServicesRegistrar.setServicesConstraints(REFUSE_SHA512);
    try {
      assertThrowsExactly(
          CryptoServiceConstraintsException.class, () -> Signer.createFromPrivateKey(PRIVATE_KEY));
    } finally {
      CryptoServicesRegistrar.setServicesConstraints(installed);
    }
  }

  /// [Signer#encryptKey] derives a 32-byte key's public key once, with sava's own derivation,
  /// whose scratch arrays it can zero. PBKDF2 here is the JDK's and does not ask the policy.
  @Test
  void theSamePolicyDoesNotRefuseEncryptKeyWithA32ByteKey() throws NoSuchAlgorithmException {
    // done before the policy is installed: with BouncyCastle first in provider order, the JDK's
    // first lookup initializes its providers, and that asks for SHA-512 too
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512");
    final var installed = CryptoServicesRegistrar.getServicesConstraints();
    CryptoServicesRegistrar.setServicesConstraints(REFUSE_SHA512);
    try {
      final var envelope = Signer.encryptKey(
          PRIVATE_KEY, "password".toCharArray(), KeyDerivation.createPBKDF2WithHmacSHA512(500_000));
      assertArrayEquals(PUBLIC_KEY, envelope.aad());
    } finally {
      CryptoServicesRegistrar.setServicesConstraints(installed);
    }
  }

  /// Under the same policy, an Ed25519 key file is refused but an ML-DSA-44 file with the same secret
  /// bytes loads.
  @Test
  void theSamePolicyRefusesAnEd25519KeyFileAndNotAnMlDsa44One() {
    final char[] password = "password".toCharArray();
    final var kdf = KeyDerivation.createPBKDF2WithHmacSHA512(500_000);
    final var ed25519 = new Properties();
    Signer.encryptKey(PRIVATE_KEY, password, kdf).addProperties(ed25519);
    final var mlDsa44 = new Properties();
    MlDsa44.encryptSeed(PRIVATE_KEY, password, kdf).addProperties(mlDsa44);
    final var mlDsa44Address = MlDsa44.createSigner(PRIVATE_KEY).publicKey();

    final var installed = CryptoServicesRegistrar.getServicesConstraints();
    CryptoServicesRegistrar.setServicesConstraints(REFUSE_SHA512);
    try {
      assertThrowsExactly(
          CryptoServiceConstraintsException.class, () -> Signer.fromProperties(ed25519, password));
      assertEquals(mlDsa44Address, Signer.fromProperties(mlDsa44, password).publicKey());
    } finally {
      CryptoServicesRegistrar.setServicesConstraints(installed);
    }
  }
}
