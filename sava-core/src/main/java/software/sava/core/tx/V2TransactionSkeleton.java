package software.sava.core.tx;

import org.bouncycastle.crypto.digests.Blake3Digest;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.Jex;

import java.util.List;
import java.util.function.Function;

import static java.nio.charset.StandardCharsets.US_ASCII;

// SIMD-0759 Transaction V2 format skeleton: the v1 message under its own version byte, followed by
// typed signatures where v1 has 64-byte signatures.
final class V2TransactionSkeleton extends V1TransactionSkeleton {

  static final byte V2_VERSION_BYTE = (byte) 130;
  private static final byte[] TRANSACTION_ID_DOMAIN = "solana-tx-message-v1".getBytes(US_ASCII);

  // As V1Transaction#isV1. A lone 0x82 is left to the legacy paths, which refuse it.
  static boolean isV2(final byte[] txData) {
    return txData.length > 1 && txData[0] == V2_VERSION_BYTE && txData[1] != 0;
  }

  /// @throws IllegalArgumentException if `txData` is a v2 transaction
  static void requireNotV2(final byte[] txData) {
    if (isV2(txData)) {
      throw new IllegalArgumentException(
          "A v2 transaction has no Base58 id; Transaction.getId gives its 32-byte id."
      );
    }
  }

  /// Returns the 32-byte id of the v2 transaction in `txData`.
  ///
  /// @throws IllegalArgumentException if `txData` ends before its message does
  static byte[] id(final byte[] txData) {
    return id(txData, requireMessageEnd(txData));
  }

  // -1 if `txData` is shorter than a message's fixed header, which messageEnd reads unchecked.
  static int findMessageEnd(final byte[] txData) {
    return txData.length < V1_ACCOUNTS_OFFSET ? -1 : messageEnd(txData);
  }

  /// Returns where the message of the unparsed v2 transaction in `txData` ends.
  ///
  /// @throws IllegalArgumentException if `txData` ends before its message does
  static int requireMessageEnd(final byte[] txData) {
    final int messageEnd = findMessageEnd(txData);
    if (Integer.compareUnsigned(messageEnd, txData.length) > 0) {
      throw new IllegalArgumentException(String.format(
          "A v2 transaction of %d bytes ends before its message does.", txData.length
      ));
    }
    return messageEnd;
  }

  /// Returns the offset of each of `numSignatures` typed signature entries, which follow one another
  /// from `messageEnd` to the end of `data`.
  ///
  /// @throws RuntimeException from `refusal` if an entry lies past the end of `data`, has an
  ///                          unknown scheme, or the last entry does not end with `data`
  static int[] signatureEntries(final byte[] data,
                                final int messageEnd,
                                final int numSignatures,
                                final Function<String, RuntimeException> refusal) {
    final int[] entries = new int[numSignatures];
    int entry = messageEnd;
    for (int i = 0; i < numSignatures; ++i) {
      if (entry >= data.length) {
        throw refusal.apply(String.format(
            "A v2 transaction of %d bytes ends before the typed signature of signer %d.", data.length, i
        ));
      }
      final var scheme = SignatureScheme.fromId(data[entry]);
      if (scheme == null) {
        throw refusal.apply(String.format(
            "The typed signature of signer %d has unknown scheme 0x%02x.", i, data[entry] & 0xFF
        ));
      }
      entries[i] = entry;
      entry += scheme.entryLength();
    }
    if (entry != data.length) {
      throw refusal.apply(String.format(
          "The typed signatures of a v2 transaction of %d bytes end at offset %d.", data.length, entry
      ));
    }
    return entries;
  }

  static SignatureSlot signatureSlot(final byte[] data, final int messageEnd, final int entry) {
    final var scheme = SignatureScheme.fromId(data[entry]);
    return new SignatureSlot(0, messageEnd, entry + scheme.signatureOffset(), scheme.signatureLength());
  }

  // A v2 builder that gives each typed signer in `entries` the key its entry holds, viewed in `data`.
  static V2TxBuilder prototypeBuilder(final byte[] data, final int[] entries) {
    final var builder = new V2TxBuilder();
    for (int s = 0; s < entries.length; ++s) {
      final int entry = entries[s];
      final var scheme = SignatureScheme.fromId(data[entry]);
      if (scheme != SignatureScheme.ED25519) {
        final var address = PublicKey.readPubKey(data, V1_ACCOUNTS_OFFSET + (s << 5));
        builder.signerKey(SignerKey.view(scheme, address, data, entry));
      }
    }
    return builder;
  }

  static byte[] id(final byte[] txData, final int messageEnd) {
    final var blake3 = new Blake3Digest(256);
    blake3.update(TRANSACTION_ID_DOMAIN, 0, TRANSACTION_ID_DOMAIN.length);
    blake3.update(txData, 0, messageEnd);
    final byte[] id = new byte[32];
    blake3.doFinal(id, 0);
    return id;
  }

  V2TransactionSkeleton(final byte[] data,
                        final int numSignatures,
                        final int numReadonlySignedAccounts,
                        final int numReadonlyUnsignedAccounts,
                        final int numIncludedAccounts,
                        final int numInstructions,
                        final int instructionsOffset,
                        final int messageEnd,
                        final int[] invokedIndexes) {
    super(
        data,
        2,
        numSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
        numIncludedAccounts,
        numInstructions, instructionsOffset, messageEnd, invokedIndexes
    );
  }

  @Override
  public String id() {
    if (messageEnd > data.length) {
      throw new IllegalStateException(String.format(
          "A v2 transaction of %d bytes ends before its message does.", data.length
      ));
    }
    return Jex.encode(id(data, messageEnd));
  }

  @Override
  public SignatureSlot signatureSlot(final int signerIndex) {
    requireSignerIndex(signerIndex);
    final int[] entries = signatureEntries(data, messageEnd, numSignatures, IllegalStateException::new);
    return signatureSlot(data, messageEnd, entries[signerIndex]);
  }

  // A message with no entries after it prototypes, as a v1 message with no signatures does.
  @Override
  TxBuilder createBuilder() {
    return messageEnd == data.length
        ? new V2TxBuilder()
        : prototypeBuilder(data, signatureEntries(data, messageEnd, numSignatures, IllegalStateException::new));
  }

  @Override
  Transaction createTransaction(final List<Instruction> instructions) {
    return new V2Transaction(
        AccountMeta.createFeePayer(feePayer()),
        instructions,
        data,
        messageEnd,
        signatureEntries(data, messageEnd, numSignatures, IllegalStateException::new)
    );
  }
}
