package software.sava.core.tx;

import org.bouncycastle.crypto.digests.Blake3Digest;
import org.junit.jupiter.api.Test;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.ByteUtil;
import software.sava.core.encoding.Jex;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.Transaction.SIGNATURE_LENGTH;

/// SIMD-0759 v2 transactions are read as the v1 message they carry and have an id.
///
/// The four `v2_*` seeds of [TransactionSkeletonFuzz] are transactions a validator executed. That
/// harness tolerates a refused parse, so its replay would pass on a seed the reader had begun to
/// refuse; the tests here hold the reader to each of them.
final class V2TransactionSkeletonTests {

  private static final String STATIC_REFUSAL =
      "A v2 transaction has no Base58 id; Transaction.getId gives its 32-byte id.";

  // Each transaction's accounts as the node that served it lists them, in message order.
  private static final String ED25519_ACCOUNTS = """
      3ZCvZrN4eRaxqcwsde3iuSwU7i5n9zYvNuUih3vyxVpF signer writable
      GdG9JHTSWBChvf6dfBATEYCZbDwKtcC6tJEpqoyuVfqV - writable
      11111111111111111111111111111111 - readonly""";
  private static final String ML_DSA_44_ACCOUNTS = """
      EMNFBvwdJ6NFhe49eTsMvL2ipoWwqvrzs5zEUKNpR81T signer writable
      G25yxfZNaodUthS2NrJPkvfido81rcm5STfMqF1wxE4y - writable
      GX7P5oeidYGUNMUWLg9AtyLpgzwDkszjixnVsz5trWCk - writable
      9bmr62WRGZQH4iRq4zgZjaJrpnUdgmN3jKXV2Vc7ZLLQ - readonly
      TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb - readonly""";
  private static final String ML_DSA_44_ED25519_ACCOUNTS = """
      4D58TWB6DZpVnAGH5D1DH53BsNi2nt2NBUi9CGDA75Qz signer writable
      9bmr62WRGZQH4iRq4zgZjaJrpnUdgmN3jKXV2Vc7ZLLQ signer writable
      GX7P5oeidYGUNMUWLg9AtyLpgzwDkszjixnVsz5trWCk - writable
      11111111111111111111111111111111 - readonly
      TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb - readonly
      EMNFBvwdJ6NFhe49eTsMvL2ipoWwqvrzs5zEUKNpR81T - readonly
      ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL - readonly""";
  private static final String ML_DSA_44_BUMP_254_ACCOUNTS = """
      C4Q5AJB3CLLhuMzScgnMNFCq5PsWqsSphJNgnLz4csqB signer writable
      zgQf6LG52YNW48jWuze8AgoJ4puJBoepf62iKQG1GSk - writable
      4LaTjBa69ag6HCv665M4iQNC6qvNxeCyPPpQmBSRhYyQ - writable
      6mVzT3x1d3D8xkGCUSxLM5Rz41rqppGVjZpVsjBMpssi - writable
      HHUrgetc9HBTTrLvCC8E1aehMRysBxQ1jikbu6sgpC7z - writable
      J1xYwmA23m9Wda4U37C9m8FJSsciVytDJJNdg11AMfv7 - writable
      TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA - readonly
      7rnU3bTJ5TMYvjAcA4bpQ58DiLPDqgwxLzVd7pAGEAvC - readonly
      AxR7iVfQVKxGcj8JyZpii5wASiaHrVYysMxBREpQknVi - readonly
      Ew8wdBjVctCHTZLZ5GCQKMV2L86ikjNS1Nr9QMWuf2r6 - readonly""";

  static byte[] seed(final String name) throws IOException {
    try (final var in = V2TransactionSkeletonTests.class.getResourceAsStream("/fuzz/txSkeleton/" + name)) {
      assertNotNull(in, "seed " + name + " is committed");
      return in.readAllBytes();
    }
  }

  private static Signer signer(final int seed) {
    final byte[] privateKey = new byte[Signer.KEY_LENGTH];
    Arrays.fill(privateKey, (byte) seed);
    return Signer.createFromPrivateKey(privateKey);
  }

  /// The same message as a v1 transaction: version byte 0x81 and one empty 64-byte signature slot
  /// per signer where the typed signatures were.
  private static byte[] v1Twin(final TransactionSkeleton v2) {
    final int messageEnd = v2.instructionsOffset() + v2.serializedInstructionsLength();
    final byte[] v1 = Arrays.copyOf(v2.data(), messageEnd + (v2.numSignatures() * SIGNATURE_LENGTH));
    v1[0] = (byte) 0x81;
    Arrays.fill(v1, messageEnd, v1.length, (byte) 0);
    return v1;
  }

  private static void assertReadsAsItsV1Message(final String seed,
                                                final int typedSignaturesLength,
                                                final String nodeAccounts) throws IOException {
    final byte[] data = seed(seed);
    final var v2 = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(2, v2.version(), seed);
    assertTrue(v2.isVersioned(), seed);
    assertFalse(v2.isLegacy(), seed);
    assertSame(data, v2.data(), seed);
    assertEquals(
        data.length - typedSignaturesLength,
        v2.instructionsOffset() + v2.serializedInstructionsLength(),
        seed + ": the message ends where the typed signatures begin"
    );

    final var accounts = v2.parseAccounts();
    final var expectedAccounts = nodeAccounts.lines().toList();
    assertEquals(expectedAccounts.size(), accounts.length, seed);
    for (int i = 0; i < accounts.length; ++i) {
      final var account = accounts[i];
      assertEquals(
          expectedAccounts.get(i),
          account.publicKey().toBase58() + (account.signer() ? " signer " : " - ") + (account.write() ? "writable" : "readonly"),
          seed + " account " + i
      );
    }

    final var v1 = TransactionSkeleton.deserializeSkeleton(v1Twin(v2));
    assertEquals(1, v1.version(), seed);
    assertEquals(v1.numSignatures(), v2.numSignatures(), seed);
    assertEquals(v1.numReadonlySignedAccounts(), v2.numReadonlySignedAccounts(), seed);
    assertEquals(v1.numReadonlyUnsignedAccounts(), v2.numReadonlyUnsignedAccounts(), seed);
    assertEquals(v1.numIncludedAccounts(), v2.numIncludedAccounts(), seed);
    assertEquals(v1.numAccounts(), v2.numAccounts(), seed);
    assertEquals(v1.recentBlockHashIndex(), v2.recentBlockHashIndex(), seed);
    assertEquals(v1.base58BlockHash(), v2.base58BlockHash(), seed);
    assertEquals(v1.numInstructions(), v2.numInstructions(), seed);
    assertEquals(v1.instructionsOffset(), v2.instructionsOffset(), seed);
    assertEquals(v1.priorityFeeLamports(), v2.priorityFeeLamports(), seed);
    assertEquals(v1.computeUnitLimit(), v2.computeUnitLimit(), seed);
    assertEquals(v1.accountDataSizeLimit(), v2.accountDataSizeLimit(), seed);
    assertEquals(v1.heapSize(), v2.heapSize(), seed);
    assertEquals(v1.feePayer(), v2.feePayer(), seed);
    assertArrayEquals(v1.parseAccounts(), accounts, seed);
    assertArrayEquals(v1.parseInstructions(v1.parseAccounts()), v2.parseInstructions(accounts), seed);
    assertArrayEquals(v1.parseCompiledInstructions(), v2.parseCompiledInstructions(), seed);
  }

  @Test
  void aV2TransactionReadsAsTheV1MessageItCarries() throws IOException {
    assertReadsAsItsV1Message("v2_ed25519", 65, ED25519_ACCOUNTS);
    assertReadsAsItsV1Message("v2_mldsa44", 3_734, ML_DSA_44_ACCOUNTS);
    assertReadsAsItsV1Message("v2_mldsa44_ed25519", 3_734 + 65, ML_DSA_44_ED25519_ACCOUNTS);
    assertReadsAsItsV1Message("v2_mldsa44_bump254", 3_734, ML_DSA_44_BUMP_254_ACCOUNTS);
  }

  /// The node that served `v2_ed25519` reported the payer 1,005,000 lamports poorer for a 5,000
  /// lamport fee, and the second account 1,000,000 richer.
  @Test
  void theEd25519SeedIsASystemTransferOfOneMillionLamports() throws IOException {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(seed("v2_ed25519"));
    final var accounts = skeleton.parseAccounts();
    final var instructions = skeleton.parseInstructions(accounts);
    assertEquals(1, instructions.length);
    final var transfer = instructions[0];
    assertEquals(SolanaAccounts.MAIN_NET.systemProgram(), transfer.programId().publicKey());
    assertEquals(List.of(accounts[0], accounts[1]), transfer.accounts());
    assertEquals(12, transfer.len());
    assertEquals(2, ByteUtil.getInt32LE(transfer.data(), transfer.offset()));
    assertEquals(1_000_000L, ByteUtil.getInt64LE(transfer.data(), transfer.offset() + 4));
  }

  /// The ids are the node's: on the edgenet cluster, on 2026-12-19, `getTransaction` served each
  /// seed's bytes under its id, and `getSignaturesForAddress` listed the first three under them.
  @Test
  void aV2TransactionsIdIsTheOneANodeServesItUnder() throws IOException {
    assertId("4c40552854d21fadb67449c70ac7f5fa56303d09255e79dbdd45109a3b7f4f22", "v2_ed25519");
    assertId("48fa89a68952dbb257e0a47759171d7cae62183c3d451522493374fda1588cb4", "v2_mldsa44");
    assertId("efa7fc9a8383483a09d044a6d8c35a47482a4de6f6d22a98d3059fb4638a00e3", "v2_mldsa44_ed25519");
    assertId("8c4d1694c45a378bff854e17fbf76bc92d5206bad18fe28633470bd2a12e965c", "v2_mldsa44_bump254");
  }

  private static void assertId(final String expected, final String seed) throws IOException {
    final byte[] data = seed(seed);
    assertEquals(expected, TransactionSkeleton.deserializeSkeleton(data).id());
    assertEquals(expected, Jex.encode(Transaction.getId(data)));
  }

  /// The id is the hash of the message alone, so it needs the whole message and nothing after it.
  @Test
  void aV2IdNeedsTheWholeMessageAndNoSignature() throws IOException {
    final byte[] data = seed("v2_ed25519");
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final int messageEnd = skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
    assertEquals(data.length - 1 - SIGNATURE_LENGTH, messageEnd);
    final byte[] messageOnly = Arrays.copyOf(data, messageEnd);
    assertEquals(skeleton.id(), TransactionSkeleton.deserializeSkeleton(messageOnly).id());
    assertEquals(skeleton.id(), Jex.encode(Transaction.getId(messageOnly)));

    // Cut inside the last payload, and where the instruction headers end.
    final int headersEnd = skeleton.instructionsOffset()
        + (skeleton.numInstructions() * TxBuilderImpl.V1_INSTRUCTION_HEADER_LENGTH);
    assertTrue(headersEnd < messageEnd);
    for (final int length : new int[]{messageEnd - 1, headersEnd}) {
      final byte[] cut = Arrays.copyOf(data, length);
      final String expected = "A v2 transaction of " + length + " bytes ends before its message does.";
      assertEquals(
          expected,
          assertThrows(IllegalStateException.class, TransactionSkeleton.deserializeSkeleton(cut)::id).getMessage()
      );
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> Transaction.getId(cut)).getMessage());
    }
    // Cut inside the last header, the bytes are not read as a skeleton at all.
    final byte[] cutInHeaders = Arrays.copyOf(data, headersEnd - 1);
    assertThrows(ArrayIndexOutOfBoundsException.class, () -> TransactionSkeleton.deserializeSkeleton(cutInHeaders));
    assertEquals(
        "A v2 transaction of " + cutInHeaders.length + " bytes ends before its message does.",
        assertThrows(IllegalArgumentException.class, () -> Transaction.getId(cutInHeaders)).getMessage()
    );
  }

  /// The shortest message there can be has no address, instruction or ConfigValue: only the fixed
  /// part every message begins with. A buffer shorter than that cannot hold the counts the message
  /// end is read from.
  @Test
  void theShortestV2MessageHasAnIdAndNothingShorterDoes() {
    final byte[] message = new byte[V1TransactionSkeleton.V1_ACCOUNTS_OFFSET];
    message[0] = (byte) 0x82;
    message[1] = 1;
    final var blake3 = new Blake3Digest(256);
    final byte[] domain = "solana-tx-message-v1".getBytes(StandardCharsets.US_ASCII);
    blake3.update(domain, 0, domain.length);
    blake3.update(message, 0, message.length);
    final byte[] expected = new byte[32];
    blake3.doFinal(expected, 0);
    assertArrayEquals(expected, Transaction.getId(message));

    for (final int length : new int[]{message.length - 1, 2}) {
      assertEquals(
          "A v2 transaction of " + length + " bytes ends before its message does.",
          assertThrows(IllegalArgumentException.class, () -> Transaction.getId(Arrays.copyOf(message, length))).getMessage()
      );
    }
  }

  /// A v2 id is not a signature; callers encode [Transaction#getId(byte\[\])] themselves.
  @Test
  void theBase58IdRefusesV2BytesAndLeavesThemAlone() throws IOException {
    final byte[] original = seed("v2_ed25519");
    final byte[] data = original.clone();
    assertEquals(STATIC_REFUSAL, assertThrows(IllegalArgumentException.class, () -> Transaction.getBase58Id(data)).getMessage());
    assertArrayEquals(original, data);
  }

  /// A v2 message keeps its block hash where a v1 message does.
  @Test
  void setBlockHashWritesAV2TransactionsBlockHashAndNothingElse() throws IOException {
    final byte[] original = seed("v2_mldsa44_ed25519");
    final byte[] data = original.clone();
    final byte[] blockHash = new byte[Transaction.BLOCK_HASH_LENGTH];
    Arrays.fill(blockHash, (byte) 0x5A);
    Transaction.setBlockHash(data, blockHash);

    assertArrayEquals(blockHash, TransactionSkeleton.deserializeSkeleton(data).blockHash());
    final byte[] expected = original.clone();
    System.arraycopy(blockHash, 0, expected, 8, blockHash.length);
    assertArrayEquals(expected, data);
    assertFalse(Arrays.equals(original, data));
  }

  /// One byte is no v2 transaction: a lone `0x82` is refused as the legacy count it would open, by
  /// the refusals it met before v2 was read.
  @Test
  void aLoneV2VersionByteIsRefusedAsALegacyTransaction() {
    final byte[] lone = {(byte) 0x82};
    assertEquals(
        "A transaction of 1 bytes cannot hold a signature.",
        assertThrows(IllegalArgumentException.class, () -> Transaction.getBase58Id(lone)).getMessage()
    );
    assertEquals(
        "Expected 130 signers, only passed 1.",
        assertThrows(IllegalArgumentException.class, () -> Transaction.sign(signer(1), lone)).getMessage()
    );
  }

  /// `0x82 0x00` is the two-byte encoding of a legacy signature count of two, as `0x81 0x00` is of
  /// one, so it is read as the legacy message it opens.
  @Test
  void theNonCanonicalLegacyCountOfTwoStaysLegacy() {
    final var payer = signer(1);
    final var cosigner = signer(2);
    final byte[] legacy = Transaction.createTx(payer.publicKey(), List.of(Instruction.createInstruction(
            SolanaAccounts.MAIN_NET.systemProgram(),
            List.of(AccountMeta.createWritableSigner(cosigner.publicKey())),
            new byte[]{7}
        ))
    ).serialized();
    assertEquals(2, legacy[0]);

    final byte[] aliased = new byte[legacy.length + 1];
    aliased[0] = (byte) 0x82;
    System.arraycopy(legacy, 1, aliased, 2, legacy.length - 1);

    final var skeleton = TransactionSkeleton.deserializeSkeleton(aliased);
    assertTrue(skeleton.isLegacy());
    assertEquals(2, skeleton.numSignatures());
    assertEquals(payer.publicKey(), skeleton.feePayer());
    assertFalse(V2TransactionSkeleton.isV2(aliased));
  }

  /// A message framed as v0, behind a signature count, is not SIMD-0759's format whatever its
  /// version byte says, though [TransactionSkeleton#version()] reads 2 from this one. The fuzzer
  /// made the `v0_frame_version_2` seed, and the harness's v2 checks have to pass it by.
  @Test
  void aV0FramedMessageOfVersionTwoIsNotAV2Transaction() throws IOException {
    final byte[] data = seed("v0_frame_version_2");
    assertEquals(0, data[0], "no signatures precede the message");
    assertEquals((byte) 0x82, data[1]);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertInstanceOf(TransactionSkeletonImpl.class, skeleton);
    assertEquals(2, skeleton.version());
    assertFalse(V2TransactionSkeleton.isV2(data));
    TransactionSkeletonFuzz.fuzzerTestOneInput(data);
  }

  private static void assertHeaderRefused(final String expected, final int offset, final int value) throws IOException {
    final byte[] data = seed("v2_ed25519");
    data[offset] = (byte) value;
    assertEquals(
        expected,
        assertThrows(IllegalStateException.class, () -> TransactionSkeleton.deserializeSkeleton(data)).getMessage()
    );
  }

  /// The header and config mask are sanitized as v1's are; the refusals name the version they
  /// read. `v2_ed25519` has one signer, one read-only non-signer and config mask `0x0c`.
  @Test
  void aV2HeaderIsSanitizedAsAV1Header() throws IOException {
    assertHeaderRefused(
        "A v2 transaction requiring 1 signatures may not load 1 of them as read-only; the fee payer must be writable.",
        2, 1
    );
    assertHeaderRefused("Both v2 priority fee TransactionConfigMask bits must be set: 0xd", 4, 0x0d);
    assertHeaderRefused("Unknown v2 TransactionConfigMask bits: 0x2c", 4, 0x2c);
    assertHeaderRefused(
        "A v2 transaction with 1 addresses cannot hold 1 signers and 1 read-only non-signers.",
        V1TransactionSkeleton.V1_ACCOUNTS_OFFSET - 1, 1
    );
  }
}
