package software.sava.core.tx;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import software.sava.core.accounts.MlDsa44;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.Base58;
import software.sava.core.encoding.ByteUtil;
import software.sava.core.encoding.Jex;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.security.PrivateKey;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.SignatureSlotTests.edgenet;
import static software.sava.core.tx.V2TransactionSkeletonTests.seed;

/// A v2 transaction made from its skeleton, signed back into the transactions of
/// `tx/v2-edgenet-transactions.tsv` that a test cluster executed.
///
/// Signature fields are found by hand from the layout: an Ed25519 entry is a scheme byte and a
/// 64-byte signature, 65 bytes; an ML-DSA-44 entry is a scheme byte, a bump, a 1,312-byte public
/// key and a 2,420-byte signature, 3,734 bytes.
final class V2TransactionTests {

  // Throwaway keys of a temporary test cluster, the ones that signed the vectors: Ed25519 private
  // keys and ML-DSA-44 seeds.
  private static final byte[] ED_A = Jex.decode("d1bdb3a4cf42f8f4f6e5dd55a2bf26be9886f897b9c9bffd7d59c7a69291eeb6");
  private static final byte[] ED_B = Jex.decode("363416a078417f2e0705248f9fef973f452b645b5b5e1b3857b788564d0cb3c8");
  private static final byte[] ML_A = Jex.decode("93f5d4b1faecb4341d8080ae721e04ddbc34ac7e1e0e8132a7bcaa94bc8ebebf");
  static final byte[] ML_B = Jex.decode("305de788e7361d8ab1a5006be5c6ad5a83328ecd76be018b85573e6b31c3bc93");

  static final Signer ED_A_SIGNER = Signer.createFromPrivateKey(ED_A);
  static final Signer ED_B_SIGNER = Signer.createFromPrivateKey(ED_B);
  static final Signer ML_A_SIGNER = MlDsa44.createDeterministicSigner(ML_A);
  static final Signer ML_B_SIGNER = MlDsa44.createDeterministicSigner(ML_B);
  static final String UNDECLARED_HINT = " Declare that signer with TxBuilder.signer or TxBuilder.signerKey before creating the transaction.";

  private static final String BASE58_ID_REFUSAL =
      "A v2 transaction has no Base58 id; Transaction.getId gives its 32-byte id.";

  /// `schemes` has one letter per signer, `E` for Ed25519 and `M` for ML-DSA-44; `id` is the one
  /// the cluster returned from `sendTransaction`.
  record Landed(String name, String id, int messageEnd, String schemes, List<Signer> signers) {

    byte[] vector() {
      return edgenet(name);
    }

    /// The vector with the signature fields of signers `fromSigner` on zeroed.
    byte[] unsigned(final int fromSigner) {
      final byte[] data = vector();
      int entry = messageEnd;
      for (int i = 0; i < schemes.length(); ++i) {
        final boolean ed25519 = schemes.charAt(i) == 'E';
        final int end = entry + (ed25519 ? 65 : 3_734);
        if (i >= fromSigner) {
          Arrays.fill(data, entry + (ed25519 ? 1 : 1_314), end, (byte) 0);
        }
        entry = end;
      }
      assertEquals(data.length, entry, name);
      return data;
    }

    byte[] unsigned() {
      return unsigned(0);
    }
  }

  // t3 landed too, but its ML-DSA-44 signature was randomised, so it cannot be signed back.
  static final List<Landed> LANDED = List.of(
      new Landed("t1_ed25519", "3b6f2a5736d75d23bf77aed83648019200d4dbebe17a07738d0c8d97953a46b7", 164, "E", List.of(ED_A_SIGNER)),
      new Landed("t2_mldsa_deterministic", "153175a69f9e433336dc92a993b9eb7127ec9c1e272b4e3f05360f8d0398979c", 132, "M", List.of(ML_A_SIGNER)),
      new Landed("t4_mldsa_then_ed25519", "bbf920bba80b22cfdb3c98fe93efa51a40312b5605d28cad8dcf90034d57a710", 164, "ME", List.of(ML_A_SIGNER, ED_B_SIGNER)),
      new Landed("t5_ed25519_then_mldsa", "e5337e1fe0670d8268c0d0dd62fee5741aeb5d82a6e6a9e25a10d1d835f41fbc", 164, "EM", List.of(ED_A_SIGNER, ML_B_SIGNER)),
      new Landed("t6_mixed_over_4096", "e85db9aa5d9b62cdbfdadf792a7a596e225710f4f3a67faf958dbb6df5e58761", 686, "ME", List.of(ML_A_SIGNER, ED_B_SIGNER)),
      new Landed("t7_two_mldsa", "cd945e92b3eae5be0a6059978edfd543ce0cc6f8989634704541ddf2da6b204b", 164, "MM", List.of(ML_A_SIGNER, ML_B_SIGNER))
  );
  private static final String T3_ID = "0881fe9ef45c39913e9a215d6c7fe71c784914a0532476ace2db75f0736f41ab";

  static Landed landed(final String name) {
    return LANDED.stream().filter(landed -> landed.name().equals(name)).findFirst().orElseThrow();
  }

  private static Transaction createTransaction(final byte[] data) {
    final var transaction = TransactionSkeleton.deserializeSkeleton(data).createTransaction();
    assertSame(data, transaction.serialized());
    return transaction;
  }

  /// `signer` under another address.
  private static Signer claiming(final Signer signer, final PublicKey address) {
    return new Signer() {
      @Override
      public PublicKey publicKey() {
        return address;
      }

      @Override
      public PrivateKey privateKey() {
        return signer.privateKey();
      }

      @Override
      public SignatureScheme scheme() {
        return signer.scheme();
      }

      @Override
      public SignerKey key() {
        return signer.key();
      }

      @Override
      public Signer createDedicatedSigner() {
        return this;
      }

      @Override
      public int sign(final byte[] message, final int msgOffset, final int msgLen, final int outPos) {
        return signer.sign(message, msgOffset, msgLen, outPos);
      }

      @Override
      public byte[] sign(final byte[] message, final int msgOffset, final int msgLen) {
        return signer.sign(message, msgOffset, msgLen);
      }

      @Override
      public byte[] sign(final byte[] message) {
        return signer.sign(message);
      }
    };
  }

  @Test
  void theThrowawayKeysAreTheVectorsSigners() {
    for (final var landed : LANDED) {
      final var accounts = TransactionSkeleton.deserializeSkeleton(landed.vector()).parseSignerPublicKeys();
      assertEquals(landed.signers().stream().map(Signer::publicKey).toList(), List.of(accounts), landed.name());
    }
  }

  @Test
  void signingByAddressInOneCallRestoresEachLandedTransaction() {
    for (final var landed : LANDED) {
      final byte[] data = landed.unsigned();
      assertFalse(Arrays.equals(landed.vector(), data), landed.name());
      createTransaction(data).signByKey(landed.signers());
      assertArrayEquals(landed.vector(), data, landed.name());
    }
  }

  @Test
  void signingByAddressInAnotherOrderRestoresEachLandedTransaction() {
    for (final var landed : LANDED) {
      final byte[] data = landed.unsigned();
      createTransaction(data).signByKey(landed.signers().reversed());
      assertArrayEquals(landed.vector(), data, landed.name());
    }
  }

  @Test
  void aListPassedToSignSignsByAddress() {
    for (final var landed : LANDED) {
      for (final var signers : List.of(landed.signers(), landed.signers().reversed())) {
        final byte[] data = landed.unsigned();
        createTransaction(data).sign(signers);
        assertArrayEquals(landed.vector(), data, landed.name());
      }
    }
  }

  /// Positional signing writes the n-th signer into the n-th entry, whatever its address.
  @Test
  void signInOrderIgnoresTheAddressesWhereSignByAddressRefuses() {
    final var t7 = landed("t7_two_mldsa");
    final byte[] unsigned = t7.unsigned();
    final int firstSignature = t7.messageEnd() + 1_314;
    final int secondSignature = firstSignature + 3_734;
    final byte[] expected = unsigned.clone();
    final byte[] byB = ML_B_SIGNER.sign(unsigned, 0, t7.messageEnd());
    final byte[] byA = ML_A_SIGNER.sign(unsigned, 0, t7.messageEnd());
    System.arraycopy(byB, 0, expected, firstSignature, byB.length);
    System.arraycopy(byA, 0, expected, secondSignature, byA.length);

    final byte[] reversed = t7.unsigned();
    createTransaction(reversed).signInOrder(List.of(ML_B_SIGNER, ML_A_SIGNER));
    assertArrayEquals(expected, reversed);

    final var t1 = landed("t1_ed25519");
    final byte[] foreign = t1.unsigned();
    final var transaction = createTransaction(foreign);
    final List<Signer> notRequired = List.of(ED_B_SIGNER);
    assertThrows(IllegalArgumentException.class, () -> transaction.sign(notRequired));
    assertArrayEquals(t1.unsigned(), foreign);
    transaction.signInOrder(notRequired);
    final int signature = t1.messageEnd() + 1;
    assertTrue(ED_B_SIGNER.publicKey().verifySignature(
        foreign, 0, t1.messageEnd(), Arrays.copyOfRange(foreign, signature, signature + Transaction.SIGNATURE_LENGTH)
    ));
  }

  @Test
  void signingInAccountOrderRestoresEachLandedTransaction() {
    for (final var landed : LANDED) {
      final byte[] data = landed.unsigned();
      createTransaction(data).signInOrder(landed.signers());
      assertArrayEquals(landed.vector(), data, landed.name());
    }
  }

  @Test
  void signingOneSignerAtATimeRestoresEachLandedTransaction() {
    for (final var landed : LANDED) {
      final byte[] byIndex = landed.unsigned();
      final var indexed = createTransaction(byIndex);
      final byte[] byAddress = landed.unsigned();
      final var addressed = createTransaction(byAddress);
      for (int i = 0; i < landed.signers().size(); ++i) {
        indexed.sign(i, landed.signers().get(i));
        addressed.sign(landed.signers().get(i));
      }
      assertArrayEquals(landed.vector(), byIndex, landed.name());
      assertArrayEquals(landed.vector(), byAddress, landed.name());
    }
  }

  @Test
  void theStaticSignersSignV2Bytes() {
    for (final var landed : LANDED) {
      final byte[] data = landed.unsigned();
      Transaction.signInOrder(landed.signers(), data);
      assertArrayEquals(landed.vector(), data, landed.name());

      final byte[] feePayerOnly = landed.unsigned();
      Transaction.sign(landed.signers().getFirst(), feePayerOnly);
      assertArrayEquals(landed.unsigned(1), feePayerOnly, landed.name());
    }
  }

  @Test
  void theBlockHashAndBase64FormsSignAV2Transaction() {
    final var landed = landed("t4_mldsa_then_ed25519");
    final byte[] vector = landed.vector();
    final byte[] blockHash = Arrays.copyOfRange(vector, 8, 8 + Transaction.BLOCK_HASH_LENGTH);
    final String base64 = Base64.getEncoder().encodeToString(vector);

    final byte[] byKey = landed.unsigned();
    Arrays.fill(byKey, 8, 8 + Transaction.BLOCK_HASH_LENGTH, (byte) 0);
    assertEquals(base64, createTransaction(byKey).signByKeyAndBase64Encode(Base58.encode(blockHash), landed.signers()));
    assertArrayEquals(vector, byKey);

    final byte[] inOrder = landed.unsigned();
    Arrays.fill(inOrder, 8, 8 + Transaction.BLOCK_HASH_LENGTH, (byte) 0);
    assertEquals(base64, createTransaction(inOrder).signInOrderAndBase64Encode(blockHash, landed.signers()));
    assertArrayEquals(vector, inOrder);

    final var t1 = landed("t1_ed25519");
    final byte[] single = t1.unsigned();
    Arrays.fill(single, 8, 8 + Transaction.BLOCK_HASH_LENGTH, (byte) 0);
    assertEquals(
        Base64.getEncoder().encodeToString(t1.vector()),
        createTransaction(single).signAndBase64Encode(Arrays.copyOfRange(t1.vector(), 8, 8 + Transaction.BLOCK_HASH_LENGTH), ED_A_SIGNER)
    );
  }

  private static void assertRefused(final String expected, final Executable sign) {
    assertEquals(expected, assertThrows(IllegalArgumentException.class, sign).getMessage());
  }

  /// `s1` gives an ML-DSA-44 signer's address a 65-byte entry, which its scheme byte makes Ed25519.
  @Test
  void anMlDsa44SignerIsRefusedAnEd25519EntryAndNothingIsWritten() {
    final byte[] s1 = edgenet("s1_mldsa_65_zero_bytes");
    final byte[] data = s1.clone();
    final var transaction = createTransaction(data);
    assertEquals(ML_A_SIGNER.publicKey(), transaction.feePayer().publicKey());
    final String expected = "The typed signature of signer 0 is ED25519, but " + ML_A_SIGNER.publicKey() + " signs with ML_DSA_44." + UNDECLARED_HINT;
    assertRefused(expected, () -> transaction.sign(ML_A_SIGNER));
    assertRefused(expected, () -> transaction.sign(0, ML_A_SIGNER));
    assertRefused(expected, () -> transaction.signByKey(List.of(ML_A_SIGNER)));
    assertRefused(expected, () -> transaction.signInOrder(List.of(ML_A_SIGNER)));
    assertRefused(expected, () -> Transaction.sign(ML_A_SIGNER, data));
    assertRefused(expected, () -> Transaction.signInOrder(List.of(ML_A_SIGNER), data));
    assertArrayEquals(s1, data);
  }

  @Test
  void anEd25519SignerIsRefusedAnMlDsa44EntryAndNothingIsWritten() {
    final var t2 = landed("t2_mldsa_deterministic");
    final byte[] unsigned = t2.unsigned();
    final byte[] data = unsigned.clone();
    final var transaction = createTransaction(data);
    final var ed25519 = claiming(ED_A_SIGNER, ML_A_SIGNER.publicKey());
    final String expected = "The typed signature of signer 0 is ML_DSA_44, but " + ML_A_SIGNER.publicKey() + " signs with ED25519.";
    assertRefused(expected, () -> transaction.sign(ed25519));
    assertRefused(expected, () -> transaction.sign(0, ed25519));
    assertRefused(expected, () -> transaction.signByKey(List.of(ed25519)));
    assertRefused(expected, () -> transaction.signInOrder(List.of(ed25519)));
    assertRefused(expected, () -> Transaction.sign(ed25519, data));
    assertRefused(expected, () -> Transaction.signInOrder(List.of(ed25519), data));
    assertArrayEquals(unsigned, data);
  }

  /// The first signer's scheme matches, the second's does not: the first is not signed either.
  @Test
  void aMismatchOnALaterSignerWritesNothing() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] unsigned = t4.unsigned();
    final byte[] data = unsigned.clone();
    final var transaction = createTransaction(data);
    final List<Signer> positional = List.of(ML_A_SIGNER, ML_B_SIGNER);
    final String positionalRefusal = "The typed signature of signer 1 is ED25519, but " + ML_B_SIGNER.publicKey() + " signs with ML_DSA_44.";
    assertRefused(positionalRefusal, () -> transaction.signInOrder(positional));
    assertRefused(positionalRefusal, () -> Transaction.signInOrder(positional, data));
    final List<Signer> byKey = List.of(ML_A_SIGNER, claiming(ML_B_SIGNER, ED_B_SIGNER.publicKey()));
    assertRefused(
        "The typed signature of signer 1 is ED25519, but " + ED_B_SIGNER.publicKey() + " signs with ML_DSA_44." + UNDECLARED_HINT,
        () -> transaction.signByKey(byKey)
    );
    assertArrayEquals(unsigned, data);
  }

  /// Both signers of `t5` are declared, so the refusal does not say to declare one.
  @Test
  void signersInTheWrongOrderAreNotToldToDeclareThemselves() {
    final byte[] unsigned = landed("t5_ed25519_then_mldsa").unsigned();
    final byte[] data = unsigned.clone();
    final var transaction = createTransaction(data);
    final List<Signer> reversed = List.of(ML_B_SIGNER, ED_A_SIGNER);
    final var expected = "The typed signature of signer 0 is ED25519, but " + ML_B_SIGNER.publicKey() + " signs with ML_DSA_44.";
    assertRefused(expected, () -> transaction.signInOrder(reversed));
    assertRefused(expected, () -> transaction.sign(0, ML_B_SIGNER));
    assertRefused(expected, () -> Transaction.signInOrder(reversed, data));
    assertArrayEquals(unsigned, data);
  }

  @Test
  void positionalSigningNeedsOneSignerPerEntryAndWritesNothingOtherwise() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] unsigned = t4.unsigned();
    final byte[] data = unsigned.clone();
    final var transaction = createTransaction(data);
    for (final var signers : List.of(List.of(ML_A_SIGNER), List.of(ML_A_SIGNER, ED_B_SIGNER, ED_A_SIGNER))) {
      final String expected = "Expected 2 signers, only passed " + signers.size() + ".";
      assertRefused(expected, () -> transaction.signInOrder(signers));
      assertRefused(expected, () -> Transaction.signInOrder(signers, data));
    }
    assertArrayEquals(unsigned, data);
  }

  private static void assertSlotsAgree(final String name, final byte[] data) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var transaction = skeleton.createTransaction();
    final int numSigners = skeleton.numSignatures();
    assertEquals(numSigners, transaction.numSigners(), name);
    for (int i = 0; i < numSigners; ++i) {
      assertEquals(skeleton.signatureSlot(i), transaction.signatureSlot(i), name + " signer " + i);
    }
    for (final int signerIndex : new int[]{-1, numSigners}) {
      assertRefused(
          "Invalid signer index " + signerIndex + " for transaction with " + numSigners + " required signers.",
          () -> transaction.signatureSlot(signerIndex)
      );
    }
  }

  private static Signer signer(final int seed) {
    final byte[] privateKey = new byte[Signer.KEY_LENGTH];
    Arrays.fill(privateKey, (byte) seed);
    return Signer.createFromPrivateKey(privateKey);
  }

  private static Instruction signedBy(final List<Signer> signers) {
    final var accounts = new ArrayList<AccountMeta>();
    for (final var signer : signers) {
      accounts.add(AccountMeta.createWritableSigner(signer.publicKey()));
    }
    return Instruction.createInstruction(SolanaAccounts.MAIN_NET.systemProgram(), accounts, new byte[]{7});
  }

  @Test
  void aTransactionPlacesEachSignerWhereItsSkeletonDoes() throws IOException {
    for (final var name : List.of(
        "t1_ed25519", "t2_mldsa_deterministic", "t3_mldsa_randomised", "t4_mldsa_then_ed25519",
        "t5_ed25519_then_mldsa", "t6_mixed_over_4096", "t7_two_mldsa", "t8_over_8192",
        "n1_empty_context", "s0_ed25519_unsigned", "s1_mldsa_65_zero_bytes", "s2_mldsa_full_entry_zero_signature"
    )) {
      assertSlotsAgree(name, edgenet(name));
    }
    for (final var name : List.of("legacy", "versioned_lut", "v1")) {
      assertSlotsAgree(name, seed(name));
    }
    final var feePayer = signer(1);
    final var cosigners = List.of(signer(2), signer(3));
    assertSlotsAgree("legacy, three signers", Transaction.createTx(feePayer.publicKey(), signedBy(cosigners)).serialized());
    assertSlotsAgree(
        "v1, three signers",
        TxBuilder.createBuilder().feePayer(feePayer.publicKey()).addInstruction(signedBy(cosigners)).createTransaction().serialized()
    );
  }

  @Test
  void writingTheSavedSignaturesThroughTheTransactionsSlotsRestoresIt() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] vector = t4.vector();
    final byte[] data = t4.unsigned();
    final var transaction = createTransaction(data);
    transaction.signatureSlot(0).write(data, Arrays.copyOfRange(vector, 164 + 1_314, 164 + 3_734));
    transaction.signatureSlot(1).write(data, Arrays.copyOfRange(vector, 164 + 3_734 + 1, 164 + 3_734 + 65));
    assertArrayEquals(vector, data);
  }

  @Test
  void eachLandedTransactionHasTheIdTheClusterReturnedButNoBase58Id() {
    for (final var landed : LANDED) {
      final var transaction = createTransaction(landed.vector());
      assertEquals(landed.id(), Jex.encode(transaction.getId()), landed.name());
      assertRefused(BASE58_ID_REFUSAL, transaction::getBase58Id);
    }
    assertEquals(T3_ID, Jex.encode(createTransaction(edgenet("t3_mldsa_randomised")).getId()));
  }

  @Test
  void toStringShowsTheIdInHexSignedOrNot() {
    final var t4 = landed("t4_mldsa_then_ed25519");
    for (final byte[] data : new byte[][]{t4.vector(), t4.unsigned()}) {
      final String text = createTransaction(data).toString();
      assertTrue(text.contains(" version=2, id=" + t4.id() + ", "), text);
    }
  }

  /// A v2 message keeps its block hash where a v1 message does, at offset 8.
  @Test
  void setRecentBlockHashWritesTheBlockHashAndNothingElse() {
    final byte[] original = landed("t4_mldsa_then_ed25519").vector();
    final byte[] data = original.clone();
    final var transaction = createTransaction(data);
    assertEquals(landed("t4_mldsa_then_ed25519").id(), Jex.encode(transaction.getId()));
    final byte[] blockHash = new byte[Transaction.BLOCK_HASH_LENGTH];
    Arrays.fill(blockHash, (byte) 0x5A);
    transaction.setRecentBlockHash(blockHash);

    final byte[] expected = original.clone();
    System.arraycopy(blockHash, 0, expected, 8, blockHash.length);
    assertArrayEquals(expected, data);
    assertArrayEquals(blockHash, transaction.recentBlockHash());

    final byte[] id = transaction.getId();
    assertNotEquals(landed("t4_mldsa_then_ed25519").id(), Jex.encode(id));
    transaction.signByKey(List.of(ML_A_SIGNER, ED_B_SIGNER));
    assertFalse(Arrays.equals(expected, data));
    assertArrayEquals(id, transaction.getId());
  }

  /// t1's config mask is 0x0c, so its compute unit limit is the first ConfigValue, after the
  /// addresses that begin at offset 42.
  @Test
  void aConfigValueIsSetInPlaceAsOnV1() {
    final byte[] original = landed("t1_ed25519").vector();
    final byte[] data = original.clone();
    assertEquals(0x0c, ByteUtil.getInt32LE(data, 4));
    final var transaction = createTransaction(data);
    assertSame(transaction, transaction.setComputeUnitLimit(123_456));

    final byte[] expected = original.clone();
    ByteUtil.putInt32LE(expected, 42 + ((data[41] & 0xFF) << 5), 123_456);
    assertArrayEquals(expected, data);
  }

  @Test
  void theSizeLimitIs8192Bytes() {
    final var t7 = createTransaction(edgenet("t7_two_mldsa"));
    assertEquals(7_632, t7.size());
    assertFalse(t7.exceedsSizeLimit());
    final var t8 = createTransaction(edgenet("t8_over_8192"));
    assertEquals(8_352, t8.size());
    assertTrue(t8.exceedsSizeLimit());
    assertFalse(t8.exceedsSignatureLimit());

    final var feePayer = t7.feePayer();
    assertFalse(new V2Transaction(feePayer, List.of(), new byte[8_192], 0, new int[0]).exceedsSizeLimit());
    assertTrue(new V2Transaction(feePayer, List.of(), new byte[8_193], 0, new int[0]).exceedsSizeLimit());
  }

  @Test
  void aSignerIndexOutsideTheRequiredSignersIsRefused() {
    final byte[] data = edgenet("t4_mldsa_then_ed25519");
    final byte[] before = data.clone();
    final var transaction = createTransaction(data);
    final var signer = MlDsa44.createDeterministicSigner(ML_A);
    for (final int index : new int[]{-1, 2}) {
      assertEquals(
          "Invalid signer index " + index + " for transaction with 2 required signers.",
          assertThrows(IllegalArgumentException.class, () -> transaction.sign(index, signer)).getMessage()
      );
    }
    assertArrayEquals(before, data);
  }

  private static void assertPositional(final List<Signer> signers,
                                       final byte[] unsigned,
                                       final int messageOffset,
                                       final int messageLength,
                                       final int firstSignature) {
    final byte[] expected = unsigned.clone();
    for (int i = 0; i < signers.size(); ++i) {
      final byte[] signature = signers.get(i).sign(unsigned, messageOffset, messageLength);
      System.arraycopy(signature, 0, expected, firstSignature + (i * Transaction.SIGNATURE_LENGTH), signature.length);
    }
    assertFalse(Arrays.equals(unsigned, expected));

    for (final var each : List.of(signers, signers.stream().map(V2TransactionTests::returningZero).toList())) {
      final byte[] data = unsigned.clone();
      createTransaction(data).signInOrder(each);
      assertArrayEquals(expected, data);

      final byte[] raw = unsigned.clone();
      Transaction.signInOrder(each, raw);
      assertArrayEquals(expected, raw);

      final byte[] placed = unsigned.clone();
      Transaction.signInOrder(each, placed, messageOffset, messageLength, firstSignature);
      assertArrayEquals(expected, placed);
    }
  }

  /// `signer`, but its in-place `sign` returns 0 where a signer returns the end of what it wrote.
  private static Signer returningZero(final Signer signer) {
    return (Signer) Proxy.newProxyInstance(
        Signer.class.getClassLoader(), new Class<?>[]{Signer.class}, (_, method, args) -> {
          final Object result = method.invoke(signer, args);
          return method.getReturnType() == int.class ? (Object) 0 : result;
        }
    );
  }

  /// Each signature is the signer's over the message, placed by the format's arithmetic: legacy
  /// slots follow the one-byte count, v1 slots follow the message. A signer's return value does
  /// not move the next signature.
  @Test
  void positionalSigningOfLegacyAndV1TransactionsPutsEachSignatureInItsSlot() {
    for (final int numSigners : new int[]{2, 3}) {
      final var signers = new ArrayList<Signer>();
      for (int i = 1; i <= numSigners; ++i) {
        signers.add(signer(i));
      }
      final var ix = signedBy(signers.subList(1, numSigners));

      final byte[] legacy = Transaction.createTx(signers.getFirst().publicKey(), ix).serialized();
      assertEquals(numSigners, legacy[0]);
      final int messageOffset = 1 + (numSigners * Transaction.SIGNATURE_LENGTH);
      assertPositional(signers, legacy, messageOffset, legacy.length - messageOffset, 1);

      final byte[] v1 = TxBuilder.createBuilder().feePayer(signers.getFirst().publicKey()).addInstruction(ix).createTransaction().serialized();
      assertEquals(numSigners, v1[1]);
      final int signaturesOffset = v1.length - (numSigners * Transaction.SIGNATURE_LENGTH);
      assertPositional(signers, v1, 0, signaturesOffset, signaturesOffset);
    }
  }

  /// The caller says where the first signature goes; each next one is written past the scheme,
  /// bump and public key of its signer's entry.
  @Test
  void positionalSigningAtAnOffsetPutsEachV2SignatureInItsEntry() {
    for (final var landed : LANDED) {
      final int firstSignature = landed.messageEnd() + (landed.schemes().charAt(0) == 'E' ? 1 : 1_314);
      for (final var each : List.of(landed.signers(), landed.signers().stream().map(V2TransactionTests::returningZero).toList())) {
        final byte[] data = landed.unsigned();
        Transaction.signInOrder(each, data, 0, landed.messageEnd(), firstSignature);
        assertArrayEquals(landed.vector(), data, landed.name());
      }
    }
  }

  /// Two Ed25519 signers sign `msgLen` bytes of `template` from `msgOffset`, the first at offset
  /// 44 and the second `step` bytes on.
  private static void assertStep(final int step, final byte[] template, final int msgOffset, final int msgLen) {
    final byte[] out = template.clone();
    final byte[] message = Arrays.copyOfRange(out, msgOffset, msgOffset + msgLen);
    Transaction.signInOrder(List.of(ED_A_SIGNER, ED_B_SIGNER), out, msgOffset, msgLen, 44);
    assertArrayEquals(ED_A_SIGNER.sign(message), Arrays.copyOfRange(out, 44, 108));
    assertArrayEquals(ED_B_SIGNER.sign(message), Arrays.copyOfRange(out, 44 + step, 108 + step));
  }

  /// Only a span that is exactly the v2 message the buffer begins with is signed into entries.
  /// Any other span is signed into 64-byte slots, whatever its first byte is.
  @Test
  void onlyTheV2MessageTheBufferBeginsWithIsSignedIntoEntries() {
    // The shortest v2 message, 42 bytes with two signers, no account and no instruction, and room
    // for two entries.
    final byte[] v2 = new byte[44 + 65 + 65];
    v2[0] = (byte) 0x82;
    v2[1] = 2;
    assertStep(65, v2, 0, 42);
    assertStep(64, v2, 0, 43);
    assertStep(64, v2, 0, 41);
    assertStep(64, v2, 1, 42);
    assertStep(64, v2, v2.length, 0);

    // 0x82 0x00 is the two-byte spelling of a legacy signature count, not a v2 transaction.
    final byte[] legacyCount = v2.clone();
    legacyCount[1] = 0;
    assertStep(64, legacyCount, 0, 42);

    final byte[] notAMessage = new byte[v2.length];
    Arrays.fill(notAMessage, 0, 43, (byte) 0x82);
    assertStep(64, notAMessage, 0, 9);
    assertStep(64, notAMessage, 0, 42);
    assertStep(64, notAMessage, 0, 43);
  }

  private static void assertMalformed(final byte[] data, final String expectedId, final String expected) {
    final byte[] original = data.clone();
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(expectedId, skeleton.id());
    assertEquals(expectedId, Jex.encode(Transaction.getId(data)));
    assertEquals(expected, assertThrows(IllegalStateException.class, skeleton::createTransaction).getMessage());
    assertRefused(expected, () -> Transaction.sign(ED_A_SIGNER, data));
    assertRefused(expected, () -> Transaction.signInOrder(Collections.nCopies(skeleton.numSignatures(), ED_A_SIGNER), data));
    assertArrayEquals(original, data);
  }

  @Test
  void malformedTypedSignaturesAreRefusedButKeepTheirId() {
    assertMalformed(
        edgenet("s4_no_entries"),
        TransactionSkeleton.deserializeSkeleton(edgenet("s2_mldsa_full_entry_zero_signature")).id(),
        "A v2 transaction of 132 bytes ends before the typed signature of signer 0."
    );

    final var t1 = landed("t1_ed25519");
    final byte[] unknownScheme = t1.vector();
    assertEquals(0, unknownScheme[164]);
    unknownScheme[164] = 0x02;
    assertMalformed(unknownScheme, t1.id(), "The typed signature of signer 0 has unknown scheme 0x02.");

    final var t4 = landed("t4_mldsa_then_ed25519");
    final byte[] vector = t4.vector();
    assertEquals(3_963, vector.length);
    assertMalformed(
        Arrays.copyOf(vector, 3_962), t4.id(),
        "The typed signatures of a v2 transaction of 3962 bytes end at offset 3963."
    );
    assertMalformed(
        Arrays.copyOf(vector, 3_964), t4.id(),
        "The typed signatures of a v2 transaction of 3964 bytes end at offset 3963."
    );
  }
}
