package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.lookup.AddressLookupTable;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.programs.Discriminator;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static software.sava.core.accounts.PublicKey.PUBLIC_KEY_LENGTH;
import static software.sava.core.encoding.CompactU16Encoding.*;
import static software.sava.core.tx.BaseTransactionSkeleton.LEGACY_INVOKED_INDEXES;
import static software.sava.core.tx.BaseTransactionSkeleton.NO_TABLES;
import static software.sava.core.tx.Transaction.SIGNATURE_LENGTH;
import static software.sava.core.tx.TxBuilderImpl.V1_VERSION_BYTE;
import static software.sava.core.tx.V2TransactionSkeleton.V2_VERSION_BYTE;

public interface TransactionSkeleton {

  /// Parses a serialized legacy, v0, SIMD-0385 v1 or SIMD-0759 v2 transaction into a read-only view
  /// that retains `data` without copying it.
  ///
  /// Parsing is not full validation. Legacy deserialization reads each instruction's account-count
  /// and data-length prefixes eagerly, so a missing prefix throws here, but the final payload is
  /// skipped without checking its end. A versioned message records which included accounts its
  /// instructions invoke even when its lookup-table section is empty or absent; see
  /// [#parseAccounts(List, List)].
  ///
  /// @throws RuntimeException if parsing runs past the end of `data`, or a v1 header or config mask
  ///                          is inconsistent; the exception type is not guaranteed
  static TransactionSkeleton deserializeSkeleton(final byte[] data) {
    // 0x81 0x00 and 0x82 0x00 are a legacy signature count of one or two, written in two bytes.
    if ((data[0] == V1_VERSION_BYTE || data[0] == V2_VERSION_BYTE) && data[1] != 0) {
      return V1TransactionSkeleton.deserialize(data);
    }
    int o = 0;
    final int serializedSignatureCount = decode(data, o);
    o += getByteLen(data, o);
    o += (serializedSignatureCount * SIGNATURE_LENGTH);
    final int messageOffset = o;

    int version = data[o++] & 0xFF;
    final int numRequiredSignatures;
    if (signedByte(version)) {
      // the three message header counts are u8 on the wire like the version byte above;
      // read as signed bytes, a value past 0x7F is a negative count that inflates the
      // signer loops in TransactionSkeletonImpl instead of being rejected as malformed
      numRequiredSignatures = data[o++] & 0xFF;
      version &= 0x7F;
    } else {
      numRequiredSignatures = version;
      version = BaseTransaction.VERSIONED_BIT_MASK;
    }
    final int numReadonlySignedAccounts = data[o++] & 0xFF;
    final int numReadonlyUnsignedAccounts = data[o++] & 0xFF;

    final int numIncludedAccounts = decode(data, o);
    o += getByteLen(data, o);
    final int accountsOffset = o;
    o += numIncludedAccounts << 5;

    final int recentBlockHashIndex = o;
    o += Transaction.BLOCK_HASH_LENGTH;

    final int numInstructions = decode(data, o);
    o += getByteLen(data, o);
    final int instructionsOffset = o;

    if (version >= 0) {
      final int[] invokedIndexes = new int[numInstructions];
      for (int i = 0, numAccounts, len; i < numInstructions; ++i) {
        invokedIndexes[i] = data[o++] & 0xFF;

        numAccounts = decode(data, o);
        o += getByteLen(data, o);
        o += numAccounts;

        len = decode(data, o);
        o += getByteLen(data, o);
        o += len;
      }
      // Versioned account parsing uses binary search to identify invoked read-only accounts.
      Arrays.sort(invokedIndexes);
      if (o < data.length) {
        final int numLookupTables = decode(data, o);
        ++o;
        final int lookupTablesOffset = o;
        if (numLookupTables > 0) {
          final PublicKey[] lookupTableAccounts = new PublicKey[numLookupTables];
          int numAccounts = numIncludedAccounts;
          for (int t = 0, numWriteIndexes, numReadIndexes; t < numLookupTables; ++t) {
            lookupTableAccounts[t] = PublicKey.readPubKey(data, o);
            o += PUBLIC_KEY_LENGTH;

            numWriteIndexes = decode(data, o);
            o += getByteLen(data, o);
            o += numWriteIndexes;
            numAccounts += numWriteIndexes;

            numReadIndexes = decode(data, o);
            o += getByteLen(data, o);
            o += numReadIndexes;
            numAccounts += numReadIndexes;
          }
          return new TransactionSkeletonImpl(
              data,
              version,
              messageOffset,
              serializedSignatureCount,
              numRequiredSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
              numIncludedAccounts, accountsOffset,
              recentBlockHashIndex,
              numInstructions, instructionsOffset, invokedIndexes,
              lookupTablesOffset, lookupTableAccounts,
              numAccounts
          );
        } else {
          return new TransactionSkeletonImpl(
              data,
              version,
              messageOffset,
              serializedSignatureCount,
              numRequiredSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
              numIncludedAccounts, accountsOffset,
              recentBlockHashIndex,
              numInstructions, instructionsOffset, invokedIndexes,
              lookupTablesOffset, NO_TABLES,
              numIncludedAccounts
          );
        }
      } else {
        return new TransactionSkeletonImpl(
            data,
            version,
            messageOffset,
            serializedSignatureCount,
            numRequiredSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
            numIncludedAccounts, accountsOffset,
            recentBlockHashIndex,
            numInstructions, instructionsOffset, invokedIndexes,
            data.length, NO_TABLES,
            numIncludedAccounts
        );
      }
    } else {
      for (int i = 0, numAccounts, len; i < numInstructions; ++i) {
        ++o; // raw u8 program index

        numAccounts = decode(data, o);
        o += getByteLen(data, o);
        o += numAccounts;

        len = decode(data, o);
        o += getByteLen(data, o);
        o += len;
      }
      return new TransactionSkeletonImpl(
          data,
          version,
          messageOffset,
          serializedSignatureCount,
          numRequiredSignatures, numReadonlySignedAccounts, numReadonlyUnsignedAccounts,
          numIncludedAccounts, accountsOffset,
          recentBlockHashIndex,
          numInstructions, instructionsOffset, LEGACY_INVOKED_INDEXES,
          -1, NO_TABLES,
          numIncludedAccounts
      );
    }
  }

  byte[] data();

  int numSignatures();

  default int numSigners() {
    return numSignatures();
  }

  /// Returns the transaction's id: the fee payer's signature in Base58, or for a v2 transaction the
  /// BLAKE3 hash of `solana-tx-message-v1` and its message, in 64 lowercase hex characters.
  ///
  /// @throws IllegalStateException if a v1 message does not end where its signatures begin, or a
  ///                               v2 transaction ends before its message does
  String id();

  /// Returns where the signature of the required signer at zero-based `signerIndex` goes in
  /// [#data()], and the message bytes that signer signs.
  ///
  /// @throws IllegalArgumentException if `signerIndex` is negative or not less than
  ///                                  [#numSignatures()]
  /// @throws IllegalStateException    if [#data()] does not hold its signatures where its message
  ///                                  places them, in the form a signer can write
  SignatureSlot signatureSlot(final int signerIndex);

  int version();

  boolean isVersioned();

  boolean isLegacy();

  int numReadonlySignedAccounts();

  int numReadonlyUnsignedAccounts();

  int recentBlockHashIndex();

  byte[] blockHash();

  String base58BlockHash();

  int numInstructions();

  int instructionsOffset();

  int numIncludedAccounts();

  int numAccounts();

  default int numIndexedAccounts() {
    return numAccounts() - numIncludedAccounts();
  }

  PublicKey[] lookupTableAccounts();

  /// Returns the priority fee in lamports, or 0 if the transaction sets none.
  ///
  /// A v1 transaction returns its priority fee ConfigValue. A legacy or v0 transaction converts its
  /// SetComputeUnitPrice price with [TxBuilder#computeUnitPriceToPriorityFeeLamports(long, int)]
  /// against the requested compute unit limit. Without a SetComputeUnitLimit instruction, or with a
  /// limit of 0, the limit is estimated from the runtime's per-instruction defaults: 3,000 units
  /// per builtin program instruction (SIMD-0170) and 200,000 per other instruction.
  ///
  /// The default implementation reparses [#data()] on every call; override it.
  default long priorityFeeLamports() {
    return TransactionSkeleton.deserializeSkeleton(data()).priorityFeeLamports();
  }

  /// Returns the requested compute unit limit, or 0 if the transaction sets none.
  ///
  /// A v1 transaction that sets no limit is budgeted 0 units, not the runtime default, and cannot
  /// execute a single metered instruction.
  ///
  /// The default implementation reparses [#data()] on every call; override it.
  default int computeUnitLimit() {
    return TransactionSkeleton.deserializeSkeleton(data()).computeUnitLimit();
  }

  /// Returns the requested loaded accounts data size limit in bytes, or 0 if the transaction sets
  /// none.
  ///
  /// Per SIMD-0385 a v1 transaction that sets no limit is limited to 0 bytes, not the 64MiB legacy
  /// default.
  ///
  /// The default implementation reparses [#data()] on every call; override it.
  default int accountDataSizeLimit() {
    return TransactionSkeleton.deserializeSkeleton(data()).accountDataSizeLimit();
  }

  /// Returns the heap size in bytes this transaction *requests*, or 0 if it requests none, in which
  /// case the runtime applies its 32KiB minimum.
  ///
  /// Reporting 0 rather than the effective 32KiB lets [#prototypeTransaction()] rebuild exactly the
  /// ConfigValues its source carried.
  ///
  /// The default implementation reparses [#data()] on every call; override it.
  default int heapSize() {
    return TransactionSkeleton.deserializeSkeleton(data()).heapSize();
  }

  AccountMeta[] parseAccounts();

  AccountMeta[] parseAccounts(final Map<PublicKey, AddressLookupTable> lookupTables);

  default AccountMeta[] parseAccounts(final Stream<AddressLookupTable> lookupTables) {
    final var lookupTableMap = lookupTables.collect(Collectors
        .toUnmodifiableMap(AddressLookupTable::address, Function.identity()));
    return parseAccounts(lookupTableMap);
  }

  /// Parses the included accounts and appends the given table-loaded accounts, writable first;
  /// together the lists must number [#numIndexedAccounts()].
  ///
  /// For a versioned message, included read-only non-signers that an instruction invokes as its
  /// program are marked [AccountMeta#invoked()], which [#parseAccounts()] never does. A legacy
  /// message loads no accounts: pass empty lists to get the [#parseAccounts()] flags. Instruction
  /// views mark their programs invoked in every format.
  AccountMeta[] parseAccounts(final List<PublicKey> writableLoaded, final List<PublicKey> readonlyLoaded);

  /// The first included address, which every valid message has sign as its fee payer.
  ///
  /// Odd bytes are read permissively, but a header that names no fee payer has no faithful
  /// reading: one declaring zero required signatures, or more signers than the message includes
  /// addresses for, is refused rather than read past the address array, where the blockhash
  /// would pass for the fee payer. Every account parser that resolves the fee payer refuses the
  /// same headers.
  ///
  /// @throws IllegalStateException if the header declares no required signatures, or more than
  ///                               the message includes addresses for
  PublicKey feePayer();

  AccountMeta[] parseSignerAccounts();

  PublicKey[] parseSignerPublicKeys();

  AccountMeta[] parseNonSignerAccounts();

  PublicKey[] parseNonSignerPublicKeys();

  AccountMeta[] parseAccounts(final AddressLookupTable lookupTable);

  PublicKey[] parseProgramAccounts();

  int serializedInstructionsLength();

  /// Parses each instruction, resolving its account indexes against `accounts`.
  ///
  /// An index the transaction declares (below [#numAccounts()], which counts included and
  /// table-loaded accounts) that `accounts` does not resolve, because the array is shorter or
  /// holds `null` there, yields a `null` element in that instruction's accounts. From this
  /// interface's own account parsers that happens only for a v0 message parsed without its lookup
  /// tables; a caller-truncated array can cause it in any format. A longer array does not make an
  /// undeclared index valid.
  ///
  /// @throws IndexOutOfBoundsException if an instruction references an account index the
  ///                                   transaction does not declare, or a program index outside
  ///                                   its included accounts
  Instruction[] parseInstructions(final AccountMeta[] accounts);

  default Instruction[] parseLegacyInstructions() {
    return parseInstructions(parseAccounts());
  }

  /// Parses each instruction with its program but an empty account list.
  Instruction[] parseInstructionsWithoutAccounts();

  /// Offsets refer to [#data()]. Account indexes are neither resolved nor checked against the
  /// transaction's accounts.
  CompiledInstruction[] parseCompiledInstructions();

  /// Parses instructions against the included accounts only, so instruction accounts a v0
  /// transaction loads from a lookup table are `null`. Legacy and v1 transactions resolve every
  /// account.
  Instruction[] parseInstructionsWithoutTableAccounts();

  /// Parses the instructions whose data starts with `discriminator`, resolving accounts like
  /// [#parseInstructions(AccountMeta\[\])].
  ///
  /// @throws IndexOutOfBoundsException if a matched instruction references an account index the
  ///                                   transaction does not declare, or any instruction's program
  ///                                   index is outside the included accounts
  Instruction[] filterInstructions(final AccountMeta[] accounts, final Discriminator discriminator);

  default Instruction[] filterInstructionsWithoutTableAccounts(final Discriminator discriminator) {
    return filterInstructions(parseAccounts(), discriminator);
  }

  Instruction[] filterInstructionsWithoutAccounts(final Discriminator discriminator);

  /// Creates a mutable transaction after parsing instructions against `accounts`; it shares
  /// [#data()] like [#createTransaction()], and wrapping a v0 message is deprecated as it is
  /// there.
  ///
  /// @throws IllegalStateException as [#createTransaction()] does
  Transaction createTransaction(final AccountMeta[] accounts);

  /// Creates a mutable transaction after parsing its included accounts and instructions. Its
  /// [Transaction#serialized()] bytes are this skeleton's [#data()] array, shared rather than
  /// copied, so in-place changes such as signing or setting the block hash write into it.
  ///
  /// Wrapping a v0 message is deprecated, here and in [#createTransaction(AccountMeta\[\])]:
  /// sava will stop holding v0 messages as mutable transactions, and both overloads will then
  /// throw [IllegalStateException] for one. Build v1 from it with
  /// [#prototypeTransaction(Instruction\[\])], or sign its bytes as they are with the static
  /// signing methods of [Transaction].
  ///
  /// @throws IllegalStateException if the serialized signature-slot count does not match the
  ///                               message header's required-signature count, its prefix is
  ///                               not representable by a mutable transaction, or the typed
  ///                               signatures of a v2 transaction have an unknown scheme or do
  ///                               not follow its message to the end of [#data()]
  default Transaction createTransaction() {
    final var accounts = parseAccounts();
    return createTransaction(accounts);
  }

  /// Creates a [TxBuilder] from this transaction's fee payer, instructions and compute budget
  /// values, as [#prototypeTransaction(Instruction\[\])] does. A transaction that loads accounts
  /// from lookup tables must resolve them first, with
  /// `prototypeTransaction(parseInstructions(parseAccounts(lookupTables)))`.
  ///
  /// @throws IllegalStateException if this transaction loads accounts from address lookup tables,
  ///                               or as [#prototypeTransaction(Instruction\[\])] does
  default TxBuilder prototypeTransaction() {
    if (numIndexedAccounts() > 0) {
      throw new IllegalStateException(
          "Accounts indexed into address lookup tables must be resolved, use prototypeTransaction(parseInstructions(parseAccounts(lookupTables))) instead."
      );
    }
    return prototypeTransaction(this.parseInstructionsWithoutTableAccounts());
  }

  /// Creates a v1 [TxBuilder] from this transaction's fee payer and compute budget values and the
  /// given instructions. From a v2 transaction it creates a v2 builder that also holds each typed
  /// signer's key from its signature entry.
  ///
  /// ComputeBudgetProgram instructions in `instructions` are dropped, since per SIMD-0385 the v1
  /// runtime treats them as no-ops that still cost compute units; the ConfigValues come from this
  /// transaction's values, never from the given instructions.
  ///
  /// From a legacy or v0 source, a compute unit or accounts data size limit that is not set (reads
  /// 0) is not carried over, so the builder keeps its runtime-maximum default rather than a 0
  /// budget, which also reserves that ConfigValue for in-place updates. A v1 source carries every
  /// value verbatim, 0 included. A legacy or v0 priority fee may rest on an estimated limit (see
  /// [#priorityFeeLamports()]); re-price the built transaction with
  /// [Transaction#setPriorityFeeLamports(long)] after simulating it.
  ///
  /// @throws IllegalStateException if the typed signatures that follow a v2 message have an unknown
  ///                               scheme or do not end with [#data()]
  default TxBuilder prototypeTransaction(final Instruction[] instructions) {
    final var builder = new TxBuilderImpl()
        .feePayer(feePayer())
        .addInstructions(TxBuilderImpl.withoutComputeBudgetInstructions(instructions))
        .priorityFeeLamports(priorityFeeLamports())
        .heapSize(heapSize());
    final int computeUnitLimit = computeUnitLimit();
    if (computeUnitLimit != 0) {
      builder.computeUnitLimit(computeUnitLimit);
    }
    final int accountDataSizeLimit = accountDataSizeLimit();
    if (accountDataSizeLimit != 0) {
      builder.accountDataSizeLimit(accountDataSizeLimit);
    }
    return builder;
  }
}
