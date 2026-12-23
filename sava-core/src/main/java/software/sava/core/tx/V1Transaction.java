package software.sava.core.tx;

import software.sava.core.accounts.lookup.AddressLookupTable;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.accounts.meta.LookupTableAccountMeta;
import software.sava.core.encoding.ByteUtil;

import java.util.Arrays;
import java.util.List;

import static software.sava.core.tx.TransactionRecord.NO_TABLES;
import static software.sava.core.tx.V1TransactionSkeleton.*;

sealed class V1Transaction extends BaseTransaction permits V2Transaction {

  private final int signaturesOffset;

  V1Transaction(final AccountMeta feePayer,
                final List<Instruction> instructions,
                final byte[] data,
                final int signaturesOffset) {
    super(feePayer, instructions, data);
    this.signaturesOffset = signaturesOffset;
  }

  // Must match the discriminator TransactionSkeleton#deserializeSkeleton dispatches on: the exact
  // SIMD-0385 version byte, not every byte with the versioned bit set — a legacy message needing
  // 128 or more signature slots also leads with a high-bit byte (compact-u16 0x80 0x01) — and a
  // non-zero num_required_signatures, which rules out the non-canonical legacy prefix 0x81 0x00.
  static boolean isV1(final byte[] txData) {
    return (txData[0] & 0xFF) == (TxBuilderImpl.V1_VERSION_BYTE & 0xFF) && txData[1] != 0;
  }

  @Override
  @SuppressWarnings("removal") // Required implementation of the retained lookup-table accessors.
  public AddressLookupTable lookupTable() {
    return null;
  }

  @Override
  @SuppressWarnings("removal") // Required implementation of the retained lookup-table accessors.
  public LookupTableAccountMeta[] tableAccountMetas() {
    return NO_TABLES;
  }

  @Override
  protected int recentBlockHashIndex() {
    return V1_RECENT_BLOCK_HASH_INDEX;
  }

  @Override
  protected int accountsOffset() {
    return V1_ACCOUNTS_OFFSET;
  }

  // The v1 message begins at the start of the serialized data.
  @Override
  protected int messageOffset() {
    return 0;
  }

  @Override
  protected int messageLength() {
    return signaturesOffset;
  }

  @Override
  protected int signatureOffset(final int signerIndex) {
    return signaturesOffset + (signerIndex * SIGNATURE_LENGTH);
  }

  @Override
  protected void recordNumSignatures(final int numSignatures) {
  }

  TxBuilder createBuilder() {
    return TxBuilder.createBuilder();
  }

  @Override
  protected Transaction createTransaction(final List<Instruction> instructions) {
    final var builder = createBuilder()
        .feePayer(feePayer)
        .addInstructions(instructions);
    // Carry over the ConfigValues so that derived transactions preserve the fee and resource
    // requests of this transaction instead of resetting them to the builder defaults.
    int offset = V1TransactionSkeleton.configValueOffset(data, PRIORITY_FEE_MASK);
    if (offset >= 0) {
      builder.priorityFeeLamports(ByteUtil.getInt64LE(data, offset));
    }
    offset = V1TransactionSkeleton.configValueOffset(data, COMPUTE_UNIT_LIMIT_MASK);
    builder.computeUnitLimit(offset < 0 ? 0 : ByteUtil.getInt32LE(data, offset));
    offset = V1TransactionSkeleton.configValueOffset(data, ACCOUNT_DATA_SIZE_LIMIT_MASK);
    builder.accountDataSizeLimit(offset < 0 ? 0 : ByteUtil.getInt32LE(data, offset));
    offset = V1TransactionSkeleton.configValueOffset(data, HEAP_SIZE_MASK);
    if (offset >= 0) {
      builder.heapSize(ByteUtil.getInt32LE(data, offset));
    }
    return builder.createTransaction();
  }

  // Returns the offset of the ConfigValue corresponding to the given TransactionConfigMask bits.
  private int configValueOffset(final int maskBits) {
    final int offset = V1TransactionSkeleton.configValueOffset(data, maskBits);
    if (offset < 0) {
      throw new IllegalStateException(
          "The TransactionConfigMask bits 0x" + Integer.toHexString(maskBits)
              + " are not set for this v1 transaction, re-create it with a TxBuilder instead."
      );
    }
    return offset;
  }

  @Override
  public Transaction setPriorityFeeLamports(final long priorityFeeLamports) {
    ByteUtil.putInt64LE(data, configValueOffset(PRIORITY_FEE_MASK), priorityFeeLamports);
    return this;
  }

  /// Prices an absent compute-unit-limit ConfigValue at [TxBuilderImpl#MAX_COMPUTE_UNIT_LIMIT],
  /// not the 0 that SIMD-0385 and agave (`unwrap_or(0)`) read it as. **Deliberate; do not
  /// "correct" it to 0:** a 0 budget fails at the first metered instruction, so a fee priced
  /// against it is useless, and the maximum is what [TxBuilder] writes unless cleared. Readers and
  /// [TransactionSkeleton#prototypeTransaction()] still preserve the 0; agave has no v1 counterpart
  /// to this conversion. See AGAVE_SYNC.md, "Deliberate divergences".
  @Override
  public Transaction setPriorityFeeLamportsFromComputeUnitPrice(final long microLamportsPerComputeUnit) {
    final int offset = V1TransactionSkeleton.configValueOffset(data, COMPUTE_UNIT_LIMIT_MASK);
    final int computeUnitLimit = offset < 0
        ? TxBuilderImpl.MAX_COMPUTE_UNIT_LIMIT
        : ByteUtil.getInt32LE(data, offset);
    return setPriorityFeeLamports(
        TxBuilder.computeUnitPriceToPriorityFeeLamports(microLamportsPerComputeUnit, computeUnitLimit)
    );
  }

  @Override
  public Transaction setHeapSize(final int heapSize) {
    TxBuilderImpl.checkHeapSize(heapSize);
    ByteUtil.putInt32LE(data, configValueOffset(HEAP_SIZE_MASK), heapSize);
    return this;
  }

  @Override
  public Transaction setComputeUnitLimit(final int computeUnitLimit) {
    ByteUtil.putInt32LE(data, configValueOffset(COMPUTE_UNIT_LIMIT_MASK), computeUnitLimit);
    return this;
  }

  /// Resolves the fee slot before writing the limit: a [TxBuilder] transaction built without a
  /// priority fee has the limit slot by default but not the fee slot.
  @Override
  public Transaction setPriorityFeeLamportsFromComputeUnitPrice(final long microLamportsPerComputeUnit,
                                                                final int computeUnitLimit) {
    final int priorityFeeOffset = configValueOffset(PRIORITY_FEE_MASK);
    setComputeUnitLimit(computeUnitLimit);
    ByteUtil.putInt64LE(data, priorityFeeOffset,
        TxBuilder.computeUnitPriceToPriorityFeeLamports(microLamportsPerComputeUnit, computeUnitLimit)
    );
    return this;
  }

  @Override
  public Transaction setAccountDataSizeLimit(final int accountDataSizeLimit) {
    ByteUtil.putInt32LE(data, configValueOffset(ACCOUNT_DATA_SIZE_LIMIT_MASK), accountDataSizeLimit);
    return this;
  }

  @Override
  public int version() {
    return data[0] & 0x7F;
  }

  @Override
  public int numSigners() {
    return data[1] & 0xFF;
  }

  @Override
  public boolean exceedsSizeLimit() {
    return size() > TxBuilderImpl.MAX_SERIALIZED_LENGTH_V1;
  }

  @Override
  public int numAccounts() {
    return data[V1_ACCOUNTS_OFFSET - 1] & 0xFF;
  }

  @Override
  public boolean exceedsSignatureLimit() {
    return numSigners() > TxBuilderImpl.MAX_V1_SIGNATURES;
  }

  @Override
  public boolean equals(final Object o) {
    return (o instanceof final V1Transaction that) && Arrays.equals(data, that.data);
  }
}
