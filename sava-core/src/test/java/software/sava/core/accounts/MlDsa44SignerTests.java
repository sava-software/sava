package software.sava.core.accounts;

import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import software.sava.core.crypto.Hash;
import software.sava.core.encoding.Jex;
import software.sava.core.tx.SignatureScheme;
import software.sava.core.tx.TransactionSkeleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// [MlDsa44] as a [Signer], against the v2 transactions of `tx/v2-edgenet-transactions.tsv`:
/// t2, t4, t5, t6 and t7 were signed deterministically, t3 with randomness, and n1 with an empty
/// context, which the cluster refused.
final class MlDsa44SignerTests {

  // Throwaway keys of a temporary test cluster, the ones that signed the vectors.
  private static final byte[] ML_A = Jex.decode("93f5d4b1faecb4341d8080ae721e04ddbc34ac7e1e0e8132a7bcaa94bc8ebebf");
  private static final byte[] ML_B = Jex.decode("305de788e7361d8ab1a5006be5c6ad5a83328ecd76be018b85573e6b31c3bc93");

  private static final int PUBLIC_KEY_LENGTH = 1_312;
  private static final int SIGNATURE_LENGTH = 2_420;

  private static Map<String, byte[]> edgenetTransactions() {
    final String name = "/tx/v2-edgenet-transactions.tsv";
    final var vectors = new HashMap<String, byte[]>();
    try (final var input = MlDsa44SignerTests.class.getResourceAsStream(name)) {
      assertNotNull(input, name);
      for (final var line : new String(input.readAllBytes(), UTF_8).lines().toList()) {
        if (!line.startsWith("#")) {
          final var columns = line.split("\t");
          vectors.put(columns[0], Base64.getDecoder().decode(columns[2]));
        }
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    return vectors;
  }

  static byte[] edgenet(final String name) {
    final byte[] transaction = edgenetTransactions().get(name);
    assertNotNull(transaction, name);
    return transaction;
  }

  private static byte[] fuzzSeed(final String name) throws IOException {
    try (final var in = MlDsa44SignerTests.class.getResourceAsStream("/fuzz/txSkeleton/" + name)) {
      assertNotNull(in, name);
      return in.readAllBytes();
    }
  }

  private static byte[] landedSignature(final byte[] data, final int signerIndex) {
    final var slot = TransactionSkeleton.deserializeSkeleton(data).signatureSlot(signerIndex);
    return Arrays.copyOfRange(data, slot.signatureOffset(), slot.signatureOffset() + slot.signatureLength());
  }

  private static byte[] message(final byte[] data) {
    return Arrays.copyOf(data, TransactionSkeleton.deserializeSkeleton(data).signatureSlot(0).messageLength());
  }

  /// ML_A's public key, as the entry of t2 carries it.
  private static byte[] mlAPublicKey() {
    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final var slot = TransactionSkeleton.deserializeSkeleton(t2).signatureSlot(0);
    return Arrays.copyOfRange(t2, slot.signatureOffset() - PUBLIC_KEY_LENGTH, slot.signatureOffset());
  }

  private static boolean verifies(final byte[] publicKey,
                                  final byte[] context,
                                  final byte[] message,
                                  final byte[] signature) {
    final var verifier = new MLDSASigner();
    verifier.init(false, new ParametersWithContext(
            new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, publicKey),
            context
        )
    );
    verifier.update(message, 0, message.length);
    return verifier.verifySignature(signature);
  }

  private static void assertReproduces(final Signer signer, final String name, final int signerIndex) {
    final byte[] data = edgenet(name);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var slot = skeleton.signatureSlot(signerIndex);
    assertEquals(skeleton.parseSignerPublicKeys()[signerIndex], signer.publicKey(), name);
    assertArrayEquals(
        landedSignature(data, signerIndex),
        signer.sign(data, slot.messageOffset(), slot.messageLength()),
        name + " signer " + signerIndex
    );
  }

  @Test
  void aDeterministicSignerReproducesEachLandedSignature() {
    final byte[] seedA = ML_A.clone();
    final var a = MlDsa44.createDeterministicSigner(seedA);
    assertArrayEquals(ML_A, seedA);
    Arrays.fill(seedA, (byte) 0);
    assertReproduces(a, "t2_mldsa_deterministic", 0);
    assertReproduces(a, "t4_mldsa_then_ed25519", 0);
    assertReproduces(a, "t6_mixed_over_4096", 0);
    assertReproduces(a, "t7_two_mldsa", 0);

    final var b = MlDsa44.createDeterministicSigner(ML_B);
    assertReproduces(b, "t5_ed25519_then_mldsa", 1);
    assertReproduces(b, "t7_two_mldsa", 1);

    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final byte[] message = message(t2);
    assertArrayEquals(landedSignature(t2, 0), a.sign(message));
    final byte[] atOffset = new byte[3 + message.length];
    System.arraycopy(message, 0, atOffset, 3, message.length);
    assertArrayEquals(landedSignature(t2, 0), a.sign(atOffset, 3, message.length));
  }

  @Test
  void signingInPlaceWritesTheSignatureIntoItsSlot() {
    final byte[] original = edgenet("t2_mldsa_deterministic");
    final byte[] data = original.clone();
    final var slot = TransactionSkeleton.deserializeSkeleton(data).signatureSlot(0);
    Arrays.fill(data, slot.signatureOffset(), slot.signatureOffset() + SIGNATURE_LENGTH, (byte) 0);

    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    assertEquals(
        slot.signatureOffset() + SIGNATURE_LENGTH,
        signer.sign(data, slot.messageOffset(), slot.messageLength(), slot.signatureOffset())
    );
    assertArrayEquals(original, data);
  }

  @Test
  void aRandomisedSignerSignsDifferentlyEachTimeAndEachSignatureVerifies() {
    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final byte[] message = message(t2);
    final byte[] seed = ML_A.clone();
    final var signer = MlDsa44.createSigner(seed);
    assertArrayEquals(ML_A, seed);
    Arrays.fill(seed, (byte) 0);
    assertEquals(MlDsa44.createDeterministicSigner(ML_A).publicKey(), signer.publicKey());
    final byte[] context = signer.publicKey().toByteArray();

    final byte[] first = signer.sign(message);
    final byte[] second = signer.sign(message);
    assertEquals(SIGNATURE_LENGTH, first.length);
    assertFalse(Arrays.equals(first, second));
    assertFalse(Arrays.equals(landedSignature(t2, 0), first));
    assertFalse(Arrays.equals(landedSignature(t2, 0), second));
    assertTrue(verifies(mlAPublicKey(), context, message, first));
    assertTrue(verifies(mlAPublicKey(), context, message, second));

    final byte[] t3 = edgenet("t3_mldsa_randomised");
    final var t3Signer = TransactionSkeleton.deserializeSkeleton(t3).parseSignerPublicKeys()[0];
    assertEquals(t3Signer, signer.publicKey());
    assertTrue(verifies(mlAPublicKey(), t3Signer.toByteArray(), message(t3), landedSignature(t3, 0)));
    assertFalse(Arrays.equals(
        landedSignature(t3, 0),
        MlDsa44.createDeterministicSigner(ML_A).sign(message(t3))
    ));
  }

  /// FIPS 204's deterministic signature is the randomised one with 32 zero bytes for its
  /// randomness, so a source that gives zeros reproduces a landed deterministic signature.
  @Test
  void aSignerDrawsEachSignaturesRandomnessFromTheSourceItWasGiven() {
    final var zerosThenOnes = new SecureRandom() {
      private byte next;

      @Override
      public void nextBytes(final byte[] bytes) {
        Arrays.fill(bytes, next++);
      }
    };
    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final byte[] message = message(t2);
    final var signer = MlDsa44.createSigner(ML_A, zerosThenOnes);
    assertArrayEquals(landedSignature(t2, 0), signer.sign(message));

    final byte[] second = signer.sign(message);
    assertFalse(Arrays.equals(landedSignature(t2, 0), second));
    assertTrue(verifies(mlAPublicKey(), signer.publicKey().toByteArray(), message, second));
  }

  @Test
  void threadsCanShareASigner() {
    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final byte[] t4 = edgenet("t4_mldsa_then_ed25519");
    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    IntStream.range(0, 256).parallel().forEach(i -> {
      final byte[] transaction = (i & 1) == 0 ? t2 : t4;
      assertArrayEquals(landedSignature(transaction, 0), signer.sign(message(transaction)));
    });
  }

  @Test
  void aSignatureMadeWithAnEmptyContextIsNotTheSigners() {
    final byte[] n1 = edgenet("n1_empty_context");
    final var n1Signer = TransactionSkeleton.deserializeSkeleton(n1).parseSignerPublicKeys()[0];
    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    assertEquals(n1Signer, signer.publicKey());

    final byte[] message = message(n1);
    final byte[] landed = landedSignature(n1, 0);
    assertFalse(Arrays.equals(landed, signer.sign(message)));
    assertFalse(verifies(mlAPublicKey(), n1Signer.toByteArray(), message, landed));
    assertTrue(verifies(mlAPublicKey(), new byte[0], message, landed));
  }

  /// These two signatures were made outside sava: t2 with the signer's address as the context, and n1
  /// with an empty context.
  @Test
  void signingWithAContextReproducesTheSignaturesMadeWithIt() {
    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    final byte[] t2 = edgenet("t2_mldsa_deterministic");
    final int t2Length = message(t2).length;
    assertArrayEquals(
        landedSignature(t2, 0), MlDsa44.sign(signer, signer.publicKey().toByteArray(), t2, 0, t2Length));
    final byte[] n1 = edgenet("n1_empty_context");
    assertArrayEquals(
        landedSignature(n1, 0), MlDsa44.sign(signer, new byte[0], n1, 0, message(n1).length));
  }

  @Test
  void anyBytesAreSignedWithTheContextAndTheRandomnessOfTheSigner() {
    final byte[] context = "example.com login".getBytes(UTF_8);
    final byte[] buffer = "..challenge.".getBytes(UTF_8);
    final byte[] challenge = "challenge".getBytes(UTF_8);
    final var signer = MlDsa44.createSigner(ML_A);

    final byte[] signature = MlDsa44.sign(signer, context, buffer, 2, challenge.length);
    assertEquals(SIGNATURE_LENGTH, signature.length);
    assertTrue(verifies(mlAPublicKey(), context, challenge, signature));
    assertFalse(verifies(mlAPublicKey(), signer.publicKey().toByteArray(), challenge, signature));
    assertFalse(verifies(mlAPublicKey(), new byte[0], challenge, signature));
    assertFalse(Arrays.equals(signature, MlDsa44.sign(signer, context, buffer, 2, challenge.length)));

    final byte[] deterministic = MlDsa44.sign(
        MlDsa44.createDeterministicSigner(ML_A), context, challenge, 0, challenge.length);
    final var zeros = MlDsa44.createSigner(ML_A, new SecureRandom() {
          @Override
          public void nextBytes(final byte[] bytes) {
            Arrays.fill(bytes, (byte) 0);
          }
        }
    );
    assertArrayEquals(deterministic, MlDsa44.sign(zeros, context, challenge, 0, challenge.length));

    assertTrue(verifies(mlAPublicKey(), context, new byte[0], MlDsa44.sign(signer, context, buffer, buffer.length, 0)));
  }

  @Test
  void onlyAnMlDsa44SignerOfSavaSignsWithAContext() {
    final var ed25519 = Signer.createFromPrivateKey(ML_A);
    assertEquals(
        "An ML-DSA-44 signer that sava created is required, not a software.sava.core.accounts.KeyPairSigner.",
        assertThrows(IllegalArgumentException.class, () -> MlDsa44.sign(ed25519, new byte[0], new byte[1], 0, 1)).getMessage()
    );
  }

  private static void assertRefused(final byte[] message,
                                    final int msgOffset,
                                    final int msgLen,
                                    final String expected) {
    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    final byte[] buffer = Arrays.copyOf(message, message.length + SIGNATURE_LENGTH);
    final byte[] before = buffer.clone();
    assertEquals(expected, assertThrows(IllegalArgumentException.class,
            () -> signer.sign(buffer, msgOffset, msgLen, message.length)
        ).getMessage()
    );
    assertArrayEquals(before, buffer);
    assertEquals(expected, assertThrows(IllegalArgumentException.class,
            () -> signer.sign(message, msgOffset, msgLen)
        ).getMessage()
    );
    if (msgLen == message.length) {
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> signer.sign(message)).getMessage());
    }
  }

  @Test
  void aMessageThatIsNotV2IsRefused() throws IOException {
    final byte[] v1 = fuzzSeed("v1");
    assertRefused(v1, 0, v1.length, "An ML-DSA-44 signer signs only v2 messages, not one that starts with 0x81.");
    final byte[] legacy = fuzzSeed("legacy");
    assertRefused(legacy, 1 + 64, legacy.length - (1 + 64), "An ML-DSA-44 signer signs only v2 messages, not one that starts with 0x01.");
  }

  @Test
  void anEmptyMessageIsRefused() throws IOException {
    final String expected = "An ML-DSA-44 signer signs only v2 messages, not one of 0 bytes.";
    final byte[] v2 = fuzzSeed("v2_mldsa44");
    assertRefused(v2, 0, 0, expected);
    assertRefused(v2, v2.length, 0, expected);
    assertRefused(new byte[0], 0, 0, expected);
  }

  // A SHA-256 that records its engine calls: a `reset()` after `digest(...)` does not show in what
  // the digest computes next.
  private static final class RecordingSha256 extends MessageDigest {

    private final MessageDigest delegate = Hash.sha256Digest();
    private final List<String> calls = new ArrayList<>();

    RecordingSha256() {
      super("SHA-256");
    }

    @Override
    protected void engineUpdate(final byte input) {
      calls.add("update");
      delegate.update(input);
    }

    @Override
    protected void engineUpdate(final byte[] input, final int offset, final int len) {
      calls.add("update");
      delegate.update(input, offset, len);
    }

    @Override
    protected byte[] engineDigest() {
      calls.add("digest");
      return delegate.digest();
    }

    @Override
    protected void engineReset() {
      calls.add("reset");
      delegate.reset();
    }
  }

  /// The key generation seed is sava's own secret: the array is zeroed, which BouncyCastle shows
  /// because the key keeps that array as its seed, and the digest that produced it is reset.
  @Test
  void derivingAKeyLeavesNoKeyGenerationSeedBehind() {
    final var sha256 = new RecordingSha256();
    final var privateKey = MlDsa44Signer.derivePrivateKey(sha256, ML_A);
    assertArrayEquals(mlAPublicKey(), privateKey.getPublicKey());
    assertArrayEquals(new byte[32], privateKey.getSeed());
    assertEquals(List.of("update", "update", "digest", "reset"), sha256.calls);
  }

  @Test
  void eachSignerSaysItsScheme() {
    assertEquals(SignatureScheme.ML_DSA_44, MlDsa44.createSigner(ML_A).scheme());
    assertEquals(SignatureScheme.ML_DSA_44, MlDsa44.createDeterministicSigner(ML_A).scheme());
  }

  @Test
  void eachSignersKeyHasItsAddress() {
    final var mlDsa44 = MlDsa44.createSigner(ML_A);
    assertEquals(mlDsa44.publicKey(), mlDsa44.key().address());
    assertArrayEquals(mlAPublicKey(), mlDsa44.key().publicKey());
  }

  @Test
  void anMlDsa44SignerHasNoPrivateKeyAndIsItsOwnDedicatedSigner() {
    final var signer = MlDsa44.createSigner(ML_A);
    assertThrows(UnsupportedOperationException.class, signer::privateKey);
    assertSame(signer, signer.createDedicatedSigner());
  }

  @Test
  void aSeedOfAnotherLengthMakesNoSigner() {
    for (final int length : new int[]{31, 33}) {
      final String expected = "An ML-DSA-44 seed is 32 bytes, not " + length + ".";
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> MlDsa44.createSigner(new byte[length])).getMessage());
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> MlDsa44.createDeterministicSigner(new byte[length])).getMessage());
    }
  }
}
