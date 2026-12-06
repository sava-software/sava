# sava — agent process contract

Short and always relevant. Reference material lives in separate docs, listed at the
bottom; read those only when a task actually needs them.

## Repo scope

Work in this repo is scoped to the three sava modules: **sava-core, sava-rpc, sava-vanity**.
`settings.gradle.kts` may composite the JSON parser source via
`includeBuild("../json-iterator")` during local development, which makes its sources and
gradle tasks reachable from here — but json-iterator is a separate project that owns its
own tests, PIT targets, and fuzz harnesses. When sava work surfaces a coverage gap or a
suspected bug in json-iterator, report it to the user; do not add tests, harness code, or
fixes in that repo from a sava task. The same applies to `../sava-build`, which owns the
convention plugins and `HARDENING.md`.

To build against an unpublished sava-build change, publish sava-build to its local test
repo and point this build at it — the property belongs in `~/.gradle/gradle.properties`
or on the CLI, never in `settings.gradle.kts`:

```sh
(cd ../sava-build; ./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository)
./gradlew check -PsavaBuildLocalRepo=../sava-build/build/sava-test-repo --dependency-verification lenient
```

While set, every `software.sava.build*` plugin id resolves to the `0.0.0-test` module
from that repo and the pinned versions are ignored (a warning is logged, with the age of
the last publish). The `0.0.0-test` artifacts are unsigned local build output, so strict
dependency verification refuses them; `--dependency-verification lenient` reports them
instead of failing. Pass it with the property and for nothing else (with the property in
`~/.gradle/gradle.properties`, on every command), never set
`org.gradle.dependency.verification` in a user-wide `gradle.properties`, and never commit
trust for `0.0.0-test` (`verificationPolicy` rejects a `component` pin of it). An `includeBuild`
of a sibling repository is verified under this policy too, its own build logic included, and
gets no trust of its own, since CI never resolves that graph; a refusal there is answered with
the same flag on that run, never with a rule. **The publish
is not automatic** — re-run it after every sava-build edit, or the build silently keeps the
previously published jar. When done, drop the
property and the flag and bump the pinned versions in `settings.gradle.kts` to the
released sava-build.

sava parses account and transaction data **client side**. Do not reach for the RPC
`jsonParsed` encoding to avoid writing a parser — it gives up the typed layouts this
library exists to provide, and only covers programs the node happens to know.
`RpcEncoding` has no `jsonParsed` constant on purpose. Generated serialization helpers
for specific programs live in the sibling `idl-clients` project; check there before
adding program-specific parsing here.

`soak/` is an operational tool, not a module: a standalone Gradle build (like `jmh/`) that
drives sava-rpc's HTTP and websocket clients against a local fault-injecting peer under JFR and
judges the run with `soak/soak.sh` (`soak/README.md` is the manual, `soak/DESIGN.md` the
contract). It is unpublished and outside the hardening gates — no PIT suite, no `check`
wiring — and its sources live under `soak/src-main` on purpose: **never create `soak/src/`**,
because the root build's module discovery would auto-include it and break the root build. What
a soak finds about sava is an observation to report and pin, never a fix made from a soak task;
`soak/build/` holds the run evidence and is ignored.

## Hardening work here is first-party and defensive

sava is a library its authors own and publish. The hardening work in this repo —
mutation testing, fuzz harnesses, crash triage, the analysis around them — targets
this library's own code, in its own repository, and produces tests and fixes.

The vocabulary overlaps with offensive tooling because the subject matter does:
sava parses transactions, account data, and RPC responses that arrive from
untrusted nodes and user input, so testing it means deliberately feeding its
parsers malformed and hostile input. A harness that hands `TransactionSkeleton`
garbage bytes, or one that drives websocket reassembly with adversarial framing,
exists to find defects in this library before a bad peer does.

State that purpose plainly at the top of a harness or a finding write-up, and do
**not** euphemize to compensate: name the function, quote the error string, say
what the bug class is. Accurate description is the goal — vagueness is what makes
defensive work read as evasive, and a reader who cannot tell what the code does is
the actual failure.

## This is a published library

Consumers depend on current behaviour, including behaviour that looks like a defect.
When you find one:

- **Pin it with a test, document it at the declaration, and report it — do not
  change it.** Several surprising behaviours are load-bearing and deliberate; see
  `CONVENTIONS.md`.
- Additive fixes (a new overload, a clamp on an unvalidated input) are fine.
  Changing what an existing signature returns is not, without the user's say-so.
- Deprecate with `@Deprecated(forRemoval = true)` and a javadoc `@deprecated` that
  says what changed and how to keep the old behaviour.

## Quality gate & mutation ratchet

The block below is the agent-instructions template generated by sava-build,
reproduced verbatim. Do not edit it by hand and do not paraphrase it here: print the
installed plugin's copy with `./gradlew :sava-core:hardeningAgentTemplate` and paste
that. Nothing in the build checks the copy (see "Keeping this file honest"), so the
paste is a step of every plugin bump. `hardeningHelp` is the authority on task names,
flags and options for the installed version — this file deliberately keeps **no**
independently maintained copy of plugin task semantics, because a stale local
paraphrase is worse than a lookup.

Everything sava-specific — which suites exist, what has been measured here, which
mutants are accepted and why — lives under "sava-specific hardening facts" after the
template, and in the documents that section points to.

<!-- hardening-template block:start -->
- Work with the module's `test` task; a push needs `check`. Unless it bumps sava-build
  (next bullet) it owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and an
  already-red suite does not hold it. No suite is owed per commit, amend or review round.
- No CI workflow runs a mutation suite, even to report. The suites are a gate twice, both
  local. At a release: `hardeningCertify` (or `:hardeningCertifyAll`), which must pass
  first unless this repo's notes say only its owner consumes its releases; the owner may
  then release first, and a failure gets a patch release. And every `pitest<Suite>` once
  with `-PnoMutationHistory` before the push of a sava-build bump, unless the reachability
  rule in sava-build's HARDENING.md (Lifecycle) says the bump owes none; a suite that run
  finds red is fixed before the push, whichever change left it red. A change a gate forced
  goes back through review as a delta and owes the gate again for the suites it can reach.
- `pitest<Suite>Verify` answers one way: it keeps its report while only recompiled Java
  sources changed and every recompiled class is byte-identical, which proves that suite is
  owed nothing; a refusal names its cause and proves nothing by itself.
- A scoped mutation run, `pitest<Suite> -PmutateOnly=<class-globs> -PnoMutationHistory`
  over the classes being worked on, is a tool for writing tests: read it for what that
  suite's tests miss in the code just written or fixed. It is expected after writing or
  rewriting logic whose wrong answer is silent, and after a bug fix to see what they miss
  in the fix; elsewhere it is optional. It never holds a push. Before any record decision,
  re-run unscoped with `-PnoMutationHistory`: scoped and `[history]` reports support none.
- An unkilled mutant has three outcomes: kill it with a test that asserts the
  property it breaks, refactor it out of existence, or accept it with a written
  reason in `config/pitest/README.md` and a family label on the row. Refreshes seed
  rows `# untriaged`; triage replaces that label. Never accept a `NO_COVERAGE`
  mutant as equivalent; it is an untested line. A scoped run lists accepted mutants too.
- A mutant is a question, not a specification. State the intended property and an
  oracle independent of the implementation before writing the killing test. If they
  contradict current behaviour, prove the bug with a failing regression test first,
  then fix production; never lock a bug in with a passing assertion.
- Write records only through the installed writer tasks: `BaselineUnion` adds reviewed
  rows, `BaselineRetag` refreshes `# line` metadata, `BaselinePrune` deletes only after
  two matching fresh history-free previews, `BaselineUpdate` is for a first seed or a
  reviewed complete rewrite, and `pitest<Suite>BaselineRebase` follows a PIT,
  PIT-plugin/tool-artifact, ArcMutate-base, or certificate change. Never hand-edit
  baseline rows or provenance stamps.
- Baseline keys are line-less (`class,method,mutator,STATUS`); `# line` tags are review
  metadata that belong to their row: a hand edit is a hand-edited row. Identical rows are
  sibling mutants and the comparison is a multiset: never hand-dedupe.
- `config/pitest/README.md` holds the arguments in force, each updated in place and
  never appended to as a pass report: a family's members, reason, oracle and the
  condition that invalidates it; an audited timeout's cause. The totals the build prints
  are not restated there; the measurements it cannot reconstruct are kept.
- A new `TIMED_OUT` mutant is a reviewer stop, never detection. Record it in
  `config/pitest/<suite>-timeouts.csv` with a cause and argue it in the README; only
  `cause:liveness` certifies. A member whose coordinate has left the population is
  removed by hand after one fresh history-free run with valid committed provenance
  omits it; while provenance is invalid, repair or rebase it first.
- Tests are deterministic: fixed seeds, no sleeps, a clock with a non-zero origin,
  stubs that return distinguishable non-default values, and the subject built inside
  the test body. Exclusions must cover the test source set, not a naming convention.
- Git-ignored scratch sources (`Integ.java` drivers) never sit in a hardened project's
  `main` or `test` source set; keep them in a git-ignored `scratch` source set instead.
- Verify by the absence of failures: trust the exit code and the `.running` sentinel,
  not a summary. `MINION_DIED` and `RUN_ERROR` are not results: re-run once, unless the
  plugin says it did. A suite that got faster without getting narrower is a bug report.
- Fuzz findings become a committed seed input and a named regression test. Run
  `fuzzAll` locally with an explicit `-PmaxFuzzTime` and `-PmaxParallelFuzzTargets`
  before a release. Where one thing has two representations, fuzz the differential.
- `./gradlew :module:hardeningHelp` lists the installed tasks and options and locates
  sava-build's HARDENING.md, which argues every rule above and lists what a release owes.
<!-- hardening-template block:end -->

### sava-specific hardening facts

Local ownership, measurements, acceptance reasons and provenance — the only hardening
content this file is supposed to carry beyond the template above.

**Suites.** sava-core: `pitestBorsh`, `pitestEd25519`, `pitestEncoding`, `pitestTx`
(`tx` + `accounts/lookup`), `pitestToken2022`, `pitestMeta`, `pitestDecimal`
(`core/util`), `pitestCrypto`, `pitestVanity`, `pitestAccounts`, `pitestSysvar`,
`pitestPbkdf`, `pitestPrimitives` (`rpc` + `programs` + `serial` + `zk`). sava-rpc:
`pitestResponses`, `pitestClient`, `pitestWs`, `pitestEncoding`
(`json` + `json/http/request`). This list is checked by `:sava-core:docsInSync` and
`:sava-rpc:docsInSync` (both wired into `check`), so a registered suite missing here
fails the build. Per-suite scope decisions, deviations and the full per-package history
are in `HARDENING_NOTES.md`; every accepted mutant's written reason is in the owning
module's `config/pitest/README.md`.

**Whole-population ownership, closed 2026-08-04.** `mutationOwnershipAudit` reported 56
production classes owned by no suite (45 in sava-core, 11 in sava-rpc). All 56 were closed
by *targeting* them, not by declining them: the five suites above were added and
`pitestVanity` was widened from its `Subsequence*` allowlist to the whole package. The
audit now reports **0 explicitly declined** in both modules, so this repo carries no
`declineExclusionAudit` record at all, and the honest reading of a green certification is
that every compiled production class sits in some suite's target universe.

**Where the gate runs.** CI runs only `check` — serialized PIT is too slow for hosted
runners — so `hardeningCertify`, `verificationKeyStatus` from the root (it asks the key
servers and gradle/gradle's policy, so it sits outside `check`), the module-directive scope
check and an explicit local `fuzzAll` campaign are owned by the local release checklist,
not by CI.

The scope check fails on a `requires` that should be `requires transitive` and on one
nothing uses. It left `check` with sava-build 21.8.8, which stopped shipping the
dependency-analysis plugin: `settings.gradle.kts` declares the plugin on demand, under
`-PdependencyAudit`, so that a release build never loads it, and no CI job passes the
property. Run it before a release pull request is merged; nothing else in this repository
runs it:

```sh
./gradlew -PdependencyAudit checkModuleDirectivesScope
```

Give the fuzz campaign **both** bounds, and record them with the result:

```sh
./gradlew :sava-core:fuzzAll :sava-rpc:fuzzAll -PmaxFuzzTime=<seconds> -PmaxParallelFuzzTargets=<count>
```

`-PmaxFuzzTime` bounds each target's depth; `-PmaxParallelFuzzTargets` bounds how many run
at once, which matters here because every registered target at full width is what turns
this machine over, and anything else running on it then runs under that load. Pick a width
deliberately rather than inheriting the default. The `fuzz.yml` workflow is manual-dispatch
only; its scheduled trigger was removed deliberately, and it is exploration, never release
evidence.

**ArcMutate licence.** The repo-root `arcmutate-licence.txt` is a signed `OSSS`
certificate scoped to `software.sava.*`, expiring 15/08/2027; it is committed on purpose
(with a `.gitignore` allow-rule) because it is a certificate, not a secret, and carries
no subscription URL. It selects the PIT **toolchain**, and therefore the mutant
population: measured 2026-08-04 on the source of that date, `pitestWs` generated **605
mutants unlicensed and 573 licensed**. Freshness controls do not change that — ordinary,
`-PnoMutationHistory` and `hardeningCertify` runs all report the licensed count, because
they disable reuse only and keep `com.arcmutate:base` on the tool classpath. The absolute
numbers move with the source (the licensed `pitestWs` population measured 580 after the
2026-08-08 websocket liveness work and 1,527 at the 2026-11-10 sava-build 21.8.7 adoption),
so read the current count from the suite's own output, not from this file. The unlicensed
count has not been re-measured since 2026-08-04, so treat the 605/573 pair as a ratio
observed once rather than a current figure.
Consequences recorded in `HARDENING_NOTES.md`: sava's baselines were all first written
unlicensed, so a handful of accepted rows had no licensed counterpart and were reported
unmatched on every run. On 2026-10-07 the owner settled that **the licensed toolchain is
the population of record**: a row the licensed engine never generates is an unmatched row
like any other and leaves through the prune writer, and the stock engine's population is
not consulted. The rows retired under that rule are listed under History in
`sava-rpc/config/pitest/README.md` (2026-10-07) and `sava-core/config/pitest/README.md`
(decimal's pair, 2026-11-20).

**Baseline schema.** Accepted records carry the schema-1 marker, stamped by
`migrateMutationBaselines` once all three pins had moved together; `downgradeMutationBaselines`
is the rollback half. The round trip was exercised on 2026-08-04: migration added only the
marker (0 rows canonicalized), a second migration was a byte-for-byte fixed point, and
downgrade restored every file exactly. Timeout audit sets stay unversioned by design and
were byte-identical through all of it.

**Record provenance.** Each accepted record is paired with a plain `<suite>-pitest-version`
stamp and a `<suite>-pitest-toolchain.tsv` sidecar binding PIT, the JUnit plugin, the
ordered tool artifacts, the ArcMutate base, and the selected certificate's identity and
expiry. **Never edit either file by hand** — that is not style advice: hand-writing a stamp
without its sidecar produces a *torn* pair, which fails closed on every reading path with
"exactly one of … exists". Both absent is the announced legacy state; anything else is a
refusal. `pitest<Suite>BaselineRebase` is the only path that writes them, and the only
sanctioned way to adopt a PIT, tool-artifact, ArcMutate-base or certificate change: it runs
fresh and history-free, keeps every existing row, seeds genuinely new ones `# untriaged`,
and stamps provenance only after the observation succeeds. All 17 suites were rebased on
2026-08-04 and each reported *retained all N accepted row(s); the current population added
nothing*, so certification now records zero legacy-unbound suites. `BaselineUpdate` is an
ordinary report rewrite, not a toolchain operation.

**Family labels after a retag.** A family label is triage metadata and the one baseline
component no writer owns. `BaselineRetag` pairs same-key sibling rows by line distance and
says so in its notice; it cannot know which physical mutant a label described. When its
pairing rotates labels between same-key rows, the owner corrects the labels by hand and
names the key and both lines in the commit message; row keys, `# line` tags and provenance
stamps are still never hand-edited. The 2026-10-07 rotations and 48dd43c9 are the
precedents.

**Ruled out here, with the measurement.** `EXPERIMENTAL_BIG_INTEGER` fired zero times in
every candidate suite (this code constructs and compares Big values but does no Big
arithmetic) and is left off; `EXPERIMENTAL_NAKED_RECEIVER` is enabled on exactly the
suites whose trial saw it fire, and on no other. Both trial tables are in
`HARDENING_NOTES.md`, which is also
where the JUnit-6 `@Execution`/`@TestInstance` inheritance question and the
`module-info`-services question are settled — no sava module declares or consumes a
service today. What keeps `decimal` short of 100% is its documented allocation-routing
equivalents, whose "fix" was tried and reverted, not a gap.

**Published-API rule beats the ratchet — and "shrink the API" is the owner's call, not
the ratchet's.** "Refactor it out of existence" is a legal outcome for a *new* mutant,
never a licence to edit published API to retire one. `SolanaRpcWebsocket.Builder.clock`
is the worked example: its two default methods shipped in **25.8.2**, the getter's
`NullReturnVals` mutant read `NO_COVERAGE`, and making them abstract to delete it would
break every external `Builder` at recompile (and defer an `AbstractMethodError` for one
already compiled) in a repo whose release config is `always-bump-patch`. That change was
made, then reverted, and the mutant killed from the outside instead — before the owner
settled it differently: **the clock was never public API material.** It is a test seam,
and on 2026-08-04 it moved to the package-private `SolanaRpcWebsocketBuilder` beside
`executorService` and `scheduler`, which were already impl-only for the same reason.
Every caller was a package-private test.

Two rules survive that. First, when the ratchet and "This is a published library" pull
in opposite directions, the published-library rule wins — the ratchet never gets to
motivate an API edit. Second, *narrowing* published surface is still a real break and
still needs the owner to say so; the fact that the right answer here happened to shrink
the interface does not make it a decision an agent gets to take on mutation evidence.

**How that squares with contract-first triage.** The template's "a mutant is a question"
bullet says never to add a passing assertion that merely locks in a bug — and this repo's
published-library rule says to pin surprising behaviour with a test and report it. They
agree on the analysis and differ only on who acts: state the property and its independent
oracle either way, and when the oracle contradicts the code, *say so in the test* rather
than dressing the current behaviour up as intended. The byte-array ownership review is
now settled by the owner: `createDiscriminator(byte[])` and `PublicKey.createPubKey(byte[])`
retain the input; callers that will reuse or mutate it must pass a defensive copy.
The ranged discriminator factories still copy. `DiscriminatorTests` pins those ownership
boundaries, and `PublicKeyTest` records the stale-cache consequence of mutating borrowed
key bytes. These are documented contracts, not pending owner fixes.

## Verifying your own work

The failure modes here are ones that look like success:

- **Count failures, not passes.** `grep -c PASSED` happily reports 26 while a 27th
  test fails next to it. Check for ` FAILED` explicitly.
- **A green `clean build` can mean nothing ran** — the build cache short-circuits it
  to ~1s. If the timing looks too good, re-run with `--rerun-tasks` and confirm the
  test count.
- **Read the API before asserting against it.** Most wrong assertions in practice
  are a guessed accessor or overload; the record header or interface block answers
  it in one read. `CONVENTIONS.md` lists the ones that have already caught people.
- When a test you believe in will not go green, **suspect the code before you soften
  the assertion**. Every defect found in this repo's hardening passes surfaced that
  way, not from a mutant kill.
- **No failure is "unexplained" until the daemon log says so.** `~/.gradle/daemon/
  <version>/daemon-<pid>.out.log` keeps a failed build's full output even when the
  shell discarded it. One-shot `MINION_DIED` / worker-`EOFException` failures are
  transient — re-run once, unless the plugin says it already did; both diagnoses are in
  the shared casebook. On macOS the plugin repeats one shape of minion death itself, once,
  and says so; sava-build's `HARDENING.md` ("On macOS the plugin repeats one shape, once")
  says which, and that a repeat that failed too means reading both attempts' logs first.
- **A per-mutant `RUN_ERROR` is the same shape, and the plugin refuses the whole
  report rather than certify around it.** **Before re-running, copy the attempt's
  `pitest.stderr.log` (it sits beside the report) and write the coordinates down** — a
  re-run replaces both. Read the log before the coordinate: where it says `Minion did not
  start or died during analysis`, the row may name a mutant whose tests never ran, so the
  coordinate says where PIT stood, not what failed. The comparison you need later is
  whether the *same* coordinate errors again. Re-run once, history-free, without waiting
  for a quiet machine, unless the refusal says the run was already the plugin's own
  repeat; then read both attempts' logs (the first under
  `build/reports/pitest-rerun/<suite>/`) before any retry. Worked example,
  2026-08-04: certification failed on `pitestWsVerify` with `RUN_ERROR x2` at
  `SubConfirmation$Builder.create` and `SubConfirmation.parse`, both
  `NullReturnValsMutator`. Here the quiet re-run scored both `KILLED` with zero
  `RUN_ERROR`s — an observation consistent with transient aggregate contention, not
  proof that load was the cause. Recurrence at a coordinate localizes a repeatable
  observation without naming its cause either: were they to repeat, the next step is
  the scoped/isolated comparison in sava-build's `HARDENING.md` ("Invalid execution
  outcomes are not mutation results"), not a verdict.

## Keeping this file honest

The mutation suite list above is checked by the build: `:sava-core:docsInSync` and
`:sava-rpc:docsInSync` fail when a registered suite is not named here, and both are
wired into `check` (so CI enforces them) as well as `qualityGate`. The task is
defined once by the `sava.docs-in-sync` convention plugin in `gradle/plugins`
(repo-local plugins, included from `settings.gradle.kts`). Prefer that pattern
over prose reminders for anything else derivable from the build.

The quality-gate block is not checked from the other direction any more. sava-build
21.5.37 dropped the `agentsTemplateInSync` gate from `check`, deleted
`hardeningAgentTemplateDiff`, and made the `hardening-template` digest marker inert, so
this file carries no marker. The block is still the installed plugin's printed
template, re-taken by hand: when `./gradlew -q :sava-core:hardeningAgentTemplate` prints
something other than the block above, replace the block with what it prints and
**act on** each changed bullet — a new template requirement may mean new code, not
just new prose. Print the template the *installed* plugin carries rather than
copying a possibly newer block out of sava-build's moving `main`.

**This repo pins a published sava-build release.** The three pins — both ids in the root
`settings.gradle.kts` and the one in `jmh/build.gradle.kts` — read `21.8.12`, adopted on
2026-12-06; `HARDENING_NOTES.md` records the resolved jar's SHA-256 and attestation. **The
pins must move together**; a settings-only bump has silently missed the jmh pin more than
once. `jmh/build.gradle.kts` also declares the JMH Gradle plugin,
`id("me.champeau.jmh") ... apply false`, which is not a sava-build pin: it is held at
`jmh-gradle-plugin`'s version in sava-build's `gradle/libs.versions.toml` at the adopted
tag, and when that version moves, the declaration and the plugin's policy pins (jar,
module metadata, marker POM, sources jar) move with it. The root `settings.gradle.kts`
holds a second declaration that is not a sava-build pin, the dependency-analysis plugin,
loaded only under `-PdependencyAudit`. It names no version: since 21.8.11 sava-build's
published module constrains the plugin, so its version moves with the pins, and the policy
takes a newer chain in the adoption commit, from a run with the property set, the only kind
that resolves it. This combination resolves from the ordinary published repository;
`-PsavaBuildLocalRepo` is needed only while evaluating an unpublished candidate. The
sequence for the next bump is: move all three pins, run
`:sava-core:savaBuildIdentity` and confirm the resolved coordinates and SHA-256, run
`:sava-core:hardeningAgentTemplate`, and replace the block above if it changed. A bump
that changes the plugin's dependencies or its tool versions (PIT, ArcMutate, Jazzer) also
needs the dependency verification policy updated: re-run the root build with
`resolveVerificationTools`, the root audit run, and the `-p jmh` and `-p soak` builds, as
`gradle/verification/README.md` shows; a bump that changes anything a suite's
`<suite>-pitest-toolchain.tsv` binds (PIT, its JUnit plugin, the ordered tool artifacts,
ArcMutate base, the selected certificate's identity and expiry) also owes each suite with
a committed record a history-free review run and its `pitest<Suite>BaselineRebase`, as
"Record provenance" above says. CI runs only the root `check`.

Machine-specific context (local clone paths, environment notes) belongs in
`AGENTS.local.md`, which is git-ignored. Keep this file portable.

## Where the detail lives

- **`CONVENTIONS.md`** — API behaviours that are not guessable from a signature: how
  absence is represented (five different ways), unsigned/sentinel handling, argument
  order traps, wire-field vs accessor renames, and the existing test harnesses.
- **`HARDENING_NOTES.md`** — per-suite scope decisions, deliberate exceptions, and
  the per-package hardening history.
- **`AGAVE_SYNC.md`** — the Agave sync map: reference repositories, per-surface
  canonical sources, Alpenglow, known gaps, last-verified sync points, and the sync
  task checklist.
- **sava-build's `HARDENING.md`** — the full mutation-testing and fuzzing policy this
  contract summarises; its `HARDENING_CASEBOOK.md` holds the observed incidents
  behind each rule — read an entry before arguing with its rule.
- **`<module>/config/pitest/README.md`** — the accepted-mutant baselines and the
  written reason for every one of them.
- **`gradle/verification/README.md`** — the dependency verification policy every build
  shares: what it trusts and why, and how to update it after a dependency, plugin, tool
  or wrapper change.
