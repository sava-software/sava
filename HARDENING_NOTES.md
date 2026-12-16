# Per-suite hardening notes

Deliberate exceptions for the mutation suites. The process
contract is in `AGENTS.md`; the policy behind it is sava-build's `HARDENING.md`.
This file is for "why is this suite shaped the way it is" — read it when
touching a suite's registration, not on every task.

Suites target by package wildcard with explicit exclusions, never an allowlist,
so a new class in a covered package is mutated by default. Packages without a
suite are deliberate scope decisions rather than omissions.

## sava-core

The seeded-account length-validation asymmetry follows upstream: `Address::create_with_seed`
enforces the 32-byte limit while `solana_system_interface::create_account_with_seed`
serializes its `&str` without a length check and leaves `MaxSeedLengthExceeded` to the
System Program's runtime re-derivation. Sava therefore validates in `PublicKey.createWithSeed`
but deliberately does not add a String-only limit to the metadata factory,
`AccountWithSeed.createAccount(..., String, ...)`.

`Borsh` and `RustEnum` deserialize untrusted account data in consumer projects' generated
clients (a 2026-07-16 deprecation of the surface was reversed the next day — it is
maintained). Writers are exercised at non-zero offsets into dirty buffers — offset-arithmetic and
dropped-write mutants are invisible at offset 0 into zeroed arrays.

`Base58`, `ByteUtil`, `CompactU16Encoding`, and `Jex` back money-critical byte handling
(addresses, transaction ids, wire lengths, fixed-width fields). Their tests follow a
differential-oracle convention — round-trip tests alone cannot catch a bug shared by an
encoder/decoder pair, so each suite checks against an independent reference. Keep the
convention when extending them.

- `Base58Tests` — includes adversarial 31/33-byte values that pin the exact-fit length check —
  base58 has no checksum, so that throw is the only guard against a corrupted address
  decoding to a different valid destination.
- Decode-into tests use dirty (non-zero) output buffers so dropped writes are observable.

`fuzzTxSkeleton`: worst-case allocation from a hostile header is bounded (~16MB, then AIOOBE) —
verified under a 512MB heap, so a large fuzzer RSS is Jazzer's own sizing, not a per-input bomb.

Prefer extending the `tx` tests over adding unprovenanced fixtures — the cross-method invariant
is what catches offset bugs, and it has found two real ones: `serializedInstructionsLength`
skipping the program-index byte, and `CompactU16Encoding.decode` sign-extending a three-byte
length into a negative value that no bounds check ever caught (both fixed 2026-07-16).

## sava-rpc

A builder test that always configures a value cannot see the default it
replaces, so each defaulted field needs one build that omits it.

Techniques that matter for the response parsers (`pitestResponses`): a trailing decoy field of
the same JSON type with a different value kills always-match dispatch mutants; a leading unknown
field kills stop-iteration mutants; zero-value probes pin the `< 0` absent-sentinels;
`assertSame` pins sentinel identity.

`NanoClock` lives in the `ws` package deliberately, so `pitestWs` mutates it.

- **Timeouts that were kills in disguise.** A test which can only pass or hang is a
  timeout waiting for a reordering: assert the attempt is settled before joining
  (everywhere the attempt is synchronous; the one real 25 ms wait is bounded), or
  that the test thread holds no lock before starting the helper.
- **JDK 26 stall path: closed by design.** The JDK's own timeout ending a stalled body at
  one request timeout is the JDK's contract and is observable only with a real wait,
  which the suites forbid; sava's part of it, the timeout carried on the built request,
  is asserted directly by the transport tests. Nothing to revisit unless the toolchain
  moves to JDK 26 and that behaviour becomes sava's to pin.

Declined: shrinking the `ensureCapacity` reassembly buffer after a large message —
high-water retention is arguably right for streams that regularly carry large accounts,
and the clamp to `maxMessageLength` bounds its growth at the cap.
Also declined: `default` bodies for the two `SolanaRpcWebsocket.Builder`
`maxMessageLength` methods bcf991b added. Adding an abstract method to a published interface
breaks external implementors at compile and link time, and release-please's
always-bump-patch ships it as a patch — but every implementor of `Builder`
is one we develop, so the additive form buys nothing over the plain
abstract declaration. Treat `Builder` as sava-implemented: if that ever
stops being true, this is the decision to revisit.

## sava-vanity

`pitestLauncher` mutates the launcher's classes against the in-process tests only. The
launcher tests run in the module's ordinary `test` task, so `check` covers them, and PIT
sees nothing of them: `LauncherHarness` stubs `java`, `docker` and
`gradlew` with Bash scripts. The cases that need a real terminal use `Pty`, a
pseudo-terminal opened through the FFM linker (`posix_openpt` and friends in libc).
`:sava-vanity:check` and root `check` therefore require a POSIX host with `/bin/bash`;
Windows is unsupported.
The opt-in `testVerifyKeyRuntime` task runs `VerifyKeyRuntimeTests` (tagged `runtime`
and excluded from `test`) from the same source set on the class path against the built
jlink image; `-PverifyKeyDockerImage=<existing-image>` adds
Docker and `-PverifyKeyRuntimeTimeout=<seconds>` widens the per-invocation bound. The
task builds the image, is never UP-TO-DATE, and needs Docker plus an existing explicitly
selected image for the Docker cases, which it does not build.
It is an application module whose `module-info` exports nothing, so its helpers are
package-private by choice rather than by accident.

The jlink image binds no service module (`bindServices = false`): Ed25519 (SunEC),
`SecureRandom` and the password console are in `java.base` on Java 25, BouncyCastle is a
direct `requires` whose descriptor is what links `java.logging`, `java.sql` and
`java.naming`, and nothing records with JFR.

## What the ratchet cannot see (sava's instance)

Per the inventory rule in sava-build's HARDENING.md: the repo-specific edges
of what a clean ratchet proves here, kept in one place (adopted 2026-07-31
from a downstream Rust adaptation's practice).

- **A same-key swap is invisible** (line-less baseline keys, adopted at the
  post-21.5.19 bump): kill one mutant and introduce a new one at the same
  `class,method,mutator,STATUS` in one change and the multiset is unchanged —
  the new mutant inherits the old row's acceptance. The tripwire is the
  line-drift advisory (row-level once every row carries a `# line` tag and
  counts match): when it names a key whose README argument no longer reads
  against the current code, treat it as the swap until shown otherwise.
- **Kills come only from `targetTests`.** `LiveMainNetDriftCheck`, the
  `integ.sh` example flows, and the jmh benchmarks are invisible to PIT —
  code exercised only through them reads `NO_COVERAGE` despite being
  exercised for real.
- **Unowned packages — closed 2026-08-04, this edge is gone.** The repo carries **no**
  `declineExclusionAudit` record and the audit reports 0 explicitly declined in
  every module. What a clean gate
  still says nothing about: **sava-vanity's shell wrappers and its built image**, which
  run in other processes.
- **The ws suites' timing seams have a background-thread ceiling** — the
  check-loop mutants that leave the loop no finite completion are the audited
  `cause:liveness` timeout set, not ordinary kills
  (`sava-rpc/config/pitest/README.md`, "Timed-out mutants (audited set)").
- **Excluded main-source classes**: none; fuzz harnesses
  are test-source and auto-excluded by the plugin.
- **No JPMS services** (verified 2026-07-22), so the class-path/module-path
  divergence PIT introduces is currently moot — revisit if a service is ever
  declared.

## Per-package hardening history

The per-surface notes — which invariants each fuzz harness asserts — live in the harness
class docs; the transaction and Ed25519
notes that follow an upstream source live in `AGAVE_SYNC.md` ("Transaction hardening",
"Ed25519 hardening"), alongside the canonical sources they mirror. The reasoning behind accepted
mutants lives in each module's `config/pitest/README.md`.

## Mutator-set trials

Per HARDENING.md ("the mutator set bounds
what the ratchet can see"), `EXPERIMENTAL_BIG_INTEGER` was trialed on
2026-07-21 against every suite whose mutated code mentions
`BigInteger`/`BigDecimal`:

| Suite | Generated without | With | Fires |
|---|---|---|---|
| core `borsh` | 1070 | 1070 | 0 |
| core `encoding` | 1072 | 1072 | 0 |
| core `decimal` | 22 | 22 | 0 |
| core `token2022` | 688 | 688 | 0 |
| rpc `client` | 498 | 498 | 0 |
| rpc `responses` | 524 | 524 | 0 |

Zero fires: this code constructs, parses, and compares Big values but performs
no `add`/`multiply`-family arithmetic on them in mutated classes (the grep hits
are `List.add` and friends). Enabling a mutator that cannot fire is baseline
churn for nothing, so it stays off. **Re-trial if Big arithmetic is introduced**
— fixed-point/fee math of the kind that made it fire 114 times in idl-clients'
`orca` suite.

Re-trialed 2026-12-16 through `pitestMutatorTrial`, after `AddressMatcher` brought
BigInteger range arithmetic into the core `vanity` suite. It fired there and in no
other core suite: 8 generated, all 8 killed by the tests then in place. Enabled on
`vanity` (`mutators = "STRONGER,EXPERIMENTAL_NAKED_RECEIVER,EXPERIMENTAL_BIG_INTEGER"`).

`EXPERIMENTAL_NAKED_RECEIVER` was trialed 2026-07-22 against every suite, per
the shared HARDENING.md's fluent-API blind spot (a call returning its receiver
type is an expression, invisible to `VoidMethodCallMutator` — casebook: the
EXPERIMENTAL_NAKED_RECEIVER trials). Trials run through the plugin's
`pitestMutatorTrial -PtrialMutators=<CANDIDATE[,...]>`, which writes isolated
`<suite>-trial` reports and leaves each suite's own evidence alone. The build-file
hook that once reused the same property (overriding every suite's mutators for the
run, and so overwriting the real reports of every suite it touched) was deleted on
2026-10-07.

| Suite | Without | With | Fires |
|---|---|---|---|
| core `borsh` | 1070 | 1070 | 0 |
| core `ed25519` | 946 | 946 | 0 |
| core `encoding` | 1072 | 1072 | 0 |
| core `token2022` | 688 | 688 | 0 |
| core `crypto` | 12 | 12 | 0 |
| core `decimal` | 22 | 25 | 3 |
| core `meta` | 212 | 213 | 1 |
| core `tx` | 972 | 978 | 6 |
| core `vanity` | 113 | 117 | 4 |
| rpc `client` | 501 | 601 | 100 |
| rpc `responses` | 524 | 607 | 83 |
| rpc `ws` | 541 | 592 | 51 |

The suites registered on 2026-08-04 (whole-population ownership) were measured on
2026-10-07, the build-file hook's last use before it was retired that day in favour
of `pitestMutatorTrial`; `accounts` had carried the mutator since registration
without a trial row, `pbkdf` gained it from this measurement:

| Suite | Without | With | Fires |
|---|---|---|---|
| core `accounts` | 294 | 329 | 35 |
| core `sysvar` | 201 | 201 | 0 |
| core `pbkdf` | 96 | 109 | 13 |
| core `primitives` | 64 | 64 | 0 |
| rpc `encoding` | 58 | 65 | 7 |

The rpc `encoding` row is the first measurement taken through `pitestMutatorTrial`
(the same run re-measured `client`, `ws` and `responses` with the candidate alone,
103, 67 and 90 generated, all consistent with their 2026-07-22 rows).

Enabled on every suite whose trial saw it fire (`mutators =
"STRONGER,EXPERIMENTAL_NAKED_RECEIVER"` at each registration); the zero-fire suites
stay plain `STRONGER` — their mutated code returns primitives, arrays, and records,
not fluent receivers.

## Environment verifications

- **No services anywhere, so PIT's class-path world cannot diverge (2026-07-22):**
  this repo's `test` tasks run on the module path (gradlex whitebox test suites)
  while PIT minions run on the class path — the shared casebook's `ServiceLoader`
  trap ("PIT's world is the class path") — but no sava `module-info` carries a
  `provides`/`uses` clause, no source set ships a `META-INF/services` entry, and
  nothing calls `ServiceLoader`. Re-verify when introducing a service; a real one
  then needs the dual declaration (`module-info` **and** `META-INF/services`) per
  the shared HARDENING.md.
- **JUnit 6.1.3: `@Execution` and `@TestInstance` are both `@Inherited`** —
  verified in the resolved jar's bytecode, 2026-08-13. `RpcRequestTests`'
  base-level annotations therefore reach every concrete subclass, and
  parallel execution is not enabled in any module, so the abstract-base
  wandering-count cause in the shared casebook does not apply to this repo.
  Re-verify on a JUnit major bump before restructuring any tests over it.
- When a tool silently loses instrumentation, Jazzer's symptom is flat `cov:` with "no
  interesting inputs".

## Timeout budgets — sized to the tests, 2026-07-23

PIT's default per-test allowance is `recorded time × 1.25 + 4000ms`, paid on
every hanging-mutant detection. Ranked by duration, no test in any sava suite
comes close to justifying that constant:

| Suite | Tests | Sum | Slowest |
| --- | --- | --- | --- |
| `client` / `responses` | 310 / 347 | ~1.0s | 0.246s (`clampingDoesNotTruncateLargeBodies`) |
| `ws` | 111 | 0.16s | 0.055s (`systemSleepBlocksForAtLeastTheRequestedDuration`) |
| `encoding` | 43 | 0.48s | 0.202s (`testReferenceCrossValidation`) |
| `ed25519` / `crypto` | 12 / 31 | ~0.5s | 0.212s (`isNotOnCurveMatchesReferenceForRandomEncodings`) |
| `borsh`, `tx`, `token2022`, `meta`, `decimal`, `vanity` | 20–83 each | ≤0.07s | ≤0.009s |

Both modules therefore run `timeoutFactor = 2.0; timeoutConst = 1500` via
`mutation.configureEach`.

Measured, all twelve suites re-run: **every
status identical** to the default-timeout run, and the whole set finished in
3m06 against 8m47 (both `--continue`, both modules in parallel, so treat the
totals as indicative). The clean single-suite A/B is `encoding`, run alone
back-to-back with the report deleted between: **27s → 17s (-37%)**, same
1048/1072, same 24 survived, same 2 timed out.
`SURVIVED -> TIMED_OUT` drift in the verify output is the signal that the
constant went too low; raise it back before suspecting the code.
A watchdog that fires across a host sleep says nothing about the suite's budget, so that
drift is not answered by raising the constant: keep the host awake for a long PIT run,
and retake one that slept.

### Re-ranked 2026-10-07

The table above predates the five suites registered on 2026-08-04 and the tests
added since. Each suite's slowest covering test is on PIT's "Slowest test"
stderr line of every run; the history-free runs of 2026-10-07 gave:

| Suite | Slowest |
| --- | --- |
| `encoding` | 0.198s (`Base58Tests.testReferenceCrossValidation`) |
| `tx` | 0.172s (`LegacyMessageConformanceTests.collectionSigningMatchesPinnedSolanaSignerSlotsAndEd25519Bytes`) |
| `accounts` | 1.243s (`SignerTest.argon2EncryptedFromPropertiesMissingPropertyFails`) |
| `pbkdf` | 1.218s (`PBKDFEncryptionTest.argon2RoundTrip`) |
| `vanity` | 0.544s (`KeyFileRoundTripTests.encryptedJsonFilesRecoverSigningKeys`) |
| `sysvar` | 0.066s (`SysvarTests.epochRewardsReadWithAddressCarriesItAndLengthIsTheWireSize`) |

In `accounts` and `pbkdf`, what remains above the plugin's 250 ms advisory is
memory-hard Argon2id at its default parameters: in `pbkdf` that is the subject of
the round trip, while the `accounts` missing-property loop still derives at the
default cost only because the minimum Argon2id parameters are package-private
constants of the pbkdf package (a small follow-up). Both run under the `argon2id`
resource lock.

## Plugin knobs and generated scaffolding — what this repo uses

- **`generateTestSupport`: closed, stays off.** The hand-rolled harnesses (the request
  tests' loopback `HttpServer` base, the transport and cancellation sockets, the
  websocket lifecycle threads and recording executors) are deterministic,
  mutation-tested and specific to what they drive; the generated `ConcurrencyHarness` /
  `Ports` / `LoopbackHttpServer` / `JulRecorder` set adds no capability sava lacks and
  migrating onto it would be churn without a defect behind it. Turn it on only when a
  new harness is needed, and then for that harness.

## Arcmutate incremental analysis — licensed 2026-08-03

A DIY changed-classes-only mode was
considered and declined: subsumed by history, and the savings did not survive
arithmetic (the coverage phase and JVM floor dominate every suite under ~30s).
