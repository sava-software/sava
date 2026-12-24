package software.sava.core.accounts;

import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import software.sava.core.accounts.pbkdf.KeyDerivation;
import software.sava.core.crypto.Hash;
import software.sava.core.encoding.Base58;
import software.sava.core.tx.SignerKey;
import software.sava.core.tx.Transaction;
import software.sava.core.tx.TransactionSkeleton;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.accounts.MlDsa44SignerTests.edgenet;
import static software.sava.core.tx.SignatureScheme.ML_DSA_44;

/// Checks [MlDsa44] against two outside sources. The seed-to-address vector comes from
/// `seed_to_address_vectors` in `ml-dsa-keypair/src/lib.rs` of
/// `blueshift-gg/solana-sdk@68650ae75301f169e060698457594c9339b1bb4f`. The typed signatures come from
/// the `v2_*` seeds of `TransactionSkeletonFuzz`, which a validator using that SDK accepted.
final class MlDsa44Tests {

  // FIPS 204: an ML-DSA-44 public key and signature.
  private static final int PUBLIC_KEY_LENGTH = 1_312;
  private static final int SIGNATURE_LENGTH = 2_420;

  private static final String REFERENCE_ADDRESS = "ANs5WiVVQwFjf89gEkMyDbSHCfKm2UznpRjMCkhfaRGz";

  private static byte[] referenceSeed() {
    final byte[] seed = new byte[32];
    for (int i = 0; i < seed.length; ++i) {
      seed[i] = (byte) i;
    }
    return seed;
  }

  private static byte[] seed(final String name) throws IOException {
    try (final var in = MlDsa44Tests.class.getResourceAsStream("/fuzz/txSkeleton/" + name)) {
      assertNotNull(in, "seed " + name + " is committed");
      return in.readAllBytes();
    }
  }

  /// The public key of `seed` by the SIMD-0759 derivation written out: the ML-DSA-44 key
  /// generation seed is the SHA-256 of the domain and `seed`.
  private static byte[] derivedPublicKey(final byte[] seed) {
    final var sha256 = Hash.sha256Digest();
    sha256.update("solana-ml-dsa-44-key-derive-v1".getBytes(US_ASCII));
    return new MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_44, sha256.digest(seed)).getPublicKey();
  }

  @Test
  void aSeedDerivesTheReferenceImplementationsAddress() {
    final byte[] seed = referenceSeed();
    final var signer = MlDsa44.createDeterministicSigner(seed).publicKey();
    assertEquals(REFERENCE_ADDRESS, signer.toBase58());
    assertEquals(signer, MlDsa44.createSigner(seed).publicKey());

    final byte[] publicKey = derivedPublicKey(seed);
    assertEquals(PUBLIC_KEY_LENGTH, publicKey.length);
    assertEquals(
        "7b23206e4dcccb0e31ebf5983ea3690ef755e204341c8e726e7f8ec177869ca7",
        HexFormat.of().formatHex(Hash.sha256(publicKey))
    );
    assertEquals(signer, SignerKey.find(ML_DSA_44, publicKey).address());
  }

  /// Where the reader says a v1 or v2 message ends and its signatures begin.
  private static int messageEnd(final byte[] data) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    return skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
  }

  /// Walks the typed signatures that follow a v2 message, one for each required signer in order,
  /// and returns whether each verifies over the message. An Ed25519 one is a scheme byte and a
  /// signature by the signer's address. An ML-DSA-44 one is a scheme byte, a bump, a public key and
  /// a signature: the key has to derive the signer's address, at the canonical bump in these
  /// transactions, and that address is the context the signature was made with.
  private static boolean[] verifyTypedSignatures(final byte[] data, final int messageEnd) {
    final var signers = TransactionSkeleton.deserializeSkeleton(data).parseSignerPublicKeys();
    final byte[] message = Arrays.copyOf(data, messageEnd);
    final boolean[] verified = new boolean[signers.length];
    int offset = messageEnd;
    for (int i = 0; i < signers.length; ++i) {
      final int scheme = data[offset++];
      if (scheme == 0) {
        final int end = offset + Transaction.SIGNATURE_LENGTH;
        verified[i] = signers[i].verifySignature(message, Arrays.copyOfRange(data, offset, end));
        offset = end;
      } else {
        assertEquals(1, scheme);
        ++offset; // the bump
        final int signatureOffset = offset + PUBLIC_KEY_LENGTH;
        final int end = signatureOffset + SIGNATURE_LENGTH;
        final byte[] publicKey = Arrays.copyOfRange(data, offset, signatureOffset);
        assertEquals(signers[i], SignerKey.find(ML_DSA_44, publicKey).address());

        final var verifier = new MLDSASigner();
        verifier.init(false, new ParametersWithContext(
                new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, Arrays.copyOfRange(data, offset, signatureOffset)),
                signers[i].toByteArray()
            )
        );
        verifier.update(message, 0, message.length);
        verified[i] = verifier.verifySignature(Arrays.copyOfRange(data, signatureOffset, end));
        offset = end;
      }
    }
    assertEquals(data.length, offset, "the typed signatures end with the transaction");
    return verified;
  }

  /// Each seed is a v2 transaction a validator executed. Its typed signatures verify over the
  /// message exactly as far as the reader says it runs, and not once its last byte is altered.
  /// `v2_mldsa44_bump254` is one whose address has no bump 255.
  @Test
  void theTypedSignaturesAValidatorAcceptedVerify() throws IOException {
    for (final var name : List.of("v2_ed25519", "v2_mldsa44", "v2_mldsa44_ed25519", "v2_mldsa44_bump254")) {
      final byte[] data = seed(name);
      final int messageEnd = messageEnd(data);
      for (final boolean verified : verifyTypedSignatures(data, messageEnd)) {
        assertTrue(verified, name);
      }

      final byte[] altered = data.clone();
      altered[messageEnd - 1] ^= 1;
      for (final boolean verified : verifyTypedSignatures(altered, messageEnd)) {
        assertFalse(verified, name);
      }
    }
  }

  /// The envelope's associated data is the signer's address, which `Signer.fromProperties` reads.
  @Test
  void aSeedIsEncryptedUnderItsSignersAddress() {
    final char[] password = "password".toCharArray();
    final var kdf = KeyDerivation.createPBKDF2WithHmacSHA512(500_000);
    final var envelope = MlDsa44.encryptSeed(referenceSeed(), password, kdf);
    assertEquals(REFERENCE_ADDRESS, Base58.encode(envelope.aad()));
    assertSame(kdf, envelope.keyDerivation());
    assertArrayEquals(referenceSeed(), envelope.decrypt(password));
  }

  @Test
  void encryptSeedRefusesANullArgumentOrASeedOfAnotherLength() {
    final char[] password = "password".toCharArray();
    final var kdf = KeyDerivation.createPBKDF2WithHmacSHA512(500_000);
    assertThrowsExactly(NullPointerException.class, () -> MlDsa44.encryptSeed(null, password, kdf));
    assertThrowsExactly(IllegalArgumentException.class, () -> MlDsa44.encryptSeed(referenceSeed(), null, kdf));
    assertThrowsExactly(NullPointerException.class, () -> MlDsa44.encryptSeed(referenceSeed(), password, null));
    for (final int length : new int[]{31, 33, 64}) {
      final var failure = assertThrowsExactly(
          IllegalArgumentException.class, () -> MlDsa44.encryptSeed(new byte[length], password, kdf));
      assertEquals("An ML-DSA-44 seed is 32 bytes, not " + length + ".", failure.getMessage());
    }
  }

  /// A file with a missing or blank `signatureScheme` is read as ML-DSA-44, with any form of prefix.
  /// The caller's properties may hold the values as defaults, and are not modified.
  @Test
  void aKeyFileThatNamesNoSchemeIsReadAsAnMlDsa44One() {
    final char[] password = "password".toCharArray();
    final var file = new Properties();
    MlDsa44.encryptSeed(referenceSeed(), password, KeyDerivation.createPBKDF2WithHmacSHA512(500_000))
        .addProperties(file);
    final var prefixed = new Properties();
    for (final var name : file.stringPropertyNames()) {
      prefixed.setProperty("signer." + name, file.getProperty(name));
    }

    assertEquals("ML_DSA_44", file.remove("signatureScheme"));
    final var signer = MlDsa44.fromProperties(file, password);
    assertEquals(ML_DSA_44, signer.scheme());
    assertEquals(REFERENCE_ADDRESS, signer.publicKey().toBase58());
    assertEquals(REFERENCE_ADDRESS, MlDsa44.fromProperties(" \t", file, password).publicKey().toBase58());
    assertEquals(REFERENCE_ADDRESS, MlDsa44.fromProperties(new Properties(file), password).publicKey().toBase58());
    assertNull(file.getProperty("signatureScheme"));

    for (final var prefix : new String[]{"signer", "signer."}) {
      for (final var scheme : new String[]{" ML_DSA_44 \t", " \t"}) {
        prefixed.setProperty("signer.signatureScheme", scheme);
        assertEquals(REFERENCE_ADDRESS, MlDsa44.fromProperties(prefix, prefixed, password).publicKey().toBase58());
      }
    }
  }

  /// A file that names another scheme is refused before its secret is read. An Ed25519 file that names
  /// no scheme is refused because its address does not match, or because a key pair is too long.
  @Test
  void theKeyFileOfAnotherSchemeIsRefused() {
    final char[] password = "password".toCharArray();
    for (final var scheme : new String[]{"ED25519", "FN_DSA_512"}) {
      final var file = new Properties();
      file.setProperty("signer.signatureScheme", scheme + ' ');
      final var failure = assertThrowsExactly(
          IllegalArgumentException.class, () -> MlDsa44.fromProperties("signer", file, password));
      assertEquals("'signer.signatureScheme' must be ML_DSA_44, not " + scheme + '.', failure.getMessage());
    }

    final var kdf = KeyDerivation.createPBKDF2WithHmacSHA512(500_000);
    final var privateKey = new Properties();
    Signer.encryptKey(referenceSeed(), password, kdf).addProperties(privateKey);
    final var mismatch = assertThrowsExactly(
        IllegalStateException.class, () -> MlDsa44.fromProperties(privateKey, password));
    assertEquals(String.format(
            "[expected=%s] != [derived=%s]",
            Signer.createFromPrivateKey(referenceSeed()).publicKey(), REFERENCE_ADDRESS
        ), mismatch.getMessage()
    );
    final var keyPair = new Properties();
    Signer.encryptKey(Signer.createKeyPairBytesFromPrivateKey(referenceSeed()), password, kdf).addProperties(keyPair);
    final var length = assertThrowsExactly(
        IllegalArgumentException.class, () -> MlDsa44.fromProperties(keyPair, password));
    assertEquals("An ML-DSA-44 seed is 32 bytes, not 64.", length.getMessage());
  }

  /// Whether each ML-DSA-44 signature of the transaction `name` verifies against its key's external mu.
  /// BouncyCastle checks that without being given the context.
  private static boolean signaturesAreOfTheExternalMu(final String name) {
    final byte[] data = edgenet(name);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final int messageLength = skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
    final byte[] shifted = new byte[7 + data.length];
    System.arraycopy(data, 0, shifted, 7, data.length);
    boolean all = true;
    int entry = messageLength;
    for (final var signer : skeleton.parseSignerPublicKeys()) {
      if (data[entry] == 0) {
        entry += 65;
        continue;
      }
      final int signature = entry + 2 + PUBLIC_KEY_LENGTH;
      final byte[] publicKey = Arrays.copyOfRange(data, entry + 2, signature);
      final var key = SignerKey.find(ML_DSA_44, publicKey);
      assertEquals(signer, key.address(), name);
      final byte[] mu = MlDsa44.externalMu(key, data, 0, messageLength);
      assertEquals(64, mu.length, name);
      assertArrayEquals(mu, MlDsa44.externalMu(key, shifted, 7, messageLength), name);
      final var verifier = new MLDSASigner();
      verifier.init(false, new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, publicKey));
      entry = signature + SIGNATURE_LENGTH;
      all &= verifier.verifyMuSignature(mu, Arrays.copyOfRange(data, signature, entry));
    }
    return all;
  }

  @Test
  void theSignaturesAClusterAcceptedAreOfTheExternalMu() {
    for (final var name : List.of(
        "t2_mldsa_deterministic", "t3_mldsa_randomised", "t4_mldsa_then_ed25519", "t5_ed25519_then_mldsa",
        "t6_mixed_over_4096", "t7_two_mldsa"
    )) {
      assertTrue(signaturesAreOfTheExternalMu(name), name);
    }
    // the cluster refused this one, made without the address
    assertFalse(signaturesAreOfTheExternalMu("n1_empty_context"));
  }

  /// `externalMu` equals the mu BouncyCastle computes, for contexts up to the longest allowed, and a
  /// signature made by [MlDsa44#sign] verifies against it.
  @Test
  void theExternalMuOfAnyBytesCoversTheContext() throws CryptoException {
    final var signer = MlDsa44.createSigner(referenceSeed());
    final var publicKey = new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, signer.key().publicKey());
    final byte[] buffer = "..challenge.".getBytes(US_ASCII);
    for (final int contextLength : new int[]{0, 1, 32, 255}) {
      final byte[] context = Arrays.copyOf(signer.key().publicKey(), contextLength);
      for (final int length : new int[]{0, 9}) {
        final byte[] mu = MlDsa44.externalMu(signer.key(), context, buffer, 2, length);
        final var withContext = new MLDSASigner();
        withContext.init(false, new ParametersWithContext(publicKey, context));
        withContext.update(buffer, 2, length);
        assertArrayEquals(withContext.generateMu(), mu, contextLength + " bytes");

        final var withoutContext = new MLDSASigner();
        withoutContext.init(false, publicKey);
        assertTrue(withoutContext.verifyMuSignature(mu, MlDsa44.sign(signer, context, buffer, 2, length)));
      }
    }
  }

  /// The cluster accepted these signatures, so each is valid with the signer's address as the context.
  /// It refused `n1`, which was made with an empty context.
  @Test
  void verifyAgreesWithTheCluster() {
    for (final var name : List.of("t2_mldsa_deterministic", "t3_mldsa_randomised", "t7_two_mldsa", "n1_empty_context")) {
      final byte[] data = edgenet(name);
      final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
      final var signers = skeleton.parseSignerPublicKeys();
      for (int i = 0; i < signers.length; ++i) {
        final var slot = skeleton.signatureSlot(i);
        final int signature = slot.signatureOffset();
        final var key = SignerKey.find(ML_DSA_44, Arrays.copyOfRange(data, signature - PUBLIC_KEY_LENGTH, signature));
        assertEquals(signers[i], key.address(), name);
        final byte[] signatureBytes = Arrays.copyOfRange(data, signature, signature + SIGNATURE_LENGTH);
        final boolean accepted = !name.startsWith("n1");
        assertEquals(accepted, MlDsa44.verify(
            key, signers[i].toByteArray(), data, slot.messageOffset(), slot.messageLength(), signatureBytes), name
        );
        assertEquals(!accepted, MlDsa44.verify(
            key, new byte[0], data, slot.messageOffset(), slot.messageLength(), signatureBytes), name
        );
      }
    }
  }

  /// A signature is valid only for the key, context and bytes it was made with, at any offset.
  @Test
  void aSignatureOfOtherDataIsNotValid() {
    final var signer = MlDsa44.createDeterministicSigner(referenceSeed());
    final byte[] context = "example.com login".getBytes(US_ASCII);
    final byte[] buffer = "..challenge.".getBytes(US_ASCII);
    final byte[] signature = MlDsa44.sign(signer, context, buffer, 2, 9);
    final var key = signer.key();
    assertTrue(MlDsa44.verify(key, context, buffer, 2, 9, signature));
    assertTrue(MlDsa44.verify(key, context, "challenge".getBytes(US_ASCII), 0, 9, signature));

    assertFalse(MlDsa44.verify(MlDsa44.createSigner(new byte[32]).key(), context, buffer, 2, 9, signature));
    assertFalse(MlDsa44.verify(key, "example.com".getBytes(US_ASCII), buffer, 2, 9, signature));
    assertFalse(MlDsa44.verify(key, context, buffer, 1, 9, signature));
    assertFalse(MlDsa44.verify(key, context, buffer, 2, 8, signature));
    for (final int i : new int[]{0, SIGNATURE_LENGTH / 2, SIGNATURE_LENGTH - 1}) {
      final byte[] altered = signature.clone();
      altered[i] ^= 1;
      assertFalse(MlDsa44.verify(key, context, buffer, 2, 9, altered), "byte " + i);
    }
    for (final int length : new int[]{0, 64, SIGNATURE_LENGTH - 1, SIGNATURE_LENGTH + 1}) {
      assertFalse(MlDsa44.verify(key, context, buffer, 2, 9, Arrays.copyOf(signature, length)), length + " bytes");
    }
  }

  @Test
  void aLongerContextOrARangeOutsideTheMessageIsRefused() {
    final var signer = MlDsa44.createSigner(referenceSeed());
    final byte[] message = new byte[4];
    final byte[] signature = new byte[SIGNATURE_LENGTH];
    for (final int contextLength : new int[]{256, 257}) {
      final byte[] context = new byte[contextLength];
      final var expected = "An ML-DSA-44 context is at most 255 bytes, not " + contextLength + '.';
      assertEquals(expected, assertThrows(
          IllegalArgumentException.class, () -> MlDsa44.sign(signer, context, message, 0, 4)).getMessage()
      );
      assertEquals(expected, assertThrows(
          IllegalArgumentException.class, () -> MlDsa44.externalMu(signer.key(), context, message, 0, 4)).getMessage()
      );
      assertEquals(expected, assertThrows(
          IllegalArgumentException.class, () -> MlDsa44.verify(signer.key(), context, message, 0, 4, signature)).getMessage()
      );
    }
    final byte[] context = new byte[0];
    for (final int[] range : new int[][]{{0, 5}, {1, 4}, {5, 0}, {-1, 1}, {0, -1}, {4, -1}}) {
      final var where = Arrays.toString(range);
      assertThrows(IndexOutOfBoundsException.class, () -> MlDsa44.sign(signer, context, message, range[0], range[1]), where);
      assertThrows(
          IndexOutOfBoundsException.class,
          () -> MlDsa44.externalMu(signer.key(), context, message, range[0], range[1]),
          where
      );
      assertThrows(
          IndexOutOfBoundsException.class,
          () -> MlDsa44.verify(signer.key(), context, message, range[0], range[1], signature),
          where
      );
    }
  }

  @Test
  void onlyAnMlDsa44KeyAndAV2MessageHaveAnExternalMu() {
    final byte[] message = {(byte) 0x82, 1};
    final var ed25519 = SignerKey.ed25519(PublicKey.NONE);
    for (final int length : new int[]{0, message.length}) {
      assertEquals(
          "An ML-DSA-44 key is required, not ED25519.",
          assertThrows(IllegalArgumentException.class, () -> MlDsa44.externalMu(ed25519, message, 0, length)).getMessage()
      );
      assertEquals(
          "An ML-DSA-44 key is required, not ED25519.",
          assertThrows(IllegalArgumentException.class, () -> MlDsa44.externalMu(ed25519, new byte[0], message, 0, length)).getMessage()
      );
      assertEquals(
          "An ML-DSA-44 key is required, not ED25519.",
          assertThrows(IllegalArgumentException.class, () -> MlDsa44.verify(ed25519, new byte[0], message, 0, length, new byte[64])).getMessage()
      );
    }
    final var key = MlDsa44.createSigner(referenceSeed()).key();
    assertThrows(IndexOutOfBoundsException.class, () -> MlDsa44.externalMu(key, message, 0, message.length + 1));
    for (final int offset : new int[]{0, message.length}) {
      assertEquals(
          "An ML-DSA-44 signer signs only v2 messages, not one of 0 bytes.",
          assertThrows(IllegalArgumentException.class, () -> MlDsa44.externalMu(key, message, offset, 0)).getMessage()
      );
    }
    message[0] = (byte) 0x81;
    assertEquals(
        "An ML-DSA-44 signer signs only v2 messages, not one that starts with 0x81.",
        assertThrows(IllegalArgumentException.class, () -> MlDsa44.externalMu(key, message, 0, message.length)).getMessage()
    );
  }
}
