package software.sava.core.tx;

import software.sava.core.accounts.Signer;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.Base58;

import java.util.*;

import static software.sava.core.accounts.PublicKey.PUBLIC_KEY_LENGTH;
import static software.sava.core.encoding.CompactU16Encoding.signedByte;

abstract class BaseTransaction implements Transaction {

  static final byte VERSIONED_BIT_MASK = (byte) (1 << 7);

  // Version neutral, so it lives here rather than beside the v1-only limits on TxBuilderImpl:
  // SIMD-0385 imposes it on the v1 format directly, and legacy/v0 transactions are bound at
  // execution by the same 64-instruction trace limit. Package-private because no caller needs the
  // number — Transaction#exceedsInstructionLimit is the published way to ask.
  static final int MAX_INSTRUCTIONS = 64;

  protected final AccountMeta feePayer;
  protected final List<Instruction> instructions;
  protected final byte[] data;

  protected BaseTransaction(final AccountMeta feePayer, final List<Instruction> instructions, final byte[] data) {
    this.feePayer = feePayer;
    this.instructions = instructions;
    this.data = data;
  }

  /// Returns the byte offset of the fee payer signature, or -1 if no signer is declared or that
  /// slot is still all zeros.
  ///
  /// The bytes are untrusted (reachable from [Transaction#getBase58Id(byte\[\])]), so a v1
  /// offset comes from [V1TransactionSkeleton#requireSignatureBlockOffset(byte\[\])] rather than
  /// the length.
  ///
  /// @throws IllegalArgumentException if a legacy/v0 buffer declares a signer but cannot hold one
  ///                                  signature, or a v1 buffer cannot hold every declared
  ///                                  signature or its message does not end where they begin, or
  ///                                  the buffer is a v2 transaction
  static int feePayerSignatureOffset(final byte[] signedTransaction) {
    final int numSigners;
    final int signaturesOffset;
    if (V1Transaction.isV1(signedTransaction)) {
      numSigners = signedTransaction[1] & 0xFF;
      signaturesOffset = V1TransactionSkeleton.requireSignatureBlockOffset(signedTransaction);
    } else {
      V2TransactionSkeleton.requireNotV2(signedTransaction);
      numSigners = signedTransaction[0];
      signaturesOffset = 1;
      if (numSigners != 0 && signedTransaction.length < 1 + SIGNATURE_LENGTH) {
        throw new IllegalArgumentException(String.format(
            "A transaction of %d bytes cannot hold a signature.", signedTransaction.length
        ));
      }
    }
    if (numSigners != 0) {
      for (int i = signaturesOffset, to = signaturesOffset + SIGNATURE_LENGTH; i < to; ++i) {
        if (signedTransaction[i] != 0) {
          return signaturesOffset;
        }
      }
    }
    return -1;
  }

  static int signedIdOffset(final byte[] signedTransaction) {
    final int offset = feePayerSignatureOffset(signedTransaction);
    if (offset < 0) {
      throw new IllegalStateException("Transaction has not been signed by the fee payer yet.");
    }
    return offset;
  }

  // Returns the byte offset of the recent block hash within the serialized data.
  protected abstract int recentBlockHashIndex();

  // Returns the byte offset of the first account (the fee payer) within the serialized data.
  protected abstract int accountsOffset();

  // Returns the byte offset of the serialized message within the data.
  protected abstract int messageOffset();

  // Returns the byte length of the serialized message.
  protected abstract int messageLength();

  // Returns the byte offset of the signature for the given signer index.
  protected abstract int signatureOffset(final int signerIndex);

  protected SignatureScheme signatureScheme(final int signerIndex) {
    return SignatureScheme.ED25519;
  }

  // Writes the signature count for formats which serialize it before the signatures (legacy/v0).
  protected abstract void recordNumSignatures(final int numSignatures);

  // Creates a new transaction of the same format with the given instructions.
  protected abstract Transaction createTransaction(final List<Instruction> instructions);

  @Override
  public final AccountMeta feePayer() {
    return feePayer;
  }

  @Override
  public final List<Instruction> instructions() {
    return instructions;
  }

  @Override
  public final int numInstructions() {
    return instructions.size();
  }

  @Override
  public final byte[] serialized() {
    return data;
  }

  @Override
  public final int size() {
    return data.length;
  }

  @Override
  public final void setRecentBlockHash(final byte[] recentBlockHash) {
    if (recentBlockHash == null || recentBlockHash.length != Transaction.BLOCK_HASH_LENGTH) {
      throw new IllegalArgumentException("32 byte recent blockHash is required");
    }
    System.arraycopy(recentBlockHash, 0, this.data, recentBlockHashIndex(), Transaction.BLOCK_HASH_LENGTH);
  }

  @Override
  public final void setRecentBlockHash(final String recentBlockHash) {
    setRecentBlockHash(Base58.decode(recentBlockHash));
  }

  @Override
  public final byte[] recentBlockHash() {
    final int recentBlockHashIndex = recentBlockHashIndex();
    return Arrays.copyOfRange(data, recentBlockHashIndex, recentBlockHashIndex + Transaction.BLOCK_HASH_LENGTH);
  }

  @Override
  public final String getBase58Id() {
    return Transaction.getBase58Id(this.data);
  }

  @Override
  public byte[] getId() {
    return Transaction.getId(this.data);
  }

  @Override
  public SignatureSlot signatureSlot(final int signerIndex) {
    requireSignerIndex(signerIndex);
    return new SignatureSlot(signatureScheme(signerIndex), messageOffset(), messageLength(), signatureOffset(signerIndex));
  }

  final void requireSignerIndex(final int index) {
    final int numSigners = numSigners();
    if (index < 0 || index >= numSigners) {
      throw new IllegalArgumentException(String.format(
          "Invalid signer index %d for transaction with %d required signers.", index, numSigners
      ));
    }
  }

  private int signerIndex(final Signer signer) {
    final int numSigners = numSigners();
    final byte[] pubKey = signer.publicKey().toByteArray();
    for (int from = accountsOffset(), i = 0; i < numSigners; ++i, from += PUBLIC_KEY_LENGTH) {
      if (Arrays.equals(pubKey, 0, PUBLIC_KEY_LENGTH, data, from, from + PUBLIC_KEY_LENGTH)) {
        return i;
      }
    }
    throw new IllegalArgumentException("Failed to find index for signer " + signer.publicKey());
  }

  @Override
  public final void sign(final Signer signer) {
    final int signerIndex = signerIndex(signer);
    recordNumSignatures(numSigners());
    sign(signerIndex, signer);
  }

  @Override
  public void sign(final int index, final Signer signer) {
    requireSignerIndex(index);
    Transaction.sign(signer, this.data, messageOffset(), messageLength(), signatureOffset(index));
  }

  @Override
  public void signInOrder(final SequencedCollection<? extends Signer> signers) {
    final int numSigners = signers.size();
    if (numSigners != this.numSigners()) {
      throw new IllegalArgumentException(String.format("Expected %d signers, only passed %d.", this.numSigners(), numSigners));
    }
    recordNumSignatures(numSigners);
    signInOrder(signers, this.data, messageOffset(), messageLength(), signatureOffset(0));
  }

  @Override
  public void sign(final Collection<? extends Signer> signers) {
    final Signer[] signerArray = signers.toArray(Signer[]::new);
    final int[] signerIndexes = signerIndexes(signerArray);
    recordNumSignatures(signerArray.length);
    int i = 0;
    for (final var signer : signerArray) {
      sign(signerIndexes[i++], signer);
    }
  }

  /// Returns the required-signer index of each of `signers`, which must be exactly the required
  /// signers.
  final int[] signerIndexes(final Signer[] signers) {
    final int passedSigners = signers.length;
    final int numSigners = numSigners();
    if (passedSigners != numSigners) {
      throw new IllegalArgumentException(String.format(
          "Expected %d signers, only passed %d.", numSigners, passedSigners
      ));
    }
    final int[] signerIndexes = new int[passedSigners];
    final boolean[] seenSignerIndexes = new boolean[passedSigners];
    int i = 0;
    for (final var signer : signers) {
      final int signerIndex = signerIndex(signer);
      if (seenSignerIndexes[signerIndex]) {
        throw new IllegalArgumentException("Duplicate signer " + signer.publicKey());
      }
      seenSignerIndexes[signerIndex] = true;
      signerIndexes[i++] = signerIndex;
    }
    return signerIndexes;
  }

  // Legacy, v0 and v1: a signature slot is 64 bytes, whatever a signer returns.
  static void signInOrder(final SequencedCollection<? extends Signer> signers,
                          final byte[] out,
                          final int msgOffset,
                          final int msgLen,
                          int sigOffset) {
    for (final var signer : signers) {
      signer.sign(out, msgOffset, msgLen, sigOffset);
      sigOffset += SIGNATURE_LENGTH;
    }
  }

  static void signInOrder(final SequencedCollection<? extends Signer> signers,
                          final byte[] out,
                          final boolean allowPartial) {
    final int numSigners = signers.size();
    if (V1Transaction.isV1(out)) {
      // A v1 message's signature count is fixed in its header, not implied by the caller's
      // collection. Deriving the boundary from signers.size() would sign the wrong span and, when
      // over-supplied, write signature bytes over the tail of the message, so validate first.
      final int numRequiredSignatures = out[1] & 0xFF;
      // Only the single-signer convenience may fill just the v1 fee payer slot.
      if (!allowPartial && numSigners != numRequiredSignatures) {
        throw new IllegalArgumentException(String.format(
            "Expected %d signers, only passed %d.", numRequiredSignatures, numSigners
        ));
      }
      final int sigOffset = V1TransactionSkeleton.requireSignatureBlockOffset(out);
      signInOrder(signers, out, 0, sigOffset, sigOffset);
    } else if (V2TransactionSkeleton.isV2(out)) {
      V2Transaction.signInOrder(signers, out, allowPartial);
    } else {
      requireSignerCount(out, numSigners);
      final int sigLen = 1 + (numSigners * Transaction.SIGNATURE_LENGTH);
      final int msgLen = out.length - sigLen;
      signInOrder(signers, out, sigLen, msgLen, 1);
    }
  }

  /// Requires an untrusted legacy/v0 payload to declare exactly `numSigners` signatures before it
  /// is signed: the payload, not the caller, decides where the message begins.
  ///
  /// The count appears twice, as the prefix that positions the message and as the header's
  /// `num_required_signatures` (after the version byte, if any), and both must match. Nothing is
  /// written, so a hand-assembled buffer must declare its count as [Transaction#createTx] does;
  /// resizing the signature block or rewriting the count to fit the caller would relocate the
  /// message and sign over the header. The prefix is read as one byte, so counts above 127 are not
  /// supported.
  ///
  /// @throws IllegalArgumentException if `numSigners` disagrees with the payload, if the payload's
  ///                                  two copies of the count disagree, or if it is too short to
  ///                                  hold the signatures and header they imply
  static void requireSignerCount(final byte[] out, final int numSigners) {
    final int numRequiredSignatures = out[0] & 0xFF;
    if (numSigners != numRequiredSignatures) {
      throw new IllegalArgumentException(String.format(
          "Expected %d signers, only passed %d.", numRequiredSignatures, numSigners
      ));
    }
    final int msgOffset = 1 + (numRequiredSignatures << 6);
    if (msgOffset >= out.length) {
      throw new IllegalArgumentException(String.format(
          "A %d byte payload cannot hold %d signatures and a message.", out.length, numRequiredSignatures
      ));
    }
    final int versionByte = out[msgOffset] & 0xFF;
    final int headerOffset = signedByte(versionByte) ? msgOffset + 1 : msgOffset;
    if (headerOffset >= out.length) {
      throw new IllegalArgumentException(String.format(
          "A %d byte payload cannot hold %d signatures and a message header.", out.length, numRequiredSignatures
      ));
    }
    // One read serves both formats: a legacy header offset is the message offset, so this re-reads
    // the very byte the version test just looked at, which is that format's count.
    final int headerSignatures = out[headerOffset] & 0xFF;
    if (headerSignatures != numRequiredSignatures) {
      throw new IllegalArgumentException(String.format(
          "Serialized signature count %d does not match the message header's required signature count %d.",
          numRequiredSignatures, headerSignatures
      ));
    }
  }

  protected final Transaction setBlockHash(final Transaction transaction) {
    if (transaction instanceof BaseTransaction baseTransaction) {
      System.arraycopy(
          this.data, this.recentBlockHashIndex(),
          baseTransaction.data, baseTransaction.recentBlockHashIndex(),
          Transaction.BLOCK_HASH_LENGTH
      );
    } else {
      transaction.setRecentBlockHash(recentBlockHash());
    }
    return transaction;
  }

  @Override
  public final Transaction prependIx(final Instruction ix) {
    final var ixArray = new Instruction[1 + instructions.size()];
    ixArray[0] = ix;
    int i = 1;
    for (final var _ix : instructions) {
      ixArray[i++] = _ix;
    }
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public final Transaction prependInstructions(final Instruction ix1, final Instruction ix2) {
    final var ixArray = new Instruction[2 + instructions.size()];
    ixArray[0] = ix1;
    ixArray[1] = ix2;
    int i = 2;
    for (final var _ix : instructions) {
      ixArray[i++] = _ix;
    }
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public final Transaction prependInstructions(final SequencedCollection<Instruction> instructions) {
    final var ixArray = new Instruction[instructions.size() + this.instructions.size()];
    int i = 0;
    for (final var ix : instructions) {
      ixArray[i++] = ix;
    }
    for (final var ix : this.instructions) {
      ixArray[i++] = ix;
    }
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public final Transaction appendIx(final Instruction ix) {
    final var ixArray = new Instruction[1 + instructions.size()];
    int i = 0;
    for (final var _ix : instructions) {
      ixArray[i++] = _ix;
    }
    ixArray[instructions.size()] = ix;
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public final Transaction appendInstructions(final SequencedCollection<Instruction> instructions) {
    final var ixArray = new Instruction[instructions.size() + this.instructions.size()];
    int i = 0;
    for (final var ix : this.instructions) {
      ixArray[i++] = ix;
    }
    for (final var ix : instructions) {
      ixArray[i++] = ix;
    }
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public final Transaction replaceInstruction(final int index, final Instruction instruction) {
    final var ixArray = instructions.toArray(Instruction[]::new);
    ixArray[index] = instruction;
    return setBlockHash(createTransaction(Arrays.asList(ixArray)));
  }

  @Override
  public int hashCode() {
    return Arrays.hashCode(data);
  }

  @Override
  public String toString() {
    return "Transaction{" +
        " version=" + version() +
        ", id=" + (feePayerSignatureOffset(data) < 0 ? "<unsigned>" : getBase58Id()) +
        ", feePayer=" + feePayer.publicKey().toBase58() +
        ", data=" + Base64.getEncoder().encodeToString(data) +
        '}';
  }
}
