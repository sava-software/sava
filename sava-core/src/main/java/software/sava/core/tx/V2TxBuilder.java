package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// SIMD-0759 v2: v1's message under its own version byte, then one typed signature entry per
// required signer, written at full length so that signing only fills in signature bytes.
final class V2TxBuilder extends TxBuilderImpl {

  // The typed signers' keys by address, made when the first one is declared.
  private Map<PublicKey, SignerKey> keys;

  @Override
  public TxBuilder signerKey(final SignerKey key) {
    if (key.scheme() != SignatureScheme.ED25519) {
      if (keys == null) {
        keys = new HashMap<>();
      }
      keys.put(key.address(), key);
    }
    return this;
  }

  @Override
  byte versionByte() {
    return V2TransactionSkeleton.V2_VERSION_BYTE;
  }

  @Override
  int maxSerializedLength() {
    return MAX_SERIALIZED_LENGTH_V2;
  }

  @Override
  Transaction writeTransaction(final AccountMeta feePayer,
                               final AccountMeta[] sortedAccounts,
                               final int numRequiredSignatures,
                               final int numReadonlySignedAccounts,
                               final int numReadonlyUnsignedAccounts,
                               final int instructionPayloadLength) {
    final int ed25519EntryLength = SignatureScheme.ED25519.entryLength();
    int signaturesLength = numRequiredSignatures * ed25519EntryLength;
    SignerKey[] signerKeys = null;
    if (keys != null) {
      signerKeys = new SignerKey[numRequiredSignatures];
      for (int s = 0; s < numRequiredSignatures; ++s) {
        final var key = keys.get(sortedAccounts[s].publicKey());
        if (key != null) {
          signerKeys[s] = key;
          signaturesLength += key.scheme().entryLength() - ed25519EntryLength;
        }
      }
    }

    final byte[] out = serialize(
        sortedAccounts, numRequiredSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
        instructionPayloadLength, signaturesLength
    );

    // An Ed25519 entry is all zeros until it is signed.
    final int messageEnd = out.length - signaturesLength;
    final int[] entries = new int[numRequiredSignatures];
    for (int s = 0, entry = messageEnd; s < numRequiredSignatures; ++s) {
      entries[s] = entry;
      final var key = signerKeys == null ? null : signerKeys[s];
      entry += key == null ? ed25519EntryLength : key.write(out, entry);
    }
    return new V2Transaction(feePayer, List.copyOf(instructions), out, messageEnd, entries);
  }
}
