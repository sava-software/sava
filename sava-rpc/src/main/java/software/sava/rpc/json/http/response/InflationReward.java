package software.sava.rpc.json.http.response;

import systems.comodal.jsoniter.FieldIndexPredicate;
import systems.comodal.jsoniter.FieldMatcher;
import systems.comodal.jsoniter.JsonIterator;
import systems.comodal.jsoniter.ValueType;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.Supplier;

/// @param amount        Total reward in lamports, including any shared block revenue.
/// @param commission    Vote account commission when the reward was credited, in basis points if
///                      [#commissionBps()], otherwise a percentage.
/// @param commissionBps True if the commission is in basis points (SIMD-0291).
/// @param blockRewardAmount The shared block-revenue portion of [#amount()], in lamports. Empty
///                          when absent (including Agave 4.4) or null; present zero means the node
///                          reported no shared block revenue. A Solana `u64` carried as raw bits
///                          in a `long`: use unsigned comparison and formatting.
public record InflationReward(long amount,
                              long effectiveSlot,
                              long epoch,
                              long postBalance,
                              int commission,
                              boolean commissionBps,
                              OptionalLong blockRewardAmount) {

  /// Kept for source and binary compatibility; the shared block-revenue amount is unavailable.
  public InflationReward(final long amount,
                         final long effectiveSlot,
                         final long epoch,
                         final long postBalance,
                         final int commission,
                         final boolean commissionBps) {
    this(amount, effectiveSlot, epoch, postBalance, commission, commissionBps, OptionalLong.empty());
  }

  private static final InflationReward ZERO = new InflationReward(0, 0, 0, 0, 0, false);

  /// Parses a `getInflationReward` result; a `null` entry (no reward) becomes an all-zero reward.
  public static List<InflationReward> parse(final JsonIterator ji) {
    final var rewards = new ArrayList<InflationReward>();
    while (ji.readArray()) {
      if (ji.readNull()) {
        rewards.add(ZERO);
      } else {
        rewards.add(ji.parseObject(Parser.FIELDS, new Parser()));
      }
    }
    return rewards;
  }

  private static final class Parser implements FieldIndexPredicate, Supplier<InflationReward> {

    private long amount;
    private long effectiveSlot;
    private long epoch;
    private long postBalance;
    private int commission;
    private boolean commissionBps;
    private OptionalLong blockRewardAmount = OptionalLong.empty();

    private Parser() {
    }

    @Override
    public InflationReward get() {
      return new InflationReward(
          amount,
          effectiveSlot,
          epoch,
          postBalance,
          commission,
          commissionBps,
          blockRewardAmount
      );
    }

    private static final FieldMatcher FIELDS = FieldMatcher.of(
        "amount",
        "effectiveSlot",
        "epoch",
        "postBalance",
        "commission",
        "commissionBps",
        "blockRewardAmount"
    );

    @Override
    public boolean test(final int fieldIndex, final JsonIterator ji) {
      switch (fieldIndex) {
        case 0 -> amount = ji.readLong();
        case 1 -> effectiveSlot = ji.readLong();
        case 2 -> epoch = ji.readLong();
        case 3 -> postBalance = ji.readLong();
        case 4 -> {
          // Nodes serve either the percentage or the basis points, which take precedence regardless
          // of the order in which they are served.
          if (commissionBps || ji.whatIsNext() != ValueType.NUMBER) {
            ji.skip();
          } else {
            commission = ji.readInt();
          }
        }
        case 5 -> {
          if (ji.whatIsNext() == ValueType.NUMBER) {
            commission = ji.readInt();
            commissionBps = true;
          } else {
            ji.skip();
          }
        }
        case 6 -> blockRewardAmount = ji.readNull()
            ? OptionalLong.empty()
            : OptionalLong.of(Long.parseUnsignedLong(ji.readNumberAsString()));
        default -> ji.skip();
      }
      return true;
    }
  }
}
