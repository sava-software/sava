package software.sava.core.tx;

import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import software.sava.core.accounts.MlDsa44;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.accounts.meta.AccountMeta;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.SignatureSlotTests.edgenet;
import static software.sava.core.tx.V2TransactionTests.*;

/// [TxBuilder#createV2Builder()] against the transactions of `tx/v2-edgenet-transactions.tsv`. The
/// probe that made them wrote each message with sava's v1 serializer, so the same parts give the
/// same bytes.
///
/// Entries are walked by hand from the layout: an Ed25519 entry is a scheme byte and a 64-byte
/// signature, 65 bytes; an ML-DSA-44 entry is a scheme byte, a bump, a 1,312-byte public key and a
/// 2,420-byte signature, 3,734 bytes.
final class V2TxBuilderTests {

  private static final int ML_DSA_44_ENTRY = 3_734;
  private static final int ML_DSA_44_SIGNATURE = 1 + 1 + 1_312;

  /// A v2 builder holding the fee payer, instructions, block hash and ConfigValues of `vector`.
  private static TxBuilder parts(final TxBuilder builder, final byte[] vector) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(vector);
    return builder
        .feePayer(skeleton.feePayer())
        .addInstructions(skeleton.parseInstructions(skeleton.parseAccounts()))
        .lifetimeSpecifier(skeleton.blockHash())
        .priorityFeeLamports(skeleton.priorityFeeLamports())
        .computeUnitLimit(skeleton.computeUnitLimit())
        .accountDataSizeLimit(skeleton.accountDataSizeLimit())
        .heapSize(skeleton.heapSize());
  }

  private static TxBuilder parts(final byte[] vector) {
    return parts(TxBuilder.createV2Builder(), vector);
  }

  @Test
  void eachLandedTransactionIsBuiltFromItsPartsAndSignedBack() {
    for (final var landed : LANDED) {
      final byte[] vector = landed.vector();
      final var transaction = parts(vector).signers(landed.signers()).createTransaction();
      assertEquals(2, transaction.version(), landed.name());
      assertEquals(vector.length, transaction.size(), landed.name());
      final byte[] data = transaction.serialized();
      assertArrayEquals(landed.unsigned(), data, landed.name());

      transaction.signByKey(landed.signers());
      assertSame(data, transaction.serialized());
      assertArrayEquals(vector, data, landed.name());
    }
  }

  /// A signer whose key the caller holds without the signer: declared by its key from the vector's
  /// own entry, then signed by writing the vector's signatures through the transaction's slots.
  @Test
  void anOutsideSignersKeyAndItsSignaturesRestoreEachLandedTransaction() {
    for (final var landed : LANDED) {
      final byte[] vector = landed.vector();
      final var builder = parts(vector);
      final var signatures = new ArrayList<byte[]>();
      int entry = landed.messageEnd();
      for (int i = 0; i < landed.schemes().length(); ++i) {
        if (landed.schemes().charAt(i) == 'M') {
          final byte[] publicKey = Arrays.copyOfRange(vector, entry + 2, entry + ML_DSA_44_SIGNATURE);
          builder.signerKey(SignerKey.create(SignatureScheme.ML_DSA_44, publicKey, vector[entry + 1] & 0xFF));
          signatures.add(Arrays.copyOfRange(vector, entry + ML_DSA_44_SIGNATURE, entry + ML_DSA_44_ENTRY));
          entry += ML_DSA_44_ENTRY;
        } else {
          signatures.add(Arrays.copyOfRange(vector, entry + 1, entry + 65));
          entry += 65;
        }
      }

      final var transaction = builder.createTransaction();
      final byte[] data = transaction.serialized();
      assertArrayEquals(landed.unsigned(), data, landed.name());
      for (int i = 0; i < signatures.size(); ++i) {
        transaction.signatureSlot(i).write(data, signatures.get(i));
      }
      assertArrayEquals(vector, data, landed.name());
    }
  }

  @Test
  void theSimulatedUnsignedTransactionsAreBuiltFromTheirParts() {
    final byte[] s0 = edgenet("s0_ed25519_unsigned");
    assertArrayEquals(s0, parts(s0).createTransaction().serialized());
    final byte[] s2 = edgenet("s2_mldsa_full_entry_zero_signature");
    assertArrayEquals(s2, parts(s2).signer(ML_A_SIGNER).createTransaction().serialized());
  }

  @Test
  void aTypedSignerNobodyDeclaredGetsAnEd25519EntryItCannotSign() {
    final byte[] s1 = edgenet("s1_mldsa_65_zero_bytes");
    final var transaction = parts(s1).createTransaction();
    final byte[] data = transaction.serialized();
    assertArrayEquals(s1, data);
    assertEquals(ML_A_SIGNER.publicKey(), transaction.feePayer().publicKey());
    assertEquals(
        "The typed signature of signer 0 is ED25519, but " + ML_A_SIGNER.publicKey() + " signs with ML_DSA_44." + UNDECLARED_HINT,
        assertThrows(IllegalArgumentException.class, () -> transaction.sign(ML_A_SIGNER)).getMessage()
    );
    assertArrayEquals(s1, data);
  }

  @Test
  void aKeyOfNoRequiredSignerChangesNothing() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] expected = parts(t4.vector()).signers(t4.signers()).createTransaction().serialized();
    final byte[] withOthers = parts(t4.vector())
        .signers(t4.signers())
        .signer(ML_B_SIGNER)
        .signerKey(SignerKey.ed25519(ED_A_SIGNER.publicKey()))
        .createTransaction()
        .serialized();
    assertArrayEquals(expected, withOthers);

    // An account that does not sign, sorted right after the one signer.
    final var ix = Instruction.createInstruction(
        SolanaAccounts.MAIN_NET.systemProgram(), List.of(AccountMeta.createWrite(ML_B_SIGNER.publicKey())), new byte[]{7}
    );
    final byte[] undeclared = TxBuilder.createV2Builder().feePayer(ED_A_SIGNER.publicKey()).addInstruction(ix)
        .createTransaction().serialized();
    assertEquals(ML_B_SIGNER.publicKey(), TransactionSkeleton.deserializeSkeleton(undeclared).parseAccounts()[1].publicKey());
    final byte[] declared = TxBuilder.createV2Builder().feePayer(ED_A_SIGNER.publicKey()).addInstruction(ix)
        .signer(ML_B_SIGNER).createTransaction().serialized();
    assertArrayEquals(undeclared, declared);
  }

  @Test
  void declaringEd25519SignersRecordsNothing() {
    final var t1 = landed("t1_ed25519");
    final byte[] expected = parts(t1.vector()).createTransaction().serialized();
    final byte[] declared = parts(t1.vector())
        .signers(List.of(ED_A_SIGNER, ED_B_SIGNER))
        .signerKey(SignerKey.ed25519(ED_A_SIGNER.publicKey()))
        .createTransaction()
        .serialized();
    assertArrayEquals(expected, declared);
    assertArrayEquals(t1.unsigned(), declared);

    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] typedOnly = parts(t4.vector()).signer(ML_A_SIGNER).createTransaction().serialized();
    assertArrayEquals(t4.unsigned(), typedOnly);
  }

  /// A `List<? extends Signer>`, which a `Collection<Signer>` parameter would not take, declares
  /// and signs.
  @Test
  void aListOfOneSignerTypeDeclaresAndSigns() {
    final byte[] vector = landed("t7_two_mldsa").vector();
    final List<? extends Signer> signers = List.of(ML_A_SIGNER, ML_B_SIGNER);

    var transaction = parts(vector).signers(signers).createTransaction();
    transaction.sign(signers);
    assertArrayEquals(vector, transaction.serialized());

    transaction = parts(vector).signers(signers).createTransaction();
    transaction.signByKey(signers);
    assertArrayEquals(vector, transaction.serialized());

    transaction = parts(vector).signers(signers).createTransaction();
    transaction.signInOrder(signers);
    assertArrayEquals(vector, transaction.serialized());

    transaction = parts(vector).signers(signers).createTransaction();
    Transaction.signInOrder(signers, transaction.serialized());
    assertArrayEquals(vector, transaction.serialized());
  }

  private static TxBuilder sized(final TxBuilder builder, final int dataLength) {
    final var ix = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[dataLength]);
    return builder.feePayer(ML_A_SIGNER.publicKey()).signer(ML_A_SIGNER).addInstruction(ix);
  }

  @Test
  void strictModeAllows8192BytesAndNoMore() {
    final int base = sized(TxBuilder.createV2Builder(), 0).createTransaction().size();
    final int dataLength = 8_192 - base;

    final var largest = sized(TxBuilder.createV2Builder(), dataLength).createTransaction();
    assertEquals(8_192, largest.size());
    assertEquals(8_192, largest.serialized().length);

    final var tooLarge = sized(TxBuilder.createV2Builder(), dataLength + 1);
    assertEquals(
        "A v2 transaction may not exceed 8192 bytes.",
        assertThrows(IllegalStateException.class, tooLarge::createTransaction).getMessage()
    );
    tooLarge.strict(false);
    assertEquals(8_193, tooLarge.createTransaction().size());
  }

  @Test
  void t8IsBuiltOnlyWithoutStrictMode() {
    final byte[] t8 = edgenet("t8_over_8192");
    final var signers = List.of(ML_A_SIGNER, ML_B_SIGNER);
    final var builder = parts(t8).signers(signers);
    assertEquals(
        "A v2 transaction may not exceed 8192 bytes.",
        assertThrows(IllegalStateException.class, builder::createTransaction).getMessage()
    );
    builder.strict(false);
    final var transaction = builder.createTransaction();
    assertEquals(8_352, transaction.size());
    transaction.signByKey(signers);
    assertArrayEquals(t8, transaction.serialized());
  }

  private static Signer signer(final int seed) {
    final byte[] privateKey = new byte[Signer.KEY_LENGTH];
    Arrays.fill(privateKey, (byte) seed);
    return Signer.createFromPrivateKey(privateKey);
  }

  private static TxBuilder signedBy(final TxBuilder builder, final int numSigners) {
    final var accounts = new ArrayList<AccountMeta>();
    for (int i = 1; i < numSigners; ++i) {
      accounts.add(AccountMeta.createWritableSigner(signer(i).publicKey()));
    }
    final var ix = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), accounts, new byte[]{7});
    return builder.feePayer(ML_A_SIGNER.publicKey()).signer(ML_A_SIGNER).addInstruction(ix);
  }

  @Test
  void strictModeAllowsTwelveSignatures() {
    assertEquals(12, signedBy(TxBuilder.createV2Builder(), 12).createTransaction().numSigners());
    final var thirteen = signedBy(TxBuilder.createV2Builder(), 13);
    assertEquals(
        "A v2 transaction may not require more than 12 signatures.",
        assertThrows(IllegalStateException.class, thirteen::createTransaction).getMessage()
    );
    thirteen.strict(false);
    final var built = thirteen.createTransaction();
    assertEquals(13, built.numSigners());
    assertTrue(built.size() < 8_192);
  }

  @Test
  void aV1TransactionStillMayNotExceed4096Bytes() {
    final var ix = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[0]);
    final var feePayer = ED_A_SIGNER.publicKey();
    final int base = TxBuilder.createBuilder().feePayer(feePayer).addInstruction(ix).createTransaction().size();
    final var largest = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[4_096 - base]);
    assertEquals(4_096, TxBuilder.createBuilder().feePayer(feePayer).addInstruction(largest).createTransaction().size());
    final var tooLarge = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[4_097 - base]);
    assertEquals(
        "A v1 transaction may not exceed 4096 bytes.",
        assertThrows(IllegalStateException.class, () -> TxBuilder.createBuilder().feePayer(feePayer).addInstruction(tooLarge).createTransaction()).getMessage()
    );
  }

  @Test
  void aV1BuilderRefusesATypedSignerAndIgnoresAnEd25519One() {
    final String expected = "A v1 transaction has no typed signers; build a v2 transaction with TxBuilder.createV2Builder().";
    final var builder = TxBuilder.createBuilder();
    assertEquals(expected, assertThrows(IllegalStateException.class, () -> builder.signerKey(ML_A_SIGNER.key())).getMessage());
    assertEquals(expected, assertThrows(IllegalStateException.class, () -> builder.signer(ML_A_SIGNER)).getMessage());
    assertEquals(expected, assertThrows(IllegalStateException.class, () -> builder.signers(List.of(ED_A_SIGNER, ML_A_SIGNER))).getMessage());

    final var ix = Instruction.createInstruction(
        SolanaAccounts.MAIN_NET.systemProgram(),
        List.of(AccountMeta.createWritableSigner(ED_B_SIGNER.publicKey())),
        new byte[]{7}
    );
    final byte[] expectedBytes = TxBuilder.createBuilder().feePayer(ED_A_SIGNER.publicKey()).addInstruction(ix).createTransaction().serialized();
    final var declared = TxBuilder.createBuilder().feePayer(ED_A_SIGNER.publicKey()).addInstruction(ix);
    assertSame(declared, declared.signerKey(SignerKey.ed25519(ED_A_SIGNER.publicKey())));
    assertSame(declared, declared.signer(ED_A_SIGNER));
    assertSame(declared, declared.signers(List.of(ED_A_SIGNER, ED_B_SIGNER)));
    assertArrayEquals(expectedBytes, declared.createTransaction().serialized());
  }

  private static final Instruction MEMO = Instruction.createInstruction(
      SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[]{9, 9}
  );

  private static boolean isZero(final byte[] data, final int from, final int to) {
    for (int i = from; i < to; ++i) {
      if (data[i] != 0) {
        return false;
      }
    }
    return true;
  }

  private static int messageEnd(final byte[] data) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    return skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
  }

  /// Each typed signer of `rebuilt` has the scheme, bump and public key its address had in
  /// `source`, and every signature of `rebuilt` is zero.
  private static void assertCarried(final byte[] source, final Transaction rebuilt) {
    final byte[] data = rebuilt.serialized();
    assertNotSame(source, data);
    assertEquals(2, rebuilt.version());
    assertArrayEquals(Arrays.copyOfRange(source, 8, 40), Arrays.copyOfRange(data, 8, 40), "the block hash");

    final var sourceSigners = List.of(TransactionSkeleton.deserializeSkeleton(source).parseSignerPublicKeys());
    int entry = messageEnd(data);
    for (final var signer : TransactionSkeleton.deserializeSkeleton(data).parseSignerPublicKeys()) {
      final int sourceIndex = sourceSigners.indexOf(signer);
      final int sourceEntry = sourceIndex < 0 ? -1 : entry(source, sourceIndex);
      final int sourceScheme = sourceIndex < 0 ? 0 : source[sourceEntry];
      assertEquals(sourceScheme, data[entry], signer.toBase58());
      if (sourceScheme == 0) {
        assertTrue(isZero(data, entry + 1, entry + 65));
        entry += 65;
      } else {
        assertArrayEquals(
            Arrays.copyOfRange(source, sourceEntry, sourceEntry + ML_DSA_44_SIGNATURE),
            Arrays.copyOfRange(data, entry, entry + ML_DSA_44_SIGNATURE)
        );
        assertTrue(isZero(data, entry + ML_DSA_44_SIGNATURE, entry + ML_DSA_44_ENTRY));
        entry += ML_DSA_44_ENTRY;
      }
    }
    assertEquals(data.length, entry);
  }

  /// Where signer `signerIndex`'s entry begins in `data`.
  private static int entry(final byte[] data, final int signerIndex) {
    int entry = messageEnd(data);
    for (int i = 0; i < signerIndex; ++i) {
      entry += data[entry] == 0 ? 65 : ML_DSA_44_ENTRY;
    }
    return entry;
  }

  /// Whether every typed signature of `data` verifies over its message: an Ed25519 one by the
  /// signer's address, an ML-DSA-44 one by BouncyCastle with the entry's public key and the
  /// signer's address as context.
  private static boolean verifies(final byte[] data) {
    final int messageEnd = messageEnd(data);
    final byte[] message = Arrays.copyOf(data, messageEnd);
    int entry = messageEnd;
    for (final var signer : TransactionSkeleton.deserializeSkeleton(data).parseSignerPublicKeys()) {
      final boolean verified;
      if (data[entry] == 0) {
        verified = signer.verifySignature(message, Arrays.copyOfRange(data, entry + 1, entry + 65));
        entry += 65;
      } else {
        final var verifier = new MLDSASigner();
        verifier.init(false, new ParametersWithContext(
                new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, Arrays.copyOfRange(data, entry + 2, entry + ML_DSA_44_SIGNATURE)),
                signer.toByteArray()
            )
        );
        verifier.update(message, 0, message.length);
        verified = verifier.verifySignature(Arrays.copyOfRange(data, entry + ML_DSA_44_SIGNATURE, entry + ML_DSA_44_ENTRY));
        entry += ML_DSA_44_ENTRY;
      }
      if (!verified) {
        return false;
      }
    }
    return true;
  }

  @Test
  void aRebuiltV2TransactionCarriesEachTypedSignersKeyAndSigns() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] source = t4.vector();
    final var transaction = TransactionSkeleton.deserializeSkeleton(source).createTransaction();
    final var transfer = transaction.instructions().getFirst();
    for (final var rebuilt : List.of(
        transaction.appendIx(MEMO),
        transaction.prependIx(MEMO),
        transaction.replaceInstruction(0, transfer.extraAccount(AccountMeta.createRead(ED_A_SIGNER.publicKey())))
    )) {
      assertEquals(t4.signers().stream().map(Signer::publicKey).toList(), List.of(TransactionSkeleton.deserializeSkeleton(rebuilt.serialized()).parseSignerPublicKeys()));
      assertCarried(source, rebuilt);
      rebuilt.signByKey(t4.signers());
      assertTrue(verifies(rebuilt.serialized()));
    }
    assertArrayEquals(t4.vector(), source);
  }

  private static Instruction signedBy(final AccountMeta writableSigner, final AccountMeta readOnlySigner) {
    return Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(writableSigner, readOnlySigner), new byte[]{7});
  }

  private static List<PublicKey> signerAddresses(final byte[] data) {
    return List.of(TransactionSkeleton.deserializeSkeleton(data).parseSignerPublicKeys());
  }

  /// A writable signer sorts before a read-only one, so the ML-DSA-44 signer is signer 1.
  @Test
  void resigningAnMlDsa44SignerBetweenTwoEd25519SignersChangesOnlyItsSignature() {
    final List<Signer> signers = List.of(ED_A_SIGNER, ML_B_SIGNER, ED_B_SIGNER);
    final var transaction = TxBuilder.createV2Builder()
        .feePayer(ED_A_SIGNER.publicKey())
        .addInstruction(signedBy(AccountMeta.createWritableSigner(ML_B_SIGNER.publicKey()), AccountMeta.createReadOnlySigner(ED_B_SIGNER.publicKey())))
        .signers(signers)
        .createTransaction();
    final byte[] data = transaction.serialized();
    assertEquals(signers.stream().map(Signer::publicKey).toList(), signerAddresses(data));

    final int firstEntry = messageEnd(data);
    final int mlDsa44Entry = firstEntry + 65;
    final int lastEntry = mlDsa44Entry + ML_DSA_44_ENTRY;
    assertEquals(lastEntry + 65, data.length);
    assertEquals(0, data[firstEntry]);
    assertEquals(1, data[mlDsa44Entry]);
    assertEquals(0, data[lastEntry]);

    transaction.signByKey(signers);
    assertTrue(verifies(data));

    final byte[] signed = data.clone();
    final int signature = mlDsa44Entry + ML_DSA_44_SIGNATURE;
    transaction.sign(MlDsa44.createSigner(ML_B));
    assertFalse(Arrays.equals(signed, signature, lastEntry, data, signature, lastEntry));
    assertTrue(verifies(data));
    System.arraycopy(data, signature, signed, signature, lastEntry - signature);
    assertArrayEquals(signed, data);
  }

  /// The bump and public key of the ML-DSA-44 entry at `entry`.
  private static byte[] mlDsa44Key(final byte[] data, final int entry) {
    assertEquals(1, data[entry]);
    return Arrays.copyOfRange(data, entry + 1, entry + ML_DSA_44_SIGNATURE);
  }

  /// A rebuild that makes t5's ML-DSA-44 signer a read-only signer puts a new writable signer
  /// before it; a rebuild of that, with the two swapped, moves it back.
  @Test
  void aTypedSignersKeyFollowsItsAddressWhenARebuildMovesIt() {
    final var t5 = landed("t5_ed25519_then_mldsa");
    final byte[] source = t5.vector();
    assertEquals(List.of(ED_A_SIGNER.publicKey(), ML_B_SIGNER.publicKey()), signerAddresses(source));
    final byte[] key = mlDsa44Key(source, t5.messageEnd() + 65);

    final var later = TransactionSkeleton.deserializeSkeleton(source).createTransaction().replaceInstruction(
        0, signedBy(AccountMeta.createWritableSigner(ED_B_SIGNER.publicKey()), AccountMeta.createReadOnlySigner(ML_B_SIGNER.publicKey()))
    );
    final byte[] moved = later.serialized();
    assertEquals(List.of(ED_A_SIGNER.publicKey(), ED_B_SIGNER.publicKey(), ML_B_SIGNER.publicKey()), signerAddresses(moved));
    int entry = messageEnd(moved);
    assertEquals(0, moved[entry]);
    assertEquals(0, moved[entry + 65]);
    assertArrayEquals(key, mlDsa44Key(moved, entry + 130));
    assertEquals(entry + 130 + ML_DSA_44_ENTRY, moved.length);
    later.signByKey(List.of(ED_A_SIGNER, ED_B_SIGNER, ML_B_SIGNER));
    assertTrue(verifies(moved));

    final var earlier = later.replaceInstruction(
        0, signedBy(AccountMeta.createWritableSigner(ML_B_SIGNER.publicKey()), AccountMeta.createReadOnlySigner(ED_B_SIGNER.publicKey()))
    );
    final byte[] back = earlier.serialized();
    assertEquals(List.of(ED_A_SIGNER.publicKey(), ML_B_SIGNER.publicKey(), ED_B_SIGNER.publicKey()), signerAddresses(back));
    entry = messageEnd(back);
    assertEquals(0, back[entry]);
    assertArrayEquals(key, mlDsa44Key(back, entry + 65));
    assertEquals(0, back[entry + 65 + ML_DSA_44_ENTRY]);
    assertEquals(entry + 65 + ML_DSA_44_ENTRY + 65, back.length);
    earlier.signByKey(List.of(ED_A_SIGNER, ML_B_SIGNER, ED_B_SIGNER));
    assertTrue(verifies(back));
  }

  /// t5's ML-DSA-44 signer is not its fee payer: once no instruction needs it, it is not written.
  @Test
  void aTypedSignerTheNewInstructionsDoNotNeedIsNotWritten() {
    final var t5 = landed("t5_ed25519_then_mldsa");
    final var rebuilt = TransactionSkeleton.deserializeSkeleton(t5.vector()).createTransaction().replaceInstruction(0, MEMO);
    assertEquals(1, rebuilt.numSigners());
    final byte[] data = rebuilt.serialized();
    assertEquals(messageEnd(data) + 65, data.length);
    assertCarried(t5.vector(), rebuilt);
  }

  @Test
  void aRebuildPast8192BytesIsRefused() {
    final var transaction = TransactionSkeleton.deserializeSkeleton(landed("t7_two_mldsa").vector()).createTransaction();
    final var large = Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), List.of(), new byte[1_000]);
    assertEquals(
        "A v2 transaction may not exceed 8192 bytes.",
        assertThrows(IllegalStateException.class, () -> transaction.appendIx(large)).getMessage()
    );
  }

  /// A prototype's build has each typed signer's scheme, bump and public key at that signer's
  /// address.
  private static void assertPrototypes(final byte[] source) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(source);
    final var fromArray = skeleton.prototypeTransaction(skeleton.parseInstructions(skeleton.parseAccounts()));
    for (final var builder : List.of(skeleton.prototypeTransaction(), fromArray)) {
      final var transaction = builder.lifetimeSpecifier(skeleton.blockHash()).createTransaction();
      assertCarried(source, transaction);
    }
  }

  @Test
  void aV2TransactionPrototypesAV2BuilderWithItsTypedSignersKeys() throws IOException {
    for (final var name : List.of("v2_ed25519", "v2_mldsa44", "v2_mldsa44_ed25519", "v2_mldsa44_bump254")) {
      assertPrototypes(V2TransactionSkeletonTests.seed(name));
    }
    assertPrototypes(landed("t4_mldsa_then_ed25519").vector());
  }

  @Test
  void aV2MessageWithoutEntriesPrototypesWithoutKeys() {
    final byte[] s4 = edgenet("s4_no_entries");
    final var transaction = TransactionSkeleton.deserializeSkeleton(s4).prototypeTransaction().createTransaction();
    assertEquals(2, transaction.version());
    final byte[] data = transaction.serialized();
    assertEquals(messageEnd(data) + 65, data.length);
    assertTrue(isZero(data, messageEnd(data), data.length));
  }

  /// A typed signer whose entry is a 65-byte placeholder has no key in the bytes: a prototype or
  /// rebuild writes an Ed25519 entry again, until the signer is declared on the prototype.
  @Test
  void aPlaceholderEntryIsRebuiltAsEd25519UntilItsSignerIsDeclared() {
    final byte[] s1 = edgenet("s1_mldsa_65_zero_bytes");
    final var skeleton = TransactionSkeleton.deserializeSkeleton(s1);
    final byte[] blockHash = skeleton.blockHash();
    assertArrayEquals(s1, skeleton.prototypeTransaction().lifetimeSpecifier(blockHash).createTransaction().serialized());
    final var instruction = skeleton.parseInstructions(skeleton.parseAccounts())[0];
    assertArrayEquals(s1, skeleton.createTransaction().replaceInstruction(0, instruction).serialized());

    final var transaction = skeleton.prototypeTransaction().lifetimeSpecifier(blockHash).signer(ML_A_SIGNER).createTransaction();
    final byte[] data = transaction.serialized();
    final int messageEnd = messageEnd(s1);
    assertEquals(messageEnd + ML_DSA_44_ENTRY, data.length);
    assertArrayEquals(Arrays.copyOf(s1, messageEnd), Arrays.copyOf(data, messageEnd));
    transaction.sign(ML_A_SIGNER);
    assertTrue(verifies(data));
  }

  @Test
  void malformedEntriesMakeNoPrototype() {
    final byte[] data = landed("t4_mldsa_then_ed25519").vector();
    assertEquals(1, data[164]);
    data[164] = 0x02;
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var instructions = skeleton.parseInstructions(skeleton.parseAccounts());
    final String expected = "The typed signature of signer 0 has unknown scheme 0x02.";
    assertEquals(expected, assertThrows(IllegalStateException.class, skeleton::prototypeTransaction).getMessage());
    assertEquals(expected, assertThrows(IllegalStateException.class, () -> skeleton.prototypeTransaction(instructions)).getMessage());

    final var truncated = TransactionSkeleton.deserializeSkeleton(Arrays.copyOf(landed("t4_mldsa_then_ed25519").vector(), 3_962));
    assertEquals(
        "The typed signatures of a v2 transaction of 3962 bytes end at offset 3963.",
        assertThrows(IllegalStateException.class, truncated::prototypeTransaction).getMessage()
    );
  }
}
