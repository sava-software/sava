# Agave Sync Guide

sava re-implements Solana wire formats, account layouts, and the JSON-RPC API in Java.
The canonical definitions live in the Agave validator codebase and its interface crates.
This document maps each sava surface to its canonical source so sync-and-test tasks can go
straight to the right files on both sides.

The process contract — repo scope, quality gate, mutation ratchet — is in `AGENTS.md`.
Read that first; this file is reference material to consult when a task actually needs it.

## Reference repositories

The canonical sources are these upstream repos. Clone them wherever you prefer (keep them
outside this repo, or in a git-ignored location); if a clone may already exist on the
machine, ask the user where before cloning. **Only clone a reference repo when the current
task actually needs context from it**, and run `git pull` in an existing clone before
comparing.

- **agave** — `https://github.com/anza-xyz/agave.git` — the validator: RPC server,
  account-decoder, storage-proto.
- **solana-sdk** — `https://github.com/anza-xyz/solana-sdk.git` — the `solana-*` interface
  crates extracted from agave's old `sdk/`: `transaction-error`, `pubkey`, `message`,
  `transaction`, `clock`, `epoch-rewards`, `short-vec`, `address-lookup-table-interface`,
  `compute-budget-interface`, and friends.
- **blueshift-gg/solana-sdk** — `https://github.com/blueshift-gg/solana-sdk.git` — a fork of
  solana-sdk whose `transaction-v2` branch holds the SIMD-0759 crates (`typed-signature`,
  `ml-dsa-keypair`, the v2 message and transaction) until `anza-xyz/solana-sdk` does. It has a
  row in "Last verified sync points".
- **programmatic-signer** — `https://github.com/solana-program/programmatic-signer` (it was named
  `ed25519-programmatic-signer`) — Anza's program for transactions that are signed offline and sent
  later. `MessageBuilder` builds the message it asks an authority to sign. See Known gaps.
- **agave-sdk** — `https://github.com/anza-xyz/agave-sdk.git` — the wire-format parsers and
  sanitizers split out of agave: `transaction-view` (the zero-copy legacy/v0/v1 transaction
  parser and its `sanitize`). **`transaction-view` is here, not inside `agave`** —
  citing `agave:transaction-view/` sends a reader to a path that does not exist. `short-vec`
  is *not* here; it stayed in solana-sdk (`solana-sdk:short-vec/`).
- **solana-improvement-documents** — `https://github.com/solana-foundation/solana-improvement-documents`
  — the SIMD texts; the Alpenglow section below is read against these. It has a row in "Last
  verified sync points" and belongs in this list for that row to point back at.
- **solana-com** — `https://github.com/solana-foundation/solana-com` — solana.com docs; RPC
  method pages at `apps/docs/content/docs/en/rpc/http/*.mdx` and
  `apps/docs/content/docs/en/rpc/websocket/*.mdx` (canonical examples in `<RequestExample>` and
  `<ResponseExample>` blocks).
- **transaction-v1-examples** — `https://github.com/solana-foundation/upgrades-examples` (renamed)
  — `transaction-v1/` holds the Solana Foundation's SIMD-0385 examples: `@solana/kit`, Rust,
  Python and Go clients driving a local 4.2.1 validator.
  `transaction-v1/ts/kit/src/estimate.ts` is the reference for kit's v1 resource-limit flow.

Repo-relative paths below are prefixed with the repo name (e.g. `agave:rpc/src/rpc.rs`).

Related sava project: **idl-clients** (`git@github.com:sava-software/idl-clients.git`). Its
`idl-clients-spl` module holds generated clients and account types for the SPL/native
programs — including `Multisig` and instruction builders. Before adding "core" program
functionality to this repo, check whether it already exists there; only sync it here if this
repo already models it.

Agave's `sdk/` directory is a stub; most type definitions now live in the solana-sdk repo
or SPL interface crates, with exact versions pinned in agave's root `Cargo.toml` (search
the crate name). When a struct
is not vendored in the clone, agave's `account-decoder/src/parse_*.rs` files re-serialize
the interface-crate structs and are the practical reference for field names, order, and
types. Pinned versions worth checking on each sync: `spl-token-interface`,
`spl-token-2022-interface`, `spl-token-group-interface`, `spl-token-metadata-interface`,
`solana-zk-sdk`.

## Token-2022 extensions

Java: `sava-core/src/main/java/software/sava/core/accounts/token/`
- `extensions/TokenExtension.java` — sealed hierarchy covering every known on-chain
  extension type, with `UnknownTokenExtension` for the rest. Each
  concrete type's `ordinal()` returns its fixed wire ID, which **must match the Rust
  `ExtensionType` ordinal**.
- `Token2022.java`
- `Token2022Account.java`

Agave/SPL canonical sources:
- `agave:account-decoder/src/parse_token_extension.rs` — the `parse_extension` match lists
  every extension agave supports; the `convert_*` functions and the `Ui*` structs in
  `agave:account-decoder-client-types/src/token.rs` give field names, order, and widths.
  **To check for new extensions: compare the match in `parse_extension` with the sealed
  hierarchy and `Token2022.parseExtensions` dispatch cases.**
- `spl-token-2022-interface` crate (version pinned in agave `Cargo.toml`) defines the actual
  packed structs. Layout conventions: `MaybeNull<Address>` = 32 bytes with all-zero
  meaning none; `solana_zero_copy::unaligned::Bool` = 1 byte, with every nonzero value
  meaning true; ElGamal pubkey = 32; ElGamal ciphertext = 64;
  AE (decryptable) ciphertext = 36; integers little-endian; `f64` for scaled-UI multipliers.
- `TokenMetadata` fields are borsh (u32 length-prefixed UTF-8 strings) per
  `spl-token-metadata-interface`. Its pinned `VariableLenPack::unpack_from_slice`
  uses unchecked Borsh decoding: strings remain strict UTF-8, but a complete value may
  have trailing bytes inside its declared TLV slice. Sava matches both properties and
  returns the typed fields; writing the parsed value emits canonical Borsh without the
  ignored suffix. This is read-side parity: the reviewed Token-2022 v3.1.1 initialization
  and reallocation paths size program-produced values to their exact canonical packed length.
  `TokenGroup`/`TokenGroupMember` come from `spl-token-group-interface`.

Tests: `sava-core/src/test/java/software/sava/core/accounts/token/extensions/`
- `ExtensionRoundTripTests.java` — **Add every new extension here.**
- `ParseExtensionsTests.java` — Prefer adding real account fixtures when a new extension
  ships on mainnet.

Upstream Token-2022 vectors: committed output from the locked Rust generator under
`sava-core/src/test/solana/upstream-layout-vectors`, replayed by
`SolanaUpstreamToken2022ConformanceTests.java`.

## HTTP RPC API

Java: `sava-rpc/src/main/java/software/sava/rpc/json/http/client/`
- `SolanaRpcClient.java` — public interface (method signatures + default commitment
  overloads).
- `SolanaJsonRpcClient.java` — request bodies are built as literal JSON strings here; **this
  is the file to diff against agave method names**.
- Response parsing is hand-rolled per record (see Response records below); no codegen.

Agave canonical sources:
- `agave:rpc/src/rpc.rs` — server method registrations via `#[rpc(meta, name = "...")]`;
  the authoritative method list.
- `agave:rpc-client-types/src/config.rs` — request config shapes (`RpcAccountInfoConfig`,
  `RpcSendTransactionConfig`, …). `rpc-client-api` merely re-exports these.
- `agave:rpc-client-types/src/response.rs` — response shapes (`RpcResponseContext`,
  `RpcBlockhash`, `RpcSupply`, `RpcVoteAccountStatus`, …).

Coverage note (2026-10): the Java client implements the full active agave method set except
the two Alpenglow-only methods, `getAgGenesisCert` (agave 4.2.0) and `getVatActiveSetRankMap`
(agave 4.5; `getRankMap` in its alphas), both left out under the owner's policy in
the Alpenglow section, and `getBlockCommitment`, removed in 25.13.0 because Alpenglow nodes
return no data for it (see Alpenglow); the methods agave deprecated before 4.5 are intentionally
not implemented. 4.5 deprecates six more and 5.0 removes them; they stay implemented (see the
4.5.0-rc.1 sync pass and Known gaps).

### Agave 4.4 RPC readiness (2026-10-28)

Compared mainnet's `v4.3.2` (`a203300045`) with devnet's `v4.4.0-beta.1`
(`3ad9da2c39`) and the available `v4.4.0-rc.1` (`b6149a719f`). Live `getVersion`
reads reported mainnet/testnet 4.3.2 and devnet 4.4.0-beta.1. These are dated
endpoint observations, not a rollout guarantee or client-side version detection.

The additive client support covers all RPC option/error changes found in that release delta:

| Surface | Agave change | sava behavior |
| --- | --- | --- |
| `getSignatureStatuses` | `commitment`, `minContextSlot` (`f46e7976fd`, #15091) | Map and list overloads; old calls still omit both and use processed. Minimum-only conveniences explicitly select processed. |
| `getTransaction` | `minContextSlot` (same commit) | Optional `BigInteger` minimum, preserving null omission, literal zero and unsigned slot range; existing calls unchanged. |
| `getLeaderSchedule` | `keyByVoteAccount` (`8fe3f1201a`, #13796) | New overloads select vote-account map keys; identity filtering still uses validator identity. |
| RPC errors | `-32022 LeaderScheduleIdentityNotFound` (`983722f7d0`, #12197); 4.3 returned an empty map for a missing identity and silently ignored `keyByVoteAccount` | Typed error for an identity absent from an available schedule; the server message retains the identity. |
| `accountSubscribe`, `programSubscribe` | Honor `dataSlice` (`a0920ee835`, #15241) | `DataSlice` overloads, shared with the HTTP client, including keyed program subscriptions; empty slices canonicalize to offset zero to match server deduplication. Account `space` remains the full size. |

Older nodes silently ignore the new options. In live probes, a `getSignatureStatuses`
minimum of `18446744073709551615` produced `-32016 MinContextSlotNotReached` on devnet
and ordinary results on mainnet/testnet. Devnet's leader-schedule probe returned the
same slot count under distinct identity/vote keys and `-32022` for an absent identity.
The program-subscription probe returned 8 bytes of a 40-byte account on devnet and
all 40 bytes on mainnet for the same slice request.
Account-subscription probes likewise returned 8 bytes and zero bytes on devnet for
lengths 8 and 0, while mainnet returned the full 40 bytes for both.

There are no additional HTTP method, config, response, or WebSocket wire changes in
`v4.4.0-beta.1..v4.4.0-rc.1`. The response/account/transaction schema comparison and
the pinned transaction/instruction error enums need no new models for 4.4. The new
interface methods are abstract: `SolanaRpcClient` and `SolanaRpcWebsocket` are implemented
by sava, not by its users.

The separate 4.5 review found `getRankMap` (still deliberately omitted under the
owner policy below) and `simulateTransaction.innerInstructionsEncoding` (first in
`v4.5.0-alpha.3`), which the client deliberately does not send: the review table below
has the reason. Existing mainnet omissions such as `getAgGenesisCert` remain deliberate.

### Agave 4.5 reward support and RPC model review (2026-11-11)

Compared the represented RPC response schemas at `v4.4.1` and `v4.5.0-beta.0`
(`ef54b258ef`), including account/cluster/epoch/vote/token responses, block and transaction
metadata, simulation, and the supported WebSocket payloads. The release branch at
`ea63317630` adds no response-schema changes after beta.0. This is source-level evidence;
no live 4.5 response capture or validator run accompanies this review.

The reward additions are compatible with 4.4 responses:

- `InflationReward.blockRewardAmount()` retains Agave's new optional `u64` as an
  `OptionalLong`, with its unsigned bits intact. Missing (4.4) and null are empty;
  zero is present. `amount()` remains the total including any shared block revenue.
  The six-argument constructor remains available; record deconstruction now has seven
  components. Source: `agave:rpc-client-types/src/response.rs` (`RpcInflationReward`) and
  `agave:rpc/src/rpc.rs` (`update_reward_response`).
- `RewardType` and `TxReward` recognize the Serde names `BlockRevenueSharing` and
  `VATDebit` from `solana-sdk:reward-info/src/lib.rs`, tag `reward-info@v9.0.0`
  (`f49146fb`). The latter already existed in the 7.0.0 crate used by Agave 4.4.1.
  They are not the enum's human-facing `Display` strings. Block rewards can include
  multiple entries for one stake address, and VAT debits retain negative lamports.

Other review outcomes and owner decisions:

| Surface | Finding and next step |
| --- | --- |
| `TokenAmount`, `AccountTokenAmount`, `TokenBalance` | Deliberately omit `uiAmountString` and `uiAmount` by owner decision (2026-11-11). Keep raw amounts, decimals and the existing decimal conversion; do not add server-adjusted UI amounts until a consumer requests them. This is not pending parity work. |
| Simulation inner instructions | `innerInstructionsEncoding: json` (first in 4.5 alpha.3) serves every inner instruction with compiled program/account indexes and instruction bytes, where the default form drops accounts and data for the programs the node parses. Evaluated against `4.5.0-rc.1` and deliberately not sent (owner decision, 2026-12-05): no consumer reads those members from a simulation, resolving the indexes needs the simulated transaction and, for v0, the addresses the reply says it loaded, and the request of a published method would change. Revisit when a caller needs the accounts or data of a node-parsed inner instruction from a simulation. Support is a property of the RPC endpoint, not a consensus feature activation; 4.4 ignores the unknown option and replies in its default form. |
| `TxSimulation.loadedAddresses` | Deliberately not modelled: the member is skipped. v1 has no lookup tables. |
| Nullable numeric fields | Several existing models collapse absent/null to zero, including epoch transaction count, non-vote performance count, incremental snapshot slot and some node/version metadata. Retain their existing contracts; presence-preserving APIs would be additive work. |
| Numeric ranges | Existing signed `readLong()` readers do not cover all wire `u64` values, and some epoch/count fields use `int`. Current public-cluster values fit; custom-cluster/extreme-value support needs a deliberate compatibility review. The new reward member does not inherit that limitation. |
| `AccountInfo.amount()` | Corrected with owner approval (2026-11-11): removed the signed override so the inherited unsigned conversion matches `Lamports.amount()`. `AccountInfoAmountTests` covers amount/decimal conversion across both halves of `u64`; raw lamport bits and existing JSON numeric parsing are unchanged. |
| Deprecation/removal | `StakeState` is deprecated for removal by owner approval (2026-11-11), with its constants retained. It typed `StakeActivation.state()` until `61c87989` (2024-08-28) removed that response and the `getStakeActivation` methods, leaving the enum behind. No current Java callers were found in Sava, idl-clients or Ravina. The SPL client's similarly named on-chain enum is a different type. `ClusterNode.tpu`, `tpuForwards`, and `tpuVote` are already deprecated; keep them for older-node responses. `rentEpoch`, inflation fields and status confirmations remain useful or part of the canonical response, so no removal is proposed. |
| Obsolete RPC errors | Deprecated `TransactionPrecompileVerificationFailure` (`-32006`) and `TransactionSignatureLenMismatch` (`-32013`) for removal. Neither has a producer at 4.4.1, 4.5 beta.0 or current master. `46b71e05ed` (2025-03-26) moved precompile verification into SVM; its failures now appear in simulation errors. Signature-count errors use decoding/sanitization failures (`-32602`); the old code was declared but not wired into the RPC call site. Parsing old replies remains supported. |
| Borsh error message | Deprecated `IxError.BorshIoError`'s `error` component for removal, on its accessor and on the canonical constructor (a record pattern gets no javac warning either way; the type's javadoc says to match the type). The error variant and the old-reply parser stay, and a no-argument constructor builds the unit form. Current `UiTransactionError` deserialization normalizes the old string payload to the unit variant (`transaction-status-client-types/src/lib.rs`), including historical records; snapshot and storage-proto conversions also discard the string. A reply from an Agave 2.3 or older node (`solana-instruction` 2.3.0, `BorshIoError(String)`), saved or live, can still carry it. |

No further unrepresented fields were found in the supported schemas beyond those above,
the deliberate endpoint/encoding omissions, and a default simulation's inner instructions:
Agave serves them parsed where it knows the program, and `InnerIx` keeps `programId` and
`stackHeight` from that form and drops `program` and `parsed`. Deprecated transaction `status` is already
omitted in favor of `err`. Transaction/instruction error variants are unchanged by the
4.1.0/3.1.0 crate bumps. `getRankMap` is now named `getVatActiveSetRankMap` in 4.5 beta.0;
the policy to omit this endpoint until a consumer needs it still applies. The older dated
observations below retain the method name they actually checked.

### Agave 4.5.0-rc.1 sync pass (2026-12-04)

Read at `a114a93bab` (`v4.5.0-rc.1`), with the crates outside agave at the versions that tag pins;
the sync-point rows carry the scope. Testnet and devnet RPC served that tag, mainnet RPC 4.4.2.
No layout, id, variant set, error code or method name that sava mirrors differs. What differs is
what a 4.5 node does behind an unchanged API:

| Surface | On 4.5 | Source |
|---|---|---|
| `sendTransaction`, `simulateTransaction`, `getFeeForMessage` input | Parsed by `agave-sdk:transaction-view/` instead of deserialized into SDK types; a parse or sanitize failure is `-32602`, with the texts the 4.5.0 changelog lists. Transactions from Sava's builders simulated without error: legacy, v0 with and without a lookup table, v1 and a 1,885-byte v1 on testnet; the legacy and v1 ones on devnet and on mainnet's 4.4.2. | `9a6cab4e10`, first in v4.5.0-beta.0 |
| Bytes after the transaction | Refused: `-32602 failed to deserialize transaction`. 4.4.2 ignores them (same bytes probed on all three clusters). | `transaction-view/src/transaction_frame.rs` (`agave-transaction-view@v10.1.0`) |
| Duplicate account keys, legacy and v0 | Refused while the transaction is built, as `-32602`, where 4.4 reported `AccountLoadedTwice` from the simulation or preflight. | `runtime-transaction/src/transaction_limits.rs` (`validate_unique_account_keys`) |
| `getFeeForMessage` | Prices the message alone: a fee, not `null`, for an expired blockhash (probed: `null` from mainnet, 5000 from testnet and devnet). `FeeForMessage` is `null` only for a `null` value. It also refuses a legacy or v0 message whose signed transaction would exceed the packet size, where 4.4 bounded the bare message. A v1 message gets no signed-size check: only its own bytes are bounded, at the v1 transaction size. | 4.5.0 changelog; `sanitize_message` and `sanitize_message_size` in `transaction-view/src/sanitize.rs`; `decode_wire` in `rpc/src/rpc.rs` |
| Transaction history at `finalized` | Gated on the highest root whose transaction history is complete. | `a76d2b7c32`; `highest_complete_transaction_history_root` in `rpc/src/rpc.rs` |
| `getBlocksWithLimit` | At `finalized`, checks `minContextSlot` before falling back to BigTable (`-32016`); at `confirmed` the fallback still comes first. | `get_blocks_with_limit` in `rpc/src/rpc.rs` |
| `getProgramAccounts`, `getLargestAccounts`, `getSupply`, `getTokenLargestAccounts`, `getTokenAccountsByOwner`, `getTokenAccountsByDelegate` | Deprecated upstream, still served. 5.0 removes them (see Known gaps). | `812a6f7221`, first in v4.5.0-rc.0; `rpc_accounts_scan` in `rpc/src/rpc.rs` |
| `getAccountInfo`, `getMultipleAccounts` | Served without `--full-rpc-api`. | 4.5.0 changelog |
| `getClusterNodes` | No `tpuVote` member (devnet sent none; every mainnet entry still had one). | `1513b7a5bb`; see Alpenglow |

### Request options closed on 2026-11-01

Read at agave `2e935dae83` (master, 2026-11-01) and probed on the three public clusters the
same day: devnet `4.4.0-beta.1` (feature set 3993424257), mainnet `4.3.2` (3383571666) and
testnet `4.4.0` (3722100051), as `getVersion` reported them. The devnet exchanges below, and
mainnet's block-production range, are replayed verbatim by the named tests; the mainnet and testnet
comparisons, the proxy refusals and headers, the literal failures, the `dataSize` control and the
WebSocket timings are recorded here only. The raw bodies, headers and request logs stayed outside
the repo.

| Surface | Agave | sava |
| --- | --- | --- |
| `minContextSlot` on `getBalance`, `getBlockHeight`, `getEpochInfo`, `getSlot`, `getSlotLeader`, `getTransactionCount`, `getStakeMinimumDelegation`, `getLatestBlockhash`, `isBlockhashValid`, `getFeeForMessage`, `getBlocks`, `getBlocksWithLimit`, `getTokenAccountsByOwner`, `getTokenAccountsByDelegate`, `sendTransaction`, `simulateTransaction` | `RpcContextConfig`, `RpcAccountInfoConfig`, `RpcSendTransactionConfig`, `RpcSimulateTransactionConfig` (`rpc-client-types/src/config.rs`). `get_bank_with_config` (`rpc/src/rpc.rs`) answers a bank below the minimum with `-32016 MinContextSlotNotReached { contextSlot }`; `getBlocks`/`getBlocksWithLimit` compare the highest super-majority root under finalized and the confirmed bank otherwise; the submission paths decode and sanitize first, check the minimum, then verify signatures, so a skipped preflight still enforces it against the processed bank; `getFeeForMessage` decodes the message first. | Trailing `BigInteger minContextSlot` overloads with the `getTransaction` conventions (`null` omits, zero literal, unsigned); the token-account families take it where `getAccountInfo` does. With these, every request config agave carries the option on is covered except `RpcRankMapConfig` (`getRankMap`, omitted by policy). `MinContextSlotRpcRequestTests`, `TokenAccountsRpcRequestTests`. |
| `getTokenAccountsByOwner`/`ByDelegate` raw bytes and `dataSlice` | `RpcAccountInfoConfig.data_slice`, applied by `encode_account`; both methods answer with one `RpcKeyedAccount` list. | The new overloads return each account's bytes for the caller to decode (`TokenAccount.read`, `Token2022Account.read`, or a window read off the slice) and take a `DataSlice`, in `getAccountInfo`'s parameter order; the released overloads keep `TokenAccount.FACTORY`. `TokenAccountsRpcRequestTests`. |
| `getProgramAccounts` `sortResults` | `RpcProgramAccountsConfig.sort_results`, `unwrap_or(true)`. | `ProgramAccountsRequest.Builder.sortResults(boolean)`, rendered after the filters; unset omits it. `ProgramAccountsSortRpcRequestTests`, fixture `getProgramAccounts-nativeLoader-unsorted-devnet.json`. |
| `getBlockProduction` `range.lastSlot` | `RpcBlockProductionConfigRange { first_slot, last_slot }`; `lastSlot < firstSlot`, a `firstSlot` before the slot history or a `lastSlot` beyond it are `-32602` with the limit in the message. | `getBlockProduction(Commitment, PublicKey, long, long)` and conveniences. `BlockProductionRangeRpcRequestTests`. |
| `getBlock` `transactionDetails: accounts` | `TransactionDetails::Accounts`, `build_json_accounts`; see the paragraph under "Response records and JSON parsing conventions". | `BlockTxDetails.accounts`, `BlockTx.version()/signatures()/accountKeys()`, `TxAccountKey`, `AccountKeySource`. `BlockAccountsRpcRequestTests`, fixture `getBlock-accounts-devnet-4.4.0-beta.1.json`. |
| `tokenAccountState` filter | `RpcFilterType::TokenAccountState` (`rpc-client-types/src/filter.rs`); see its own subsection below. | `Filter.createTokenAccountStateFilter()`, and `SolanaRpcWebsocket.subscribeToTokenAccount(s)` overloads that name the token program and select with it; the released helpers keep the 165-byte size filter on the SPL Token program. `TokenAccountStateFilterRpcRequestTests`, `TokenAccountStateFilterSubscriptionTests`. |
| `logsSubscribe` with `all` | `RpcTransactionLogsFilter::All`; see the WebSocket section. | `SolanaRpcWebsocket.logsSubscribeAll`/`logsUnsubscribeAll`. `LogsSubscribeAllTests`, `LiveDevnetLogsAllShapeTests`. |

Live, a satisfied minimum (zero, or a slot about a hundred below the node's) returned the ordinary
result and `18446744073709551615` returned `-32016` whose `contextSlot` was the node's own slot:
for every `RpcContextConfig` method and `simulateTransaction` on all three clusters, for
`sendTransaction` on devnet and testnet (it was not sent to mainnet), and for
`getTokenAccountsByOwner` on devnet and mainnet (testnet's probe block held no token balance, so
it received no valid owner); `getTokenAccountsByDelegate` was never answered, so its minimum rests
on the source read alone. The option predates 4.4, and mainnet enforced it on every method that
answered: its 4.3.2 nodes for the `RpcContextConfig` methods and `simulateTransaction`, and a
backend whose context reported 4.3.0-beta.2 for `getTokenAccountsByOwner`, unlike the
signature-status and transaction minimums recorded in the 4.4 section. A two-sided
block-production range and `sortResults: false` were accepted everywhere, and for the native
loader's accounts the unsorted answer matched the sorted one on every cluster; every cluster's
`getProgramAccounts` answers likewise came from backends whose context reported 4.3.0-beta.2
(devnet, mainnet) or 4.4.0-beta.0 (testnet) behind the `getVersion` above. `getBlocks`
in the two-element `[start, config]` form parsed as agave's untagged `RpcBlocksConfigWrapper`
promises.

The public endpoints also showed what their proxies refuse, which the tests note.
`getTokenAccountsByDelegate` and `getTokenLargestAccounts` answered every call
on every cluster with HTTP 429 `{"code": 429, "message": "Too many requests for a specific RPC
call"}`; devnet's `x-ratelimit-method-limit` headers put `getBlock` at 6, `getTokenAccountsByOwner`
and `getProgramAccounts` at 10 and `getTokenLargestAccounts` at 0. An inverted block-production
range got HTTP 403 `Your IP or provider is blocked from this endpoint` in place of agave's
`-32602`. The delegate tests therefore send the delegate bodies and replay the owner answers. The
transaction literals that `RoundTripRpcRequestTests` and `SendTransactionRpcRequestTests` had
reused as opaque strings were not valid serialized transactions: on 2026-11-01 devnet, mainnet and
testnet answered two of them with `-32602 failed to deserialize ... VersionedTransaction`, the one
the three simulate tests shared carried trailing bytes that agave 4.3 and 4.4 ignore (4.5 refuses them) and simulated to
`AccountLoadedTwice`, and one was not base64. Those tests now build a signed system transfer from
a fixed seed (`RoundTripRpcRequestTests.signedTransfer`) and keep their recorded responses, and the
new submission fixtures use a hand-built legacy transfer with an all-zero signature and a
non-existent payer, which devnet and testnet rejected in preflight (`-32002 ... did not pass
signature verification`) without forwarding it.

### `tokenAccountState` program-account filter (2026-11-01)

Agave's `RpcFilterType` (`agave:rpc-client-types/src/filter.rs`) has three variants: `dataSize`,
`memcmp`, and the unit variant `TokenAccountState`. `#[serde(rename_all = "camelCase")]` writes
the last as the bare string `"tokenAccountState"` in the `filters` array, and `verify` accepts it
unconditionally. It dates from solana-labs #24541 (2022). sava's sealed `Filter` covers all three
through `Filter.createTokenAccountStateFilter()`.

The node applies `spl_generic_token::token_2022::Account::valid_account_data` to the data alone
(`agave:rpc/src/filter.rs`; spl-generic-token 2.0.1 in agave's Cargo.lock). That accepts exactly
165 bytes, or more than 165 bytes other than 355 (a multisig) with account-type byte `2` at
offset 165. In both cases the state byte at offset 108 must be non-zero, so frozen accounts
match. `get_spl_token_owner_filter` and `get_spl_token_mint_filter` (`agave:rpc/src/rpc.rs`)
count it as the token-account requisite for the by-owner and by-mint secondary indexes, alongside
a 165-byte `dataSize` and the Token-2022 account-type memcmp. `programSubscribe`
(`agave:rpc/src/rpc_pubsub.rs`) runs the same `verify_filters` and `optimize_filters`, and
`MAX_GET_PROGRAM_ACCOUNT_FILTERS` = 4 (`agave:rpc-client-types/src/request.rs`) bounds both. Of the
two, only `getProgramAccounts` consults the secondary indexes: a program subscription takes the
accounts the bank modified since its parent (`get_program_accounts_modified_since_parent`,
`agave:rpc/src/rpc_subscriptions.rs`) and applies the filters to that set, so no index is
consulted. Read at agave `2e935dae83`.

Observed 2026-11-01 on `https://api.devnet.solana.com` (node `ams261`, solana-core 4.4.0-beta.1,
feature set 3993424257). `getProgramAccounts` with
`[{"memcmp":{"offset":0,"bytes":<mint>}},"tokenAccountState"]` returned the single 165-byte
holder of SPL Token mint `BKi5XZBUL49pwNDhNgeR9gJcrxfuRH48F2nCzDq4rCsz`, and the holders of
Token-2022 mint `DbXcVKGeuhnmmi3BhkztB6zs2mEsNkwjnjH1tudQkws`: all but one of 175 bytes
(ImmutableOwner and TransferHookAccount) and one of 171 (TransferHookAccount only, so not an
associated token account). The same Token-2022 query with `{"dataSize":165}` instead returned
none. The node never refused the filter. Fixture
`rpc_response_data/getProgramAccounts-tokenAccountState-token2022-devnet-4.4.0-beta.1.json`; the
SPL Token response is inline. Tests: `TokenAccountStateFilterRpcRequestTests` and
`TokenAccountStateFilterSubscriptionTests`, plus `FilterTests` and `ProgramAccountsRequestTests`.

Tests: `sava-rpc/src/test/java/software/sava/rpc/json/http/client/`
- `ParseRpcResponseTests.java`, `ParseTXTests.java` — parse captured responses.
- Golden fixtures: `sava-rpc/src/test/resources/rpc_response_data/*.json(.zip)` — real
  agave responses (getBlock, getProgramAccounts, getVoteAccounts, …). These detect response
  shape drift; refresh them from a live node when agave changes a shape.
- `getProgramAccountsBase64Zstd.json` is a live-mainnet capture replayed end to end through
  the public `ProgramAccountsRequest.Builder.encoding(base64_zstd)` selector.
  Other account convenience methods deliberately continue to request base64; measured
  StakeHistory data saved only about 9% beyond HTTP gzip, which did not justify widening
  the public client interface.

## WebSocket API

Java: `sava-rpc/src/main/java/software/sava/rpc/json/http/ws/`
- `SolanaRpcWebsocket.java` (interface), `SolanaJsonRpcWebsocket.java` (impl),
  `Channel.java`.

Agave canonical source: `agave:rpc/src/rpc_pubsub.rs` — subscription registrations. Agave also
serves `slotsUpdatesSubscribe` and `blockSubscribe`, which have no typed Java wrapper (reachable
via the generic `subscribe(...)` passthrough), and through 4.5 registers `voteSubscribe`: every
agave release through v4.5.0-alpha.2 refuses it with `-32601 Method not found` unless started with
`--rpc-pubsub-enable-vote-subscription`, and
`1513b7a5bb` (first in v4.5.0-alpha.3) drops that gate; wherever it is accepted under Alpenglow it
never notifies (see Alpenglow and Known gaps). 5.0 removes the method (`cc762939d6`).

Logs filters: `logsSubscribe(PublicKey…)` sends `{"mentions":["<key>"]}`, and agave accepts
exactly one address (`-32602 Invalid Request: Only 1 address supported`); `logsSubscribeAll`
sends the bare string `"all"` (`agave:rpc-client-types/src/config.rs` `RpcTransactionLogsFilter`,
camelCase) and registers under the key `all` beside the mentions keys. Through 4.5 agave's `All`
kind drops vote transactions (`agave:rpc/src/rpc_subscriptions.rs` `get_transaction_logs`). `allWithVotes` is
not exposed: `1513b7a5bb` (#16260, first in v4.5.0-alpha.3) deprecates it since 4.5.0 as an alias of
`all` ("Alpenglow has no vote transactions"); servers before that commit keep vote transactions
under it, which exist only on a TowerBFT cluster, and 5.0 refuses it with `-32602`. Observed on public devnet 2026-11-01
(solana-core 4.4.0-beta.1, feature set 3993424257): `["all",{"commitment":"confirmed"}]` was
granted its subscription id about 57 ms after the request, notifications followed about 50 ms
later in a burst from one slot, more arrived for the id in the few milliseconds after the
`logsUnsubscribe` left, and its `true` answer came about 56 ms later. A second devnet probe at
19:10Z the same day was granted the same subscription id (28179973) for the same params: agave's
`SubscriptionControl::subscribe` (`rpc/src/rpc_subscription_tracker.rs`) keys live subscriptions by
their params, so every connection asking with identical params joins one server subscription, which
is the mechanism behind `SolanaJsonRpcWebsocket`'s id-reusing-server handling and its reconnect
tests, and behind the slice canonicalization in the `dataSlice` row of the 4.4 table above.
`LiveDevnetLogsAllShapeTests` replays the first exchange verbatim with the second probe's late
notifications and refusal spliced in.

Batch messages and the message cap, measured against a local `solana-test-validator` from
solana-cli 3.1.10 on 2026-11-05. The pubsub server caps an inbound message, and each of its
frames, at 4,096 UTF-8 bytes, inclusive and hard-coded (`agave:rpc/src/rpc_pubsub_service.rs`,
`set_max_message_size(4_096)` and `set_max_frame_size(4_096)`): batches of 4,000 and 4,096 bytes
were answered and the connection stayed usable, while 4,097 and 4,200 bytes reset the TCP
connection with no close frame and nothing answered, as the same cap does to a single request
over it. The connection loop in that file reads one message to completion and writes its answer
before reading the next, so messages are handled and answered one at a time, in the order they
arrive; per the same loop (read, not measured), a message that is not UTF-8 closes the
connection. jsonrpc-core 18.0.0, which agave's root `Cargo.toml` pins
(`https://github.com/paritytech/jsonrpc`, tag `v18.0.0`, `core/src/io.rs`), runs a batch's calls
in array order, so subscription ids are granted in that order, answers them as one array in the
same order, and drops the outputs of notifications (`outputs_as_batch`). `[]` drew no answer at
all; `[1]` drew the single object
`{"jsonrpc":"2.0","error":{"code":-32700,"message":"Parse error"},"id":null}`, the answer to any
message `read_request` cannot parse; and a batch of a request the server refuses (id 8) and a
`slotSubscribe` (id 9) drew `[{"error":…,"id":8},{"result":0,"id":9}]`, the refused element
answered in its place under its own id. The public endpoints behave the same way at the array
level: on 2026-11-06, `wss://api.mainnet-beta.solana.com`, `wss://api.devnet.solana.com` and
`wss://api.testnet.solana.com` each answered one array of a `slotSubscribe` and a
`rootSubscribe` with one array of both grants in request order, and a single request on the same
connection afterwards as usual; the message cap was not probed there, and a proxy in front of a
public endpoint may impose its own. What that proxy does impose, measured the same day against
`api.mainnet-beta.solana.com` from one connection at a time, counts messages, not requests: 200
`accountSubscribe` requests sent one per message drew close code 1013, "Rate limit reached: Too
many subscriptions attempted. Please open a new connection.", while 1,000 of them packed into 40
batch messages of at most 4,096 bytes were all granted in about 0.8 s, and 100 took 1.9 to 3.9 s
one per message against 0.1 to 0.4 s in four batches. Measured again on 2026-11-07 (probes and
results under the day's hardening evidence): that limit is a budget of 100 plain-object subscribe
messages per connection for the connection's life, not a rate, since five per second still drew
the close at the 101st, and 90 followed by two minutes kept alive with pings and 30 more drew it
at the 101st overall; array messages were not counted at all, 600 batches of two (1,200
subscriptions) and 150 arrays of one leaving the connection open; and the subscriptions made in
batches were served, not only granted: of 160 hot accounts subscribed in 7 batch messages, 113
delivered an `accountNotification` within 25 s, 50 of them among the 60 granted beyond the 100th,
and of 400 in 16 messages, 298 delivered, 240 of them beyond the 100th (the rest did not change in
the window). The same proxy drops a connection silent for 90 s or less with close code 1006 and no
close frame, while a Ping every 10 s kept one alive for two minutes; sava's default Ping interval
is 15 s and was not itself measured there.
The attribution of an id-less -32700 outside an array to the oldest batch still unanswered
(`SolanaRpcWebsocket.Builder#subscribeBatchBytes(int)`) holds only because answers come back in
the order the messages arrived and because
a -32700 answers a message the server could not read at all: jsonrpc-core writes it only where
`read_request` fails, always with a null id, and agave's pubsub methods fail with other codes.
Other answers can carry `"id":null` too (read, not measured), among them -32600 for an object
that is neither a call nor a notification and names no id (`Call::Invalid`, whose `default_id`
is null, in `core/src/types/request.rs`) and whatever answers a call sent with `"id":null`; none
of them releases a batch, since the release is gated on -32700.

Tests: `sava-rpc/src/test/java/software/sava/rpc/json/http/ws/`

## Errors: TransactionError, InstructionError, RPC custom errors

Java: `sava-rpc/src/main/java/software/sava/rpc/json/http/response/`
- `TransactionError.java` — sealed interface, one record/singleton per variant.
- `IxError.java` — InstructionError variants (incl. `Custom(u32)`).
- `RpcCustomError.java` — JSON-RPC custom error codes `-32001..-32022`.

Canonical sources:
- `TransactionError`/`InstructionError` enums are NOT in agave — they live in the
  solana-sdk repo, `solana-sdk:transaction-error/src/lib.rs` and
  `solana-sdk:instruction-error/src/lib.rs`. A secondary in-agave mirror is
  `agave:storage-proto/proto/transaction_by_addr.proto`, which enumerates the variants for
  BigTable storage. New variants are appended to the Rust enums; JSON serialization uses the
  variant name (unit variants as strings, data variants as single-key objects).
- Custom codes: `agave:rpc-client-api/src/custom_error.rs` — `JSON_RPC_SERVER_ERROR_*`
  constants and the `RpcCustomError` → JSON conversion.

Tests: `client/ParseTransactionErrorTests.java`, `client/ParseCustomRpcErrorTests.java`.

## Response records and JSON parsing conventions

Java: `sava-rpc/src/main/java/software/sava/rpc/json/http/response/`.
There is no code generation — adding a response field means editing the
record components and its parser by hand, then covering it via a fixture in
`rpc_response_data/`.

Enum mirrors in this package: `RewardType` (including `DeactivatedStake`, `VATDebit` and
`BlockRevenueSharing`) maps to `solana-sdk:reward-info/src/lib.rs`; the confirmation status
strings map to `agave:transaction-status-client-types/src/lib.rs`
(`TransactionConfirmationStatus`, `UiTransactionEncoding`).
The `maxSupportedTransactionVersion` parameter is omitted
for `none` and `signatures`, because agave's `ConfirmedBlock::encode_with_options` never
version-checks those arms, while its `TransactionDetails::Accounts` arm does through
`build_json_accounts`: on 2026-11-01 the same devnet block answered without the parameter with
`-32015 UnsupportedTransactionVersion` naming version 0, the version of the first versioned
transaction in block order, not necessarily the block's highest.

`getBlock` with `transactionDetails: accounts` (observed 2026-11-01 on devnet, Agave 4.4.0-beta.1,
finalized slot 517568132): agave's `build_json_accounts` (`transaction-status/src/lib.rs`) replaces
each transaction's payload with `UiAccountsList { signatures, accountKeys }`, where each
`ParsedAccount` is `{pubkey, writable, signer, source}` and `source` is `transaction` for static
keys and `lookupTable` for keys a v0 message loaded (`parse_accounts.rs`; v1 messages serve only
`transaction`); `meta` is `build_simple_ui_transaction_status_meta`: `err`/`status`, `fee`,
`preBalances`/`postBalances`, `preTokenBalances`/`postTokenBalances`, `rewards` only when
requested, and no inner instructions, logs, loaded addresses, return data, compute units or cost
units. Agave serializes the `transaction` object with `accountKeys` before `signatures`. sava:
`BlockTxDetails.accounts`, `BlockTx.version()/signatures()/accountKeys()`, `TxAccountKey`,
`AccountKeySource`; fixture `getBlock-accounts-devnet-4.4.0-beta.1.json`, replayed by
`BlockAccountsRpcRequestTests`.

### Observed on Agave 4.2.1

Raw JSON-RPC bodies captured 2026-08-24 from a `solana-test-validator` 4.2.1 (feature-set
`565236538`, the same set mainnet 4.2.0 reported) with `enable_tx_v1` active and then inactive.
These are historical observations; the raw captures remain in the committed Agave fixtures and
offline RPC tests. Local smoke check: `sava-rpc/src/test/solana/v1-live/README.md`.
The gate-off rows were
captured once by hand; the local test-validator activates every gate at genesis.

1. **Version ceiling.** Full `getBlock` with `maxSupportedTransactionVersion` omitted or `0` fails
   the *whole* response with `-32015` when any transaction is v1 — one v1 transaction blinds a
   ceiling-0 caller for the entire slot — and `getTransaction` fails that way for a v1
   transaction. Message text: `Transaction version (1) is not supported by the requesting
   client. Please try the request again with the following
   configuration parameter: "maxSupportedTransactionVersion": 1`. The `signatures` and `none`
   detail levels are served regardless. A ceiling above every version present is accepted:
   mainnet 4.2.0 served full `getBlock` at ceiling 1 and 2 on legacy/v0-only blocks, so
   `MAX_SUPPORTED_TRANSACTION_VERSION` is safe to send before the version it names is active. The version the
   message names is that of the *first* transaction the request could not serve, not the highest
   one present — so on a shared cluster (see "Observed on public devnet" below) a full `getBlock`
   with the ceiling omitted names `0` whenever a neighbouring v0 transaction precedes a v1 in the
   block, and only a ledger carrying nothing but sava's own v1 transactions always names `1`.
2. **Pre-activation write path** (`enable_tx_v1` inactive — mainnet, devnet and testnet as of
   2026-08-24; the feature account `txv1aq4pp281K9um3tnPgkfX8UqtFT6wcVW3hNezGLL` did not exist
   on any of them. Superseded for devnet and testnet on 2026-09-03, see below; mainnet remained
   inactive in that observation). `simulateTransaction` returns `err: "UnsupportedVersion"` with
   `unitsConsumed: 0` and no logs. `sendTransaction` with preflight returns `-32002`
   `Transaction simulation failed: Transaction version is unsupported` (`data.err:
   "UnsupportedVersion"`). `sendTransaction` with `skipPreflight` returns the signature, but the
   transaction is silently discarded by sigverify — at v4.2.1 `agave:perf/src/sigverify.rs`
   `verify_packet` returns false for `TransactionVersion::V1` while the gate is off, and
   `agave:runtime/src/bank.rs` `verify_transaction` plus
   `agave:runtime/src/bank/check_transactions.rs` `filter_v1_transactions` return
   `TransactionError::UnsupportedVersion` — so it never lands and `getSignatureStatuses` stays
   `null`. The RPC's base64 size ceiling already admits 4096-byte v1 payloads before activation
   (`agave:rpc/src/rpc.rs` `decode_and_deserialize`, at v4.2.1, keys the limit on the `0x81` base64
   prefix), so a >1232-byte v1 transaction fails with `UnsupportedVersion`, not a size error.
3. **Absent compute-unit limit.** A v1 transaction whose compute-unit-limit bit is absent fails
   preflight with `InstructionError(0, ComputationalBudgetExceeded)` and `unitsConsumed: 0` — the
   empirical basis for the `TxBuilder` defaults row in "Deliberate divergences: v1 compute budget
   values" below.
4. **kit parity.** `@solana/kit`'s recommended v1 flow
   (`transaction-v1-examples:transaction-v1/ts/kit/src/estimate.ts`: `fillTransactionMessageProvisoryResourceLimits`,
   then `estimateAndSetResourceLimits`) also fills both limits with provisory maxima before
   simulating, so that the message simulates at its final size and cannot fail for want of the
   resources being measured. `TxBuilder`'s default-to-max shape is therefore what kit does too;
   only the explicit `0`-clears-the-bit escape hatch is sava's own.
5. **Costs seen while tightening.** A plain system transfer is 150 CU and loads 149 bytes of
   account data (213 once the recipient exists). A Memo v3 instruction carrying 3000 bytes costs
   ~1,052,946 CU and loads ~75 KB (75,013 bytes) of program data — most of the 1.4M ceiling for
   one instruction, which matters when tightening limits from a simulation.

### Observed on public devnet, Agave 4.3.0-beta.3

`enable_tx_v1` activated on the public clusters: testnet at slot 437,276,256 (2026-09-02
10:39:27 UTC) and devnet at slot 492,480,000 (2026-09-03 11:38:04 UTC). At the 2026-09-03
observation, both nodes reported 4.3.0-beta.3, feature-set `2409014235`. Mainnet returned
`value: null` for the feature account on 4.2.2, feature-set `565236538`; the gate activated there at
slot 447,120,000 (2026-09-15 01:04:23 UTC).

On 2026-09-03 the original seven-case `LiveV1ValidatorCheck` was run against
`api.devnet.solana.com` and passed. That run observed the gate-on behavior on the public cluster:
byte-exact `getTransaction` round trip, fee `5000` base plus the
priority lamports verbatim (`fees=[5000, 10000]` for priority 0 and 5000), a 3236-byte v1
transaction accepted and landed byte-exact, `simulateTransaction` → in-place tighten → execution
agreeing on units, the cleared compute-unit limit refused with `-32002`, and two signatures
charged `2 × 5000 + 5000`. Two differences from a private ledger, neither a v1 behaviour:

- **The named ceiling is context-dependent**, per the refinement in row 1 above. Measured on
  devnet block 492,653,301: ceiling omitted → `-32015` naming `0`; ceiling `0` → `-32015` naming
  `1`; ceiling `1` → the block is served.
- **`loadedAccountsDataSize` is a per-ledger constant** — 142 bytes on devnet for the transfer
  that loads 149 on a fresh local ledger. Not a busy-cluster effect, and nothing to do with the
  recipient, which is a fresh key that exists on neither cluster and so loads nothing
  (`agave:svm/src/account_loader.rs`, a missing account contributes no size). The whole 7-byte
  delta is the system program's own account: `agave:runtime/src/bank.rs` `add_builtin_account`
  returns early when a native-loader account already exists, so each ledger keeps whichever
  builtin name its genesis wrote. Devnet's predates the rename and still holds the 14-byte
  `system_program`, while a fresh `solana-test-validator` genesis — and testnet and mainnet —
  hold today's 21-byte `solana_system_program`. Since v1 carries the budget values in the config
  mask rather than as a ComputeBudget instruction, the only accounts loaded are the fee payer and
  the system program: `64 + 0 + (64 + 14) = 142` against `64 + 0 + (64 + 21) = 149`. The
  simulate-then-tighten flow is what makes this a non-issue: the landed limit is whatever that
  cluster measured.

During that run, `api.devnet.solana.com` enforced a per-method rate limit (`Too many requests for
a specific RPC call`) that the whole-class run tripped within seconds; the cases were run one at
a time.

#### A v1 transaction sava did not write, devnet slot 495,643,187

Committed as `sava-rpc/src/test/resources/rpc_response_data/getBlock-v1-devnet-4.3.0-beta.3.json`,
read by `RoundTripRpcRequestTests.getBlockWithDevnetV1Transaction`.

The v0 entry in the same fixture
sits *after* the v1 in the block, the mirror of slot 492,653,301 above — the pair is what shows the
version `-32015` names is the first entry the request could not serve, not the lowest or the highest
version the block holds.

v1 traffic on devnet is still sparse — a scan of eight recent slots on 2026-09-09 found one v1
transaction among 181 — so a capture is worth keeping rather than re-derived on demand.

## Other sync surfaces (sava-core)

| Java (under `sava-core/.../software/sava/core/`) | Models | Canonical source |
|---|---|---|
| `accounts/SolanaAccounts.java` | native/builtin program IDs, SPL program IDs, sysvar addresses | `agave:reserved-account-keys/src/lib.rs` (`RESERVED_ACCOUNTS`); IDs originate in `solana-sdk:sdk-ids/` |
| `accounts/lookup/AddressLookupTable.java` (+ overlay/root variants) | ALT account layout: 56-byte meta, 256 max addresses, `deactivationSlot == u64::MAX` = active | `solana-sdk:address-lookup-table-interface/`; `agave:account-decoder/src/parse_address_lookup_table.rs` |
| `accounts/sysvar/Clock.java` | Clock sysvar (40 bytes) | `solana-sdk:clock/`; `agave:account-decoder/src/parse_sysvar.rs` `UiClock` |
| `accounts/sysvar/EpochSchedule.java` | EpochSchedule sysvar; strict wincode bool | `solana-sdk:epoch-schedule/`; `wincode` |
| `accounts/sysvar/EpochRewards.java` | EpochRewards sysvar (has in-source sync link) | `solana-sdk:epoch-rewards/`; `agave:account-decoder/src/parse_sysvar.rs` `UiEpochRewards` |
| `accounts/sysvar/Rent.java` | Rent sysvar and checked `minimum_balance` integer/f64 paths | `solana-sdk:rent/` |
| `accounts/token/Mint.java` | SPL Mint, 82-byte packed layout with u32-tag COptions | `spl-token-interface` `state::Mint`; `agave:account-decoder/src/parse_token.rs` |
| `accounts/token/TokenAccount.java`, `AccountState.java` | SPL Account, 165 bytes, explicit memcmp offsets used for `getProgramAccounts` filters | `spl-token-interface` `state::Account`/`AccountState` |
| `tx/Transaction*.java`, `tx/TransactionSkeleton*.java` | legacy + v0 message wire format: 3-byte header, `0x80` version bit, compact-u16 arrays, address-table lookups | `solana-sdk:message/`, `solana-sdk:transaction/`; nearest upstream parser: `agave-sdk:transaction-view/` |
| `tx/V1Transaction.java`, `tx/V1TransactionSkeleton.java`, `tx/TxBuilder*.java` | SIMD-0385 v1 message wire format: `129` version byte, `TransactionConfigMask` + `ConfigValues`, fixed-width instruction headers, trailing signatures, no address-table lookups | `solana-improvement-documents:proposals/0385-transaction-v1.md`; `agave:runtime-transaction/src/runtime_transaction/transaction_view.rs` (`TransactionVersion::V1`) and `agave-sdk:transaction-view/`. Oracles: `sava-core/src/test/solana/v1-message-vectors/` (Rust `solana-message` `v1`, consumed by `V1MessageConformanceTests`), frozen `sava-core/src/test/resources/tx/kit-v1-message-vectors.tsv` (`@solana/kit` 8 differential, consumed by `KitV1VectorTests`; fixture notes in `kit-v1-message-vectors.md`), and committed RPC captures: a local Agave 4.2.1 validator block and a public-devnet block carrying a third party's v1 transaction (`sava-rpc/src/test/resources/rpc_response_data/`). Original live checks ran against local 4.2.1/4.2.2/4.3.0-beta.3 validators and public devnet — see "Observed on Agave 4.2.1" and "Observed on public devnet" above. `LiveV1ValidatorCheck` now retains one optional local smoke check |
| `tx/MessageBuilder.java`, `tx/MessageBuilderImpl.java` | a SIMD-0385 v1 message without a transaction around it, to be signed and carried as data, such as the one a programmatic signer's authority signs | the message format as in the row above; what that program accepts: `programmatic-signer:interface/src/message/` and `program/src/processor/execute.rs`. Oracles, both from before the program was split (see Known gaps): `sava-core/src/test/resources/tx/programmatic-signer-devnet-messages.tsv`, messages it verified on devnet, and its CLI golden, in `MessageBuilderTests` |
| `tx/V2Transaction.java`, `tx/V2TransactionSkeleton.java`, `tx/V2TxBuilder.java`, `tx/SignatureScheme.java`, `tx/SignerKey.java`, `accounts/MlDsa44.java`, `accounts/MlDsa44Signer.java` | SIMD-0759 v2: the v1 message under version byte `0x82`, then a typed signature entry per signer; typed signer addresses; the ML-DSA-44 key derivation from a seed, and ML-DSA-44 signing with the signer's address as context, or with the caller's context for data that is not a transaction | `solana-improvement-documents:proposals/0759-typed-transaction-signers.md`; FIPS 204 for the signature, its context and `mu`; `blueshift-gg/solana-sdk` `typed-signature/`, `ml-dsa-keypair/`, `message/src/versions/` and `transaction/src/txid.rs` until `anza-xyz/solana-sdk` holds them; nearest upstream parser: `transaction-view/` in `blueshift-gg/agave-sdk`. Oracles: the seed-to-address vector in `ml-dsa-keypair/`, in `MlDsa44Tests`; what a node did with each layout, `sava-core/src/test/resources/tx/v2-edgenet-transactions.tsv`; and the `v2_*` fuzz seeds, with the IDs edgenet served them under, in `V2TransactionSkeletonTests` |
| `encoding/CompactU16Encoding.java` | short_vec / ShortU16 encoding | `solana-sdk:short-vec/` |
| `rpc/Filter.java`, `MemCmpFilter.java`, `DataSizeFilter.java` | `getProgramAccounts` filters; 128-byte memcmp cap | `agave:rpc-client-types/src/filter.rs` (`MAX_DATA_SIZE = 128`, checked in `RpcFilterType::verify`; `rpc-client-api` only re-exports it) + server enforcement in `agave:rpc/src/filter.rs` (`filter_allows`) |
| `zk/ElGamal.java` | ElGamal/Pedersen/AE byte-length constants used by confidential extensions | `solana-zk-sdk` `encryption::*` — crates.io only, pinned in `agave:Cargo.toml` (`solana-zk-sdk = "8.1.0"` at v4.5.0-rc.1), which takes these lengths from `solana-zk-sdk-pod` (`0.1.2`); agave's `zk-sdk/` was deleted in `a2ce908cfa` |
| `accounts/PublicKey.java`, `accounts/PublicKeyBytes.java`, `accounts/AccountWithSeed.java`, `accounts/lookup/AccountIndexLookupTableEntry.java`, `accounts/lookup/AccountIndexLookupTableView.java` | PDA derivation (32-byte seeds; 16 total seeds including the bump, so canonical find accepts 15 caller seeds; bump search 255..1; `"ProgramDerivedAddress"` marker; off-curve check); system create-with-seed UTF-8 bytes, rejection of unpaired Java UTF-16 surrogates to preserve Rust `&str` semantics, and illegal-owner marker guard; the ASCII off-curve helper reserves one of the 32 seed bytes for its nonce and applies the same owner guard; natural order (`compareTo` of every `PublicKey` implementation, the lookup-table entry and view included): lexicographic over the 32 bytes as unsigned values | `solana-sdk:address/src/lib.rs` (`create_with_seed`, the `Ord` derived on `Address`); `address/src/syscalls.rs` (`create_program_address`) |
| `crypto/ed25519/Ed25519Util.java` | ed25519 decompression verdict backing the PDA off-curve check, plus public-key derivation for Ed25519 `Signer`s | TweetNaCl/curve25519-dalek `decompress` semantics per `solana-sdk:address/src/lib.rs` `is_on_curve` — see Ed25519 hardening below |
| `borsh/Borsh.java`, `borsh/RustEnum.java` | borsh spec: u32-prefixed strings/vecs, 1-byte Option tags, enum discriminants | `borsh` crate spec as used by agave/SPL |
| `programs/Discriminator.java` | 8-byte Anchor sighash, 4-byte native enum tags | Anchor framework convention (not agave) |

## Transaction hardening (sava-core `tx/`)

The locked Rust generator in `sava-core/src/test/solana/legacy-message-vectors` records that
current Solana `VersionedTransaction` decoding accepts 127 legacy/v0 signatures but rejects 128
because the high first byte is reserved for version discrimination. Sava deliberately retains its
published permissive builder behavior at that boundary and for overflowing account/header
counts: it emits narrowed bytes so callers can construct and analyze invalid transactions,
leaving submission validation to the RPC. The array-based lookup is the exception: a lookup
table holds at most 256 accounts, so `AccountIndexLookupTableEntry.lookupAccountIndexOrThrow`,
which the `AccountIndexLookupTableEntry[]` overload of `Instruction.serialize` uses, rejects an
index outside 0 to 255.

### Deliberate divergences: v1 compute budget values

SIMD-0385 makes every unset `TransactionConfigMask` bit mean the minimum value, and agave reads
them that way (`runtime-transaction/src/transaction_meta.rs`: `unwrap_or(0)` for
the priority fee, compute-unit limit and accounts-data-size limit; `unwrap_or(HEAP_LENGTH)` for the
heap). A 0 compute-unit limit is valid at every validation layer but fatal at the first metered
instruction — `svm/src/transaction_processor.rs` seeds the compute meter with the limit itself,
with no floor and no upfront allowance, and `consume_checked` fails whenever the meter is below the
charge. Only an empty or precompile-only transaction can succeed with one. These values are
therefore correct on the wire and useless as construction defaults, and sava splits the difference
deliberately. **These are intentional; do not "fix" them toward the canonical implementations.**

| surface | sava | agave / SIMD-0385 | why |
|---|---|---|---|
| `TransactionSkeleton` readers for an absent bit | `0` for fee, CU limit and data size | same | faithful to the wire |
| `TransactionSkeleton#heapSize()` for an absent bit | `0` | `32KiB` (`MIN_HEAP_FRAME_BYTES`) | heap is the only value whose absent and effective readings differ, so the reader must pick one: it reports what was *requested*. Reporting the effective 32KiB would make `prototypeTransaction` write a heap ConfigValue the source never had, and would split v1 from sava's legacy reader, which already returns `0` when no `RequestHeapFrame` instruction is present. An explicit 32KiB and no request behave identically at runtime |
| `TxBuilder` defaults | CU limit `1_400_000`, data size 64MiB, both always serialized; fee and heap unset | unset stays unset | reserves both slots so they can be updated in place after simulating, and keeps the built transaction executable; `0` is the explicit clear. Verified on 4.2.1: the cleared bit fails preflight with `ComputationalBudgetExceeded` at 0 units, and `@solana/kit` fills the same provisory maxima before simulating — items 3 and 4 under "Observed on Agave 4.2.1" |
| `TransactionSkeleton#prototypeTransaction` on a v1 source | carries `0` through verbatim | n/a | preservation, not construction — a rebuilt transaction must equal its source |
| `Transaction#setPriorityFeeLamportsFromComputeUnitPrice` on v1 with an absent CU limit | prices against `1_400_000` | no counterpart; v1 fees are absolute lamports, never price × limit | pricing, not preservation — a fee of `0` for a transaction that cannot execute is useless, and `1_400_000` is what `TxBuilder` would have written |
| an explicit legacy/v0 `SetComputeUnitLimit(0)`, when deriving a priority fee | treated as absent: falls back to the per-instruction default | taken verbatim as a 0-unit budget | same reason. A 0-unit budget cannot execute a single metered instruction, so deriving a fee against it is pointless; the useful reading of an explicit zero is "no limit stated". Note this affects fee *derivation* only — `computeUnitLimit()` still reports the 0 that is on the wire |

### v1 sanitization: rule → error mapping

Upstream's own v1 rejection rules, with the exact error each one raises, are in
`solana-sdk:message/src/versions/v1/message.rs` — `Message::validate` (the rule bodies) and its
`#[cfg(test)] mod tests` (`sanitize_*`, which pin the rule-to-variant mapping). `Sanitize for
Message` is just `validate()?`, so every rule surfaces through
`From<MessageError> for SanitizeError` in `solana-sdk:message/src/versions/v1/error.rs`: that
conversion, not the rule, decides `InvalidValue` vs `IndexOutOfBounds`. Constants come from
`v1/mod.rs` at `message@v4.5.0` (`MAX_SIGNATURES = 12`, `MAX_ADDRESSES = 64`, `MAX_INSTRUCTIONS = 64`,
`MIN_HEAP_SIZE = 32KiB`, `MAX_HEAP_SIZE = 256KiB`). This mapping is more useful parity evidence
than any byte vector, because it is the one part of v1 that a wire fixture cannot express.

The table reads `solana-message` 4.5.0, the pin of `sava-core/src/test/solana/v1-message-vectors/`.
`solana-message` 6.0.0, which agave 4.5 pins, no longer does what rows 1 to 3 and 6 to 8 say: it
deletes `MAX_SIGNATURES`, `MAX_ADDRESSES` and `MAX_INSTRUCTIONS`, drops the signature cap, the
duplicate-address rule and both heap-size rules from `validate`, and caps addresses and
instructions at 255 (`git diff message@v5.0.0 message@v6.0.0 -- message/src/versions/v1/`). That
generator imports the three constants, so it does not compile against 6.0.0. From 4.5 the
network's limits are in `agave:runtime-transaction/src/transaction_limits.rs`; the table has not
been re-derived from there.

Note the layering before reading the table: upstream `deserialize` enforces **only** the two config-mask
rules; every population and index rule below lives in the separate `sanitize`/`validate` pass, which
decoding never calls. Sava has no `sanitize` entry point at all — it splits the same rules by whether
a violation still yields a faithful parse (see `V1TransactionSkeleton#deserialize`), so "sava
accepts, reports via `exceeds*Limit()`" is the deliberate stance for population limits, not an
unimplemented check.

Rules are listed in `validate()` evaluation order, then the two deserialization-time rules.

| # | condition rejected | upstream `MessageError` | `SanitizeError` | sava today |
|---|---|---|---|---|
| 1 | `num_required_signatures > 12` | `TooManySignatures` | `IndexOutOfBounds` | accepts; reports via `Transaction#exceedsSignatureLimit()`; `TxBuilder` rejects when `strict` |
| 2 | `instructions.len() > 64` | `TooManyInstructions` | `IndexOutOfBounds` | accepts; reports via `Transaction#exceedsInstructionLimit()`; `TxBuilder` rejects when `strict` |
| 3 | `account_keys.len() > 64` | `TooManyAddresses` | `IndexOutOfBounds` | accepts; reports via `Transaction#exceedsAccountLimit()`; `TxBuilder` rejects when `strict` |
| 4 | `num_addresses < num_required_signatures + num_readonly_unsigned` | `NotEnoughAddressesForSignatures` | `IndexOutOfBounds` | **enforced** in `V1TransactionSkeleton.deserialize` (`IllegalStateException`) — it partitions the address array, so violating it mis-assigns privileges |
| 5 | `num_readonly_signed >= num_required_signatures` (includes `num_required_signatures == 0`) | `ZeroSigners` | `InvalidValue` | **enforced** in `V1TransactionSkeleton.deserialize` (`IllegalStateException`); `V1Transaction.isV1` additionally requires `data[1] != 0`, so a 0-signer message is not even dispatched as v1 |
| 6 | duplicate addresses in `account_keys` | `DuplicateAddresses` | `InvalidValue` | no check anywhere; parse stays faithful (duplicates appear twice in `parseAccounts`), and `TxBuilder` cannot emit them because it merges metas by key |
| 7 | `heap_size % 1024 != 0` | `InvalidHeapSize` | `InvalidValue` | `heapSize()` reports the wire value unchecked; `TxBuilder#heapSize` rejects when `strict` (0 clears the request) and `V1Transaction#setHeapSize` rejects unconditionally, both via `TxBuilderImpl.checkHeapSize` |
| 8 | `heap_size` outside `[32KiB, 256KiB]` | `InvalidHeapSize` | `InvalidValue` | same as 7 — `checkHeapSize` applies both bounds and the 1KiB alignment together |
| 9 | `account_keys` empty (`len - 1` underflows) | `NotEnoughAccountKeys` | `InvalidValue` | unreachable upstream: rules 4 and 5 already reject every empty-address header. Sava rejects the same inputs transitively through rule 4 |
| 10 | `program_id_index >= num_addresses` | `InvalidInstructionAccountIndex` | `IndexOutOfBounds` | **enforced** at parse by `requireIncludedProgramAccount` (`IndexOutOfBoundsException`), for every instruction including ones a discriminator filter skips |
| 11 | `program_id_index == 0` (fee payer invoked as program) | `InvalidInstructionAccountIndex` | `IndexOutOfBounds` | skeleton has no check — index 0 is a real account, so the parse is invalid-but-faithful. `TxBuilderImpl.createTransaction` refuses to emit one, unconditionally, not gated on `strict` |
| 12 | instruction accounts `> 255` | `InstructionAccountsTooLarge` | `InvalidValue` | unrepresentable on the wire (the `u8` count field), so no parse can observe it; `TxBuilderImpl.createTransaction` rejects unconditionally |
| 13 | instruction data `> 65535` | `InstructionDataTooLarge` | `InvalidValue` | unrepresentable on the wire (the `u16` length field); `TxBuilderImpl.createTransaction` rejects unconditionally where the field is written |
| 14 | instruction account index `>= num_addresses` | `InvalidInstructionAccountIndex` | `IndexOutOfBounds` | **enforced** by `requireIncludedInstructionAccount` (`IndexOutOfBoundsException`) in the views that materialize account metas; the `*WithoutAccounts` views step over the index bytes without reading them, so they neither validate nor need to — instruction boundaries come from the fixed-width headers |
| 15 | any config-mask bit outside bits 0-4 (`has_unknown_bits`) | wincode `invalid_value`, raised in `read` before `validate` ever runs | n/a — never becomes a `SanitizeError` | **enforced** in `V1TransactionSkeleton.deserialize` (`IllegalStateException`): the ConfigValues block is sized from the mask, so an unknown bit shifts every later offset |
| 16 | exactly one of the two priority-fee bits (`has_invalid_priority_fee_bits`) | wincode `invalid_value`, same path as 15 | n/a | **enforced** in `V1TransactionSkeleton.deserialize` (`IllegalStateException`) |

Boundaries upstream pins on the accept side, and which sava's fixture should keep matching: exactly
64 addresses, exactly 64 instructions, and heap sizes of exactly `MIN_HEAP_SIZE`, exactly
`MAX_HEAP_SIZE`, and 65536 are all valid.

Three further observations from that module worth carrying:

- `validate()` deliberately does **not** re-check the config mask. Upstream's comment is explicit: the
  mask is regenerated from the typed `TransactionConfig` on serialization, so a malformed mask can
  only exist in raw wire bytes and is a deserialization-layer rule. Sava places rules 15 and 16 at the
  same layer for the same reason.
- `MessageError::InvalidProgramIdIndex` is never returned by `validate` — both program-id failures
  (rules 10 and 11) return `InvalidInstructionAccountIndex`. It would map to `IndexOutOfBounds` either
  way, so the mapping is unaffected, but do not sync a rule to that variant on name alone.
- `BufferTooSmall`, `InvalidVersion`, `TrailingData`, `TransactionTooLarge`, `InvalidConfigMask` and
  `InvalidConfigValue` are declared in `MessageError` but unused in the current solana-sdk tree; they
  have no upstream rule to mirror. Sava's nearest equivalents are `V1Transaction.isV1`'s exact `0x81`
  discriminator, the signature-block boundary check in `V1TransactionSkeleton#signaturesOffset`
  (which is what catches trailing or truncated bytes), and `Transaction#exceedsSizeLimit()` against
  `MAX_SERIALIZED_LENGTH_V1 = 4096`.

## Ed25519 hardening (sava-core `crypto/ed25519/`)

`Ed25519Util.isNotOnCurve` gates PDA derivation (`PublicKey.findProgramAddress` rejects
on-curve candidates) and `generatePublicKey` backs Ed25519 `Signer`s and the vanity workers — a
wrong verdict on either side is money-critical. The decompression semantics are
TweetNaCl/curve25519-dalek's, and therefore Solana's (`solana-pubkey`
`bytes_are_curve_point`): mask the sign bit, reduce y mod p, decompress. Small-order
points are ON curve; each of the 19 non-canonical y magnitudes p..p+18 takes the verdict
of its reduced form (12 on, 7 off). This deliberately diverges from BouncyCastle's
`validatePublicKeyPartial`, which pre-rejects y ∈ {0, 1, p−1, the two order-8 y values}
and anything non-canonical; any BC-based differential must exclude that set. Do not
"fix" the divergence — it would change which PDAs derive.

Tests (`Ed25519UtilTests`) follow the differential-oracle convention with two independent
references: BouncyCastle `org.bouncycastle.math.ec.rfc8032.Ed25519` (decompression
verdicts on canonical points; key generation against random and structured seeds plus the
RFC 8032 §7.1 vectors) and an in-test `BigInteger` Euler-criterion oracle covering the
full input domain, including the torsion points and non-canonical encodings BC refuses to
judge.

`SolanaEd25519CurveConformanceTests` adds a direct, pinned upstream oracle. Its committed
1,364-row fixture is generated by the locked Rust program under
`sava-core/src/test/solana/ed25519-vectors` from `solana-pubkey` 4.2.0's host SDK
predicate and `solana-curve25519` 4.0.1's Edwards validator, the backend called by Agave
v4.2.0's curve-point-validation syscall. The generator requires those two upstream
verdicts to agree for every row. Both wrappers currently reach the same pinned dalek
decompressor, so their equality checks Solana wrapper parity, while the existing
`BigInteger` oracle remains the independent mathematical differential. This checks the
shared 32-byte membership semantics; it does not claim SBF ABI, memory-translation,
compute-metering, or feature-activation coverage. Since `solana-address` 2.9.1 (`2f31b1e5`; Agave
5.0 pins 2.10.0) the host SDK predicate calls `is_valid_vartime` of the `solana-ed25519` crate, whose
source calls it equivalent to `decompress().is_some()`, non-canonical encodings included. The fixture
predates that change and has not been checked against it.

- `./gradlew :sava-core:fuzzEd25519` — Solana PDA membership against BouncyCastle on
  its valid domain and the full-domain BigInteger decompression reference, plus key
  generation against BouncyCastle.
- `./gradlew :sava-core:fuzzEd25519Jdk` — RFC 8032 seed-to-public-key derivation against
  SunEC after exact-seed readback. It is deliberately not a PDA membership oracle.
- `./gradlew :sava-core:pitestEd25519` — PIT over `Ed25519Util`, `Scalar25519`, `Codec`.
  Baseline 2026-07-16: 940 mutations, 99% detected, 0 without coverage; the survivors
  (12 baseline keys as of 2026-07-18) are equivalent-in-context — static-initializer
  precompute construction, defensive carry passes, and verdict-invisible arithmetic no
  input reachable through the public API can distinguish; reasons grouped in
  `sava-core/config/pitest/README.md`.

## Alpenglow (active on every public cluster)

Alpenglow (SIMD-0326 Votor consensus, plus SIMD-0357 VAT, SIMD-0384 migration, SIMD-0387
BLS vote keys, SIMD-0388 BLS syscalls) replaced TowerBFT and PoH with off-chain
BLS-signed votes and finalization certificates. Feature gates in `agave:feature-set/src/lib.rs`:
`alpenglow` = `A1pengvuM6JEcyNuTnMqepBKhwHE3N6PmUrdATGawhJS` and
`bls_pubkey_management_in_vote_account` = `AnAP9zPV4KL7czAPQbFhpDKV2tx7g4UGNbK9wvXwjaRo`, which
governs the `VoterWithBLS` path below. Status probed 2026-10-24 through each cluster's
public RPC (`getAccountInfo` on the `alpenglow` feature account, `getAgGenesisCert`,
`getEpochInfo`, `getVersion`):

| cluster | activated at slot | epoch | genesis certificate slot | nodes |
|---|---|---|---|---|
| mainnet-beta | 459,648,000 (block time 2026-10-21T13:36:05Z) | 1064 | 459,652,999 | agave 4.3.2 |
| devnet | 504,144,000 | 1167 | 504,148,999 | 4.4.0-beta.1 |
| testnet | 444,620,256 | 1042 | 444,625,255 | 4.4.0-beta.1 |

The migration began at activation plus `MIGRATION_SLOT_OFFSET` (5,000 in a release build, 32
under `dev-context-only-utils`; `agave:votor-messages/src/migration.rs`), and each genesis
certificate names the last slot before it (the genesis block is the latest ancestor below the
migration slot). Epochs come from each cluster's `getEpochInfo` (`absoluteSlot − slotIndex`),
not from dividing the slot by 432,000: testnet's epoch 0 did not start at slot 0. The related
gates activated on mainnet months earlier: SIMD-0185 vote account v4 (epoch 949), SIMD-0387 BLS
key management (999), SIMD-0337 fast-leader-handover block markers
(`discard_unexpected_data_complete_shreds` = `disCA4efguFL6Wqa4pGdG7jpjC7C5uiKzKnhEBqchBe`, 1005),
SIMD-0357 VAT (1006). The agave wiki's feature-gate tracker (`feature-gate-tracker-schedule.json`,
`e2968a3`, read 2026-10-24) lists SIMD-0326 as needing Agave ≥ 4.3.0 or Firedancer ≥ v26.10.4,
with Frankendancer not supported; the Foundation guide says neither Firedancer nor Frankendancer
was supported for the migration, and the tracker's Firedancer minimum is a release tagged after
the switch. Mainnet has also run 200 ms slots since
epoch 1053 (2026-10-09, SIMD-0525, all four gates live; `agave:runtime/src/slot_params.rs`), so
an epoch takes about 24 hours and the 150-block blockhash window about 30 seconds. The Solana
Foundation's consumer guide is `solana-com:apps/media/content/upgrades/alpenglow.mdx`.
**Policy (owner, 2026-09-24): sava carries whatever activation breaks for an existing
caller — the vote-credit parsing below — and leaves Alpenglow-only surfaces
(`getAgGenesisCert`) unimplemented until a consumer needs one.** `getRankMap` (agave
`0cc6cf3acc`, 2026-10-06; `getVatActiveSetRankMap` since `7c517a4b5f`, v4.5.0-beta.0) falls under the same
rule.

What activation changed for this library, on every public cluster:
- **Vote-credit history carries a marker no signed reader can hold.** At the migration
  epoch agave pushes `AG_MIGRATION_EPOCH_CREDIT` = `(Epoch::MAX, u64::MAX, u64::MAX)` into
  the `epoch_credits` of every vote account paid an Alpenglow reward during that epoch
  (`ensure_marker` at v4.5.2, removed in 5.0, reached from `increment_credits` in
  `agave:runtime/src/block_component_processor/vote_reward.rs`), and `getVoteAccounts`
  serialises the tuple as plain JSON numbers, so the marker arrives as three
  `18446744073709551615` values and stays in the answer while it sits inside the RPC's
  credit window (`MAX_RPC_VOTE_ACCOUNT_INFO_EPOCH_CREDITS_HISTORY` = 5 entries,
  `agave:rpc-client-types/src/request.rs`, applied in `agave:rpc/src/rpc.rs`), one of which
  the marker itself occupies. Below sava-rpc 25.11.2, `EpochCredits.parse` read each field
  with the signed `readLong`, which threw `value is too large for long` on any answer carrying
  it: every unfiltered `getVoteAccounts` call for as long as the marker sits inside the window.
  Mainnet, probed 2026-10-24 in epoch 1066: 658 of 664 current vote accounts carried the marker
  in the window `[1064, marker, 1064, 1065, 1066]`, and the published sava-rpc 25.12.0 parsed the
  live payload (664 current, 14 delinquent). Those windows clear at each account's epoch-1068
  entry, but six staked delinquent accounts (about 289k SOL together) carry the marker in
  windows that move only when they earn credits again, and the default response lists staked
  delinquents, so for a consumer on sava-rpc below 25.11.2 the unfiltered failure has no end
  date: upgrading is the only fix.
- **The unit of `epochCredits` changed with the migration, and the migration epoch can appear
  twice.** After the migration, `increment_credits` adds each block's vote reward in lamports
  (the validator half of `calculate_reward`, plus the leader's share for the leader), not vote
  credits; agave's own CLI labels those deltas `lamports earned` and classifies rows by epoch
  against the migration epoch (`get_epoch_history` in `agave:cli-output/src/cli_output.rs`),
  consulting the marker only for the migration epoch's own rows. An account paid an Alpenglow
  reward during the migration epoch gets the marker and then an entry
  `(migration_epoch, reward + final_tower_credits, final_tower_credits)`, so its `credits` is
  continuous across the marker and that epoch has a TowerBFT half and an Alpenglow half; an
  account first paid in a later epoch gets no marker and its first lamport row follows the
  TowerBFT rows directly. The five-row RPC window drops the marker after four more epochs while
  it can keep the Alpenglow half, so a migration-epoch row with no marker in view cannot be
  classified from the window alone. Per-row `credits − previousCredits` stays valid within one
  unit; a sum, difference or comparison across the switch, or a map keyed by epoch, is not. The
  stake program's `credits_observed` inherits the unit, since it tracks the vote account's
  latest credits (`agave:runtime/src/inflation_rewards/points.rs`), and is documented at
  `StakeAccount.creditsObserved` in idl-clients-spl. `EpochCredits` and `VoteAccount` carry the
  consumer-facing version.
- **`lastVote` and `rootSlot` stay current.** For every validator in a block's reward
  certificate (`RewardState::update_votes`, at the reward slot) and every signer of a
  finalization certificate a block carries (`FinalCertState::update_account`), `vote_reward.rs`
  (`maybe_update_votes`, `maybe_update_root`) replaces the on-chain `votes` with one `LandedVote`
  at the greatest of the certificate slot, the last vote and the root; only the finalization
  path advances `root_slot`. So the `current`/`delinquent` split of
  `getVoteAccounts` (`DELINQUENT_VALIDATOR_SLOT_DISTANCE`) still works; live, `lastVote` sat
  within about ten slots of the head. jsonParsed vote accounts
  (`agave:account-decoder/src/parse_vote.rs`) carry the SIMD-0185 v4 commission and collector
  fields and `blsPubkeyCompressed`; `prior_voters` is always empty; the `votes` list holds that
  one entry rather than emptying.
- **Commitment levels.** On an Alpenglow agave node `confirmed` and `finalized` both move when
  votor roots a block covered by a finalization certificate, through two channels: `finalized`
  from the commitment cache (`CommitmentType::Rooted` in `agave:core/src/commitment_service.rs`
  sets `highest_confirmed_slot`, `root` and `highest_super_majority_root` to the same slot) and
  `confirmed` from the optimistically-confirmed bank, which `agave:votor/src/root_utils.rs`
  advances by sending `BankNotification::OptimisticallyConfirmed(new_root_slot)` "to keep
  compatibility with the RPC API", with a note that OC may be deprecated in future. Tags through
  v4.5.0-alpha.2 send `Rooted` before the OC notification; `fa399f89f9` (first in v4.5.0-alpha.3) publishes
  `Rooted` only after replay applies the root, so either level may briefly lead the other, and
  no 32-slot gap stands between them. `processed` is the slot of the node's own notarize vote
  (`CommitmentType::Notarize` → `set_slot`; a non-voting RPC node makes the same decision
  without sending a vote). The Foundation guide says `confirmed` and `finalized` "describe the
  same state", that `processed` is unchanged, and that `confirmed` "is removed in a later
  release" with new code to read `finalized`; agave itself has not deprecated the level.
- **`getSignatureStatuses`.** `confirmations` is `get_confirmation_count(slot).or(Some(0))`
  until the slot is rooted and `null` after (`agave:rpc/src/rpc.rs`), and the per-block lockout
  map it reads is never filled under Alpenglow, so the value is 0 until finalized and then
  absent; `confirmationStatus` can go `processed` → `finalized` with `confirmed` at most
  transient. `TxStatus` and `TxSig` document this.
- **`getBlockCommitment` is dead.** The per-block lockout array is never written for any slot
  after the Alpenglow genesis, so the answer is `{"commitment":null,"totalStake":0}` on a node
  started after the switch (live mainnet, 2026-10-24) and `null` with a stale TowerBFT total on
  one that ran through the migration (code reading: only a restart resets
  `BlockCommitmentCache`). agave, its Rust client, Kit and solana.com have not deprecated the
  method; sava removed `getBlockCommitment` and `BlockCommitment` in 25.13.0 (deprecated for
  removal and then dropped in the same release, on the owner's call) because no Alpenglow
  depth metric exists: finality is read from `getSignatureStatuses` or at
  `Commitment.FINALIZED`. For a TowerBFT test validator the array was `[u64; 32]`, index `n − 1`
  the stake with confirmation count `n` and index 31 the rooted stake
  (`agave:runtime/src/commitment.rs`).
- **TowerBFT RPC cleanup upstream.** agave commit `1513b7a5bb` (first in v4.5.0-alpha.3, so in
  every 4.5 tag since) removes `tpu_vote`
  from `RpcContactInfo`, deprecates `RpcTransactionLogsFilter::AllWithVotes` ("Alpenglow has no
  vote transactions; use `All`"), documents `RpcVote` as a legacy payload kept until the next
  major release, keeps `voteSubscribe` registered with an empty `notify_vote` and turns
  `--rpc-pubsub-enable-vote-subscription` into a no-op (so 4.5 accepts the subscription by
  default and never notifies it, where every release through v4.5.0-alpha.2 refuses it with
  `-32601` unless started with that flag), and makes `getHealth` compare only against Votor's
  highest finalized slot; `ca21544655` stops binding and advertising the UDP TPU vote socket.
  5.0 (`cc762939d6`) removes `RpcVote`, the flag, `voteSubscribe` and `allWithVotes`. 4.3.x and
  4.4.x RPC servers still send `tpuVote` (3,345 of 3,922 mainnet nodes on 2026-10-24), while `tpu` and
  `tpuForwards` have been `null` from every agave ≥ 4.0 server (`tpu: None`,
  `tpu_forwards: None` in `agave:rpc/src/rpc.rs`).
- `getAgGenesisCert` (`agave:rpc/src/rpc.rs`, shipped in agave 4.2.0) returns the finalized
  bank's genesis certificate — the ≥ 82 % genesis-vote aggregate that names Alpenglow's genesis
  block (SIMD-0384): `{block: {slot, blockId}, signature: {bitmap, signature}}`
  (`agave:votor-messages/src/wire.rs`; camelCase keys since 4.3.0, from `dce3730aad` on master
  with the v4.3 backport `0ca0646bde`, while 4.2.x serialized `block_id`); every public cluster
  now returns one, for the slots in the table above. `getVatActiveSetRankMap` (`getRankMap` in the
  4.5 alphas, agave `0cc6cf3acc`; `-32601` on 4.3.2) returns an epoch's validators ordered by
  Alpenglow rank with vote and node keys, the compressed BLS key and stake, the rank being the index
  into certificate bitmaps. Both are deliberately unimplemented — see the policy above.
- Vote program: `VoteAuthorize::VoterWithBLS` (48-byte pubkey + 96-byte proof-of-possession
  over `"ALPENGLOW" || vote_pubkey || bls_pubkey`); BLS verification adds 34,500 CUs and the
  vote program left static builtin cost modeling. Once the migration succeeded the program
  rejects `TowerSync`, `TowerSyncSwitch` and the legacy vote instructions
  (`agave:programs/vote/src/vote_processor.rs`), so vote transactions no longer land and no
  longer count in blocks or performance samples. `TransactionSkeletonParseTests` keeps a
  pre-activation `TowerSync` capture as an offline parser fixture.
- VAT (SIMD-0357): 0.8 SOL per epoch at 200 ms slots (`vat_to_burn_per_epoch` in
  `agave:runtime/src/slot_params.rs`; 1.6 SOL at 400 ms) deducted from each vote account and
  burned, so the Foundation guide tells validators to hold at least 0.8 SOL above rent
  exemption; active validator set capped at 2,000.
- **`Clock.unix_timestamp` has a new source.** Under TowerBFT it was the stake-weighted median
  of the timestamps validators attached to their votes; under Alpenglow the leader writes a
  nanosecond timestamp into its block footer, which replay rejects unless it is strictly after
  the parent's and at most twice the slot time elapsed since the parent past it
  (`enforce_nanosecond_clock_bounds`, `nanosecond_time_bounds` in
  `agave:runtime/src/block_component_processor.rs`), and `update_clock_from_footer`
  (`agave:runtime/src/bank.rs`) stores it truncated to whole seconds, never decreasing from
  parent to child but commonly repeated across consecutive 200 ms blocks, taking
  `epoch_start_timestamp` from it at epoch boundaries. The layout is unchanged; `Clock`'s
  javadoc carries the consumer-facing version.
- Test tooling: `solana-test-validator` 4.2.x through 4.4.x runs TowerBFT unless started with
  `--alpenglow`; from agave 4.5 (`fd2f68b6ee`, v4.5.0-alpha.2) Alpenglow is on at genesis and
  the flag has no effect. Through 4.5 `--deactivate-feature` with the gate's id still gives a
  TowerBFT genesis (`test_deactivate_features` in `agave:test-validator/src/lib.rs` at v4.5.2);
  5.0 refuses `--alpenglow` and no longer has the `Tower` of `agave:core/src/consensus.rs`.
  Surfpool serves `confirmed` one block below the tip, and since v1.7.0 `finalized` too while the
  Alpenglow feature is active, 31 blocks below it otherwise; slots a time travel skipped do not
  count (`slot_for_commitment` in `surfpool:crates/core/src/surfnet/svm.rs`, v1.11.0, read
  2026-12-22). Its `getVoteAccounts` (`surfpool:crates/core/src/rpc/minimal.rs`) returns empty
  lists, so the marker path is covered only by the fixtures and the fuzz seed.

Explicitly unchanged: all sysvar layouts (Clock, EpochSchedule, EpochRewards, Rent,
StakeHistory, SlotHashes, LastRestartSlot), the transaction wire format, recent-blockhash
expiry (150 blocks, about 30 seconds at 200 ms), user transaction fees, `RewardType`,
`RpcPerfSample.numNonVoteTransactions` (which now equals `numTransactions`), and the `sdk-ids`
and `reserved-account-keys` sets (no new program or sysvar id). Canonical sources:
`agave:votor-messages/src/` (wire format, certificates, migration phases),
`agave:votor/src/` and `agave:core/src/commitment_service.rs` (commitment),
`agave:runtime/src/block_component_processor/vote_reward.rs` (credits, votes, roots; from 5.0 also
`agave:vote/src/vote_state_view_mut.rs`), and the SIMD files in the solana-improvement-documents
repo.

## Known gaps / candidate work

- v1 account limit: SIMD-0596 raises the v1 lock limit from 64 to 96 accounts and SIMD-0743 to
  128, each behind a gate. The 4.5 branch has only the first, as
  `increase_tx_v1_account_lock_limit` (read in `agave:runtime/src/bank.rs`). Master has
  `increase_tx_v1_account_lock_limit_96` (`28mfE1G1NQXsPZCEFSUe2YdX35v3ZVSKvqZBKQfq7HFp`, the id
  the 4.5 branch has too) and `increase_tx_v1_account_lock_limit_128`
  (`CqijsG1WUeeLRtFNE89UdY7Z1cnhJ4WLgrSS4knP4xSY`), read in
  `agave:runtime-transaction/src/transaction_limits.rs`, where the second without the first
  leaves 64. On 2026-12-23 neither id was an account owned by the feature program on mainnet,
  testnet or devnet. A 4.5.1 node already admits 96 when it builds the transaction
  (`MAX_V1_ACCOUNTS` in that file). Agave master applies the gated limit there since `637c39d828`
  (2026-12-18): its `sendTransaction` and `simulateTransaction` refuse a transaction above it with
  -32602, `skipPreflight` or not (5.0.0 in `agave:CHANGELOG.md`). `TxBuilder`'s strict mode and
  `Transaction.exceedsAccountLimit()` apply 64, whatever the format.
- v1 size limit: SIMD-0742 (merged 2026-11-30, status `Draft`, no feature key) raises the v1
  limit from 4,096 to 8,192 bytes behind a feature gate. The Solana Foundation's roadmap of
  2026-12-17 (`solana-com:apps/media/content/posts/solana-accelerates-post-quantum-roadmap-to-february-including-consensus.mdx`)
  targets January 2027 for it and names 12 KB for February. SIMD-0791 (pull request 791, opened
  2026-12-23, not merged) proposes those 12,288 bytes for v1 and v2, behind another gate and on
  top of SIMD-0742.
  State on 2026-12-23. In Agave the gate is only on branches of `anza-xyz/agave-block-production`
  and of the prototype's fork, `apfitzge/agave`. On `SIMD_0742_transaction_8kib_limit`, where pull
  requests 103 to 106 are merged, pull request 136 gave it the placeholder id
  `TxV18KiBSizeLimit11111111111111111111111111` on 2026-12-22, because the limit "should not be
  activatable in the coming release" and should wait two more; its author wrote on 106 that the
  plan is the 5.1 release. The gate is named `tx_v1_8k_size_limit_enabled` there. On
  `postquantum_transactions` it is `increase_tx_v1_size_limit`, with the id
  `8KTXNkRZFexjDHadwxurDbhuchNWptwkzPxVTgVDCMy9`. That one is active on the edgenet test cluster
  (see v2 below), and was not an account owned by the feature program on mainnet, testnet or
  devnet.
  Agave master has no gate for it
  (`MAX_V1_TRANSACTION_SIZE` is 4,096 in `agave:runtime-transaction/src/transaction_limits.rs`).
  Firedancer's `FD_TXN_MTU` is 4,096 on main and 8,192 on its branch
  `firedancer-tx-v1-8k-size-limit-enabled`, which has the gate under the `8KTX…` id.
  `TxBuilder`'s strict mode and `Transaction.exceedsSizeLimit()` apply 4,096 to v1.
- v2 transactions: SIMD-0759 (merged 2026-12-17, status `Idea`, no feature key) adds version byte
  `0x82` with typed signatures. It gives scheme ids to Ed25519 (`0x00`) and ML-DSA-44 (`0x01`)
  only, leaves further schemes to later proposals under gates of their own, and passed over
  FN-DSA-512 because FIPS 206 is not final.
  Since 2026-12-19 sava builds and signs v2 (`TxBuilder.createV2Builder()`), on Jim's rulings of
  that day: a second factory on `TxBuilder`, every scheme from the start, and `getBase58Id`
  refusing v2.
  `sava-core/src/test/resources/tx/v2-edgenet-transactions.tsv` holds v2 transactions sent to
  or simulated on edgenet that day and what its node did with each: Ed25519 only, an ML-DSA fee
  payer signed deterministically and randomised, ML-DSA beside Ed25519 in both orders, a mixed one
  of 4,485 bytes and two ML-DSA signers at 7,632 bytes landed; one of 8,352 bytes was refused for
  size, and an ML-DSA signature made with an empty context was refused. `V2TxBuilderTests` builds
  the deterministically signed landed ones from their parts and signs them back to the same bytes.
  SIMD-0759 gives v2 the v1 size limit, which is 4,096 bytes unless SIMD-0742 (above) raises it to
  8,192; strict mode applies 8,192 to v2, on Jim's ruling of 2026-12-19 ("8192 for v2
  transactions in strict mode"), and `exceedsSizeLimit()` follows it. Should v2 activate before
  SIMD-0742, both would pass a v2 transaction of 4,097 to 8,192 bytes that nodes refuse.
  What sava does not do: `Transaction` has no accessor for a v2 ID as text, only `getId()`'s 32
  bytes ("cant users just encode the byte[] id how they see fit?", Jim, 2026-12-19). When sava
  reads a transaction, it does not check that an ML-DSA-44 entry's public key and bump derive the
  signer's address. Nodes do check it. sava does not sign an ML-DSA-44 signer into a 65-byte entry.
  The SDK fork (`typed-signature/src/lib.rs`, `TypedSignatures::unsigned`, at the commit in the
  table below) writes every entry of an unsigned transaction as an Ed25519 placeholder and grows
  one when an ML-DSA-44 signature
  replaces it; sava writes a declared typed signer's entry at full size ("full size from the
  start", Jim, 2026-12-19) and never resizes a transaction. A 65-byte placeholder entry, as in
  the vector `s1_mldsa_65_zero_bytes`, reads as Ed25519: a rebuild (`appendIx` and the like) or
  `prototypeTransaction` keeps a typed signer's key only from a full entry, and a builder from
  `prototypeTransaction` gives that signer a full entry once it is declared there.
  `TransactionSkeleton.id()` gives the draft ID (the static `Transaction.getId` its 32 bytes),
  BLAKE3 of `solana-tx-message-v1` and the message in 64 hex characters: the form edgenet's
  node writes in `getSignaturesForAddress`, log notifications and `sendTransaction` and accepts
  in `getTransaction` and `getSignatureStatuses` (the four `v2_*` fuzz seeds were served under
  theirs on 2026-12-19), and the form Kit, web3.js and the explorer compute for v2. The draft
  specification below would have those history and log fields carry base58 of the ID and 32
  bytes of 0xff instead; accepted as written, `id()` would no longer equal what they hold.
  Verifying the signatures of a transaction was written and withdrawn on 2026-12-18: no caller
  needed it, and it ran on BouncyCastle's Ed25519 rule, which accepts some signatures validators
  refuse. `MlDsa44.verify` checks one ML-DSA-44 signature over any bytes.
  Releases 25.11.0 through 25.13.6 send `maxSupportedTransactionVersion` 1, and a node refuses
  `getBlock` with full or accounts details for any block that holds a transaction of a higher
  version, and `getTransaction` for such a transaction (`agave:transaction-status/src/lib.rs`,
  `UnsupportedTransactionVersion`; seen on edgenet as error -32015). SIMD-0759 defines no ID,
  and the proposals are drafts: solana-foundation/SRFCs discussion 19 and `solana-rpc/specs` pull
  request 120. Since their revision of 2026-12-22 the ID of every version, historical transactions
  included, is the message hash (BLAKE3 of `solana-tx-message-v1` and the message bytes) in 64
  lowercase hex characters. `id()` gives that ID for v2 only; through v1 it gives the first signature
  in base58, which pull request 120 keeps as a lookup key. It has servers accept the hex ID for every
  version and those base58 keys, the padded one from v2. Base58 of the 32 bytes alone is not a key:
  edgenet answers it with -32602, `WrongSize` (2026-12-23). What a wallet returns after it sends a
  v2 transaction is still open. On discussion 19 the draft's author favours the 32 bytes followed by
  32 of 0xff, so that base58 of the result is the padded key.
  State on 2026-12-23. The Foundation's page
  (`solana-com:apps/media/content/upgrades/post-quantum-transaction-signing.mdx`) names SIMD-0759
  for "Solana 3.0" (Agave v5.0, Firedancer v27.01), expected on mainnet in February 2027
  (`solana-com:apps/media/content/releases/solana-3-0.mdx`: 2027-02-01), with devnet "Not
  scheduled" and the gate "To be determined". A test cluster, edgenet
  (`https://edgenet.solana.com`), runs v2 and the 8 KB limit on `apfitzge/agave@4a6dd2f873`, a
  commit of the prototype: `anza-xyz/agave-block-production` pull request 131, open and
  unreviewed, base `postquantum_transactions`, gate `enable_tx_v2` with the placeholder id
  `TxV2Dev111…`, its v2 crates from `blueshift-gg/solana-sdk@68650ae753` and
  `agave-transaction-view` from `blueshift-gg/agave-sdk@c166a83aac`. The cluster reports version
  5.0.0-alpha.2, which is the prototype's: Agave's tag of that name has no v2.
  The cluster was created anew on 2026-12-23 with another genesis, and its `info.json` gives it 14
  days. The v2 transactions of 2026-12-19 (the vector file above) and the `v2_*` seeds are from the
  ledger before that, so they can no longer be looked up there. They match SIMD-0759's layout. The
  ID's text form is not settled: edgenet's build
  returns hex from `getSignaturesForAddress` and base58 of the ID followed by 32 `0xff` bytes
  from `getBlock` with signatures details, and the pull request has since changed how IDs and
  typed signatures appear in JSON. At its head `6f54b247b0` a v2 transaction's `signatures` in
  the `json` encoding and in the accounts shape are objects tagged by scheme with hex bytes,
  where edgenet's build writes strings; full responses gain `transactionId`, lowercase hex for
  every version (of the first signature before v2), and `getBlock` gains the `transactionDetails`
  value `ids`, while signatures details still carry the padded base58. The accounts shape has an
  entry of its own below.
  Neither Agave master nor its `v5.0` branch, cut on 2026-12-22, has a v2 gate or v2 types.
  `anza-xyz/solana-sdk` master has no v2
  types; pull request 1137 there, a draft from an outside contributor and not the Blueshift
  branch, is the first to propose them. The same contributor's draft for `solana-keygen`, Agave
  pull request 17579, would give ML-DSA-44 keys a JSON file format and waits for 1137.
  crates.io has `solana-typed-signature` and `solana-ml-dsa-keypair` at the placeholder version
  0.0.0 only.
  Firedancer's parser on main refuses `0x82`, as `firedancer:src/ballet/txn/test_txn_parse.c` asserts;
  pull request 13202 there, by its own words "very much a rough draft", adds v2 with a stub for
  ML-DSA-44.
  Kit and web3.js publish v2 under the npm dist-tag `experimental`; the work is on the branches
  `experimental/tx-v2` of `anza-xyz/kit` and `experimental/pq` of `solana-foundation/solana-web3.js`.
  The vector generators here pin released `solana-message` and `solana-transaction`.
  What would show it moving. Where the work is: pull request 131 and `postquantum_transactions`,
  a pull request from `blueshift-gg/solana-sdk` (`transaction-v2`) to `anza-xyz/solana-sdk`, and
  a v2 change on Agave's master or `v5.0` branch. Agave pull request 17673, open against master,
  is the first step there: it prepares entry hashing for signatures of different lengths.
  What a release needs: the v2 types on `anza-xyz/solana-sdk` master (`message/src/versions/v2`),
  `solana-typed-signature` above 0.0.0 on crates.io, and `enable_tx_v2` with a real ID in
  `agave:feature-set/src/lib.rs`. SIMD-0743's gate was in Agave master two days after its SIMD
  merged.
- `getBlock` with accounts details and v2: sava asks for these blocks with
  `maxSupportedTransactionVersion` 1 (`MAX_SUPPORTED_ACCOUNTS_TRANSACTION_VERSION`), so once v2 is
  active a node refuses, with -32015, every block that holds a v2 transaction. Full details and
  `getTransaction` send 2 and are not affected. Two things have to be settled upstream before this
  can become 2. State on 2026-12-23:
  - How the signatures are written. `BlockTx` reads strings that are signatures. Edgenet's build
    writes an Ed25519 signature that way, but an ML-DSA-44 one as base58 of its whole 3,734-byte
    entry. Pull request 131 at `6f54b247b0` writes both as objects (`UiSignature` in
    `transaction-status-client-types/src/lib.rs`). A proposal to write the hex ID instead
    (`apfitzge/agave` pull request 19) was closed unmerged by its author. `solana-rpc/specs` pull
    request 120 leaves the format to "a separate change".
  - How an entry names its transaction. Neither build puts an ID in this shape, and it does not
    carry the message, so the ID cannot be computed from it.
  When an Agave release has v2, read `UiAccountsList` and `build_json_accounts` there, give
  `BlockTx` the signatures and the ID, and raise the constant. That has to be released before v2
  is active on a public cluster.
- Programmatic signer: a program for signing now and sending later. An authority signs a message
  offline, and it can be submitted later in an ordinary transaction by anyone. (If the message
  needs a signer that is neither an authority nor a derived address, that signer has to sign the
  ordinary transaction.) The program checks the signature, advances a nonce of its own, and runs
  the message's instructions. An address derived from the authority acts as their signer.
  What is signed is a whole v1 message: no config values, the program's nonce in the lifetime
  field, and the program's `ConsumeNonce` as the first instruction. `MessageBuilder` builds it and
  an Ed25519 authority signs it as it is. It is not a v2 message, so it does not depend on
  SIMD-0759 or its gate.
  State on 2026-12-23. On 2026-12-21 the program was split into a core program
  (`PgSigCFDRvhwqYKf7zxFeyKX3uk3u3Q8wPifH3HqQFJ`) and a verifier program for each signature scheme,
  so far only Ed25519 (`Ed2551919x5ABczVoRKdw3VBzC1N6mnkgxgQWCcheMS6`). Both are on devnet, neither
  is on mainnet or testnet, and the README says they are not fully audited. The derived address
  changed with the split: its seeds are now `programmatic-signer`, the verifier and the authority,
  and before it the verifier was not among them. An authority's signature now counts only if its
  derived address is also a signer of the message (`verify_signers` in
  `programmatic-signer:program/src/processor/execute.rs`). How the message is built did not change.
  The devnet messages in `MessageBuilderTests` were verified by the program from before the split,
  `Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm`. They still show how a message is built, but not
  the new program's ids or addresses.
  ML-DSA-44 support is pull request 208, open at `c7a30397bc`. Its authority signs the same v1
  message with the constant context `spl-programmatic-signer`, where a v2 transaction uses the
  signer's address. `MlDsa44.sign`, and `MlDsa44.externalMu` with a context, take it. The signer's
  own `sign` refuses the message, because it is not v2. The authority's address is derived under
  the verifier program from the SHA-256 of the public key, so it is not `SignerKey.address()`.
  Signatures made by `MlDsa44.sign` with that context verify with `solana-ml-dsa` 0.1.0, the crate
  208 uses, with a compact and with a prepared key (checked 2026-12-24). The verifier program
  itself has not been run on one.
  The program's instructions, nonce account and addresses belong in idl-clients.
  What to watch: 208 merging, with the context and the program id it settles on, because the
  address of every ML-DSA-44 authority in this program depends on that id; a change to
  `interface/src/message/` or `verify_signers`; and a mainnet deployment.
- Durable nonces: SIMD-0723 (merged 2026-12-22, status `Draft`, no feature key, no gate in Agave
  master on 2026-12-23) would require a recent blockhash in every transaction. Once it is active, a
  transaction that relies on a nonce fails with `BlockhashNotFound`, even one signed before. Nonce
  accounts and their instructions stay. No sava code depends on them; the client for them is in
  idl-clients. The SIMD names the programmatic signer and Blueshift's Vector as examples of what
  can take their place, and the Foundation has not chosen between them
  (`solana-com:apps/media/content/upgrades/durable-nonce-deprecation.mdx`; what that page says of
  the programmatic signer, including what an authority signs, describes an earlier design).
- Post-quantum finality: SIMD-0772 (merged 2026-12-23, status `Draft`, no feature keys) has
  validators register ML-DSA-44 keys and broadcast extra votes signed with them. It changes nothing
  sava reads. A Geyser notification and an RPC commitment level for it are named as possible.
- Trailing bytes: 4.5 refuses a transaction followed by extra bytes (see the 4.5.0-rc.1 sync pass).
  The builders emit none. A legacy or v0 `TransactionSkeleton` turned back into a `Transaction`
  keeps whatever followed the message in the bytes it parsed, and the `createTx` overloads that
  take `serializedInstructionLength` size the buffer from the caller's number.
- HTTP RPC: `getAgGenesisCert` and `getVatActiveSetRankMap` (`getRankMap` in the 4.5 alphas) not
  implemented (deliberate — see Alpenglow above); `getBlockCommitment` removed in 25.13.0 because Alpenglow nodes answer it with no data.
- Agave 5.0 (`v5.0` branch, 2026-12-22) removes RPC methods this client calls: `0a8d807674` drops
  `getProgramAccounts`, `getLargestAccounts`, `getSupply`, `getTokenLargestAccounts`,
  `getTokenAccountsByOwner` and `getTokenAccountsByDelegate`, which a 5.0 node answers with `-32601`.
  The Foundation plans the same for most other reads, `getAccountInfo`, `getLatestBlockhash`,
  `getSignatureStatuses`, `getBlock` and `getTransaction` among them, which the branch still serves
  (`solana-com:apps/media/content/upgrades/rpc-v2-0-and-agave-rpc-removal.mdx`). The services meant
  to take them over refuse `processed` for most reads by default, and whether the public endpoints
  will serve them is not announced. Behind the methods the branch still serves: `getBlockTime` answers
  `-32011` on a node without transaction history (`2fdc0084a3`); a read, `simulateTransaction` or
  `sendTransaction` can answer `-32004` when the bank it selects is not frozen (`9f4fd751b6`), and
  the send is then not forwarded, `skipPreflight` or not; `sendTransaction` and
  `simulateTransaction` refuse with `-32602` a transaction that names an account twice or exceeds
  the account lock limit (5.0.0 in `agave:CHANGELOG.md`); and transaction `meta` gains
  `loadedAccountsDataSize` (`3bc5410329`), which `TxMeta` skips.
- v0 removal: SIMD-0741 (merged 2026-12-01, status `Review`, no feature key) would have nodes
  refuse every v0 transaction, pre-signed ones included. Reading v0 stays necessary for older
  blocks. Agave master has had the gate since 2026-12-23 (`1e27be5fa0`, pull request 17235):
  `remove_transaction_v0`, with the placeholder id `DevRmVZero1111111111111111111111111111111111`.
  The `v5.0` branch does not have it (`d6d7e8d861`). The pull request asks for the code to be in
  v5.0 and says the gate will not be activated before 2027. Once it is active, `sendTransaction`
  (`skipPreflight` or not), `simulateTransaction` and `getFeeForMessage` answer v0 with -32602 and
  "invalid transaction: Transaction version is unsupported" (`check_v0_disabled` and
  `test_rpc_rejects_tx_v0` in `agave:rpc/src/rpc.rs`). When a `solana-test-validator` built from
  master creates a ledger, it activates every gate it knows, so it refuses v0 too. To leave this
  gate off, create the ledger with `--deactivate-feature` and the id, or with `--clone-feature-set`
  and the `--url` of a cluster where it is not active. A ledger that already exists keeps its gates,
  and both flags are ignored. (Read in `agave:test-validator/src/lib.rs` and
  `agave:validator/src/cli.rs`, not run.)
- `getInflationGovernor`: SIMD-0550's gate (`3jcLEDNBGKmoMcr92WadR7ZWKHqX52im2V7vRrrStz7v`, in 4.5,
  on no public cluster on 2026-12-22) changes only `taper`, to 0.3, so once it is active `initial`,
  `taper` and `terminal` no longer give the current rate. `getInflationRate` does.
- JSON numbers: many response parsers read a `u64` member with the signed `readLong`,
  `AccountInfo` lamports among them, and so accept only the signed wire range.
- WebSocket: typed wrappers for `slotsUpdatesSubscribe`, `blockSubscribe`, and
  `voteSubscribe` are deliberately omitted — public RPC infrastructure does not support
  those subscriptions, and `voteSubscribe` is dead under Alpenglow (refused by default through
  4.4, accepted by 4.5, never notified wherever accepted, removed in 5.0). The generic
  `SolanaRpcWebsocket.subscribe(...)` passthrough is the intended mechanism for
  provider-specific or unsupported methods. Do not add typed wrappers without a supporting provider.
- `SolanaAccounts` deliberately omits deprecated/dormant reserved keys
  (`bpf_loader_deprecated`, `bpf_loader` v2, `loader_v4`, `native_loader`, `feature`,
  `sysvar::rewards`, `sysvar::fees`, `zk_token_proof_program`) — do not add without need.
  `sysvar::fees` is `#[allow(deprecated)]` in the reserved list itself: kept there because
  keys cannot leave it without breaking consensus, read by nothing. `zk_token_proof_program`
  is superseded by `zk_elgamal_proof_program`, which `SolanaAccounts` carries; Token-2022 no
  longer references the old program, and upstream registers it with only a test-only
  migration config. `incinerator` is *not* among them: it is an sdk id, never a reserved
  account key, so there is nothing to omit.
- Sysvar decoders: some are package-private (make public on demand). SlotHistory
  (131KB bit-vector) is not modeled.
- Multisig is not modeled here (generated type lives in idl-clients-spl).
- Compute-budget instruction builders live outside sava-core; constants reference
  `agave:compute-budget/src/compute_budget_limits.rs` and
  `solana-sdk:compute-budget-interface/` (watch SIMD-0268 default changes).
- Watch for larger-transaction SIMDs: use `Transaction.exceedsSizeLimit()` when checking
  transaction size. The built-in implementations apply the limit of the transaction's format.
- `CompactU16Encoding.decode`/`getByteLen(byte[], int)` are still lenient where agave's
  deserializer (`solana-sdk:short-vec/` `visit_byte`) is strict: agave rejects alias
  encodings (zero continuation bytes) and a continuation bit on byte three, while sava
  decodes whatever the bytes say (the third byte is masked to bits 14-15, so the result
  is always in `[0, 65535]`). Adopting agave's *strict* rejection (throw on a
  non-canonical encoding) is a deliberate non-goal for now — it would change a hot,
  mutation-tested primitive's contract from lenient-decode to reject-and-throw; do it
  only with the full pitest + fuzz re-verification, not as a drive-by.
- A legacy header carries no invoked indexes, so `parseAccounts()` types every read-only
  account `createRead` — the **account array** never marks programs invoked for legacy
  transactions (only the versioned path consults `invokedIndexes`; the legacy branch of
  `deserializeSkeleton` stores `LEGACY_INVOKED_INDEXES` and never collects them). The
  instruction accessors compensate: all four (`parseInstructions`,
  `parseInstructionsWithoutAccounts`, `filterInstructions`,
  `filterInstructionsWithoutAccounts`) mark an instruction's `programId` invoked, so their
  results are mutually `equals` — pinned by `legacyProgramAccountsAreInvoked`. Do not
  "simplify" `parseInstructions` back to reusing the account-array meta: it silently
  reintroduces the disagreement, and because `VO_META_COMPARATOR` ranks invoked accounts
  ahead of other read-only ones, a transaction rebuilt from `parseLegacyInstructions()` through a
  `Transaction.createTx` overload that sorts with it would order its accounts differently.
- `TokenAccount.read` has no null/empty-data guard: it throws where `Mint.read`,
  `Token2022.read`, `Token2022Account.read` and
  `AddressLookupTable.read` return null. Flagged 2026-07-16, deliberately unchanged —
  adding the guard is a behavior-visible change (a throw becomes null) for callers that relied on
  the throw.
- `Jex.decodeChecked(byte[]/ByteBuffer)` throws `ArrayIndexOutOfBoundsException` instead
  of `IllegalArgumentException` for negative (non-ASCII) input bytes; the char-based
  variants report correctly. Fix deferred (2026-07-15): read the byte as unsigned
  (`chars[c] & 0xFF`) so 128..255 fail the `> MAX_CHAR` check — an exception-type change,
  held back from patch releases per project owner.

## Last verified sync points

Each row records the reference repo commit the mirrored surfaces were last verified
against, and which surfaces that verification covered. Future syncs only need to review
`git diff <hash>..HEAD -- <watched paths>` in the reference clone — plus a full pass over
any surface NOT listed in the scope. **Update the row (hash, date, scope) whenever a sync
completes.**

| Repo | Commit | Date | Verified scope |
|---|---|---|---|
| agave | `e9a538e726` | 2026-07-14 | Token-2022 extensions (`account-decoder/src/parse_token_extension.rs`, `account-decoder-client-types/src/token.rs`), HTTP RPC method set (`rpc/src/rpc.rs`), pubsub methods (`rpc/src/rpc_pubsub.rs`), request/response shapes (`rpc-client-types/src/{config,response}.rs`), custom error codes (`rpc-client-api/src/custom_error.rs`), reserved accounts (`reserved-account-keys/src/lib.rs`), sysvar layouts (`account-decoder/src/parse_sysvar.rs`), `transaction-status-client-types/src/lib.rs` enums |
| agave, 4.4 RPC delta only | `b6149a719f` (`v4.4.0-rc.1`) | 2026-10-28 | `v4.3.2..v4.4.0-beta.1..v4.4.0-rc.1`: `rpc/src/{rpc,rpc_pubsub,rpc_subscriptions}.rs`, `rpc-client-types/src/{config,response,request}.rs`, `rpc-client-api/src/custom_error.rs`, account/transaction decoder response schemas and pinned error enum versions. New status/transaction context options, vote-key schedules, missing-identity error and WebSocket slices implemented; live observations and separate 4.5 alpha boundary above. Other surfaces retain their earlier sync rows. |
| agave, represented RPC response schemas | `ef54b258ef` (`v4.5.0-beta.0`) | 2026-11-11 | `rpc-client-types/src/response.rs`, `account-decoder-client-types/src/{lib,token}.rs`, `transaction-status-client-types/src/lib.rs`, relevant producers in `rpc/src/{rpc,rpc_subscriptions}.rs` and `account-decoder/src/parse_token.rs`, plus SDK epoch/error/reward types at Agave's pins. Reward fields/kinds implemented; remaining candidates and deliberate omissions are recorded in the 4.5 model-review section above. This is not a runtime/account-layout or whole-method parity claim. |
| agave, request options only | `2e935dae83` | 2026-11-01 | `rpc-client-types/src/{config,filter,request}.rs` (every `min_context_slot`, `sort_results`, `RpcBlockProductionConfigRange`, `RpcFilterType::TokenAccountState`, `RpcTransactionLogsFilter`), `rpc/src/{rpc,rpc_pubsub,filter}.rs` (the checks named under "Request options closed on 2026-11-01"), `transaction-status/src/{lib,parse_accounts}.rs` and `transaction-status-client-types/src/lib.rs` (`TransactionDetails::Accounts`, `UiAccountsList`, `ParsedAccount`). Other surfaces keep their rows. |
| agave, pubsub message cap only | `ef32498ad3` | 2026-12-22 | `rpc/src/rpc_pubsub_service.rs` (`handle_connection`): every pubsub connection's `soketto` builder gets `set_max_message_size(4_096)` and `set_max_frame_size(4_096)`, hard-coded, the bound behind `SolanaRpcWebsocketBuilder.MAX_SUBSCRIBE_BATCH_BYTES` and the batch paragraph under WebSocket API; its loop reads one message to completion and sends that message's answer before reading the next, and ends the connection on a message that is not UTF-8. The root `Cargo.toml` pins `soketto = "0.8"`, whose enforcement of those limits was not read: the bound being inclusive, and the reset above it, are that paragraph's measurements against solana-cli 3.1.10. Other surfaces keep their rows. |
| agave, 4.5 pass | `cc3309b573` (`v4.5.2`) | 2026-12-22 | Read at `v4.5.0-rc.1` (`a114a93bab`, 2026-12-04); from there to `v4.5.2` these paths change only in feature ids, the removed `full_inflation::devnet_and_testnet` gate, per-slot entry-byte budgets and a snapshot field in `runtime/src/bank.rs`. From each agave row above to `v4.5.0-rc.1`: `reserved-account-keys/src/lib.rs`, `account-decoder/src/{parse_sysvar,parse_address_lookup_table,parse_token,parse_token_extension}.rs`, `account-decoder-client-types/src/token.rs`, `rpc-client-types/src/{config,filter,request,response}.rs`, `rpc/src/{rpc,rpc_pubsub,filter}.rs` (method registrations against the client's literals; `simulate_transaction` and its `inner_instructions_encoding`; the send, simulate and fee decode paths), `rpc-client-api/src/custom_error.rs`, `runtime-transaction/src/{transaction_limits,transaction_meta}.rs`, the paths of the Alpenglow row, and `CHANGELOG.md`'s 4.5.0 RPC entries. Findings under "Agave 4.5.0-rc.1 sync pass". Not read: the TPU ingest path, `bank.load_addresses_for_view`, and `feature-set/src/lib.rs` beyond the gates this file names. |
| agave `v5.0` branch, not a full pass | `5d4ff73396` | 2026-12-22 | HTTP method and subscription registrations, `rpc-client-api/src/custom_error.rs`, `rpc-client-types/src/`, `rpc/src/filter.rs`, `reserved-account-keys/src/lib.rs`, `account-decoder/src/{parse_sysvar,parse_address_lookup_table,parse_token,parse_token_extension}.rs`, `account-decoder-client-types/src/`, `transaction-status-client-types/src/lib.rs`, `runtime-transaction/src/transaction_limits.rs`, and what the Alpenglow section says callers see. Findings under Known gaps and Alpenglow. Not read: the rest of `rpc/src/rpc.rs`, `core/src/replay_stage.rs`, `gossip/src/node.rs` and `runtime/src/bank.rs`. |
| solana-sdk | `05d5c16d` | 2026-12-22 | `transaction-error/`, `instruction-error/` (all variants), `sdk-ids/` (address constants) |
| solana-sdk, error enums only | `983858e1` | 2026-09-20 | `transaction-error/` and `instruction-error/` variant sets, via the committed error-variants fixture (crates 4.0.0 and 3.0.0, published from `9d02e6dc` and `5bcc7778`, source unchanged since). `sdk-ids/` and every other solana-sdk surface were not rechecked and keep the row above. |
| solana-sdk, address ordering only | `05d5c16d` | 2026-12-22 | `address/src/lib.rs`: `Address` (re-exported as `Pubkey`) derives `Ord`/`PartialOrd` over `[u8; 32]`, with no manual impl in `address/` or `pubkey/`; `PublicKey.compareTo` mirrors that order. Nothing else in solana-sdk was checked in this pass, PDA derivation in the same crate included. |
| solana-sdk, crates at agave 4.5.2's pins, the same as 4.5.0-rc.1's | tags | 2026-12-22 | `sdk-ids@v3.1.0`, `clock@v4.0.0`, `epoch-schedule@v3.4.0`, `epoch-rewards@v3.2.0`, `rent@v4.5.0`, `slot-hashes@v4.0.0`, `stake-history@v2.1.0`, `last-restart-slot@v3.2.0`, `address-lookup-table-interface@v4.0.0`, `transaction-error@v4.1.0`, `instruction-error@v3.1.0`, `reward-info@v9.0.0`: the ids, layouts and variant sets sava mirrors are unchanged from the rows above. `message@v6.0.0`: wire layout unchanged, v1 limits moved out (see "v1 sanitization"). The committed generators still pin `solana-message` 4.5.0, `solana-transaction-error` 4.0.0 and `solana-instruction-error` 3.0.0. |
| token-2022, token | `interface@v4.0.0` (`42022bea7a`), `interface@v3.0.0` (`46eaacd2c1`) | 2026-12-04 | The interface crates agave 4.5.0-rc.1 resolves: every `ExtensionType` id and struct size against `accounts/token/extensions/`, `Mint` and `Account` layouts. The committed generator pins `spl-token-2022-interface` 3.1.1. On 2026-12-22 token-2022 `23050008` and token `a33cf71` had changed no id or size; token-2022 `82b27f08`, in no interface release yet, lets bits 1 to 7 of `ConfidentialTransferAccount.approved` hold a key epoch, which sava's boolean reads as approved and `write` drops. |
| solana-com | `73ad42bdf` | 2026-12-22 | Documented HTTP/WebSocket method lists (`apps/docs/content/docs/en/rpc/`) re-compared to the client surface: the documented, unimplemented HTTP methods are `getAgGenesisCert` and `getVatActiveSetRankMap` (deliberate) and `getBlockCommitment` (removed in 25.13.0), and the WebSocket gaps are the ones listed under Known gaps; `apps/media/content/upgrades/alpenglow.mdx` and `reduced-slot-times.mdx` read for the Alpenglow section |
| solana-improvement-documents | `a084840` | 2026-10-24 | Alpenglow SIMDs 0326/0357/0384/0387/0388 unchanged since `05f2ae9` and still `status: Review`; 0185 (`Accepted`) and 0525 (`Draft`, live on mainnet) read for the Alpenglow section |
| solana-improvement-documents | `5000a47` | 2026-12-22 | Since `a084840` only the status line changed in each proposal read, except 0326, where `a435124` defines the BLS signer indices of certificates, which sava does not read: 0185, 0232, 0291, 0357, 0385, 0387, 0388 and 0525 are `Activated`; 0123, 0326 and 0384 `Review`. 0596 (`Draft`) read for Known gaps. |
| agave, Alpenglow only | `bceaf2eed1` | 2026-10-24 | `votor-messages/src/migration.rs` (marker, `MIGRATION_SLOT_OFFSET`), `runtime/src/block_component_processor/vote_reward.rs` (marker insertion, lamport credits, `maybe_update_votes`/`maybe_update_root`), `rpc/src/rpc.rs` (`getVoteAccounts` window, `getAgGenesisCert`, `getRankMap`, `fn bank`, `getSignatureStatuses` confirmations, `get_block_commitment`, `getClusterNodes`), `rpc-client-types/src/{request,response,config}.rs` (`MAX_RPC_VOTE_ACCOUNT_INFO_EPOCH_CREDITS_HISTORY`, `RpcContactInfo`, `RpcRankMap`, `AllWithVotes`), `core/src/commitment_service.rs`, `votor/src/{root_utils,commitment}.rs`, `runtime/src/commitment.rs`, `runtime/src/bank.rs` (`update_clock_from_footer`), `runtime/src/block_component_processor.rs` (`enforce_nanosecond_clock_bounds`, `nanosecond_time_bounds`), `core/src/replay_stage.rs` (Rooted publish, `fa399f89f9`), `runtime/src/slot_params.rs`, `runtime/src/inflation_rewards/points.rs`, `programs/vote/src/vote_processor.rs`, `rpc/src/{rpc_pubsub,rpc_subscriptions,rpc_health}.rs` (`voteSubscribe` gate and stub, `getHealth`), `gossip/src/node.rs` (UDP `tpu_vote`, `ca21544655`), `cli-output/src/cli_output.rs` (`lamports earned`, `get_epoch_history`), `feature-set/src/lib.rs`, `account-decoder/src/parse_vote.rs`, `votor-messages/src/wire.rs`, `CHANGELOG.md`; the same paths compared at tag `v4.3.2` where the section cites the mainnet release; feature status probed on mainnet-beta, devnet and testnet |
| agave-sdk | `fa6de87` (`transaction-view/` as in `agave-transaction-view@v10.1.0`) | 2026-12-22 | `transaction-view/`: its parse and sanitize rules for legacy, v0 and v1 against what `tx/` serializes, and against agave 4.4.2's decode path. The rules 4.4.2 lacked that a caller of sava can reach: trailing bytes and, for `getFeeForMessage`, the bound on a legacy or v0 message's signed size. |
| transaction-v1-examples | `2eaf8e4` | 2026-12-22 | `transaction-v1/ts/kit/src/estimate.ts` only: the file moved there unchanged and still does what this guide cites it for. |
| solana-improvement-documents | `eeeeb96` | 2026-12-23 | SIMD-0759 (`Idea`) read whole at `a00e2e2` on 2026-12-18 for the v2 reader and the ML-DSA-44 key derivation and addresses, and on 2026-12-19 for the v2 builder; 0742 and 0743 (`Draft`) and 0741 (`Review`) for Known gaps. The four are unchanged since. For Known gaps also 0723 (`Draft`): the summary, the lifetime rule and the replacements; and 0772 (`Draft`): the summary and what it says of RPC and Geyser. |
| agave master, Known gaps only | `1e27be5fa0` | 2026-12-23 | `runtime-transaction/src/transaction_limits.rs`, `feature-set/src/lib.rs` (the account-limit gates and `remove_transaction_v0`; no size-limit, v2 or nonce-removal gate), `transaction-status/src/lib.rs` (`UnsupportedTransactionVersion`), `rpc/src/rpc.rs` (`get_transaction`, `check_v0_disabled`), `test-validator/src/lib.rs` (which gates it activates) and `CHANGELOG.md`'s 5.0.0 entries, for the v1 account limit, v1 size limit, v2, v0 removal and durable nonce entries under Known gaps. `d5bcb9e9b5` (5.1) adds an opt-in `instructionDataEncoding` to `getBlock` and `getTransaction`, which sava does not send. Other surfaces keep their rows. |
| blueshift-gg/solana-sdk, the fork that holds the v2 types until `anza-xyz/solana-sdk` does | `68650ae753` | 2026-12-23 | `ml-dsa-keypair/src/lib.rs`: the key derivation, the address as signing context, and the seed-to-address vector `MlDsa44Tests` asserts. `typed-signature/src/lib.rs`: the scheme ids and entry lengths, the address derivation and the unsigned placeholder form (`TypedSignatures::unsigned`). `message/src/versions/v2/mod.rs`: the version byte and the 8,192-byte limit. `message/src/versions/mod.rs` and `transaction/src/txid.rs`: the ID's hash, its hex form and the padded key. |
| programmatic-signer | `be4bc84` | 2026-12-23 | `interface/src/message/build.rs`: the same as `core/src/message.rs` at `aabffedc`, the commit behind `MessageBuilderTests`' messages, but for comments. `interface/src/message/mod.rs` (`validate_execution_message`) and `verify_signers` in `program/src/processor/execute.rs`: which messages and which signatures the program accepts. `interface/src/pda.rs` and the two program ids. The instructions and the nonce account were not compared with anything here. |

## Sync task checklist

1. Locate (ask the user) or clone the reference repo(s) the task needs — see Reference
   repositories above — and `git pull` existing clones before comparing.
2. Diff the reference clone against its "Last verified sync points" hash, scoped to the
   watched paths; only changes in the diff (plus surfaces outside the verified scope) need
   review. Update the sync-point row when done.
3. Diff the relevant canonical file(s) above against the Java mirror. If the Java file
   carries an in-source upstream link, check it still resolves on the canonical repo's
   default branch — link `blob/master` paths, not pinned commits (commit pinning lives in
   the sync-point table above); a link into agave's old `sdk/` tree means the crate moved
   to the solana-sdk repo.
4. For token extensions: compare `parse_token_extension.rs`'s match against
   `Token2022.parseExtensions`; add the record to the sealed `TokenExtension` hierarchy,
   its fixed `ordinal()`, dispatch case and diagnostic name, and a round-trip test (plus
   a real fixture when available). Keep wire IDs and lengths checked against the frozen
   Rust conformance fixtures.
5. For RPC methods: compare `rpc.rs` registrations against `SolanaJsonRpcClient.java`
   literals; add interface method, request builder, response record + parser, and a
   `RoundTripRpcRequestTests` case.
6. For errors: check `agave:rpc-client-api/src/custom_error.rs` for codes past `-32022`.
   For `TransactionError` and `InstructionError` the mirror is gated by the committed
   fixture under `sava-rpc/src/test/solana/error-variants/`: review the two crate pins in
   its `Cargo.toml` against the newest published `solana-transaction-error` and
   `solana-instruction-error`, bump them deliberately, regenerate with `--write`, and let
   `UpstreamErrorVariantsConformanceTests` name any variant the Java side lacks. Exact
   pins stay green after upstream adds a variant until someone bumps them, so the fixture
   is the regression gate and this step is the discovery.
7. Run `./gradlew :sava-core:test :sava-rpc:test`.
8. `AGENTS.md` ("Quality gate & mutation ratchet") says which mutation runs the work owes.
