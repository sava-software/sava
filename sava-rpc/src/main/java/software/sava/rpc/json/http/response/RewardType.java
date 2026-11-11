package software.sava.rpc.json.http.response;

public enum RewardType {
  FEE,
  RENT,
  VOTING,
  STAKING,
  DEACTIVATED_STAKE,
  /// Validator admission ticket burn; the accompanying reward's lamports are negative.
  VAT_DEBIT,
  /// Block revenue shared by a validator with stakers, separate from their inflation reward.
  BLOCK_REVENUE_SHARING
}
