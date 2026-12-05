package software.sava.rpc.json.http.response;

/// Legacy activation-state labels corresponding to the removed `getStakeActivation` RPC.
/// Its former `StakeActivation` response and client methods were removed in August 2024.
/// No Sava RPC method returns this type; it is distinct from an on-chain stake account's state.
///
/// @deprecated The `getStakeActivation` RPC these labels described was removed. Retained for
///             source and binary compatibility; consumers that need this legacy model can
///             retain the four labels in an application-owned enum. There is no replacement
///             RPC response.
@Deprecated(forRemoval = true)
public enum StakeState {

  active,
  activating,
  inactive,
  deactivating
}
