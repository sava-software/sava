package software.sava.core.tx;

import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.accounts.meta.AccountMeta;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.V2TransactionSkeletonTests.seed;

/// [TransactionSkeleton#signatureSlot(int)] against v2 transactions a test cluster answered
/// (`tx/v2-edgenet-transactions.tsv`, whose header says how they were captured), the v2 fuzz seeds,
/// and legacy, v0 and v1 transactions.
///
/// Expected slots are walked by hand from the layout: an Ed25519 entry is a scheme byte and a
/// 64-byte signature, 65 bytes; an ML-DSA-44 entry is a scheme byte, a bump byte, a 1,312-byte
/// public key and a 2,420-byte signature, 3,734 bytes.
final class SignatureSlotTests {

  private static final String EDGENET_TRANSACTIONS = "/tx/v2-edgenet-transactions.tsv";
  // The ids the cluster returned for t1 and t4.
  private static final String T1_ID = "3b6f2a5736d75d23bf77aed83648019200d4dbebe17a07738d0c8d97953a46b7";
  private static final String T4_ID = "bbf920bba80b22cfdb3c98fe93efa51a40312b5605d28cad8dcf90034d57a710";

  private static Map<String, byte[]> edgenetTransactions() {
    final List<String> lines;
    try (final var input = SignatureSlotTests.class.getResourceAsStream(EDGENET_TRANSACTIONS)) {
      assertNotNull(input, EDGENET_TRANSACTIONS);
      lines = new String(input.readAllBytes(), UTF_8).lines().toList();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    final var vectors = new HashMap<String, byte[]>();
    for (final var line : lines) {
      if (line.startsWith("#")) {
        continue;
      }
      final var columns = line.split("\t");
      assertEquals(3, columns.length, line);
      vectors.put(columns[0], Base64.getDecoder().decode(columns[2]));
    }
    return vectors;
  }

  static byte[] edgenet(final String name) {
    final byte[] transaction = edgenetTransactions().get(name);
    assertNotNull(transaction, name);
    return transaction;
  }

  private static Signer signer(final int seed) {
    final byte[] privateKey = new byte[Signer.KEY_LENGTH];
    Arrays.fill(privateKey, (byte) seed);
    return Signer.createFromPrivateKey(privateKey);
  }

  /// `schemes` has one letter per signer, `E` for Ed25519 and `M` for ML-DSA-44.
  private static void assertHandWalk(final String name, final byte[] data, final int messageEnd, final String schemes) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(schemes.length(), skeleton.numSignatures(), name);
    int entry = messageEnd;
    for (int i = 0; i < schemes.length(); ++i) {
      final SignatureSlot expected;
      if (schemes.charAt(i) == 'E') {
        expected = new SignatureSlot(SignatureScheme.ED25519, 0, messageEnd, entry + 1);
        entry += 65;
      } else {
        expected = new SignatureSlot(SignatureScheme.ML_DSA_44, 0, messageEnd, entry + 1_314);
        entry += 3_734;
      }
      final var slot = skeleton.signatureSlot(i);
      assertEquals(expected, slot, name + " signer " + i);
      assertEquals(schemes.charAt(i) == 'E' ? 64 : 2_420, slot.signatureLength(), name + " signer " + i);
    }
    assertEquals(data.length, entry, name + ": the last entry ends at the end of the transaction");
  }

  @Test
  void eachSignerOfACapturedV2TransactionHasTheSlotTheLayoutPutsItIn() throws IOException {
    assertHandWalk("t1", edgenet("t1_ed25519"), 164, "E");
    assertHandWalk("t2", edgenet("t2_mldsa_deterministic"), 132, "M");
    assertHandWalk("t3", edgenet("t3_mldsa_randomised"), 132, "M");
    assertHandWalk("t4", edgenet("t4_mldsa_then_ed25519"), 164, "ME");
    assertHandWalk("t5", edgenet("t5_ed25519_then_mldsa"), 164, "EM");
    assertHandWalk("t6", edgenet("t6_mixed_over_4096"), 686, "ME");
    assertHandWalk("t7", edgenet("t7_two_mldsa"), 164, "MM");
    assertHandWalk("t8", edgenet("t8_over_8192"), 884, "MM");
    assertHandWalk("n1", edgenet("n1_empty_context"), 132, "M");
    assertHandWalk("s0", edgenet("s0_ed25519_unsigned"), 132, "E");
    // An ML-DSA-44 signer's 65 zero bytes are an Ed25519 entry: the scheme byte decides.
    assertHandWalk("s1", edgenet("s1_mldsa_65_zero_bytes"), 132, "E");
    assertHandWalk("s2", edgenet("s2_mldsa_full_entry_zero_signature"), 132, "M");

    assertHandWalk("v2_ed25519", seed("v2_ed25519"), 164, "E");
    assertHandWalk("v2_mldsa44", seed("v2_mldsa44"), 228, "M");
    assertHandWalk("v2_mldsa44_ed25519", seed("v2_mldsa44_ed25519"), 705, "ME");
    assertHandWalk("v2_mldsa44_bump254", seed("v2_mldsa44_bump254"), 3_428, "M");
  }

  /// The cluster accepted these signatures, so each verifies over its slot's message under the
  /// signer's address.
  @Test
  void anEd25519SlotHoldsASignatureOverItsMessage() {
    for (final var signer : new String[]{"t1_ed25519:0", "t4_mldsa_then_ed25519:1", "t5_ed25519_then_mldsa:0", "t6_mixed_over_4096:1"}) {
      final int colon = signer.indexOf(':');
      final byte[] data = edgenet(signer.substring(0, colon));
      final int signerIndex = Integer.parseInt(signer.substring(colon + 1));
      final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
      final var slot = skeleton.signatureSlot(signerIndex);
      final byte[] signature = Arrays.copyOfRange(data, slot.signatureOffset(), slot.signatureOffset() + slot.signatureLength());
      assertTrue(
          skeleton.parseAccounts()[signerIndex].publicKey().verifySignature(data, slot.messageOffset(), slot.messageLength(), signature),
          signer
      );
    }
  }

  /// As for Ed25519: the cluster accepted these, and an ML-DSA-44 signature is made with the
  /// signer's address as context. The public key is the 1,312 bytes before the signature.
  @Test
  void anMlDsa44SlotHoldsASignatureOverItsMessage() {
    for (final var signer : new String[]{"t2_mldsa_deterministic:0", "t3_mldsa_randomised:0", "t5_ed25519_then_mldsa:1", "t7_two_mldsa:0", "t7_two_mldsa:1"}) {
      final int colon = signer.indexOf(':');
      final byte[] data = edgenet(signer.substring(0, colon));
      final int signerIndex = Integer.parseInt(signer.substring(colon + 1));
      final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
      final var slot = skeleton.signatureSlot(signerIndex);
      final var verifier = new MLDSASigner();
      verifier.init(false, new ParametersWithContext(
              new MLDSAPublicKeyParameters(
                  MLDSAParameters.ml_dsa_44,
                  Arrays.copyOfRange(data, slot.signatureOffset() - 1_312, slot.signatureOffset())
              ),
              skeleton.parseAccounts()[signerIndex].publicKey().toByteArray()
          )
      );
      verifier.update(data, slot.messageOffset(), slot.messageLength());
      assertTrue(
          verifier.verifySignature(Arrays.copyOfRange(data, slot.signatureOffset(), slot.signatureOffset() + slot.signatureLength())),
          signer
      );
    }
  }

  private static void assertNoSlotButAnId(final byte[] data, final String expectedId, final String expectedRefusal) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(expectedId, skeleton.id());
    assertEquals(expectedRefusal, assertThrows(IllegalStateException.class, () -> skeleton.signatureSlot(0)).getMessage());
  }

  /// The cluster refused `s4` as failing to deserialize. It is `s2`'s message with no entry after it.
  @Test
  void aV2MessageWithoutTypedSignaturesHasAnIdButNoSlot() {
    final byte[] s4 = edgenet("s4_no_entries");
    final byte[] s2 = edgenet("s2_mldsa_full_entry_zero_signature");
    assertArrayEquals(Arrays.copyOf(s2, 132), s4);
    assertNoSlotButAnId(
        s4,
        TransactionSkeleton.deserializeSkeleton(s2).id(),
        "A v2 transaction of 132 bytes ends before the typed signature of signer 0."
    );
  }

  @Test
  void anUnknownSchemeHasNoSlot() {
    final byte[] data = edgenet("t1_ed25519");
    assertEquals(0, data[164]);
    data[164] = 0x02;
    assertNoSlotButAnId(data, T1_ID, "The typed signature of signer 0 has unknown scheme 0x02.");
    data[164] = (byte) 0xFF;
    assertNoSlotButAnId(data, T1_ID, "The typed signature of signer 0 has unknown scheme 0xff.");
  }

  @Test
  void typedSignaturesThatDoNotEndWithTheTransactionHaveNoSlot() {
    final byte[] t4 = edgenet("t4_mldsa_then_ed25519");
    assertEquals(3_963, t4.length);
    assertNoSlotButAnId(
        Arrays.copyOf(t4, 3_962), T4_ID,
        "The typed signatures of a v2 transaction of 3962 bytes end at offset 3963."
    );
    assertNoSlotButAnId(
        Arrays.copyOf(t4, 3_964), T4_ID,
        "The typed signatures of a v2 transaction of 3964 bytes end at offset 3963."
    );
    assertNoSlotButAnId(
        Arrays.copyOf(t4, 164 + 3_734), T4_ID,
        "A v2 transaction of 3898 bytes ends before the typed signature of signer 1."
    );

    // Cut inside the message, the id is refused as it was before slots.
    final var cutInMessage = TransactionSkeleton.deserializeSkeleton(Arrays.copyOf(t4, 163));
    assertEquals(
        "A v2 transaction of 163 bytes ends before the typed signature of signer 0.",
        assertThrows(IllegalStateException.class, () -> cutInMessage.signatureSlot(0)).getMessage()
    );
    assertEquals(
        "A v2 transaction of 163 bytes ends before its message does.",
        assertThrows(IllegalStateException.class, cutInMessage::id).getMessage()
    );
  }

  @Test
  void writingTheSavedSignaturesBackRestoresTheTransaction() {
    final byte[] original = edgenet("t4_mldsa_then_ed25519");
    final byte[] data = original.clone();
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var mlDsa = skeleton.signatureSlot(0);
    final var ed25519 = skeleton.signatureSlot(1);
    assertEquals(new SignatureSlot(SignatureScheme.ML_DSA_44, 0, 164, 1_478), mlDsa);
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 0, 164, 3_899), ed25519);

    final byte[] mlDsaSignature = Arrays.copyOfRange(data, 1_478, 1_478 + 2_420);
    final byte[] ed25519Signature = Arrays.copyOfRange(data, 3_899, 3_899 + 64);
    mlDsa.write(data, new byte[2_420]);
    ed25519.write(data, new byte[64]);
    final byte[] zeroed = original.clone();
    Arrays.fill(zeroed, 1_478, 1_478 + 2_420, (byte) 0);
    Arrays.fill(zeroed, 3_899, 3_899 + 64, (byte) 0);
    assertArrayEquals(zeroed, data);

    mlDsa.write(data, mlDsaSignature);
    ed25519.write(data, ed25519Signature);
    assertArrayEquals(original, data);
  }

  @Test
  void aSignatureOfTheWrongLengthIsRefusedAndNothingIsWritten() {
    final byte[] original = edgenet("t4_mldsa_then_ed25519");
    final byte[] data = original.clone();
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var ed25519 = skeleton.signatureSlot(1);
    final byte[] filled = new byte[65];
    Arrays.fill(filled, (byte) 7);
    assertEquals(
        "A 65 byte signature does not fit a 64 byte signature slot.",
        assertThrows(IllegalArgumentException.class, () -> ed25519.write(data, filled)).getMessage()
    );
    assertEquals(
        "A 63 byte signature does not fit a 64 byte signature slot.",
        assertThrows(IllegalArgumentException.class, () -> ed25519.write(data, Arrays.copyOf(filled, 63))).getMessage()
    );
    assertEquals(
        "A 64 byte signature does not fit a 2420 byte signature slot.",
        assertThrows(IllegalArgumentException.class, () -> skeleton.signatureSlot(0).write(data, Arrays.copyOf(filled, 64))).getMessage()
    );
    assertArrayEquals(original, data);
  }

  @Test
  void aV1SlotFollowsTheMessage() throws IOException {
    final byte[] v1 = seed("v1");
    assertEquals(333, v1.length);
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 0, 333 - 64, 333 - 64), TransactionSkeleton.deserializeSkeleton(v1).signatureSlot(0));

    // v2_mldsa44_ed25519's message as v1: version byte 0x81 and two 64-byte slots after it.
    final byte[] twoSigners = Arrays.copyOf(seed("v2_mldsa44_ed25519"), 705 + (2 * 64));
    twoSigners[0] = (byte) 0x81;
    Arrays.fill(twoSigners, 705, twoSigners.length, (byte) 0);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(twoSigners);
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 0, 705, 705), skeleton.signatureSlot(0));
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 0, 705, 705 + 64), skeleton.signatureSlot(1));
  }

  @Test
  void aLegacyOrV0SlotFollowsTheSignatureCount() throws IOException {
    final byte[] legacy = seed("legacy");
    assertEquals(352, legacy.length);
    final var legacySkeleton = TransactionSkeleton.deserializeSkeleton(legacy);
    assertTrue(legacySkeleton.isLegacy());
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 1 + 64, 352 - (1 + 64), 1), legacySkeleton.signatureSlot(0));

    final byte[] v0 = seed("versioned_lut");
    assertEquals(982, v0.length);
    final var v0Skeleton = TransactionSkeleton.deserializeSkeleton(v0);
    assertEquals(0, v0Skeleton.version());
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, 1 + 64, 982 - (1 + 64), 1), v0Skeleton.signatureSlot(0));

    final byte[] twoSigners = Transaction.createTx(signer(1).publicKey(), List.of(Instruction.createInstruction(
            SolanaAccounts.MAIN_NET.systemProgram(),
            List.of(AccountMeta.createWritableSigner(signer(2).publicKey())),
            new byte[]{7}
        ))
    ).serialized();
    final int messageOffset = 1 + (2 * 64);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(twoSigners);
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, messageOffset, twoSigners.length - messageOffset, 1), skeleton.signatureSlot(0));
    assertEquals(new SignatureSlot(SignatureScheme.ED25519, messageOffset, twoSigners.length - messageOffset, 1 + 64), skeleton.signatureSlot(1));
  }

  private static void assertRefusedAsMutableCreationIs(final byte[] data, final String expected) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(expected, assertThrows(IllegalStateException.class, skeleton::createTransaction).getMessage());
    assertEquals(expected, assertThrows(IllegalStateException.class, () -> skeleton.signatureSlot(0)).getMessage());
  }

  @Test
  void aLayoutASignerCannotWriteHasNoSlot() throws IOException {
    final byte[] countMismatch = seed("legacy");
    assertEquals(1, countMismatch[1 + 64]);
    countMismatch[1 + 64] = 2;
    assertRefusedAsMutableCreationIs(
        countMismatch,
        "Serialized signature count 1 does not match the message header's required signature count 2."
    );

    final byte[] legacy = seed("legacy");
    final byte[] twoBytePrefix = new byte[legacy.length + 1];
    twoBytePrefix[0] = (byte) 0x81;
    System.arraycopy(legacy, 1, twoBytePrefix, 2, legacy.length - 1);
    assertRefusedAsMutableCreationIs(
        twoBytePrefix,
        "Serialized signature count 1 uses a 2-byte prefix; mutable transactions require a one-byte prefix."
    );

    final byte[] paddedV1 = Arrays.copyOf(seed("v1"), 333 + 1);
    assertRefusedAsMutableCreationIs(
        paddedV1,
        "v1 message ends at offset 269 but its 1 signature slots begin at offset 270."
    );
  }

  @Test
  void eachSchemeHasTheIdAndLengthsOfTheProposal() {
    assertEquals(List.of(SignatureScheme.ED25519, SignatureScheme.ML_DSA_44), List.of(SignatureScheme.values()));
    assertEquals(0x00, SignatureScheme.ED25519.id());
    assertEquals(64, SignatureScheme.ED25519.signatureLength());
    assertEquals(65, SignatureScheme.ED25519.entryLength());
    assertEquals(0x01, SignatureScheme.ML_DSA_44.id());
    assertEquals(2_420, SignatureScheme.ML_DSA_44.signatureLength());
    assertEquals(3_734, SignatureScheme.ML_DSA_44.entryLength());
    for (final var scheme : SignatureScheme.values()) {
      assertSame(scheme, SignatureScheme.fromId((byte) scheme.id()));
    }
    assertNull(SignatureScheme.fromId((byte) 0x02));
    assertNull(SignatureScheme.fromId((byte) 0xFF));
  }

  private static void assertIndexRefused(final TransactionSkeleton skeleton, final int numSigners) {
    for (final int signerIndex : new int[]{-1, numSigners}) {
      assertEquals(
          "Invalid signer index " + signerIndex + " for transaction with " + numSigners + " required signers.",
          assertThrows(IllegalArgumentException.class, () -> skeleton.signatureSlot(signerIndex)).getMessage()
      );
    }
    assertDoesNotThrow(() -> skeleton.signatureSlot(numSigners - 1));
  }

  @Test
  void aSignerIndexOutsideTheRequiredSignersIsRefused() throws IOException {
    assertIndexRefused(TransactionSkeleton.deserializeSkeleton(seed("legacy")), 1);
    assertIndexRefused(TransactionSkeleton.deserializeSkeleton(seed("v1")), 1);
    assertIndexRefused(TransactionSkeleton.deserializeSkeleton(edgenet("t4_mldsa_then_ed25519")), 2);
  }
}
