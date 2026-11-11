# API conventions

Behaviours that recur across this codebase and are not guessable from a
signature. Read this before writing assertions against an API you have not used
here — several of these were found by writing the *reasonable* assertion and
watching it fail.

None of it is a bug list. Where a convention is surprising it is documented at
the declaration too; this file exists so the family is visible in one place.

## How absence is represented — five different ways

There is no single convention, and the differences are deliberate. Picking the
wrong one silently misattributes data rather than failing.

| API | A missing thing is… | Detect it with |
| --- | --- | --- |
| `getAccounts(...)` | a `null` entry holding its slot | `list.get(i) == null` |
| `getMultipleAccounts(...)` | **omitted**, so later entries shift | you cannot from the list shape — dispatch on each entry's `pubKey()`, or use `getAccounts` for indexed correlation |
| `getAccountInfo(...)` | a non-null `AccountInfo` with empty fields | `owner() == null` |
| `getTransaction(...)` | a non-null `Tx` with empty fields | `data() == null` |
| `getSignatureStatuses(...)` | a sentinel `TxStatus` in the map | `status.nil()` |
| Token-2022 extension authorities | a **non-null** all-zero `PublicKey` | `PublicKey.NONE.equals(key)` |

The two account-list families send a **byte-identical request** and differ only
in the parser, so nothing at the call site hints at it. Correlating results back
to the keys you passed by index is only safe with `getAccounts`.

`getAccountInfo` and `getTransaction` returning a hollow record means `if (info == null)`
as an "account does not exist" check, or `if (tx == null)` as a "transaction not found"
check, is *always false*. This is long-standing published behaviour and is not being
changed — read `owner()` or `data()`.

Every optional address inside a Token-2022 extension is a `MaybeNull<Address>` on
the wire (`OptionalNonZeroPubkey` in older revisions, `zeroableOption` in the
Anchor IDL): the field is always present and absence is 32 zero bytes, not a
discriminant. sava decodes that faithfully, so `MintCloseAuthority.closeAuthority`,
both `TransferFeeConfig` authorities, `PermanentDelegate.delegate`,
`TransferHook.authority`/`programId`, `InterestBearingConfig.rateAuthority`,
`ConfidentialTransferMint.authority`/`auditorElGamalKey`,
`ConfidentialTransferFeeConfig.authority`, both components of `MetadataPointer`,
`GroupPointer` and `GroupMemberPointer`, `TokenGroup.updateAuthority`,
`TokenMetadata.updateAuthority`, `PausableConfig.authority`,
`PermissionedBurnConfig.authority` and `ScaledUiAmountConfig.authority` are
**never `null`** — an absent one equals `PublicKey.NONE`. `null` checks on them
are always false; the reverse mistake treats an unset authority as a real key and
happily encodes a transaction naming the all-zero address.

`BlockTx` is one record for two `getBlock` modes. With `BlockTxDetails.full`, `data()` and
`skeleton()` are set and `signatures()` and `accountKeys()` are `null`; with
`BlockTxDetails.accounts`, those two lists are set and `data()` and `skeleton()` are `null`.
`version()` is the node's label in both modes (negative for `legacy` or absent, `isLegacy()`);
for `full` entries the skeleton reads the version off the bytes independently. In `accounts`
mode `TxMeta` is agave's reduced meta, so `logMessages()`, `innerInstructions()`,
`loadedAddresses()`, `returnData()` and `costUnits()` are `null` and `computeUnitsConsumed()`
is `0`: `null` there means "not served", not "none". `rewards()` is `null` in `accounts` mode when
the request's `rewards` is `false` and a list otherwise; in `full` mode the node answers
`"rewards":null` when rewards are not requested, which reads as an empty list, so there it is
never `null`. `TxAccountKey.source()` is `null` when the node omits or nulls the member, or serves
a value this release does not recognize. The record's canonical constructor is the five-component
one, so a deconstruction pattern written against the released two-component shape,
`case BlockTx(var meta, var data)`, stops compiling; the kept two-argument constructor leaves
construction sites compiling and already compiled consumers running. That source break is
accepted, not an oversight.

## Unsigned longs and sentinel zeros

`InflationReward.blockRewardAmount()` is an `OptionalLong`: empty for an omitted/null
member, present for zero. Its value is the shared block-revenue portion of `amount()`,
which remains the total reward. Agave 4.4 omits the member. The old six-argument constructor
is retained, but record deconstruction patterns now need seven components; record equality
also includes the new field. `TxReward` lists may contain separate inflation and block-revenue
entries for the same public key, so that key is not unique within the list.
`RewardType` now includes `VAT_DEBIT` and `BLOCK_REVENUE_SHARING`; exhaustive enum switches
need those cases (or a suitable fallback), including already compiled switches that can
otherwise throw when one of the new values arrives.

Slots, lamports and token amounts are `u64` on the wire and `long` in Java, so:

- **A negative `long` is the top half of the range**, not an error. `-1L`
  serialises as `18446744073709551615`. `Long.toUnsignedString` /
  `new BigInteger(1, bytes)` appear throughout for this reason.
- **`AccountInfo.amount()` now follows the unsigned convention**, by owner approval on
  2026-11-11: its former signed override was removed in favor of the
  `DecimalIntegerAmount` default. `amount()` and `toDecimal()` therefore interpret negative
  lamport bits as the upper half of `u64`; `lamports()` and `asLong()` keep the same bits.
  `AccountInfoAmountTests` checks both halves of the range. Many older JSON numeric readers
  still accept only the signed wire range; this conversion fix does not widen those parsers.
- **`EpochCredits` straddles Alpenglow.** The migration marker row reads as three `-1L`. A
  row's unit follows its epoch against the cluster's migration epoch (the `epoch` column of
  AGAVE_SYNC.md's activation table): earlier epochs count TowerBFT vote credits and later
  epochs count cumulative reward lamports, with or without a marker in view. A
  migration-epoch row counts vote credits before the marker and lamports after it; agave
  writes the marker only for an account paid an Alpenglow reward during that epoch, and the
  five-row window scrolls it out, so with no marker in the window leave migration-epoch rows
  out. Each row's `credits - previousCredits` is meaningful on its own; add deltas only
  within one unit, because `credits` is continuous across the migration and a sum that spans
  it adds vote credits to lamports. Never compare pre- and post-migration deltas or use
  `epoch` as a unique key.
- **`0` is often a sentinel for "unset"**, not a real value.
  `getProgramAccounts(..., long minContextSlot, ...)` omits the field entirely
  when it is `0`; the deprecated `length, offset` slice overloads and
  `dataSliceLength(offset, 0)` read a zero length as "whole account", whereas a `DataSlice`
  is literal: a zero length is empty data, and `null` is the whole account. Use the
  `BigInteger` overloads when you need to express a literal zero.
- `ProgramAccountsRequest.sortResults()` is `null` when unset and the option is then omitted,
  which the node reads as sorted by public key; `false` is the only value that changes the
  answer, and even then only its order.

## Argument-order and flag traps

- `getSignatureStatuses` and `getSigStatusList` use the processed status cache, not the
  client's default commitment. Their new explicit-commitment/minimum-slot overloads need
  Agave 4.4; 4.3 silently ignores those options. `getTransaction`'s minimum-slot overload
  checks node freshness, not the transaction's slot, and retains the client's default
  commitment. An omitted `BigInteger` minimum is `null`; zero is a literal zero.
- Every other method agave reads through `RpcContextConfig` (`getBalance`, `getBlockHeight`,
  `getEpochInfo`, `getSlot`, `getSlotLeader`, `getTransactionCount`,
  `getStakeMinimumDelegation`, `getLatestBlockHash`, `isBlockHashValid`, `getFeeForMessage`,
  `getBlocks`, `getBlocksWithLimit`), both `sendTransaction` families and `simulateTransaction`
  take the same trailing `BigInteger minContextSlot` with the same `null`, zero and unsigned
  conventions; agave reads the option on all of them, the option predates 4.4, and every public
  cluster enforced it where it was probed (AGAVE_SYNC.md lists what was sent where). The
  token-account queries take it where `getAccountInfo` does, right after the commitment and
  before the `DataSlice`. Skipping preflight does not skip the minimum; the node still checks
  it against its processed bank before forwarding anything. On a node with BigTable configured,
  `getBlocksWithLimit` with a start slot older than its blockstore is answered from BigTable
  without the check under `CONFIRMED`, and under `FINALIZED` too on the released 4.3 and 4.4
  nodes.
  `getBlocks(Commitment, long, BigInteger)` and `getBlocks(Commitment, long, long)` differ only
  in the third parameter's type, so an integer literal there is the end slot, never the minimum.
- Account data windows are a `DataSlice(offset, length)`, offset first like Agave's
  `dataSlice` object, on both clients. The HTTP overloads take it where the deprecated
  `length, offset` ints sat; the WebSocket overloads take it right after the commitment, so a
  `null` onSub argument stays unambiguous. `null` is the whole account and `DataSlice.EMPTY`
  metadata only; empty slices canonicalize to offset zero, matching Agave's subscription
  identity. On the HTTP client a bare `null` literal is now ambiguous where a released
  overload and its twin differ only in that position: a null minimum slot right after the
  commitment in `getAccountInfo`, `getMultipleAccounts` and `getAccounts`, and
  `getProgramAccounts` with a null minimum slot or null commitment next to null filters. The
  token-account queries have the same ambiguity among their new overloads, with a `null` right
  after the commitment, and a bare `null` in place of their commitment, which the released
  three-argument overloads accepted, now sits between `Commitment`, `BigInteger` and
  `DataSlice`. A bare `null` as the only argument of `getSlot`,
  `getBlockHeight`, `getEpochInfo`, `getSlotLeader`, `getTransactionCount`,
  `getStakeMinimumDelegation` or `getLatestBlockHash` sits between `Commitment` and
  `BigInteger`; `getBalance`, `isBlockHashValid` and `getFeeForMessage` are ambiguous only when
  both arguments are bare nulls, between the released `(Commitment, …)` and the new
  `(…, BigInteger)`; on the WebSocket client `logsSubscribeAll(null, consumer)` sits between
  `Commitment` and the `onSub` consumer, and `subscribeToTokenAccount(null, mint, owner, consumer)`
  and `subscribeToTokenAccounts(null, owner, consumer)` sit between `Commitment` and the token
  program. Cast
  the null, `(BigInteger) null` or `(DataSlice) null`, or call the overload without that
  parameter. Slice options do not create a separate account/program registration
  at the same commitment; use distinct keyed program registrations for multiple program
  slices. Agave before 4.4 ignores WebSocket slicing and still sends whole account data.
- `getLeaderSchedule(..., keyByVoteAccount)` changes the returned map's keys, not the
  identity filter: that filter still names a validator identity. Agave 4.4 reports a
  missing identity as `LeaderScheduleIdentityNotFound`; 4.3 returned an empty map and
  silently ignored `keyByVoteAccount`.

- `ProgramAccountsRequest.Builder.dataSliceLength(offset, length)`, deprecated, takes the
  **offset first** despite the name, and calling it backwards returns the wrong window
  rather than failing; `dataSlice(DataSlice)` replaces it.
- `Filter.createTokenAccountStateFilter().toJson()` is a bare JSON string, `"tokenAccountState"`, not an
  object, so a test that counts braces cannot see it: assert whole bodies.
  `TokenAccount.TOKEN_ACCOUNT_SIZE_FILTER` (`dataSize` 165) drops every Token-2022 account that
  carries an extension; live it matched none of the holders the state filter returned for a
  Token-2022 mint. Use `Filter.createTokenAccountStateFilter()` for Token-2022 holder queries,
  and the `subscribeToTokenAccount(s)` overloads that name the token program for
  subscriptions: the released ones keep the size filter on the SPL Token program.
- `Subscription.publicKey()` is `null` for every logs registration, mentions included: those
  are keyed by string, the base58 key or `all`, which `key()` returns.
- `subscribeToTokenAccounts(Commitment, PublicKey tokenProgram, PublicKey owner, consumer)` has
  the parameter list of the released singular `subscribeToTokenAccount(Commitment, PublicKey mint,
  PublicKey owner, consumer)`, one letter apart, and it names the program before the owner where
  `getTokenAccountsForProgramByOwner` names the owner first; the default-commitment pair,
  `subscribeToTokenAccounts(tokenProgram, owner, consumer)` against the released
  `subscribeToTokenAccount(mint, owner, consumer)`, has the same trap. A slip between them
  compiles into a subscription with a key in the wrong role, a mint or an owner as the program or
  a program as the mint, which agave accepts and never notifies.
- The websocket Builder's message sizes count different units, in opposite directions:
  `subscribeBatchBytes` counts the UTF-8 bytes of a message sent, the batch array's brackets and
  separators included, which is what Agave's inbound limit counts (so the cap stops at Agave's
  limit), and `maxMessageLength` counts the chars of a message received. A non-ASCII char is
  two or three bytes against the first and one char against the second, and a surrogate pair
  four bytes against two chars. Their zeros differ too: `subscribeBatchBytes(0)`, the default,
  turns batching off, while `maxMessageLength(0)` throws, as `keepAliveDelay(0)` and
  `subscriptionResendDelay(0)` do.
- `sendTransaction(tx, skipPreFlight)` selects a whole *family*, not a flag: it
  also changes the `maxRetries` default (0 when skipping, 1 otherwise) and the
  preflight commitment. Use the three-argument overload to pin retries.
- `SolanaRpcClientBuilder.deadlineScheduler(...)` chooses where the whole-exchange
  deadline (twice the request timeout) is armed; unset means `ForkJoinPool.commonPool()`,
  which is also where the JDK completes `sendAsync` futures on JDK 25, so a saturated
  common pool delays the cancellation. The client never shuts the scheduler down. The
  cancellation completes the response future on the scheduler's thread, so non-async
  continuations on a timed-out exchange run there; a `ScheduledThreadPoolExecutor` wants
  `setRemoveOnCancelPolicy(true)`; a scheduler that rejects the deadline by throwing fails
  the exchange instead of leaving it unbounded, and one that silently discards tasks leaves
  it unbounded.
- `JsonRpcException.requestId()` is the answering envelope's `id` when the parser had the
  envelope and it was a non-negative integer a long can hold — the only ids sava mints. One
  reader, `JsonRpcException.envelopeRequestId(ji, start)`, serves the HTTP client and the
  websocket error path, so both transports agree on every shape: empty for `"id":null`, a
  string, negative, fractional or out-of-range id, or an error object parsed on its own;
  reading it is best effort and never costs the caller the error object itself.
- `SolanaRpcClientBuilder.compressResponses()` composes with a previously set
  `extendRequest`. `extendRequest` itself is a plain setter: calling it *after*
  `compressResponses()` replaces everything, compression header included.
- Both `simulateTransaction` families default `replaceRecentBlockhash` to
  `true`, so a simulation does not fail on an expired blockhash by default.
- `Transaction.sign(List<Signer>)` selects the `SequencedCollection` overload and signs
  **positionally**; the first element writes the first required-signature slot even when
  its public key belongs to another slot. `sign(Collection<Signer>)` validates the complete
  by-key assignment before signing. The positional overload is deprecated: use
  `signInOrder(signers)` to preserve it, or `signByKey(signers)` to match signers by public
  key regardless of the collection type. Neither named method requires a cast for lists.

## Byte-array ownership

`PublicKey.createPubKey(bytes)` and `Discriminator.createDiscriminator(bytes)` retain
their input arrays. Callers that will reuse or mutate the source can pass `bytes.clone()`.
The ranged discriminator factories copy, and factory-created discriminators return a
copy from `data()`.

For public keys, `copyByteArray()` returns an independent copy. `toByteArray()` may
return shared storage, so callers must copy before modifying it. Sharing depends on
the implementation: a lookup-table view copies its key slice. Mutating retained
public-key bytes can leave cached Base58 and hash-code values stale.

`PBKDFEncryption.decrypt(keyBytes, aad, iv, cipherText)` wraps the key array without
copying, and on current JDKs the JCE zeroes that array while initialising AES/GCM for
decryption (SunJCE on 25.0.2 does so at `init`, in decrypt mode only; encryption leaves
it intact). A caller that needs the key bytes afterwards passes a copy. The
password-taking overloads derive a fresh key per call and wipe it themselves.

## Wire field names vs Java accessors

Where a response record renames a field, cross-referencing the Solana RPC docs
misleads. This table is the reference; the records themselves are left
unannotated, since the mapping is clear enough once you know to look:

| RPC field | Java accessor |
| --- | --- |
| `byIdentity` | `BlockProduction.leaderInfoMap()` |
| `identity` | `Identity.identityKey()` |
| `pubkey` | `ClusterNode.publicKey()` |
| `err` | `error()` on `TxLogs`, `TxMeta` and `TxSimulation` |

Read the record header before writing assertions — most accessor mistakes are
just this.

## Test harnesses

These harnesses and seams already exist; none is obvious from the outside.

**RPC round trips** — extend `RpcRequestTests` (sava-rpc). It starts a local
`HttpServer`, and `registerRequest(expectedRequest, response)` both asserts the
outgoing body and stubs the reply. The JSON-RPC `id` is stripped before
comparison, so expected bodies can hard-code `"id":1`. This is the cheapest way
to cover an RPC method: one `registerRequest` plus one call.

Requests are queued FIFO across a test, so a test that fails mid-way can leave
entries behind and confuse the *next* assertion — read the first failure in a
run, not the last.

**WebSocket** — construct `SolanaJsonRpcWebsocket` directly (its constructor is
package-private) and drive `onOpen` / `onText` with a `RecordingWebSocket`. Pass a
`RecordingExecutor` as its executor and no check-loop thread runs: the loop task the
constructor submits is captured, never started, so a test calls `checkCycle(0L)` for
one synchronous cycle, or runs the captured task, which loops until the websocket is
closed or the thread interrupted and then closes it. A null executor is the
production default, a dedicated thread started in the constructor. Subscribe
*before* the `onOpen` you assert on: `queueSubscription` only queues and signals,
and `onOpen` flushes the queue on the test's own thread. A `registerAll` scope
changes none of this: its calls queue as they do alone, only their signal waits for
the scope's return, and `onOpen` or `checkCycle` still sends them. The dedicated
`subscriptionResendDelay` controls retry and unanswered-request deadlines; with a
real loop thread, set it large when a test needs to keep that thread away from
pending subscription work.

**Determinism seams** (sava-rpc test sources):

- `TestLogs` (`json.http.client`) — `capture(loggerClass[, level], action)` returns the
  `LogRecord`s a class logged through `System.Logger`'s JUL backend while `action` ran.
- `StubHttpResponse` (`json.http.client`) — an `HttpResponse` built from literals by
  `of([status,] body, headerPairs...)`, with no server; every accessor returns a
  distinguishable non-default value.
- `TestClock` (`json.http.ws`) — a hand-stepped `NanoClock` with a non-zero origin;
  `advanceMillis` moves it, and `sleep` advances it instead of blocking.
- `RecordingExecutor` (`json.http.ws`) — captures submitted tasks without running them,
  so a websocket given one has no check-loop thread (above).
- `RecordingWebSocket` (`json.http.ws`) — records every text frame the engine writes.
  `failText`, `throwText` and `deferTexts` fail, throw or hold open its text sends (the
  ping knobs mirror them), and `strictUtf8` refuses what the JDK transport refuses: a
  `sendText` whose text holds an unpaired surrogate fails with
  `IOException("Malformed text message")`, judged by the fake's own `REPORT` encoder.
  Unset, the fake accepts any `CharSequence`, which no JDK socket does.

**Seeded entropy and JCA providers** (sava-core test sources):

- `FixedSeedSecureRandom` (`accounts.vanity`, public so the pbkdf and accounts tests share
  it) — a `SecureRandom` whose `nextBytes` draws from `java.util.Random(seed)`; the
  `(seed, maxDraws)` constructor fails the first draw past the budget, which turns a
  worker whose attempt cap a mutant destroyed into a named assertion instead of a timeout,
  and `draws()` counts the attempts from outside the loop.
- Provider replacement is used in one place and for one purpose: `FoundKeySelfCheckTests`
  (`@Isolated`, try/finally) installs a rejecting Ed25519 provider at position 1 for the
  span of a test to drive the JDK verifier's own rejection branch, which the production
  code reaches only that way. It is not used to observe buffers the code wipes; those
  acceptances say so in the triage READMEs.
