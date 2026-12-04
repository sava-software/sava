package software.sava.rpc.json.http.response;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import systems.comodal.jsoniter.JsonIterator;

import java.util.Map;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.*;

/// First-party defensive tests for reward data received from untrusted RPC nodes.
/// The oracle is Agave v4.5.0-beta.0's RpcInflationReward/update_reward_response and
/// solana-reward-info 9.0.0's serde RewardType variants (not its Display strings).
final class Agave45RewardsTests {

  @Test
  void inflationRewardsKeepTheTotalAndOptionalBlockRevenue() {
    // 4.4 omits the new member; 4.5 serves null when unavailable and a number when known.
    final var rewards = InflationReward.parse(JsonIterator.parse("""
        [
          {"amount":120,"effectiveSlot":900,"epoch":12,"postBalance":520,"commission":5},
          {"amount":120,"blockRewardAmount":null},
          {"amount":120,"blockRewardAmount":0},
          {"blockRewardAmount":20,"commissionBps":525,"amount":120,"effectiveSlot":901,
           "epoch":13,"postBalance":521,"commission":5,"futureField":{"ignored":[1,2]}},
          null
        ]"""));

    assertEquals(5, rewards.size());
    final var legacy = rewards.getFirst();
    assertEquals(new InflationReward(120, 900, 12, 520, 5, false), legacy);
    assertEquals(OptionalLong.empty(), legacy.blockRewardAmount());
    assertEquals(OptionalLong.empty(), rewards.get(1).blockRewardAmount());
    assertEquals(120, rewards.get(1).amount());
    assertEquals(OptionalLong.of(0), rewards.get(2).blockRewardAmount());
    assertEquals(120, rewards.get(2).amount());

    final var shared = rewards.get(3);
    assertEquals(120, shared.amount(), "amount is the total, not the inflation-only portion");
    assertEquals(OptionalLong.of(20), shared.blockRewardAmount());
    assertEquals(901, shared.effectiveSlot());
    assertEquals(13, shared.epoch());
    assertEquals(521, shared.postBalance());
    assertEquals(525, shared.commission());
    assertTrue(shared.commissionBps());
    assertEquals(new InflationReward(0, 0, 0, 0, 0, false), rewards.getLast());
  }

  @Test
  void blockRevenueCarriesTheFullUnsignedRangeWithoutAnAbsenceSentinel() {
    final var rewards = InflationReward.parse(JsonIterator.parse("""
        [{"blockRewardAmount":9223372036854775807},
         {"blockRewardAmount":9223372036854775808},
         {"blockRewardAmount":18446744073709551615}]"""));
    assertEquals(OptionalLong.of(Long.MAX_VALUE), rewards.get(0).blockRewardAmount());
    assertEquals(OptionalLong.of(Long.MIN_VALUE), rewards.get(1).blockRewardAmount());
    assertEquals(OptionalLong.of(-1L), rewards.get(2).blockRewardAmount());
  }

  @Test
  void blockRevenueRejectsNumbersOutsideTheWireType() {
    for (final var invalid : new String[]{"-1", "18446744073709551616", "1.5", "1e2"}) {
      assertThrows(NumberFormatException.class, () -> InflationReward.parse(JsonIterator.parse(
          "[{\"blockRewardAmount\":" + invalid + "}]"
      )), invalid);
    }
  }

  @Test
  void everyRewardKindUsesItsSerdeName() {
    final var kinds = Map.of(
        "Fee", RewardType.FEE,
        "Rent", RewardType.RENT,
        "Staking", RewardType.STAKING,
        "Voting", RewardType.VOTING,
        "DeactivatedStake", RewardType.DEACTIVATED_STAKE,
        "VATDebit", RewardType.VAT_DEBIT,
        "BlockRevenueSharing", RewardType.BLOCK_REVENUE_SHARING
    );
    kinds.forEach((wireName, expected) -> {
      final var reward = TxReward.parse(JsonIterator.parse("{\"rewardType\":\"" + wireName + "\"}"));
      assertEquals(expected, reward.rewardType(), wireName);
    });
    assertEquals(RewardType.VAT_DEBIT,
        TxReward.parse(JsonIterator.parse("{\"rewardType\":\"vatdebit\"}")).rewardType());
    assertEquals(RewardType.BLOCK_REVENUE_SHARING,
        TxReward.parse(JsonIterator.parse("{\"rewardType\":\"bLoCkReVeNuEsHaRiNg\"}")).rewardType());
    assertNull(TxReward.parse(JsonIterator.parse("{\"rewardType\":\"FutureReward\"}")).rewardType());
  }

  @Test
  void rewardsKeepSeparateEntriesForOneStakeAccountAndSignedVatDebits() {
    final var rewards = TxReward.parseRewards(JsonIterator.parse("""
        [
          {"pubkey":"So11111111111111111111111111111111111111112","rewardType":"Staking",
           "lamports":100,"postBalance":520,"commission":null},
          {"pubkey":"So11111111111111111111111111111111111111112","rewardType":"BlockRevenueSharing",
           "lamports":20,"postBalance":520,"commission":null},
          {"pubkey":"11111111111111111111111111111111",
           "rewardType":"VATDebit","lamports":-800000000,"postBalance":900000000,"commission":null}
        ]"""));
    assertEquals(3, rewards.size());
    final var stakeAccount = PublicKey.fromBase58Encoded("So11111111111111111111111111111111111111112");
    final var inflation = rewards.getFirst();
    final var blockRevenue = rewards.get(1);
    assertEquals(stakeAccount, inflation.publicKey());
    assertEquals(stakeAccount, blockRevenue.publicKey());
    assertEquals(RewardType.STAKING, inflation.rewardType());
    assertEquals(100, inflation.lamports());
    assertEquals(520, inflation.postBalance());
    // Agave gives the block-revenue entry its stake entry's final balance and no commission.
    assertEquals(RewardType.BLOCK_REVENUE_SHARING, blockRevenue.rewardType());
    assertEquals(20, blockRevenue.lamports());
    assertEquals(520, blockRevenue.postBalance());
    assertEquals(0, blockRevenue.commission());
    assertFalse(blockRevenue.commissionBps());
    final var vat = rewards.getLast();
    assertEquals(RewardType.VAT_DEBIT, vat.rewardType());
    assertEquals(-800_000_000, vat.lamports());
    assertEquals(900_000_000, vat.postBalance());
    assertFalse(vat.commissionBps());
  }
}
