package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.Jex;

import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.SequencedCollection;

import static software.sava.core.accounts.PublicKey.PUBLIC_KEY_LENGTH;
import static software.sava.core.tx.V1TransactionSkeleton.V1_ACCOUNTS_OFFSET;

// SIMD-0759 v2: v1's message, block hash and ConfigValues, with a typed signature entry per signer
// where v1 has a 64-byte signature. Each signer's signature is written into its own entry, which
// keeps its size whether it is signed or not.
final class V2Transaction extends V1Transaction {

  // Where each signer's typed signature entry begins, found when the transaction was created.
  private final int[] entries;

  V2Transaction(final AccountMeta feePayer,
                final List<Instruction> instructions,
                final byte[] data,
                final int messageEnd,
                final int[] entries) {
    super(feePayer, instructions, data, messageEnd);
    this.entries = entries;
  }

  // Whether the span is exactly the v2 message `out` begins with: only such a span is followed by
  // typed entries.
  static boolean isMessage(final byte[] out, final int msgOffset, final int msgLen) {
    return msgOffset == 0
        && V2TransactionSkeleton.isV2(out)
        && V2TransactionSkeleton.findMessageEnd(out) == msgLen;
  }

  // `sigOffset` is the first signer's signature; an entry's scheme, bump and public key precede
  // its signature.
  static void signInOrder(final SequencedCollection<? extends Signer> signers,
                          final byte[] out,
                          final int msgOffset,
                          final int msgLen,
                          int sigOffset) {
    boolean first = true;
    for (final var signer : signers) {
      final var scheme = signer.scheme();
      if (first) {
        first = false;
      } else {
        sigOffset += scheme.signatureOffset();
      }
      signer.sign(out, msgOffset, msgLen, sigOffset);
      sigOffset += scheme.signatureLength();
    }
  }

  static void signInOrder(final SequencedCollection<? extends Signer> signers,
                          final byte[] out,
                          final boolean allowPartial) {
    final int numRequiredSignatures = out[1] & 0xFF;
    final int numSigners = signers.size();
    if (!allowPartial && numSigners != numRequiredSignatures) {
      throw new IllegalArgumentException(String.format(
          "Expected %d signers, only passed %d.", numRequiredSignatures, numSigners
      ));
    }
    final int messageEnd = V2TransactionSkeleton.requireMessageEnd(out);
    final int[] entries = V2TransactionSkeleton.signatureEntries(
        out, messageEnd, numRequiredSignatures, IllegalArgumentException::new
    );
    signInOrder(signers, out, messageEnd, entries);
  }

  // Every scheme is checked before the first signature is written.
  private static void signInOrder(final SequencedCollection<? extends Signer> signers,
                                  final byte[] data,
                                  final int messageEnd,
                                  final int[] entries) {
    int signerIndex = 0;
    for (final var signer : signers) {
      requireScheme(data, entries, signerIndex++, signer);
    }
    signerIndex = 0;
    for (final var signer : signers) {
      sign(data, messageEnd, entries[signerIndex++], signer);
    }
  }

  private static void requireScheme(final byte[] data,
                                    final int[] entries,
                                    final int signerIndex,
                                    final Signer signer) {
    final int entry = entries[signerIndex];
    final var scheme = signer.scheme();
    if ((data[entry] & 0xFF) != scheme.id()) {
      final var entryScheme = SignatureScheme.fromId(data[entry]);
      // A signer in another signer's place may well be declared.
      final boolean undeclared = entryScheme == SignatureScheme.ED25519
          && signer.publicKey().equals(PublicKey.readPubKey(data, V1_ACCOUNTS_OFFSET + (signerIndex * PUBLIC_KEY_LENGTH)));
      throw new IllegalArgumentException(String.format(
          "The typed signature of signer %d is %s, but %s signs with %s.%s",
          signerIndex, entryScheme, signer.publicKey(), scheme, undeclared
              ? " Declare that signer with TxBuilder.signer or TxBuilder.signerKey before creating the transaction."
              : ""
      ));
    }
  }

  private static void sign(final byte[] data, final int messageEnd, final int entry, final Signer signer) {
    signer.sign(data, 0, messageEnd, entry + signer.scheme().signatureOffset());
  }

  @Override
  public void sign(final int index, final Signer signer) {
    requireSignerIndex(index);
    requireScheme(data, entries, index, signer);
    sign(data, messageLength(), entries[index], signer);
  }

  @Override
  public void signInOrder(final SequencedCollection<? extends Signer> signers) {
    final int numSigners = signers.size();
    if (numSigners != entries.length) {
      throw new IllegalArgumentException(String.format("Expected %d signers, only passed %d.", entries.length, numSigners));
    }
    signInOrder(signers, data, messageLength(), entries);
  }

  @Override
  public void sign(final Collection<? extends Signer> signers) {
    final Signer[] signerArray = signers.toArray(Signer[]::new);
    final int[] signerIndexes = signerIndexes(signerArray);
    for (int i = 0; i < signerArray.length; ++i) {
      requireScheme(data, entries, signerIndexes[i], signerArray[i]);
    }
    final int messageEnd = messageLength();
    for (int i = 0; i < signerArray.length; ++i) {
      sign(data, messageEnd, entries[signerIndexes[i]], signerArray[i]);
    }
  }

  @Override
  protected int signatureOffset(final int signerIndex) {
    final int entry = entries[signerIndex];
    return entry + SignatureScheme.fromId(data[entry]).signatureOffset();
  }

  @Override
  protected SignatureScheme signatureScheme(final int signerIndex) {
    return SignatureScheme.fromId(data[entries[signerIndex]]);
  }

  @Override
  public byte[] getId() {
    return V2TransactionSkeleton.id(data, messageLength());
  }

  @Override
  TxBuilder createBuilder() {
    return V2TransactionSkeleton.prototypeBuilder(data, entries);
  }

  @Override
  public boolean exceedsSizeLimit() {
    return size() > TxBuilderImpl.MAX_SERIALIZED_LENGTH_V2;
  }

  @Override
  public String toString() {
    return "Transaction{" +
        " version=" + version() +
        ", id=" + Jex.encode(getId()) +
        ", feePayer=" + feePayer.publicKey().toBase58() +
        ", data=" + Base64.getEncoder().encodeToString(data) +
        '}';
  }
}
