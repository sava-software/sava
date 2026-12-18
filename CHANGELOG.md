# Changelog

## [25.13.6](https://github.com/sava-software/sava/compare/25.13.5...25.13.6) (2026-12-18)


### Features

* **core:** add the Memo v4 program address ([3a65f98](https://github.com/sava-software/sava/commit/3a65f98c41133a599605fef0ac2d6f20a6ce9a09))
* **core:** build a v1 message that is signed and carried as data ([e00bd9a](https://github.com/sava-software/sava/commit/e00bd9abf809c488a860b984fb638a1d932a5ddc))
* **core:** read a transaction's instructions as its bytes hold them ([e61f753](https://github.com/sava-software/sava/commit/e61f753360e4b31e3fcd2d3979056ade8ebf87f5))
* **vanity:** search by an address a program derives from the key ([ea97380](https://github.com/sava-software/sava/commit/ea97380264147272c4c9dd430340ca8e3db72082))


### Bug Fixes

* **core:** carry BouncyCastle's licence in the jar ([a06bf45](https://github.com/sava-software/sava/commit/a06bf454d998f4d5949fc6ebe4fa61c4222c1a24))
* **core:** keep the fee payer a builder is given at index 0 ([de685a7](https://github.com/sava-software/sava/commit/de685a77b3e851f53d15acf53870c8282afacb63))
* **vanity:** keep the leading and trailing whitespace of a typed password ([04c6bb4](https://github.com/sava-software/sava/commit/04c6bb4d6c4002bcf43660767e01e5ee16743f96))
* **vanity:** read bare --sigVerify and --docker, size the heap only to encrypt ([4f0676f](https://github.com/sava-software/sava/commit/4f0676f963999f2a7b3946d18ddfbbd3cf2d7c99))
* **vanity:** refuse a flag that takes a value when it is given none ([dc117bd](https://github.com/sava-software/sava/commit/dc117bd919160d758a89c03a7d79ddda6abe7f12))
* **vanity:** size the heap on Linux, where sysctl has no hw.ncpu ([810d4dc](https://github.com/sava-software/sava/commit/810d4dc65a91bdc4b2bf7ced6128e0febb292397))

## [25.13.5](https://github.com/sava-software/sava/compare/25.13.4...25.13.5) (2026-12-07)


### Features

* **core:** deprecate v0 transaction creation for removal ([7caa8bc](https://github.com/sava-software/sava/commit/7caa8bcd21126ece3a737ee147a6a9d09d900e0f))
* **rpc:** deprecate BorshIoError's payload constructor with its accessor ([69f3529](https://github.com/sava-software/sava/commit/69f35298206b25d64ac786c825e50a0e2570b4e1))
* **rpc:** support Agave reward fields and retire obsolete response APIs ([5cb8984](https://github.com/sava-software/sava/commit/5cb8984b5df7d170b68738f49c7c7a0696fa8abe))


### Bug Fixes

* **core:** createFromPrivateKey refuses a private key shorter than 32 bytes ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **core:** encryptKey refuses a 64-byte key whose halves do not match ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **core:** generatePublicKey wipes the two scratch arrays it allocates ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **core:** public-key derivation in encryptKey with a 32-byte key no longer queries Bouncy Castle's SHA-512 policy ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **core:** validateKeyPair no longer quotes the key it was given in a mismatch refusal, and a vanity signature-check refusal no longer quotes the private key ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **core:** wipe private-key copies in Signer's key checks and factories ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **rpc:** an integer outside -128 to 255 among a key-pair array's first 64 is refused as it is read ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **vanity:** genKeys.sh no longer passes its SAVA_VANITY_ENCRYPT_PASSWORD export on to its Gradle build ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))
* **vanity:** genKeys.sh no longer traces the key-file password ([f9fd15e](https://github.com/sava-software/sava/commit/f9fd15e02da8f6a26f8aa4ebff0a100e300c4103))


### Performance Improvements

* **rpc:** build the simulate and send request bodies without formatting the transaction ([ba76f30](https://github.com/sava-software/sava/commit/ba76f302f8db2e7089fec60b0a9cebcf694edd5e))

### Notes

* **rpc:** `RewardType` gains `VAT_DEBIT` and `BLOCK_REVENUE_SHARING`. An exhaustive `switch` over it without a `default` needs the new cases at recompile, and one that is already compiled throws `MatchException` when it meets either value.
* **rpc:** `InflationReward` gains a seventh component, `blockRewardAmount`, so a record deconstruction pattern written against six needs it at recompile. The six-argument constructor and the existing accessors are unchanged.
* **core:** creating v0 transactions is deprecated for removal; build v1 with `TxBuilder`. Nothing changes behaviour in this release, and reading v0 stays. `MIGRATION.md` lists each deprecated method and what to use instead.

## [25.13.4](https://github.com/sava-software/sava/compare/25.13.3...25.13.4) (2026-11-10)


### Features

* **rpc:** websocket subscribe batching, registration scopes and a ready set ([159a626](https://github.com/sava-software/sava/commit/159a626ae4da29e3e0055c4650d6eee775a0b873))


### Bug Fixes

* **build:** upgrade to Gradle 9.9 and scope plugin repositories ([88ed3e4](https://github.com/sava-software/sava/commit/88ed3e45448b1bd7b94e2f156f51a9d7d6748fda))

### Notes

* **rpc:** `SolanaRpcWebsocket` declares `registerAll(Consumer)` abstract, and its `Builder` the setter and getter pairs `subscribeBatchBytes` and `singleSubscribeBudget`; only an implementation outside sava would notice, callers are unaffected. Batching is off unless `subscribeBatchBytes` is set.

## [25.13.3](https://github.com/sava-software/sava/compare/25.13.2...25.13.3) (2026-11-02)


### Features

* **core:** add the tokenAccountState program-account filter ([3a918b0](https://github.com/sava-software/sava/commit/3a918b039b71a971ffca0bb89306a16f173f2538))
* **rpc:** bound getBlockProduction ranges with lastSlot ([84ed4ed](https://github.com/sava-software/sava/commit/84ed4ed15bd11d6a1355697b4be703add885a3bf))
* **rpc:** name the status, the parse failure and the error code on the typed failures ([c2a7383](https://github.com/sava-software/sava/commit/c2a738362179dab8319bd551fc1ef788d1b06f9d))
* **rpc:** parse getBlock transactionDetails accounts ([96dbe78](https://github.com/sava-software/sava/commit/96dbe78bdb8a555bf5704d6d720e729565d7a5a5))
* **rpc:** query token accounts with a data slice and a minimum slot, returning the raw account bytes ([3a1a49f](https://github.com/sava-software/sava/commit/3a1a49f7e4cd170289d46815c78bc6a7e098c915), [9edeb2f](https://github.com/sava-software/sava/commit/9edeb2f9a965fe47e7ef4cfb137747373b2b7da7))
* **rpc:** request unsorted program accounts with sortResults ([18b5f83](https://github.com/sava-software/sava/commit/18b5f83391a2fb962bf9c079118e2e821a7d4af6))
* **rpc:** send minContextSlot on every method agave reads it from ([fb06ee1](https://github.com/sava-software/sava/commit/fb06ee1e2ce58ac2a98aa3f061b3cf337dfc9968))
* **rpc:** subscribe to all transaction logs ([9c6ffcb](https://github.com/sava-software/sava/commit/9c6ffcb8c1a0d872d074cd07258d7e280c9d2fd2))
* **rpc:** subscribe to token accounts under a named token program ([bf6201b](https://github.com/sava-software/sava/commit/bf6201b6d293c6633ec48b7d9460edf2b0e6b5fb))

### Notes

* **rpc:** `BlockTx` now carries five components, `meta`, `data`, `version`, `signatures` and `accountKeys`, so a record deconstruction pattern written against the two-component shape needs the new components at recompile; the two-argument constructor and the `meta()` and `data()` accessors are unchanged, and already compiled code runs as before.
* **rpc:** `SolanaRpcClient` and `SolanaRpcWebsocket` declare the fullest overload of each new option abstract; only an implementation outside sava would notice, callers are unaffected.

## [25.13.2](https://github.com/sava-software/sava/compare/25.13.1...25.13.2) (2026-11-01)


### Features

* **rpc:** build HttpResponseException from a status, a body and headers ([3a13549](https://github.com/sava-software/sava/commit/3a13549583b37fafd560091b4b55ad262c57cc8e))
* **rpc:** keep a readable JSON-RPC error when its data does not parse ([6c3bf3a](https://github.com/sava-software/sava/commit/6c3bf3ac38d9fd96acba9e1946a7a20dfec88c8e))
* **rpc:** type every body the JSON-RPC gate cannot read as an HTTP failure ([faaa6ed](https://github.com/sava-software/sava/commit/faaa6edde671009e53402218b865d6e66733f628))
* **rpc:** type the HTTP failures of a JSON-RPC call ([ceadfe7](https://github.com/sava-software/sava/commit/ceadfe73af6c68fdaf1e13ed31e6488152bbbeed))


### Bug Fixes

* **rpc:** build the gate's debug line lazily, and name the untyped escapes exactly ([57df27d](https://github.com/sava-software/sava/commit/57df27d845f209b72d09a4764a775bdbe2ed21c7))
* **rpc:** declare HttpResponseException's stream form, and read a typed body as UTF-8 ([37070cb](https://github.com/sava-software/sava/commit/37070cbffd1c0f7b5cb0a0c5b597869725b2344b))
* **rpc:** log an unreadable JSON-RPC body at DEBUG ([0e93673](https://github.com/sava-software/sava/commit/0e93673d7870eca18b7d884b1bae788803aeabc2))
* **rpc:** read a date-valued retry-after as no hint on the JSON-RPC gate ([a5dfbf2](https://github.com/sava-software/sava/commit/a5dfbf2ef8418ac9c6f54e289877c2bcd033d502))
* **rpc:** read a null numSlotsBehind as absent ([38b057d](https://github.com/sava-software/sava/commit/38b057d8cbdcd2d0a561100c3864f14681ce903f))

### Notes

* **rpc:** the JSON-RPC gate types what it refuses. A response whose body is null, blank, truncated, not a JSON object, an object with neither `result` nor `error`, or an `error` member that is not a readable error object used to escape as json-iterator's `JsonException`, a `NullPointerException` or a decoder's `IllegalArgumentException` or `IllegalStateException`; each is now `HttpResponseException`, an `UncheckedIOException` whose cause is still an `UnknownServiceException` with the same `HTTP request failed with [httpCode:N], [body=...]` message, so a catch of `UncheckedIOException` sees them and a catch of `JsonException` no longer does. It carries `statusCode()`, `body()`, `retryAfterSeconds()` and, when the parser was opened on the body, the parser's or a decoder's failure as a suppressed throwable. The class name now shows in `toString()` where the plain pair showed before.
* **rpc:** `JsonRpcException.httpStatus()` is the status the error object arrived under, empty over the websocket. A readable error object keeps its `JsonRpcException`, code and message when its `data` does not parse; the data failure rides as a suppressed throwable and `customError()` is the code-only form. Over the websocket such a rejection is now correlated and the in-flight send gate released, where it used to reach the "Unexpected json rpc error." catch.
* **rpc:** a `NodeUnhealthy` error whose `numSlotsBehind` is `null`, which Agave sends whenever the node's health is unknown, parses as `NodeUnhealthy` with an empty `numSlotsBehind` instead of failing.
* **rpc:** a date-valued `Retry-After` reads as no hint instead of throwing; the gate logs an unreadable body at DEBUG rather than ERROR, since the exception carries it; `HttpResponseException.of(int statusCode, String body, HttpHeaders headers)` builds the type for a consumer's tests; the class declares a `serialVersionUID`; body text is decoded as UTF-8 whatever the platform charset.

## [25.13.1](https://github.com/sava-software/sava/compare/25.13.0...25.13.1) (2026-10-30)


### Features

* **core:** add DataSlice, the typed account-data window ([ef11e2a](https://github.com/sava-software/sava/commit/ef11e2aac874d935bedea1796867f98cdbd79d72))
* **rpc:** support Agave 4.4 RPC options and subscription slices ([388333e](https://github.com/sava-software/sava/commit/388333e97b1d6a8b72e408ee80e75a63c8ebe1f5))
* **rpc:** take account data slices as a DataSlice on the HTTP client ([9d162b9](https://github.com/sava-software/sava/commit/9d162b9444d523a6afbfce2009a6147f4113628c))


### Bug Fixes

* **vanity:** refuse a non-UTF-8 host locale in the launchers before anything else runs ([06e6b8a](https://github.com/sava-software/sava/commit/06e6b8a66dcd0bff9bfde3c171b21541b59bae52))
* write JSON-RPC and key-file numbers in ASCII digits under any default locale ([569ad99](https://github.com/sava-software/sava/commit/569ad9978cf43b020592836380ab097d73f36cb0))


### Code Refactoring

* **rpc:** declare the keyed subscription and Builder timing methods abstract ([cc948a3](https://github.com/sava-software/sava/commit/cc948a3056ee473b640ffe364afb1177cd3628fe))

### Notes

* **rpc:** `RpcCustomError` gains `LeaderScheduleIdentityNotFound` for Agave 4.4's code -32022; an exhaustive switch over it needs the new case or a default.
* **rpc:** `SolanaRpcWebsocket` and its `Builder` declare their keyed-subscription and timing methods abstract; only an implementation outside sava would notice, callers are unaffected.

## [25.13.0](https://github.com/sava-software/sava/compare/25.12.0...25.13.0) (2026-10-28)


### ⚠ BREAKING CHANGES

* **core:** Transaction.BLOCKS_UNTIL_FINALIZED and Transaction.BLOCK_QUEUE_SIZE are removed. Both were compile-time constants, so code compiled against an earlier release keeps its inlined value; code that recompiles inlines its own. 32 was TowerBFT's MAX_LOCKOUT_HISTORY plus one and means nothing on an Alpenglow cluster. 151 is MAX_PROCESSING_AGE plus one, the number of recent block hashes a transaction can still name; that window is unchanged by Alpenglow and by the 200 millisecond slots, so a caller that sized a cache by it keeps 151.
* **rpc:** SolanaRpcClient.getBlockCommitment and the BlockCommitment record are removed. Read finality from getSignatureStatuses, whose confirmationStatus is finalized once a finalization certificate covers the block, or read state at Commitment.FINALIZED. A caller that still targets a TowerBFT test validator and needs the lockout array can send the request through its own JSON-RPC call; the response shape is agave's RpcBlockCommitment, a 32-entry array where index n minus 1 holds the stake with confirmation count n and index 31 the rooted stake, plus totalStake.
* **rpc:** a SolanaRpcClient or SolanaRpcWebsocket built without an explicit commitment now reads, simulates, runs sendTransaction preflight and subscribes at finalized rather than confirmed, and the websocket unsubscribe overloads that take no commitment now look for the finalized registration, so a subscription made at an explicit CONFIRMED stays live and is replayed on reconnect unless it is cancelled with the overload that takes a commitment. On an Alpenglow cluster confirmed and finalized arrive together. On an agave test validator running TowerBFT, before 4.5.0-alpha.2 and started without the alpenglow flag, finalized lags confirmed by about 32 slots, so a blockhash fetched at confirmed or processed fails the default preflight, and any simulation that keeps it, with Blockhash not found until finalized catches up. A Surfpool surfnet runs no consensus and ignores the preflight commitment but reports finalized 30 slots behind confirmed. Callers that need the old behaviour pass CONFIRMED to defaultCommitment or commitment.

### Features

* **core:** deprecate BLOCKS_UNTIL_FINALIZED and document the Clock timestamps ([633787f](https://github.com/sava-software/sava/commit/633787f787d4ee8830cd8095c6de944b78ebfb04))
* **core:** remove the TowerBFT finality depth and blockhash queue constants ([dc9234e](https://github.com/sava-software/sava/commit/dc9234e9fdb1df8eee3eee25eef1871b3dc1ba60))
* **rpc:** default to the finalized commitment ([7600119](https://github.com/sava-software/sava/commit/760011990cc50260fc71e1d3633b7b5709806350))
* **rpc:** deprecate getBlockCommitment and the UDP TPU ports, seed the migration marker ([c01e005](https://github.com/sava-software/sava/commit/c01e005851ba72b3e4d58cd27c01aa8d31714a42))
* **rpc:** remove getBlockCommitment ([f6fd548](https://github.com/sava-software/sava/commit/f6fd54883852d7467a69f8187ff45ccbf7a3c2c9))

## [25.12.0](https://github.com/sava-software/sava/compare/25.11.2...25.12.0) (2026-10-08)


### ⚠ BREAKING CHANGES

* **core:** PublicKey.compareTo orders keys by their bytes as unsigned values, matching Solana's Pubkey order. The relative order of two keys whose first differing byte straddles 0x80 flips, so TreeMap, TreeSet and sorted-stream iteration over keys changes, and anything persisted in the old order must be re-sorted before it is binary-searched. A value already derived from the old order must keep being derived with it: compare the key bytes with Arrays.compare over toByteArray. A PublicKey implementation outside this library must order the same way.

### Features

* **vanity:** add saved-key signing verification ([4029202](https://github.com/sava-software/sava/commit/402920224757783b87d263976b70d7062af987c5))


### Bug Fixes

* **core:** count matched keys and the final stretch in the vanity search counter ([1326aca](https://github.com/sava-software/sava/commit/1326aca0188802f35523abfa6a31989ebc505ac1))
* **core:** fix lookup record string forms and size the ranged Base58 encode's buffer from the range ([f5df205](https://github.com/sava-software/sava/commit/f5df205fc89a138b6c79b1dd3a638dcef92cf241))
* **core:** order PublicKey by unsigned bytes, as Solana does ([9c56350](https://github.com/sava-software/sava/commit/9c5635057418ad8fda1f23a00d91f012d343f1e8))
* **core:** refuse a header declaring no required signatures where a fee payer is resolved ([1754a99](https://github.com/sava-software/sava/commit/1754a99648538c7ad22708364a80dc28e450aab4))
* **core:** reject account indexes outside a byte in lookupAccountIndexOrThrow ([bfc1368](https://github.com/sava-software/sava/commit/bfc1368f498233b6d9bb01e6c1c6ad32fa3aec35))
* **core:** reject malformed lookup-table entries and views at construction ([b01c3f3](https://github.com/sava-software/sava/commit/b01c3f3010cec0624f701680513ea832582722fc))
* **core:** serialize encrypted KDF metadata as a JSON object ([4029202](https://github.com/sava-software/sava/commit/402920224757783b87d263976b70d7062af987c5))
* **core:** treat two fee-payer metas as a tie when sorting accounts ([1658037](https://github.com/sava-software/sava/commit/165803719b925414d24153f9389594329b963d4b))
* **rpc:** refuse malformed notification results and null generic keys, and attribute account notifications by params.subscription ([ccb123b](https://github.com/sava-software/sava/commit/ccb123b94046422e94f0c36c825796b5e64ba3e0))
* **vanity:** preserve Unicode passwords in Docker and require saved-key verification ([4029202](https://github.com/sava-software/sava/commit/402920224757783b87d263976b70d7062af987c5))

## [25.11.2](https://github.com/sava-software/sava/compare/25.11.1...25.11.2) (2026-09-25)


### Features

* **rpc:** carry the response id on JsonRpcException ([e10f301](https://github.com/sava-software/sava/commit/e10f3017b0a394b4f35615d067d8023867d210d7))
* **rpc:** let callers supply the exchange-deadline scheduler ([f875559](https://github.com/sava-software/sava/commit/f8755596f81e45b3710d6a6136b37ea8f30f7802))
* **tx:** deprecate the instruction-list createTransaction overloads ([329aa39](https://github.com/sava-software/sava/commit/329aa397767487606caa5220909d126569c67703))


### Bug Fixes

* **ci:** restrict build workflow token permissions ([c392365](https://github.com/sava-software/sava/commit/c392365704ce0c1a7f2cba7b4e4de416033434be))
* **core:** read vanity JSON key-pair arrays as solana-sdk's read_keypair does ([e68f47c](https://github.com/sava-software/sava/commit/e68f47c97e303215ef66f1c504e74679fff6e24e))
* **rpc:** accumulate response bodies in the client and bound the whole exchange ([4796cbe](https://github.com/sava-software/sava/commit/4796cbe9d8d0bdebbc55e38cd8dfbad09cf13163))
* **rpc:** follow the built request's timeout, clamp the in-memory inflate buffer, saturate the deadline ([c534044](https://github.com/sava-software/sava/commit/c53404477c5ce041d83250b21ff58948dce000d5))
* **rpc:** honour gzip and its x-gzip alias anywhere in a Content-Encoding list ([92b935f](https://github.com/sava-software/sava/commit/92b935f0fee9db4c2277bb44928a5e68cba95040))
* **rpc:** mirror the BailOut transaction and instruction error ([253f77d](https://github.com/sava-software/sava/commit/253f77d43bdf68df14ad60aff81ceffddd5c8b00))
* **rpc:** read the envelope id best-effort and document the deadline scheduler's thread ([17f2d76](https://github.com/sava-software/sava/commit/17f2d76f9392b857365da34412a9d058600eb130))
* **rpc:** read the envelope id with one reader on both transports ([4d0fbdd](https://github.com/sava-software/sava/commit/4d0fbddb606475616372374bde26238ee65b1f66))
* **rpc:** read vote-account epoch credits as u64 so the Alpenglow migration marker parses ([e72e1a3](https://github.com/sava-software/sava/commit/e72e1a35b2ae64d01122367fdab803cd123f8fed))
* **rpc:** reject JSON key-pair arrays that are not 64 elements ([c35555f](https://github.com/sava-software/sava/commit/c35555fd9faab249a12fbd3c92eddf12cf0c477d))
* **rpc:** schedule the exchange deadline only after the request is submitted ([2f1bbb1](https://github.com/sava-software/sava/commit/2f1bbb1b50e2618257f82828655671807e44bd4a))

## [25.11.1](https://github.com/sava-software/sava/compare/25.11.0...25.11.1) (2026-09-12)


### Features

* **rpc:** add devnet v1 transaction test fixture and validator checks ([674e2ed](https://github.com/sava-software/sava/commit/674e2edbad0c82e2a39810ffae95bf1980d2d885))


### Bug Fixes

* clear the padding a Token-2022 mint writes before its account type ([c44f084](https://github.com/sava-software/sava/commit/c44f084ab2129939a215496536a860f33b25e508))
* decode extension-free Token-2022 mints and token accounts ([28e30ad](https://github.com/sava-software/sava/commit/28e30ada8d4e47a771d5572794864ca3ceed4811))
* **token:** refuse a COption presence tag that is neither 0 nor 1 ([935945e](https://github.com/sava-software/sava/commit/935945e4073fcdc0a22938046b23cf8554ee1d0a))
* **token:** simplify extension parsing loop condition ([053e989](https://github.com/sava-software/sava/commit/053e989fbdfc8eda85e1054e7494baaa32c429b2))

## [25.11.0](https://github.com/sava-software/sava/compare/25.10.0...25.11.0) (2026-09-06)

### ⚠ BREAKING CHANGES

* Remove deprecated APIs for string signatures, one-shot HMAC-SHA512, Token-2022 extension maps and type enums, Base58 RPC requests, and the fixed transaction-size constant. Affected applications require source changes and recompilation; see the [migration guide](https://github.com/sava-software/sava/blob/main/MIGRATION.md) for replacements.

### Features

* **Transactions:** Build, parse, and sign SIMD-0385 v1 transactions. `TxBuilder` supports instruction editing, strict validation, priority fees, compute limits, heap size, and loaded-account data limits, including conversion from legacy compute-unit pricing. Legacy and v0 transaction support remains available; sending v1 transactions requires activation on the target cluster.
* **Signing:** Use `signInOrder` for positional signing or `signByKey` to match signers by public key, with corresponding Base64 conveniences.
* **RPC:** `getTransaction` and `getBlock` requests with full transaction details now allow v1 transactions. Use `BlockTx.skeleton()` to parse transaction bytes returned by `getBlock` into a `TransactionSkeleton`.

### Deprecations

* The positional `SequencedCollection<Signer>` overloads of `sign` and `signAndBase64Encode` are deprecated for removal. Use `signInOrder` and its conveniences to preserve the existing behavior; use `signByKey` when key matching is intended.

### Bug Fixes

* **Key import:** Import keys from JSON with fields in any order and ignore extra fields, including nested objects and arrays. Nested fields cannot supply or override the imported key, and missing-field errors now name the required field.
* **Instructions:** Equal instructions with valid data spans now have equal hash codes, allowing interchangeable use as `HashMap` keys and `HashSet` entries even with different backing arrays or offsets. Keep retained data and account inputs unchanged while an instruction is stored in a hash-based collection.

## [25.10.0](https://github.com/sava-software/sava/compare/25.9.1...25.10.0) (2026-08-18)


### ⚠ BREAKING CHANGES

* **core:** TransactionSkeleton#parseInstructions and #filterInstructions now throw IndexOutOfBoundsException for an instruction account index the transaction does not declare (at or past numAccounts()), in every message format; such indices previously produced a null AccountMeta inside the returned instruction's account list. Indices the transaction declares but the supplied array cannot resolve continue to read as null.
* **core:** Transaction.sign(Signer, byte[]) and Transaction.sign(SequencedCollection<Signer>, byte[]) no longer write the signature-count prefix. A payload must declare its required signature count, as every Transaction.createTx serialization does; a count that is absent or disagrees with the message header now throws IllegalArgumentException instead of silently corrupting the payload.

### Bug Fixes

* **core:** bound discriminator matching by the instruction's own length ([f06bf0e](https://github.com/sava-software/sava/commit/f06bf0e1eccb3a5e7bdac536001a4149128d5e88))
* **core:** diagnose a header declaring more signers than addresses ([e32a323](https://github.com/sava-software/sava/commit/e32a32367971bd7477f88248085c0daf17835777))
* **core:** read the signer count from the payload instead of writing it ([727501a](https://github.com/sava-software/sava/commit/727501a4df795f7452fa3a2aa8753264fe9129bf))
* **core:** resolve instruction account indices against two bounds ([7f0430f](https://github.com/sava-software/sava/commit/7f0430fc80f0083827ad18ae7f462cebaf1c1c42))


### Miscellaneous Chores

* release 25.10.0 ([f0ea375](https://github.com/sava-software/sava/commit/f0ea3752dd093f5d28e4f14fdb061708caf67895))
* release 25.6.0 ([6044238](https://github.com/sava-software/sava/commit/604423865c6f9ca4485ca9e9aefef8223b47ad1c))

## [25.9.1](https://github.com/sava-software/sava/compare/25.9.0...25.9.1) (2026-08-14)


### Bug Fixes

* align client behavior with current Solana ([0d68f02](https://github.com/sava-software/sava/commit/0d68f0205d1e5c3936ba3a583f11b48aee39705a))
* **core:** harden transaction signing boundaries ([7377486](https://github.com/sava-software/sava/commit/73774865a284ffa8cdcbb59ddf41505fc6fa7437))
* **core:** match Rust TokenMetadata parsing ([e62048c](https://github.com/sava-software/sava/commit/e62048cbd07a5d47e3aa8dbe77b59c0628b1989c))
* **core:** match Solana PDA derivation limits ([5cbba47](https://github.com/sava-software/sava/commit/5cbba478dac01e077ef659a0efdffa6213035231))
* **core:** preserve Rust string semantics ([8fc443d](https://github.com/sava-software/sava/commit/8fc443d53906bcab525fd2c048dbbd579f1b0573))
* **core:** preserve signer state after failures ([91bc814](https://github.com/sava-software/sava/commit/91bc81470f05da06381d99035ad9e2b40561d3d4))
* **core:** preserve Token-2022 metadata order ([3160f52](https://github.com/sava-software/sava/commit/3160f52dc8d4b9477b4c93307d841c6c9cf642a1))
* **core:** reject malformed Borsh strings ([5edb2a1](https://github.com/sava-software/sava/commit/5edb2a10c8b00042a536114f9156f1ed4db9d4b7))

## [25.9.0](https://github.com/sava-software/sava/compare/25.8.3...25.9.0) (2026-08-12)


### Features

* **websocket:** detect a peer that stopped answering ([d48cd62](https://github.com/sava-software/sava/commit/d48cd6230c85bb7784c35212e9048bfe7fa66fd2))
* **websocket:** make transport recovery self-healing ([52dce85](https://github.com/sava-software/sava/commit/52dce858c98a4d03a40197a19e47a04e774757be))


### Bug Fixes

* **core:** correct sysvar and invoked-account parsing ([6297d63](https://github.com/sava-software/sava/commit/6297d63c8a8acabb7490299bba7d186e554c5520))
* **rpc:** harden websocket lifecycle and mutation contracts ([b4c0afe](https://github.com/sava-software/sava/commit/b4c0afe22a3042fc316eb82dce0515e24a7d0ef1))
* **rpc:** preserve error parser cursor ([f0eefe1](https://github.com/sava-software/sava/commit/f0eefe14cd9e623970b0bdf29cc7034ab74bfa25))
* **websocket:** adjudicate shared subscription ids by wire order ([a17daf2](https://github.com/sava-software/sava/commit/a17daf249ca03001929dc4229974076ed2726fca))
* **websocket:** an attempt's ordinal dies with the attempt ([0d4f07a](https://github.com/sava-software/sava/commit/0d4f07a8739902596bf8de0eb5ec58b2e558563e))
* **websocket:** cancel before resubscribing; pin live server behavior ([0f6e808](https://github.com/sava-software/sava/commit/0f6e8081e0aa30be3ab57b87111df88229bd2adf))
* **websocket:** carry wire order on attempt ordinals, not request ids ([05a4294](https://github.com/sava-software/sava/commit/05a42941f9ccd3c296907dd076a973a4101db752))
* **websocket:** record gate-blocked cancellations; equivalence-check obsolescence ([6bdbfb1](https://github.com/sava-software/sava/commit/6bdbfb1c8ca11de50fd99ecaeadeb85ddd57f4d2))
* **websocket:** release adjudication bookkeeping on every terminal path ([6c6f6ca](https://github.com/sava-software/sava/commit/6c6f6ca3369792dc040e976ddf468b3cecaafff8))


### Miscellaneous Chores

* release 25.9.0 ([df68beb](https://github.com/sava-software/sava/commit/df68bebca65aa6936d28dc5db5c021165d21aa0a))

## [25.8.3](https://github.com/sava-software/sava/compare/25.8.2...25.8.3) (2026-08-05)


### ⚠ BREAKING CHANGES

* **core, rpc:** New fuzz logic and corpora require a correctly configured Jazzer harness in local and CI environments.

### Features

* **core, rpc:** add fuzz targets for ed25519, RPC responses, and WebSocket input ([1611541](https://github.com/sava-software/sava/commit/16115416ea62f8ae0665458d45ddb9780fae0796))
* **core:** add regression corpus support for base58 and borsh fuzz tests ([e912abc](https://github.com/sava-software/sava/commit/e912abcd30f627345a972cadb657a16880083ed6))
* **core:** add unsigned integer support and validation for byte utilities ([b548021](https://github.com/sava-software/sava/commit/b5480218a7a9661c18e61ab28269f0745821f98d))
* **rpc:** add capacity clamping and fuzzing improvements ([141c295](https://github.com/sava-software/sava/commit/141c295043a16d223efe0d0b312a1db405eccf0f))
* **rpc:** add message size cap enforcement for WebSocket reassembly ([bcf991b](https://github.com/sava-software/sava/commit/bcf991b797e3d037ac23bf315abdcc384aa2fd0a))


### Bug Fixes

* **ci:** validate max-fuzz-time input in fuzz.yml ([4739315](https://github.com/sava-software/sava/commit/473931550e0b2070a70818278e8fe88e3d3526b6))
* **hardening:** update mutation triage labels and seed handling ([326dfe5](https://github.com/sava-software/sava/commit/326dfe50784a00ca42757433ac9692f35bb85c5f))

## [25.8.2](https://github.com/sava-software/sava/compare/25.8.1...25.8.2) (2026-07-21)


### Bug Fixes

* Fix pinging immediately after connection upgrade. ([07e3592](https://github.com/sava-software/sava/commit/07e3592706a78c2b29514a3006341a98f4032624))
* **ws:** Fix pinning the CPU when waiting for intial subscription responses. ([ef7c9f4](https://github.com/sava-software/sava/commit/ef7c9f4a0952f5e532be563bf2b5f9c9f4f8474a))

## [25.8.1](https://github.com/sava-software/sava/compare/25.8.0...25.8.1) (2026-07-21)


### Features

* **core:** Improve conversion of u64 that exceed the max value of i64. ([8fb4c56](https://github.com/sava-software/sava/commit/8fb4c56b867d9aea198c6bbbee70e10f6146b46a))


### Bug Fixes

* **core:** Merging invoked accounts into write only accounts. ([0844b5d](https://github.com/sava-software/sava/commit/0844b5d4b8a1c6f1976b5ac75f889d66d8333a86))
* **rpc:** Protect against malicious Content-Length header leading to OOM ([2a89159](https://github.com/sava-software/sava/commit/2a89159ee04f7abff55f9e987331a9aac4f6da12))

## [25.8.0](https://github.com/sava-software/sava/compare/25.7.0...25.8.0) (2026-07-19)


### ⚠ BREAKING CHANGES

* **core:** Projects must comply with mutation testing enforcement to ensure quality gate passes. Update workflows accordingly.

### Features

* **core:** add mutation testing baselines and policies ([471c770](https://github.com/sava-software/sava/commit/471c770abe87107471c576faf24e075c60dd4083))


### Miscellaneous Chores

* release 25.8.0 ([5cfea95](https://github.com/sava-software/sava/commit/5cfea954ba6a8953e0b8d3bf24f202af2fe0007a))

## [25.7.0](https://github.com/sava-software/sava/compare/25.6.1...25.7.0) (2026-07-17)


### Features

* **core/encoding:** enhance Base58 fuzzing, tooling, and verification workflows ([37b4874](https://github.com/sava-software/sava/commit/37b48747444c914d7decb34c7471c9f52f8ef61d))


### Miscellaneous Chores

* release 25.7.0 ([54c0395](https://github.com/sava-software/sava/commit/54c0395f681f41c5df731c438f779f9f46d55f70))

## [25.6.1](https://github.com/sava-software/sava/compare/25.6.0...25.6.1) (2026-07-15)


### Bug Fixes

* **core:** handle BigInteger size and signed overflow issues in ByteUtil ([3eccc12](https://github.com/sava-software/sava/commit/3eccc122378fe917f18df7a0a9b1816a5fdfbc8e))

## [25.6.0](https://github.com/sava-software/sava/compare/25.5.0...25.6.0) (2026-07-14)


### ⚠ BREAKING CHANGES

* **core:** The TokenExtensions accessor interface has been removed, and the Token2022/Token2022Account extensions map component is replaced by Set<TokenExtension> tokenExtensions. Iterate the Set and switch on the sealed TokenExtension type instead.

### Features

* **core:** add round-trip tests for Token-2022 extensions and TokenExtensions interface ([f77c24e](https://github.com/sava-software/sava/commit/f77c24e6b88b6a0a56512064eb18c331b9ac5dcf))
* **core:** add SolanaAccountsBuilder for flexible accounts customization ([c0baaa9](https://github.com/sava-software/sava/commit/c0baaa927dbd589489f1d922920aa9caaf29c252))
* **core:** parse Token-2022 extensions as a sealed Set with unknown extension support ([fa799a0](https://github.com/sava-software/sava/commit/fa799a0f2b64453019d16faafe037529bcb7bcf3))
* **rpc:** add generic subscription support for JSON-RPC websocket ([3da0a3c](https://github.com/sava-software/sava/commit/3da0a3cd0a3f6ed6a58c5bb63416852a5cebba96))
* **rpc:** add helpers for JSON request construction and improve account queries ([527d477](https://github.com/sava-software/sava/commit/527d4774e2e426ee261cd61379e23105e905f9b4))
* **rpc:** enhance websocket handling, add Tx index parsing, and improve tests ([3df238e](https://github.com/sava-software/sava/commit/3df238edec6bdfc0db3343f506402df38109d21c))
* **rpc:** expose additional configuration methods in clients ([ca8b84d](https://github.com/sava-software/sava/commit/ca8b84d3896dd55b441d6d9672f2192f3aedfd24))
* **rpc:** improve JSON parsing, inflation reward handling, and enhance tests ([1042f0e](https://github.com/sava-software/sava/commit/1042f0e5a1257c0434398776a1c5b71575581e6b))
* **rpc:** mark deprecated methods and fields for removal ([9a9c9ed](https://github.com/sava-software/sava/commit/9a9c9ed90ddd6aeb90c8302bffcb524a52bd843c))


### Bug Fixes

* **rpc:** handle "error" field in transaction signature parsing ([68d47cc](https://github.com/sava-software/sava/commit/68d47cc47724591bbcc7829ce9d75932a929824b))


### Miscellaneous Chores

* release 25.6.0 ([5617859](https://github.com/sava-software/sava/commit/56178598ea8204930768d25d0c4de8a69a95b81e))

## [25.5.0](https://github.com/sava-software/sava/compare/25.4.1...25.5.0) (2026-07-10)


### Features

* **release:** re-release 25.4.1 context ([3c1e948](https://github.com/sava-software/sava/commit/3c1e94856e00e65d4533db6eb04aede6f04f3fd3))
* **rpc:** add CommitCancelled variant to TransactionError ([d97e07d](https://github.com/sava-software/sava/commit/d97e07d1157e7c8b55317acfb56a2745abb53a53))
* **rpc:** enhance JSON parsing resilience and refactor transaction constants ([1d06e68](https://github.com/sava-software/sava/commit/1d06e68a5b094a0d74c2a9d967ac5a12122b08f6))


### Bug Fixes

* **github:** update publish workflow permissions ([3d26b44](https://github.com/sava-software/sava/commit/3d26b4423d364c6b41ad0ec56dcb5140ea9d924b))

## [25.4.1](https://github.com/sava-software/sava/compare/25.4.0...25.4.1) (2026-07-07)


### Features

* **accounts:** improve key handling with secure destruction and aad validation ([e05c8d9](https://github.com/sava-software/sava/commit/e05c8d99fdb7f30e3c381e6cc2d6899ef6a787bd))
* **rpc:** add support for returnData in transaction metadata ([c996a51](https://github.com/sava-software/sava/commit/c996a51c0fa9e7790e95904fdb74318eab2f6f7f))

## [25.4.0](https://github.com/sava-software/sava/compare/25.3.5...25.4.0) (2026-06-07)


### Features

* **accounts:** enforce stricter key property validation and secure secret handling ([cac0358](https://github.com/sava-software/sava/commit/cac0358ea970618f4e381690349a3f33e89eeefe))
* **vanity:** add Argon2id key derivation with heap tuning and JSON replacement ([10a470a](https://github.com/sava-software/sava/commit/10a470a2399829ed8cbe0fb2bdb9737322cdd7e8))
* **vanity:** add Docker support and optimize build scripts ([1f7552c](https://github.com/sava-software/sava/commit/1f7552c987f64918d02a931c3443fd4a415865c5))
* **vanity:** add password-based encrypted key file support ([ba145d6](https://github.com/sava-software/sava/commit/ba145d6b57d4b9a7521612c1a144b6fed15dccc1))


### Bug Fixes

* **accounts:** lower PBKDF2 minimum iterations in tests for faster execution ([18d5a93](https://github.com/sava-software/sava/commit/18d5a93808aed01cb81475241073044df8922274))
* **accounts:** update salt and iv validation to throw specific exceptions ([9e07aeb](https://github.com/sava-software/sava/commit/9e07aeba327ad5b43aef23a73b21df78107d27db))
* **release-please:** improve workflow condition to support forked repos ([cda3498](https://github.com/sava-software/sava/commit/cda34980d171a5fb86e36c932d7a127f7137ea49))
* **vanity:** handle null or empty keyFormat gracefully ([cda3498](https://github.com/sava-software/sava/commit/cda34980d171a5fb86e36c932d7a127f7137ea49))
* **vanity:** set default keyFormat in genKeys.sh script ([cda3498](https://github.com/sava-software/sava/commit/cda34980d171a5fb86e36c932d7a127f7137ea49))


### Miscellaneous Chores

* release 25.4.0 ([2c823f9](https://github.com/sava-software/sava/commit/2c823f9acacb124a02a1791c645af21c1fad157f))

## [25.3.5](https://github.com/sava-software/sava/compare/25.3.4...25.3.5) (2026-05-29)


### Bug Fixes

* trigger release ([09bc8aa](https://github.com/sava-software/sava/commit/09bc8aa09141d3d4a766d08ccf9b6f14dfdd2743))
