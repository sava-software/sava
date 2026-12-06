# Per-suite hardening notes

Scope decisions and deliberate exceptions for the mutation suites. The process
contract is in `AGENTS.md`; the policy behind it is sava-build's `HARDENING.md`.
This file is for "why is this suite shaped the way it is" — read it when
touching a suite's registration, not on every task.

Suites target by package wildcard with explicit exclusions, never an allowlist,
so a new class in a covered package is mutated by default. Packages without a
suite are deliberate scope decisions rather than omissions.

## Released sava-build 21.8.12 — 2026-12-06

All three plugin pins advance from 21.8.11 to the published `software.sava:sava-build:21.8.12`.
`:sava-core:savaBuildIdentity` reported that coordinate, `local override: inactive`, and loaded
JAR SHA-256 `3624d7aca27b987f7661103324667717b90f13918c06e71e47df1ed69e9baf69`.
`gh attestation verify`, with `--signer-workflow` and `--source-ref refs/tags/21.8.12`, verified
SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at the tag's commit,
`c3677271d0c9fbbc4bdb246f397dffcfb2fb9f27`, for the jar. The adoption's commit message holds
the rest.

## Released sava-build 21.8.11 — 2026-12-03

All three plugin pins advance from 21.8.10 to the published `software.sava:sava-build:21.8.11`.
`:sava-core:savaBuildIdentity` reported that coordinate, `local override: inactive`, and loaded
JAR SHA-256 `ea0f77d80a2fa64493bb5ef1c0e17d0826c56a35ae076fb02a58e1fd531b0116`.
`gh attestation verify`, with `--signer-workflow` and `--source-ref refs/tags/21.8.11`, verified
SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at the tag's commit,
`3af5063fa73e53a0c522f91d37a117ebc2434cd7`, for the jar and its sources jar.

sava-build's published module now constrains the dependency-analysis plugin, so
`settings.gradle.kts` declares it without a version. With `:3.20.4` left on the line the
constraint's 3.21.0 loads anyway and nothing says so (a trial against the unreleased build,
2026-12-02).

The agent block in `AGENTS.md` is the one the installed plugin prints. It ends the mutation
gate before every push, so the copies of that gate in `AGAVE_SYNC.md` and `soak/README.md`
are removed. The new block asks nothing else of this repository: no CI workflow here runs a
mutation suite, and no note says that only the owner consumes sava's releases, so a release
waits for `hardeningCertify`.

No mutation suite ran for this bump. That is a reading of the block's upgrade rule and of
HARDENING.md's Lifecycle section at the tag, not a measurement. The compare lists 20 files
(`gh api 'repos/sava-software/sava-build/compare/21.8.10...21.8.11' --jq '.files[].filename'`),
eight of them sava-build's own tests. The three under `src/main` change printed text only: one
item of the `hardeningInit` checklist, `hardeningHelp`, and the sentence a Verify prints when
it cannot keep its report. `build.gradle.kts` and `gradle/libs.versions.toml` add the
constraint and move its version, which only an invocation with `-PdependencyAudit` resolves,
and no mutation run here passes it. The wrapper properties are sava-build's own build, and
the rest are documents, the release manifest and a CI workflow. No tool version moved, so no
suite's toolchain record changes and no `BaselineRebase` follows.

Strict throughout, with no lenient flag and no local repo. Root `check
resolveVerificationTools` without the configuration cache and with `--rerun-tasks`: 2,405
tests, 2,403 passed and two environment-gated ones skipped; `:verificationPolicy` and both
`docsInSync` tasks passed. From an empty Gradle home: the same two tasks, `-p jmh check
jmhJar`, `-p soak classes jar soakModulePath` and the audit run, with no refusal. Against the
21.8.9 adoption's cold run the audit alone resolves the same modules, but for the plugin at
3.21.0 and `com.autonomousapps:antlr` at 4.13.2.3, so the policy, the keyring and the
version-scoped list are unchanged. Not run: a write run, `verificationKeyStatus`,
certification and fuzzing. The logs are under
`~/hardening-evidence/sava/2026-12-03/adopt-21.8.11/`.

## Released sava-build 21.8.10 — 2026-11-28

All three plugin pins advance from 21.8.9 to the published `software.sava:sava-build:21.8.10`.
`:sava-core:savaBuildIdentity` reported that coordinate, `local override: inactive`, and loaded
JAR SHA-256 `d95de76a5738b8ce8cdd944d467be423d40c7ecfc2ead388afed20f8382a18fa`.
`gh attestation verify`, with `--signer-workflow` and `--source-ref refs/tags/21.8.10`, verified
SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at the tag's commit,
`9dd2be464196ab1cbdb2ee209ebd26e43a4d5629`, for the jar and its sources jar.

The compare lists 14 files
(`gh api 'repos/sava-software/sava-build/compare/21.8.9...21.8.10' --jq '.files[].filename'`),
seven of them sava-build's own tests and their fixture policy. The others: the release
manifest, `CHANGELOG.md`, `HARDENING.md`, `README.md`, `gradle/libs.versions.toml`
(`google-cloud-kms` and nothing else) and two scripts under `src/main`. One is the gcp-kms
module plugin, which nothing here applies. The other is `software.sava.build.check.dependencies`,
where `check` no longer realizes every task to find the scope check (`f503b19`). No tool version
moved, so no suite's toolchain record changes and no `BaselineRebase` follows. The installed
`hardeningAgentTemplate` prints a block byte-identical to the one in `AGENTS.md`.

HARDENING.md at the tag says the release that stops that realization owes the mutation suites
again. The root `qualityGate` ran all 17 on this commit, history-free. Sixteen passed.
`pitestAccountsVerify` refused seven unkilled mutants its record does not hold, all in `Signer`:
six `finally` wipes and the self-check in `createKeyPairBytesFromPrivateKey`. They come from
the key-handling change of the same day, `f9fd15e0`, whose message says that this record is
not current. No suite reported a `RUN_ERROR`. Under each pin, `./gradlew check
:sava-core:dependencies :sava-rpc:dependencies :sava-vanity:dependencies` also prints the same
three reports, line for line, the `pitest` and `jazzer` configurations of sava-core and
sava-rpc and the test runtime class paths among them. The one difference is that the three
`latestVersionsClasspath` configurations of 21.8.9 are gone.

Strict throughout, with no lenient flag and no local repo: root `check
resolveVerificationTools` without the configuration cache and with `--rerun-tasks`
(2,404 tests, 2,402 passed and two environment-gated ones skipped; `:verificationPolicy` and
both `docsInSync` tasks passed), the audit run, `-p jmh jmhJar` and `-p soak classes jar
soakModulePath`. The policy, the keyring and the version-scoped list are unchanged. Not run: a
write run, a cold run, `verificationKeyStatus`, certification and fuzzing. The logs are under
`~/hardening-evidence/sava/2026-11-28/adopt-21.8.10/`.

## Released sava-build 21.8.9 — 2026-11-20

All three plugin pins advance from 21.8.8 to the published `software.sava:sava-build:21.8.9`.
`:sava-core:savaBuildIdentity` reported that coordinate, `local override: inactive`, and loaded
JAR SHA-256 `073351e73103a46bcfddf3247efdb53681c880b325271d64c6a64fd73e6d6095`, the hash
json-iterator's adoption of the same release recorded. `gh attestation verify`, with
`--signer-workflow` and `--source-ref refs/tags/21.8.9`, verified SLSA v1 provenance from
`.github/workflows/gradle_plugin_publish.yml` at source commit
`66ab9d1b033b9c6b9e58370fb1c6ab264fd648ac` for the jar and its sources jar, the two the build
resolved.

What 21.8.9 changes for this repository is how a PIT attempt that lost its minion ends, and
one version in the dependency analysis's chain.

- **The PIT task.** On macOS the same task can now run a full-scope `pitest<Suite>` attempt
  once more when PIT's log shows nothing but minions that ended before PIT heard from them
  (`851c042`). The shape it repeats is narrow, read from exact lines of PIT's log in each
  phase, and some runs are never repeated, those at PIT's quiet verbosities and scoped runs
  among them. So a full-scope run with a `RUN_ERROR` can still end after its first attempt,
  and is then re-run by hand as `AGENTS.md` says. The exact criteria are HARDENING.md's "On
  macOS the plugin repeats one shape, once" and `EarlyMinionDeath.kt`, both at the tag, and
  this entry does not restate them. When the task does repeat, the first attempt's logs and
  report move to `build/reports/pitest-rerun/<suite>/` as diagnostics, and a refusal of the
  repeat says that it was the repeat. A `RUN_ERROR` refusal no longer
  asks for a quiet machine, and names the attempt's `pitest.stderr.log`, whose `Minion did
  not start or died during analysis` line marks a row that may name a mutant whose tests
  never ran (`91ec659`). The installed `hardeningAgentTemplate` changed one bullet accordingly
  ("re-run once, unless the plugin says it did"). `AGENTS.md` takes the printed block and
  brings its own guidance in line with the casebook entry behind these commits ("The minion
  PIT never heard from": load explained nothing, read PIT's log before the coordinate, a
  quiet machine was never the condition). Under "Verifying your own work" the `RUN_ERROR`
  bullet copies `pitest.stderr.log` with the coordinates and reads it first, re-runs once
  without a quiet machine unless the refusal says the run was the plugin's repeat, and then
  reads both attempts' logs; the `MINION_DIED` bullet points at HARDENING.md for the macOS
  repeat instead of restating it. The fuzz-bounds paragraph no longer calls `RUN_ERROR` the
  load-sensitive failure. The 2026-08-04 worked example keeps its quiet re-run, which is
  what happened then.
- **The dependency analysis.** sava-build's catalog moves
  `dependency-analysis-gradle-plugin` from 3.19.2 to 3.20.4, and the on-demand declaration in
  `settings.gradle.kts` follows it. 3.20.4 brings `com.squareup:kotlinpoet` and
  `kotlinpoet-jvm` 2.1.0 into the chain. A strict audit run before the policy edit refused
  exactly three artifacts, `kotlinpoet-2.1.0.module`, `kotlinpoet-jvm-2.1.0.jar` and
  `kotlinpoet-jvm-2.1.0.module`, each "signed with key
  DBD744ACE7ADE6AA50DD591F66B50994442D2D40 but this key is not in your trusted key list":
  the Square key the policy already trusts for `com.squareup.moshi`, whose block the keyring
  already holds, current on both key servers. Its rule widens to those two modules, the
  narrowest rule that admits what the audit resolves and the shape of sava-build's own
  fixture policy at the tag; no key, list line or pin was added. The `org.apache.groovy`
  rule stays group-wide: sava-build's README narrows it to `groovy-bom` only where no build
  compiles against the Gradle API, and `gradle/plugins` does. The controls of 21.8.8 hold
  under 3.20.4: `requires transitive software.sava.core` in sava-rpc weakened to `requires`
  failed `:sava-rpc:checkModuleDirectivesScope`, naming both directives, and with sava-rpc's
  `withPlugin` block removed the audit's dry-run graph gained `compileScratchJava` and the
  scratch analysis tasks, none of which it lists with the block in place.

The mutation suites are owed once, at this range's gate, and no `BaselineRebase` is.
HARDENING.md's upgrade rule, which 21.8.9 restates by hunk (`3aaf152`), reads the compare's
file list with the patch of every build file and of every file under `src/main/`
(`gh api 'repos/sava-software/sava-build/compare/21.8.8...21.8.9' --jq '.files[].filename'`).
The list is 21 files, 6 of them under `src/test`. Outside the tests: two workflows, the
release manifest, `CHANGELOG.md`, `HARDENING.md`, `HARDENING_CASEBOOK.md`, `README.md`,
`build.gradle.kts` (Bouncy Castle 1.86 to 1.87 for sava-build's own tests),
`gradle/libs.versions.toml` (the dependency-analysis version and nothing else: PIT 1.30.2,
the PIT JUnit plugin 1.2.3, ArcMutate base 1.7.3 and Jazzer 0.30.0 stand),
`settings.gradle.kts` (sava-build's own repositories, Central first), and five files under
`src/main`: the hardening script, `Mutant.kt`, `PitestExecTask.kt`, and the new
`AutomaticRerun.kt` and `EarlyMinionDeath.kt`. Many of the script's and `Mutant.kt`'s hunks
reach only messages, but `PitestExecTask.kt` now classifies a finished attempt and can start
a second PIT process, with the history file as the first attempt found it, and the script
turns that on for every ratcheted suite on macOS (`rerunEarlyMinionDeath`,
`firstAttemptDirectory`). That is the PIT task itself, which the exemption for message text
does not reach. No tool version moved, so no suite's toolchain record changes and no rebase
follows. The gate is the root `qualityGate`, run after review and before the push; its logs
are in the evidence directory below.

Proofs, strict throughout, with no lenient flag and no local repo, and with
`dependencyAudit` set nowhere but on the audit runs' command lines. Root `check` with
`resolveVerificationTools`, without the configuration or build cache and with every task
re-executed: 2,350 tests, 2,348 passed and two environment-gated ones skipped (sava-core 930,
sava-rpc 1,359 with the two skips, sava-vanity 61), `:verificationPolicy` and both
`docsInSync` tasks passed, and both hardened projects resolved their PIT and Jazzer
artifacts. The audit run passed in sava-core, sava-rpc, sava-vanity and sava-examples with
no scratch task in its graph; `-p jmh check jmhJar` and `-p soak classes jar soakModulePath`
passed. Write runs from the root without and with `-PdependencyAudit`, from `-p jmh` and from
`-p soak` changed neither the policy nor the keyring (each standalone build's keyring link
re-created afterwards). One earlier root write run drafted SHA-256 entries without a reason
for ten metadata files of signed modules (eight BOMs, the `ow2` 1.5.1 parent and
json-iterator 25.3.2's module), each under a key rule the policy already has. Nine of them
the cold root run below resolved and verified without a pin; the tenth, `jetty-bom` 12.1.15,
is in no cold run's inventory (they resolve 12.1.14), and an entry no strict run reaches
would be stale anyway. A direct check then verified all ten, `jetty-bom` 12.1.15 among them:
for each, the cached file whose SHA-256 equals the drafted value, its `.asc` and the
committed keyring, read by the Bouncy Castle that Gradle 9.9.1 ships, with a policy rule
covering the signing key (`kotlin-bom`'s is a subkey the policy names); the same verifier
refuses the file with one byte appended
(`~/hardening-evidence/sava/2026-11-20/loose-ends/verify-drafted/`). The same write run
drafted nothing in six later runs: again here, here with `--rerun-tasks`, at `origin/main`
with and without `--rerun-tasks`, and at `origin/main` with only the pins moved and with the
pins and the policy edit. The entries
were dropped; the diff and a record of each write run's tree (`write-runs.txt`) are kept
with the evidence. The cause was traced the same day (evidence in
`~/hardening-evidence/sava/2026-11-20/loose-ends/`). `check` at 21.8.8 and 21.8.9 realizes
`recommendModuleVersions`, whose classpath asks for every module's newest release, and only
a write run resolves it. That run was therefore the first to parse `aircompressor-v3` 3.16
and its parent `airbase` 424, which import BOMs already in the metadata cache. By Gradle
9.9.1's source, the writer then receives each such BOM file under two artifact-id types that
never compare equal, loses its signature entry and writes the checksum with no reason;
json-iterator's module most likely took the same path through the GitHub Packages
repositories, which parsed it fresh. A replay of the day's run sequence at `origin/main`
from an empty Gradle home drafted nine of the ten at its first write run, all but
`jetty-bom`, and none at a second; `aircompressor-v3` 3.16 and `airbase` 424 entered that
home only during the first write run. The same replay in the warm home drafted nothing, the
newest releases being cached by then. The module-directive controls run before it (the
weakened `requires` and the removed `withPlugin` block, which recompiled sava-rpc) have no
part in that mechanism. A standalone reproducer with nothing of sava in it (a loopback
repository, a signed BOM imported by two modules: a strict build of the first, then a write
run of both) drafts the same reason-less line for the BOM's POM, once; an upstream issue is
drafted with it (`gradle-issue-repro/` in the same evidence directory).
`gradle/verification/README.md` (step 3) now says how to recognise such a line. From an
empty `GRADLE_USER_HOME` holding
only the `org.gradle.java.*` lines, credentials in `ORG_GRADLE_PROJECT_*` variables: root
`check resolveVerificationTools` (Gradle distribution fetched), `-p jmh check jmhJar`, `-p soak
classes jar soakModulePath` and the audit run all passed, a 728 MiB home. The audit run
resolved 33 module versions the three others had not; mapped against the policy, the rules
it alone meets are the nine of 21.8.8 (the exact-version `guava-parent` 26.0-android and
`oss-parent` 9 among them, still met) and the Square key's two new modules, and the only rule
whose modules no run resolved is the IDE-only `gradle:gradle` one.
`gradle/verification/README.md` now names the audit-only rules as measured here.
`verificationKeyStatus` checked 43 keys: none failed, and its five warnings (three expired
keys and a revoked one, each trusted at exact versions only, and an expired subkey of the
Groovy key) concern rules this change does not touch. The installed `hardeningAgentTemplate`
prints a block byte-identical to the one now in `AGENTS.md`, and `:sava-core:hardeningHelp`
lists no task or option the compare added (the repeat takes its switch from the host's
`os.name` alone). Not run here: an IntelliJ sync,
a JMH benchmark run, a Docker build of sava-vanity's image, certification and fuzzing, which
stay on the release checklist. The logs are under
`~/hardening-evidence/sava/2026-11-20/adopt-21.8.9/`.

## Released sava-build 21.8.8 — 2026-11-14

All three plugin pins advance from 21.8.7 to the published `software.sava:sava-build:21.8.8`.
`:sava-core:savaBuildIdentity` reported that coordinate, `local override: inactive`, and loaded
JAR SHA-256 `7873e5fcde56051c8cb028b92a663c4f2442fddebb15407e927fee64d8b6d3d6`. `gh attestation
verify` verified its SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at
`refs/tags/21.8.8`, source commit `775bdab7625448dad621afa6bc8d0f4a5275a88b`, for the jar and
its sources jar, the two the build resolved. The installed `hardeningAgentTemplate` prints a
block byte-identical to the one in `AGENTS.md`.

What 21.8.8 changes for this repository is the dependency analysis. sava-build no longer
ships or applies the dependency-analysis plugin (`a67fc97`): a build that declares nothing
has no `checkModuleDirectivesScope`, so `check` no longer fails on a `requires` that should
be `requires transitive` or that nothing uses, it has none of the plugin's tasks
(`buildHealth`, `projectHealth`, `fixDependencies`), and a typed `dependencyAnalysis { }`
block no longer compiles. This repository takes the "on demand" form of sava-build's README
("Dependency analysis"), the owner's decision of 2026-11-12 for the repositories that
publish libraries: `settings.gradle.kts` puts
`com.autonomousapps:dependency-analysis-gradle-plugin:3.19.2` on the settings classpath and
applies `com.autonomousapps.build-health` only when the invocation passes
`-PdependencyAudit`, so an ordinary build, a release build holding signing and publishing
credentials among them, neither resolves nor loads the plugin. 3.19.2 is
`dependency-analysis-gradle-plugin` in sava-build's `gradle/libs.versions.toml` at the tag,
and the version 21.8.7 shipped. `sava-rpc/build.gradle.kts` still keeps the scratch source
set out of the analysis, now by name inside `pluginManager.withPlugin`, since the typed
accessor exists only where the plugin does. The scope check therefore leaves `check`, and
with it CI, whose workflows take no extra Gradle arguments; `AGENTS.md` ("Where the gate
runs") puts `./gradlew -PdependencyAudit checkModuleDirectivesScope` on the release
checklist, before a release pull request is merged, which is the only place it runs.

The policy is unchanged, and now holds rules no ordinary build meets. The on-demand form
resolves the plugin's module directly, with no marker POM, and the policy, written while
sava-build shipped the plugin, already trusts its chain. From an empty `GRADLE_USER_HOME` the
audit run resolved 32 module versions that the three step-1 builds had not, the plugin's
six `com.autonomousapps` modules, okio, moshi, moshix, caffeine, guava and its parents,
j2objc, `oss-parent` 9, newer errorprone and jspecify versions, and Kotlin modules the
ordinary builds hold at another version or not at all, and nine rules are met by that run
alone: `com.autonomousapps`, `com.squareup.okio`, `com.squareup.moshi`,
`dev.zacsweers.moshix`, `com.github.ben-manes.caffeine:caffeine`, `com.google.guava`,
`com.google.j2objc:j2objc-annotations`, and the exact-version rules for
`guava-parent` 26.0-android (an old release manager's key) and `oss-parent` 9 (a DSA-1024
key), both on the version-scoped list. The ordinary builds still meet the
`com.google.errorprone`, `org.jspecify:jspecify`, `org.jetbrains.kotlin` and
`org.jetbrains:annotations` 13.0 rules through their own graphs. sava-build trimmed the
same nine keys' rules from its own policy in this release (`b6a30ef`); here they stay, for
the release checklist's run, and `gradle/verification/README.md` now names the audit run
wherever a judgment rests on what the builds resolve: step 1's commands, the write run, the
proof of a trim and the cold run. A trim judged without `-PdependencyAudit` would drop
them, and a write run without it sees none of that chain.

No `BaselineRebase` is owed, and no mutation suite either, though the second turned on one
reading of HARDENING.md's upgrade rule: an upgrade owes the suites once, at the range's gate,
unless the files changed between the pins touch neither the PIT task nor what PIT is given,
and the record it names is the compare's file list
(`gh api 'repos/sava-software/sava-build/compare/21.8.7...21.8.8' --jq '.files[].filename'`)
with the patch of any build file in it, never the release notes. The list is 56 files, 39
of them under `src/test`. Outside the tests it holds `build.gradle.kts`,
`gradle/libs.versions.toml`, the wrapper properties, the three policy files, `README.md`,
`HARDENING.md`, `CHANGELOG.md`, the release manifest, the dependency-submission workflow,
and six files under `src/main`: the base repositories, dependency-check, test-feature,
settings and hardening script plugins and `MutationToolchainRecord.kt`. The build files
clear the rule.
`gradle/libs.versions.toml` gains the `dependency-analysis-gradle-plugin` version and its
library alias, which sava-build's test fixtures read, and nothing else: PIT 1.30.2, the PIT
JUnit plugin 1.2.3, ArcMutate base 1.7.3 and Jazzer 0.30.0 stand. `build.gradle.kts` drops
the plugin's `implementation` line and otherwise changes what sava-build's own tests are
given. Unlike the 21.8.3 list, though, this one holds the script that registers the PIT
tasks, `software.sava.build.feature.hardening.gradle.kts`, and `MutationToolchainRecord.kt`
(both `443883d`), so nothing here rests on their absence. Read hunk by hunk:
certification's refusal, the verify's refusal and warning and the Debt task's caution over
a toolchain difference gain a clause naming the sidecar rows that moved; the verify gains
one lifecycle line for a fresh run
across a tool change that has no status stash to compare against, with the boolean that
guards it, built from the two predicates the existing notices already use; and the record
class gains the display helpers behind those messages. Its `render()` and `identitySha256`,
which every decision compares, are untouched, and no hunk reaches a PIT argument, class
path or target, or what a verify compares. Read that way, nothing PIT is given moved. The
rule as written speaks of files, though, and this is the file that registers the PIT task,
so the reading was put to the owner, who gave it on 2026-11-14: message-only hunks in that
script clear the rule, and the bump owes no suite. None of this repository's suites has run
under 21.8.8.

The two script edits here owe nothing by themselves. `settings.gradle.kts` and
`sava-rpc/build.gradle.kts` are recorded inputs of the suites, so a direct
`pitest<Suite>Verify` refuses a report written before them, exactly as it does over the pin
lines at every bump, and that refusal proves nothing by itself; neither edit changes what
PIT is given, the plugin they concern being a settings-classpath plugin that an ordinary
build no longer loads. Completed reports bind the plugin binary that wrote them, so the
next certification observes every suite fresh under 21.8.8, as the release checklist
already requires.

Nothing else in the range asks anything of this repository. The settings plugin no longer
declares GitHub Packages repositories for `solana-programs` and `solana-web2` (`32462cb`):
the root build resolved every class path from an empty home without them, and the jmh and
soak builds declare their own repositories. The reworded hardening messages show only at a
toolchain transition. Gradle 9.9.1 is sava-build's own wrapper, which this repository
adopted in `48b361b8`; the policy trim and the fixtures' verification policy are sava-build's
own build; the test feature gains a comment; the remaining commits are tests, fixtures and
documentation, and HARDENING.md's additions among them (a transition's review run and its
controls, ruling out a host sleep before a timeout budget is retuned, a `@NullMarked`
module never reaching PIT's JSpecify filter) leave the agent template as it was.

Proofs, strict throughout, with no lenient flag and no local repo, and with
`dependencyAudit` set nowhere but on the audit runs' command lines. Root `check` with
`resolveVerificationTools`, without the configuration or build cache and with every task
re-executed: 2,350 tests, 2,348 passed and two environment-gated ones skipped (sava-core
930, sava-rpc 1,359 with the two skips, sava-vanity 61), `:verificationPolicy` and both
`docsInSync` tasks passed, and each hardened project resolved its PIT and Jazzer artifacts
under the committed policy. That build has no `checkModuleDirectivesScope`, `buildHealth`,
`projectHealth` or `fixDependencies` task, and its `check --dry-run` graph lists 41 tasks
against 173 under the property. `-PdependencyAudit checkModuleDirectivesScope` ran and
passed in sava-core, sava-rpc, sava-vanity and sava-examples with no scratch task in its
graph, and under the property each module's `check` depends on it. Two controls, each
restored afterwards: `requires transitive software.sava.core` in sava-rpc's
`module-info.java`, weakened to `requires`, failed `:sava-rpc:checkModuleDirectivesScope`,
which named the directive to add and the one to remove; and with sava-rpc's `withPlugin`
block removed, the audit's dry-run graph gained `compileScratchJava` and the scratch
analysis tasks. The release checklist's command as written, with the configuration cache the
root `gradle.properties` turns on, stored an entry and reused it on the next run; `check`,
alternated without and with the property, recalculated its entry at each switch ("Gradle
property 'dependencyAudit' has changed") and had the scope check in its graph only under the
property. Then, from an empty `GRADLE_USER_HOME` holding only the `org.gradle.java.*` lines,
credentials in `ORG_GRADLE_PROJECT_*` variables: root `check resolveVerificationTools` in 4m
42s (Gradle distribution fetched; PIT 1.30.2, ArcMutate base 1.7.3 and Jazzer 0.30.0
resolved), `-p jmh check jmhJar` in 40 s, `-p soak classes jar soakModulePath` in 24 s and
the audit run in 54 s, a 748 MiB home, with no verification report in any of the four. Not
run here: `verificationKeyStatus` and a write run, the policy being unedited; any mutation
suite; an IntelliJ sync; a JMH benchmark run; a Docker build of sava-vanity's image, whose
build stage runs without the property; certification and fuzzing, which stay on the release
checklist. The logs are under `~/hardening-evidence/sava/2026-11-14/adopt-21.8.8/`.

## Released sava-build 21.8.7 — 2026-11-10

All three plugin pins advance from 21.8.3 to the published `software.sava:sava-build:21.8.7`,
crossing 21.8.4 through 21.8.6. `:sava-core:savaBuildIdentity` reported that coordinate,
`local override: inactive`, and loaded JAR SHA-256
`2c096c84dc7750388f27187cf00f2f233c41a57f175addbcd3a737f24137c1ea`. `gh attestation verify`
verified its SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at
`refs/tags/21.8.7`, source commit `0b49910992a67837284df2eb129c4f593307dd37`, for the jar and
its sources and javadoc jars. That jar is byte-identical to the `0.0.0-test` publication of
sava-build `868ae66` that a throwaway clone of this tree exercised on 2026-11-09 against a
21.8.3 control at the same commit: the two toolchains generated the same 9,742 mutants with
the same statuses in all 17 suites. The installed `hardeningAgentTemplate` prints a block
byte-identical to the one in `AGENTS.md`.

Unlike the 21.8.x adoptions before it, this one owes every suite with a committed record a
`BaselineRebase`: between the tags `gradle/libs.versions.toml` moves PIT from 1.30.0 to 1.30.2
and ArcMutate base from 1.7.2 to 1.7.3 (`868ae66`), which changes what PIT is given. The
policy moves the two signers' exact-version rules with them (`org.pitest` 1.30.2,
`com.arcmutate` 1.7.3), and ASM 9.11, which PIT 1.30.2 brings, falls under the group-wide
`org.ow2.asm` key. The review run, a root `qualityGate -PnoMutationHistory` over all 17
suites, generated the same 9,742 mutants as the 2026-11-09 control, population and statuses
identical in every suite, with no invalid outcome; each of the 12 recorded suites printed the
two transition notices ("baseline record written by PIT 1.30.0, this run used PIT 1.30.2" and
"mutation toolchain changed since the committed record"), its survivors matched its record,
and the only unmatched rows were decimal's two `ORDER_IF` prune candidates, unmatched under
21.8.3 too. Two suites also reported growth against their last local `.pitest-history`
(primitives 64 to 73 mutants since 2026-10-28, ws 1,305 to 1,527 since 2026-11-07 09:03 UTC);
the classes named (`DataSlice`, `TokenAccountStateFilter` and `Filter` in primitives, the
websocket subscribe pipeline in ws) moved with this tree's own changes since those runs. Each
of the twelve then ran its own `pitest<Suite>BaselineRebase`, which always takes a fresh,
full, history-free observation before it writes: every one retained all its rows, 211 in all,
with its `-accepted.csv` unchanged, and rewrote only its `-pitest-version` stamp (1.30.0 to
1.30.2) and the `pitest`, `toolClasspathSha256` (now `37d20009…`) and `arcMutateBase` rows of
its toolchain sidecar, the licence's hash and expiry unchanged; the 24 files match, hunk for
hunk, what the 2026-11-09 clone's Rebases wrote. Two needed a second attempt, both refused in
the first invocation. pbkdf's verify refused three `TIMED_OUT` results no audited set covers:
two accepted survivors flipped to `TIMED_OUT` (`PBKDF2WithHmacSHA512.derive`
`VoidMethodCallMutator` line 46, `# unobservable wipe`, and `PBKDFEncryption.decrypt`
`ConditionalsBoundaryMutator` line 129, `# empty AAD update is a no-op`) and one normally
killed mutant did too (`EncryptionEnvelope.decrypt` `NullReturnValsMutator` line 15). The host
was asleep for most of that run: `pmset -g log` records a clamshell sleep at 09:28:54 UTC,
seven seconds after `pitestPbkdf` started, then brief dark wakes from 09:31:18 to 09:34:03,
two of them (09:31:18, 09:32:19) seconds before the timeouts (09:31:26, 09:31:27, 09:32:28),
and a full wake only at 09:36:52; PIT's monotonic clock reported 46 s for a task that spanned
322 s of wall time. A watchdog that fires across a host sleep says nothing about the suite's
budget, so the "Timeout budgets" remedy for `SURVIVED` to `TIMED_OUT` drift (raising the
constant) is not applied; the retake alone, awake, at a load under 6, scored the three as
before (the verify reports them "no longer TIMED_OUT"), kept every accepted row and added no
timeout member. Long PIT runs on this machine need it kept awake. responses, awake, ran at a
load of about 19 to 34 and refused one `RUN_ERROR` (`RpcCustomError$NodeUnhealthy.parseRecord`
`NullReturnValsMutator` line 111, 21.3 measured at the refusal); its retake in its own
invocation started at about 7, rose to about 37, above the refused attempt's, and ran clean,
which is closure for a non-recurring invalid execution. The failed attempts wrote nothing. The
pre-adoption clone met the responses shape, a `RUN_ERROR` at a moving coordinate, in token2022
and responses under another session's compile waves, as the 2026-10-07 entry records for
1.30.0. The five suites without a record (`borsh`, `crypto`, `sysvar` and `primitives` in
sava-core, `encoding` in sava-rpc) have nothing to rebase and printed no transition notice;
like every suite, they owe one run at this range's gate. ArcMutate base 1.7.3's
`DescriptionImprover` numbers nested lambdas post-order, so mutation descriptions such as "in
2nd lambda in sendSubscription" can renumber (23 ws mutants in the two nested lambdas of
`SolanaJsonRpcWebsocket.sendSubscription` swapped "2nd" and "3rd"); records key on synthetic
method names and are unaffected.

What the range changes for the jmh build is the plugin it drives. From 21.8.5 sava-build no
longer ships the JMH Gradle plugin, and `software.sava.build.feature.jmh` refuses to configure
until the benchmark build declares it; `jmh/build.gradle.kts` now carries
`id("me.champeau.jmh") version "0.7.4" apply false` beside the feature, held at
`jmh-gradle-plugin` in sava-build's `gradle/libs.versions.toml`. The Plugin Portal serves the
plugin's marker POM unsigned, so the policy pins `me.champeau.jmh.gradle.plugin-0.7.4.pom` at
SHA-256 `a329bf191ea58081cb21f88eb61a2f9175865ea1c066bb3d8fa300dbc12d3334`, the hash the
Portal serves today and the one json-iterator's `8b23e89` pins, beside the jar, module and
sources-jar pins already there. Those stay, as do jmh-core 1.37's chain rules: the jmh build
still resolves them, while the root build's settings classpath carries neither since 21.8.5.
The jmh task itself changed in 21.8.4 and 21.8.5: a benchmark error fails the task at the end
of the run, with the passing rows archived and merged, `-PjmhFailFast=true` restoring the stop
at the first error; the merge keys rows by benchmark, mode and parameter values under JMH's
parameter columns; archives are stamped in UTC. `jmh/README.md` describes that, and
`gradle/verification/README.md` says which pins only the jmh build meets, that only a sync of
`jmh/` reaches the sources-jar pin, and that the guard's notice puts the restore-from-history
path first since 21.8.4. Nothing else in the range asks anything of this repository: Gradle
9.9 and the 768 MiB metaspace are sava-build's own build, as is its keyring trim; the settings
plugins' narrower GitHub Packages lookups (`d319045`) fit a build that resolves only
`software.sava` there, and the README's consumer settings blocks carry the repository content
filters both pluginManagement blocks here already have; the guard's conditions are unchanged,
only two of its notices reworded; the remaining commits are test fixtures, CI actions and
release bookkeeping.

Proofs, strict throughout, with no lenient flag and no local repo. Root `check` with
`resolveVerificationTools`, without the configuration or build cache: 2,346 tests passed with
two environment-gated skips, and each hardened project resolved PIT 1.30.2, ArcMutate base
1.7.3 and Jazzer under the committed policy. `-p jmh help check jmhJar` and
`-p soak classes jar soakModulePath` passed. The three step-1 builds passed again from an
empty `GRADLE_USER_HOME` holding only the `org.gradle.java.*` lines, credentials in
`ORG_GRADLE_PROJECT_*` variables, in 2m 41s, 22 s and 13 s (702 MiB home, Gradle distribution
fetched), with the new parents `pitest-parent` 1.30.2 and `arcmutate-base-parent` 1.7.3 and
the marker POM fetched fresh. `verificationKeyStatus` reports 43 trusted keys, 39 current, 3
expired and 1 revoked, each of those four at exact versions, 0 undecided, all 7
corroboration-only keys still vouched for by gradle/gradle; the one key more than the 21.8.3
record is Jetty's `716EE302…`, which `b128573c` added. Not run here: an IntelliJ sync of
`jmh/`, the only path that resolves the plugin's sources jar, whose pin is unchanged; a JMH
benchmark run; certification and fuzzing, which stay on the release checklist.

## Released sava-build 21.8.3 — 2026-11-05

All three plugin pins advance from 21.8.2 to the published
`software.sava:sava-build:21.8.3`. `:sava-core:savaBuildIdentity` reported that coordinate,
`local override: inactive`, and loaded JAR SHA-256
`2499c3881d48b01ca9dc8e56f6eb63de8f6071dce6976886d08fceeb566e1247`. `gh attestation verify`
verified its SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at
`refs/tags/21.8.3`, source commit `b1b199a2b438103f13ee5ffd5bfd6b009fbfb08c`, for the jar and
its sources and javadoc jars. The installed `hardeningAgentTemplate` prints a block
byte-identical to the one in `AGENTS.md`.

No mutation suite is owed by this bump, and the record is the compare's file list, not the
release notes, which are commit subjects and rule nothing out: between the two release
commits (`gh api 'repos/sava-software/sava-build/compare/eaec28e...21.8.3' --jq
'.files[].filename'`) only `.release-please-manifest.json`, `CHANGELOG.md`, `README.md`,
`build.gradle.kts`, `gradle/verification-metadata.xml`,
`software.sava.build.feature.jmh.gradle.kts` and its two tests changed, and the
`build.gradle.kts` patch is one line, the `me.champeau.jmh:jmh-gradle-plugin` dependency from
0.7.3 to 0.7.4. `gradle/libs.versions.toml` is untouched between the tags (PIT 1.30.0, the PIT
JUnit plugin 1.2.3 and ArcMutate base 1.7.2 remain), so no `BaselineRebase` is owed either:
nothing PIT is given changed. The next suite run prints state-reset notices for the plugin
change; they are not drift.

What 21.8.3 changes for this repository is the jmh build alone. Plugin 0.7.4 hands JMH the
convention's `failOnError = true` as `-foe true`, where 0.7.3 passed `-foe 1`, which JMH read
as false, so the hard failure `jmh/README.md` has promised holds for the first time: the first
benchmark error ends the run and fails the `jmh` task, and the run archives nothing, the
benchmarks that finished before the error included, since JMH writes its results file after
the last benchmark. The archive step copies a results file only when the run wrote one, so a
run JMH ends after listing or printing help archives nothing either. The default harness moves
from JMH 1.36 to 1.37, with `-PjmhVersion` as the override; `jmh-results/` is empty here, so
there is no mixed-harness scoreboard, and the two tables in `jmh/README.md` are 1.36's and now
say so. The verification policy swaps the plugin's unsigned 0.7.3 component for 0.7.4's jar,
module and sources jar, at the hashes sava-build's own policy pins. Nothing else in the graph
moves: jmh-core 1.37's chain (commons-math3 3.6.1 with commons-parent 39 and apache 16, and
jopt-simple 5.0.4) has reached the settings classpath through the plugin's own jmh-core
dependency since sava-build 21.5.2 added the jmh feature, and the policy already trusts it,
as it does the 1.37 generators and asm 9.0, which the jmh build alone resolves through
jmh-generator-asm.

Root `check` with `resolveVerificationTools`, strict and without the configuration cache,
passed on the adopted tree: 2,173 tests (sava-core 930, sava-rpc 1,182 with two
environment-gated skips, sava-vanity 61), every test task executed rather than restored from
the build cache; `:verificationPolicy` refused nothing, and each hardened project resolved
its PIT, ArcMutate and Jazzer artifacts under the committed policy without a verification
report. `-p jmh jmhJar` and `-p soak classes jar soakModulePath` passed under the same policy,
and `verificationKeyStatus` reported what it did for 21.8.2: 45 trusted keys, 41 current, 3
expired and 1 revoked, each of those four at exact versions, 0 undecided, all 7
corroboration-only keys still vouched for by gradle/gradle. Not run here: an IntelliJ sync
with download sources on, the only path that resolves the plugin's sources jar, whose cached
copy's SHA-256 matches the pin; and a Docker build of sava-vanity's image, whose guard reach
this release does not change.

The fix was exercised once, in a throwaway clone of this tree rather than the checkout, where a
quick run would have become the empty `jmh-results/`'s first and only scoreboard row. Three
probe benchmarks, which JMH runs in name order, were added to the clone: `ProbeA_Ok`,
`ProbeB_Fail`, whose trial `@Setup` throws the way a cross-check does on a disagreement, and
`ProbeC_Ok`, each run with one fork, no warmup and two 100 ms iterations. A clean run of A and
C exited 0 and archived both rows with `Cnt` 2 under `# JMH version: 1.37`. The same run with
B included failed the task after A had printed its `Result` block: B printed `<failure>`, JMH
reported "Benchmark had encountered error, and fail on error was requested", C never ran,
nothing was archived and `results.txt` kept its SHA-256. That run under
`-PjmhFailOnError=false` passed, archived A and C only, and posted no row for B. A run of A
alone with an unknown `-PjmhJvmArgsAppend` flag printed `<forked VM failed with exit code 1>`,
failed the task and archived nothing. The logs are under
`~/hardening-evidence/sava/2026-11-05/adopt-21.8.3/`.

The commit after the adoption drops the three policy entries only JMH 1.36's graph needed,
which no build resolves since the harness moved: commons-math3 3.2 and its parents
commons-parent 28 and apache 13, each trusted at its exact version under a key that must not
vouch for anything newer, two old release managers' keys and a DSA-1024 key. Their rules,
their lines in `gradle/verification/version-scoped-keys.txt` and their keyring blocks left
together, 45 rules and blocks to 42 and 13 listed keys to 10. The cost is the override: a
`-PjmhVersion=1.36` run of the jmh build is refused on `jmhCompileClasspath` for exactly four
artifacts, `apache-13.pom`, `commons-math3-3.2.jar`, `commons-math3-3.2.pom` and
`commons-parent-28.pom`, while jmh-core 1.36 itself still verifies under the jmh group key;
the entries come back from git history, never from a write run, as
`gradle/verification/README.md` now says. Proof of the trim: write runs from the root (`build
resolveVerificationTools`), `-p jmh` and `-p soak` left the policy, the keyring and the list
byte-identical, the two standalone runs replacing their keyring links with identical copies,
re-created afterwards; the three step-1 builds then passed from an empty `GRADLE_USER_HOME`
holding only the `org.gradle.java.*` lines, with `JAVA_HOME` kept and the package credentials
in `ORG_GRADLE_PROJECT_*` variables, the root `check` with `resolveVerificationTools` in 2m 10s
and the jmh and soak builds in 28 s and 17 s, which also pays the cold run that 787ba3e8's
trim owed; and `verificationKeyStatus` reports 42 trusted keys, 38 current, 3 expired and 1
revoked, each of those four at exact versions, 0 undecided, all 7 corroboration-only keys
still vouched for by gradle/gradle.

## Released sava-build 21.8.2 — 2026-11-02

All three plugin pins advance from 21.8.0 to the published
`software.sava:sava-build:21.8.2`. `:sava-core:savaBuildIdentity` reported that coordinate,
`local override: inactive`, and loaded JAR SHA-256
`37345c1a91a9cfd12a5dfd11599a71c5ef4735e80b7d065c12cd5f211a596a94`. `gh attestation verify`
verified its SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at
`refs/tags/21.8.2`, source commit `eaec28e26235676fd503702c2d4caf380c2c4ea8`. The plugin's
`libs.versions.toml` and its published dependency set are unchanged between the two tags (PIT
1.30.0, the PIT JUnit plugin 1.2.3 and ArcMutate base 1.7.2 remain), so no `BaselineRebase` is
owed and no verification entry moves: the plugin's own artifacts resolve under the
version-free trust of the sava release key. The installed `hardeningAgentTemplate` prints a
block byte-identical to the one in `AGENTS.md`.

What 21.8.1 and 21.8.2 change for this repository. The settings plugin registers
`verificationKeyStatus` on the root project beside the guard and outside `check`, since it
asks the network: it fetches every key the policy trusts from keys.openpgp.org and
keyserver.ubuntu.com, reads revocation and expiry from the copies they hold, re-reads
gradle/gradle's policy for the keys the version-scoped list's header trusts on corroboration
alone, and writes `build/reports/verification/key-status.tsv`; a revoked key still trusted
without a version, or a key a server left undecided, fails it. On the adopted tree it passed:
45 trusted keys, 41 current, 3 expired and 1 revoked (Gradle Inc.'s superseded publishing key,
`1BD97A6A…`), each of those four held at exact versions as the list already records, 0
undecided, and all 7 corroboration-only keys still vouched for by gradle/gradle. The guard
also gates a jlink `image` task now, which reaches `sava-vanity`'s Docker build stage: it
runs `:sava-vanity:image` alone on a context that copied the policy and the keyring but not
`gradle/verification/version-scoped-keys.txt`, which the guard requires beside them, so a
`docker build` would have failed at the guard under 21.8.2; the Dockerfile now copies the
list, and `gradle/verification/README.md` names the image task among the gated ones and
carries the key-status step. A `docker build` of the image as `genKeys.sh` invokes it passed
on the adopted tree, `:verificationPolicy` running in the build stage ahead of
`:sava-vanity:image`. The guard's refusal of a relaxed committed `gradle.properties` now
mentions the one lenient run an included sibling repository may need. The gcp-kms changes
do not apply here.

Root `check` with `resolveVerificationTools`, strict and without the configuration cache,
passed on the adopted tree: 2,173 tests (sava-core 930, sava-rpc 1,182 with two
environment-gated skips, sava-vanity 61), every test task executed rather than restored from
the build cache; `:verificationPolicy` refused nothing, and each hardened project resolved
its PIT, ArcMutate and Jazzer artifacts under the committed policy without a verification
report. `-p jmh jmhJar` and `-p soak classes jar soakModulePath` passed under the same
policy. No mutation suite is owed by this bump: it changes no PIT, ArcMutate or Jazzer
version, no target, mutator or tool classpath, only the plugin binary.

## Released sava-build 21.8.0 — 2026-10-30

All three plugin pins advance from 21.7.1 to the published
`software.sava:sava-build:21.8.0`. `:sava-core:savaBuildIdentity` reported that coordinate,
`local override: inactive`, and loaded JAR SHA-256
`9471012e64a06f2302a3ef1fbff62c8aefbc93afda8a8e936e28e57db15e7f3f`, the digest the
`0.0.0-test` publication of source commit `aa5dc42a` also had, so the released jar is
byte-identical to the one the two dry runs of 2026-10-30 rehearsed; the two commits between
that source and the release, bc1c419 and the release commit, touch sava-build's own build
scripts, changelog and version, and the matching digest shows they left the plugin's bytes
alone. `gh attestation verify` verified its
SLSA v1 provenance from `.github/workflows/gradle_plugin_publish.yml` at `refs/tags/21.8.0`,
source commit `5f22032c908bfd4f79cdffb6881fe0d045ab7de7`, for the jar and its sources and
javadoc jars. The plugin's `libs.versions.toml` is unchanged between the two tags (PIT
1.30.0, the PIT JUnit plugin 1.2.3 and ArcMutate base 1.7.2 remain), so no `BaselineRebase`
is owed, and the installed `hardeningAgentTemplate` prints a block byte-identical to the one
in `AGENTS.md`.

What 21.8.0 changes for this repository. The settings plugin registers `verificationPolicy`
on the root project with every project's `check` and `qualityGate` depending on it, so the
interim repo-local copy, `gradle/plugins/src/main/kotlin/sava.verification-policy.gradle.kts`
applied from sava-core, is deleted; its rules are the plugin's, which also fails `check` when
a keyring, the version-scoped list or a standalone build's links survive a deleted or
uncommitted policy, and requires the `org.gradle.dependency.verification=strict` declaration
the root `gradle.properties` has carried since 13af88a1. The hardening feature registers
`resolveVerificationTools` in each hardened project, so
`gradle/verification/resolve-tools.init.gradle` is deleted and the README's commands drop the
init script. The baseline writers pair same-key sibling rows by one least-cost objective with
exact line matches competing with the rest, the fix for the rotation recorded under 48dd43c9:
the dry run replayed that retag on 93453046 with the unreleased jar and reproduced the
hand-corrected `ws-accepted.csv` byte for byte, refreshing 47 tags where the old writer
refreshed 46 because the exact match at line 2169 was never refreshed before.

Root `check` with `resolveVerificationTools`, strict and without the configuration cache,
passed on the adopted tree: 2,080 tests (sava-core 928, sava-rpc 1,091 with two
environment-gated skips, sava-vanity 61); the plugin's `:verificationPolicy` ran in place of
the deleted repo-local task and refused nothing, and each hardened project resolved its 16
PIT and 2 Jazzer artifacts under the committed policy without a verification report.
`-p jmh jmhJar` and `-p soak classes jar soakModulePath` passed under the same policy. No
mutation suite is owed by this bump: it changes no PIT, ArcMutate or Jazzer version, no
target, mutator or tool classpath, only the plugin binary, which invalidates kept reports
(the next gate observes fresh either way) and the baseline writers' pairing, which the dry
run exercised on this tree. A history-free root `qualityGate` was started alongside and
stopped unfinished once the owner asked whether it was needed; it was not.

## sava-vanity: the UTF-8 rule moves into the launchers — 2026-10-28

Both launchers now refuse a host whose native encoding is not UTF-8 before anything else
runs, with the scripts' message and status 2: `VerifyKey.run` checks it ahead of its
arguments, the key file and the KDF preflight, and the generator checks it once encryption
is requested, before its search starts (the wrappers parse their arguments before probing
the locale; the launchers answer the host first, as a precondition of any run that reads a
password); unencrypted generation reads no password and is untouched. `HostEncoding` reads `native.encoding`, the charset the OS reports before the
JVM's own fallback to UTF-8 for one the image lacks, and matches the scripts' spelling of
UTF-8. What that charset decides differs by platform: a typed password is decoded by the
console in the charset derived from it on both; one in `SAVA_VANITY_ENCRYPT_PASSWORD` is
decoded when the JVM builds its environment map, in that charset on Linux and in UTF-8 on
macOS, which pins `sun.jnu.encoding`. The refusal is the same either way, since the console
path is wrong under any non-UTF-8 locale. The scripts keep their own guards, which probe
`locale charmap` and fail before a JVM starts; they are stricter (on macOS with no locale
variable set, `locale charmap` says US-ASCII while the JDK takes UTF-8 from the system
preferences) and stay as the pre-JVM rule. `jdk.charsets`, which the 21.7.1 adoption below
had named so that a direct run under a legacy multi-byte locale would decode correctly,
leaves the image: it never helped C or POSIX, and the rule now lives in the launchers. The
image is 10 modules in 75,656 KB on JDK 25.0.5.0.3. Held by `HostEncodingTests`
(the match, the line, the property read), `VerifyKeyTests` (the refusal precedes a missing
key file and reads no password), `EntrypointTests` (when encryption is requested) and
`VerifyKeyRuntimeTests`, which runs both launchers of the built image directly under
`LC_ALL=C` and `POSIX`, with the password in the environment and with none (the console
path), and requires exit 2, the UTF-8 line, no prompt and no echo; the suite passed all 7
cases, the new one among them, against the rebuilt local image and a Docker image rebuilt
from this tree as `sava-vanity:guard`. sava-vanity owns no mutation suite, so the range
reaches none.

## Released sava-build 21.7.1 — 2026-10-28

*Superseded in part on 2026-10-28, the section above: `jdk.charsets` left the image and the
UTF-8 rule moved into the launchers.*

All three plugin pins advance from 21.6.9 to the published
`software.sava:sava-build:21.7.1`, crossing 21.7.0. `:sava-core:savaBuildIdentity`
reported that coordinate, `local override: inactive`, and loaded JAR SHA-256
`a9cc96023811d0b2eca612a79345838b38e569dd1fee7bd6a9583ede025b8a9f`. `gh attestation
verify` verified its provenance from `.github/workflows/gradle_plugin_publish.yml` at
`refs/tags/21.7.1`, source commit `af9894e666d6a6c0c0df4f692e60176e36219182`. The Solana
BOM moves from 25.30.40 to 25.30.41, which changes only the http-servers (25.4.2 to
25.4.3) and incident-client (25.5.1 to 25.5.2) entries; this build consumes neither.
25.30.42, published during this adoption, only restores the catalog's http-servers-sava
entry and drops its FusionAuth `java-http` constraint, neither reaching this build, so
the pin stays at 25.30.41. 21.7.1's one change for a consumer, the attestation verifier
accepting libraries signed by the GitHub Packages publish workflow, reaches
`verifySavaAttestations` here, an opt-in task outside `check`; the one software.sava jar
this build resolves, json-iterator, is published on Maven Central (the standalone jmh
build takes sava-core from the composite, not a repository), so it changes no verdict of
theirs.

The installed `hardeningAgentTemplate` prints a block byte-identical to the one in
`AGENTS.md`, so nothing there changed but the pin sentence. The plugin's
`libs.versions.toml` is unchanged between the two tags (PIT 1.30.0, the PIT JUnit
plugin 1.2.3 and ArcMutate base 1.7.2 remain), so no `BaselineRebase` is owed.

21.7.0 turned `jlinkApplication.bindServices` off by default. `sava-vanity` now sets
`bindServices = false` (the default, explicit so the image task stops printing what
binding would have linked) and names one module in `addModules`, `jdk.charsets`: Ed25519
(SunEC), `SecureRandom` and the password console are in `java.base` on Java 25 (the one
bound provider the old image did load, `jdk.localedata`'s, grouped the `%,d` progress
counts on non-English hosts), BouncyCastle is a direct `requires` whose descriptor is
what links `java.logging`, `java.sql` and `java.naming`, and nothing records with JFR; a
typed password is decoded by the console, and one passed in
`SAVA_VANITY_ENCRYPT_PASSWORD` by the JVM's environment decoding (`sun.jnu.encoding`),
in the host locale's charset. `genKeys.sh` refuses a non-UTF-8 host locale for local
encrypted generation and `verifyKey.sh` for local verification, both before the launcher
starts (`VerifyKeyLauncherTests` under `test` holds both guards, `testVerifyKeyRuntime`
the verifier's against the built image), and the Docker paths launch under any host
locale and decode inside the image under its own `LANG=C.UTF-8`, so `jdk.charsets` keeps
the launcher run directly under a legacy multi-byte locale (Shift_JIS, GBK, EUC-KR) from
decoding either password as UTF-8, the JVM's fallback when the locale's charset is not
in the image; under C or POSIX the JVM decodes ASCII only, with or without the module.
`jdk.localedata` stays out, so the `%,d` progress counts group as CLDR root on every
host. On JDK 25.0.5.0.3 the bound image linked 49 modules in 133M (the binding notice's
39 were counted over the ten-module image before `jdk.charsets` was named); the unbound
image links 11 (`java.base`, `java.logging`, `java.naming`, `java.security.sasl`,
`java.sql`, `java.transaction.xa`, `java.xml`, `jdk.charsets`, BouncyCastle, sava-core,
sava-vanity) in 75M. The Docker image moved from sava-openjdk 27.0.2 (`jdk27`, before
the eMudhra fix) to 27.0.4 (OpenJDK 27.0.1.0.3, the roots removed; sava-build's
check-jdk-trust passed on that JDK on 2026-10-27), built locally as
`sava-vanity:adoption-21.7.1`; its `--list-modules` names the same 11 modules at
27.0.1.0.3. `testVerifyKeyRuntime` passed all six cases, the four local ones against the
unbound image and the two Docker ones against that image, and the image's launcher
generated a vanity key.

Root `check` passed 2,035 tests (sava-core 919, sava-rpc 1,060 with two
environment-gated skips, sava-vanity 56). The history-free root `qualityGate` ran all
17 suites; 15 verified and `crypto` and `sysvar` each failed on one `RUN_ERROR`
(`Hmac.hmacSHA512` line 12, `Rent.minimumBalance` line 59) at host load averages of
31.9 and 15.7 on 10 CPUs while ten other repositories ran the same adoption. One retry of the
two suites in a new invocation killed all 10 and 201 mutants with no invalid outcome,
which the plugin accepts as closure. Every survivor matched its baseline. The gate
advised a one-line drift in meta (`AccountMetaReadOnly.equals`, recorded line 54,
observed 53), closed with `pitestMetaBaselineRetag`, which rewrote that row's line tag
and nothing else, and two unmatched decimal `ORDER_IF` rows as a first prune preview,
left to count; no other record changed.

## Released sava-build 21.6.9 — 2026-10-24

All three plugin pins advance from 21.6.5 to the published
`software.sava:sava-build:21.6.9`. With `-PsavaBuildLocalRepo=` explicitly clearing
the local override, `:sava-core:savaBuildIdentity` reported that coordinate and loaded
JAR SHA-256 `f501f52e3d0888d1d98c4cba5f88fa30e766fb8c513cd0d2012a230ce52ae086`.
`gh attestation verify` verified its SLSA v1 provenance from
`.github/workflows/gradle_plugin_publish.yml` at `refs/tags/21.6.9`, source commit
`c78e97fb6d3770577a1ed5ae8a3b6c49ed9205ef`.

The installed `hardeningAgentTemplate` was copied verbatim into `AGENTS.md`.
Its new scratch-source rule requires the ignored RPC `Integ.java` driver to leave
the regular test source set: it now lives in `src/scratch/java`, preserving its
package and contents, with a disabled scratch test suite excluded from dependency
analysis. The obsolete `recompileExcludes` entry is removed. The template also
narrows the ArcMutate source-text restriction to `src/main/java`; test-only text
changes can retain a report when recompilation produces byte-identical classes.

The release range adds one dynamic regression replay per fuzz seed, improves
baseline-label pairing, identifies the plugin behind debt reports, and reports
per-class mutant-population changes. The plugin now explicitly targets Java 21
regardless of its build JDK. Its version catalog is unchanged between the two tags:
PIT 1.30.0, the PIT JUnit plugin 1.2.3, and ArcMutate base 1.7.2 remain in force, so
the upgrade does not require `BaselineRebase`.

The revised gate policy explicitly makes a plugin upgrade owe the project's suites
unless every intervening release declares PIT execution and inputs unchanged.
This range changes both, so all 17 suites ran history-free after review. The first
root `qualityGate` stopped before accounts coverage with a localhost handshake
`SocketTimeoutException` and `MINION_DIED`, confirmed in the daemon log. The failed
suite and the eight suites not yet reached passed in the subsequent invocation;
that result closes the failed attempt without establishing its cause.

Borsh's `readVectorLength` `RemoveConditionalMutator_ORDER_ELSE` at line 223 timed
out in both the gate and a solo retry. The verbose diagnostic placed the individual
`oversized_length_prefix` replay before the named rejection tests. Its scaffold seed
claimed 268,435,455 elements with four payload bytes; removing the allocation guard
there permits large finite allocations. The seed now claims five elements, the
smallest count those bytes cannot back, while the existing named tests retain their
`Integer.MAX_VALUE` cases. This preserves the rejection boundary and bounds the
mutated replay's allocation cost without changing production, exclusions, timeout
budgets or accepted records. The corpus README records that fixture choice.
After review, the fresh full Borsh rerun killed all 1,033 mutants with zero timeouts
and an unchanged population; the formerly timed-out coordinate was `KILLED` by
`corruptReferenceVectorLengthsAreRejectedBeforeAllocation`. All 17 suites now have
completed history-free reports under 21.6.9 with no invalid execution outcomes.
The ownership audits report 170 core and 286 RPC production classes owned, zero
unowned and zero explicitly declined. No baseline, timeout membership or provenance
record changed.
Certification and bounded fuzz campaigns remain the separate pre-release checks.

Validation used the existing working tree's Gradle 9.8.2 and BOM 25.30.40.
After clearing stale RPC build outputs, root `test --rerun check` passed 2,038 test
cases (sava-core 919, sava-rpc 1,063, sava-vanity 56), with zero failures or errors
and two environment-gated skips. `:sava-rpc:scratchClasses` compiled the preserved
driver; `check --dry-run` contains no scratch tasks, and the regular test output
contains no `Integ` class. All 919 core tests passed again after bounding the Borsh
seed. Standalone `jmhClasses --rerun-tasks` passed; the existing
`me.champeau.jmh` warning about `Configuration.setVisible(boolean)` becoming
unavailable in Gradle 11 remains.

## Released sava-build 21.6.5 — 2026-10-07

All three plugin pins now read the published `software.sava:sava-build:21.6.5`, crossing
21.6.2 through 21.6.5 from 21.6.1; the artifact is on GitHub Packages only. In the root
build, `:sava-core:savaBuildIdentity` reported that resolved coordinate, the Gradle-cache
path of the loaded jar, JAR SHA-256
`b1abd62c645b27d9bc730b934f86fec96aa1adf73c88de5091114b6128b4077c`, and
`local override: inactive (property unset or blank)` — the state 21.6.5 added for an
unset or blank `savaBuildLocalRepo`; the "not verified" wording the 21.6.1 record quotes
now means a configured property without a verified local resolution. The separate JMH
build registers no identity task and was exercised by a fresh configure and compile
against the same pin. `gh attestation verify` bound that JAR (with its sources and
javadoc jars) to a SLSA v1 provenance statement signed by
`.github/workflows/gradle_plugin_publish.yml` at `refs/tags/21.6.5`, source commit
`09d10e9f1829466265813e5b762a5d66fc6e2952`.

The toolchain is unchanged — `gradle/libs.versions.toml` is identical between the 21.6.1
and 21.6.5 tags — so no `BaselineRebase` was expected or needed. Completed `pitest<Suite>`
reports and `hardeningCertify` receipts bind the loaded plugin binary, so the 21.6.1 ones
do not carry over: a verify over a pre-upgrade report refuses, and the next release
certifies fresh under 21.6.5, as the release checklist already requires. This adoption
was pins, `check`, the agent block, one cheap trigger per changed behaviour and this
record; no certification and no fuzz campaign.

What changed across the four releases, and what was exercised:

- 21.6.2 records a refused `fuzzAll` campaign when a target fails, and
  `-PpruneBaselineKeys.<suite>` scopes a prune preview to one suite; both apply only
  when those run.
- 21.6.3 makes the mutation suites a pre-push gate: suites run once per unpushed range
  after review, never per commit; a test-only edit owes the suites whose mutated code
  those tests exercise; `./gradlew qualityGate` from the root when the suites are
  unclear. `pitest<Suite>Verify` keeps a completed report only while recompiled Java
  sources are the sole input that moved and every class is byte-identical, so after
  this upgrade it refuses any pre-upgrade report: `:sava-core:pitestEncodingVerify` over
  the report the pre-push gate had written under 21.6.1 stopped in
  `pitestEncodingEvidenceValidate`, naming the recorded and current plugin SHA-256 and a
  fresh run as the only retry. PIT master-JVM settings forwarded to minions are refused;
  sava's two `hardening {}` blocks set none.
  The range pushed just before this adoption, `4549b16..bfc1368`, already followed the
  gate rule: the six suites its code and tests reach ran once, history-free, after the
  local review and before the push.
- 21.6.4 keeps `config/pitest/README.md` to the arguments in force, updated in place and
  never appended to as a pass report, with no restated build totals. At adoption,
  sava-core's and sava-rpc's READMEs carried dated sections; one that argues a live
  acceptance or timeout stays, dates included, and one that narrates a pass collapses to
  the argument it supports. That reshaping was done in a later commit, `docs(hardening):
  reshape the triage READMEs to the arguments in force`, so the next certification, which
  binds the README as it then stands, binds the reshaped files.
- 21.6.5 warns from verify and Debt about bare baseline rows (`N unlabeled rows — triage
  state unknown`) and names the README rule and the test-only-edit wording in the
  printed template. `:sava-core:pitestEncodingDebt` printed its per-label breakdown
  (8 `# slow path routing`, 6 `# surplus zero strip`, 6 `# allocation size` over 20
  rows) with no unlabeled warning; every row of all 13 baselines carries a label, and
  the four registered suites without a baseline have nothing to warn about.

The agent block in `AGENTS.md` is the 60-line print of the installed
`:sava-core:hardeningAgentTemplate`, replacing the 43 lines 21.6.1 printed; it now
carries the final-gate rule, the README rule and the test-only-edit wording with
`./gradlew qualityGate` as the fallback. Nothing checks the copy.

Root `check` executed 1,785 tests — sava-core 788, sava-rpc 941, sava-vanity 56 — with 0
failures and 0 errors; the skips are the environment-gated `LiveV1ValidatorCheck` and
`LiveMainNetDriftCheck`.
`jmhClasses` in the JMH build passed against the new pin after a fresh configure;
`--warning-mode all` on that build still shows the one Gradle 11 deprecation,
`Configuration.setVisible(boolean)`, from the `me.champeau.jmh` plugin, as recorded for
21.6.1.

## Released sava-build 21.6.1 — 2026-09-25

All three plugin pins now read the published `software.sava:sava-build:21.6.1`, crossing
21.5.36 through 21.6.1 from 21.5.35. In the root build, `:sava-core:savaBuildIdentity`
reported that resolved coordinate, the Gradle-cache path of the loaded jar, and JAR SHA-256
`646c5a434279b790b9cc88c5e9bdc51f54a3e84ebefc7ff467c0f3ed08e17ce8`; the separate JMH
build registers no identity task and was exercised by a fresh configure and compile
against the same pin. The identity's "local override: not verified" line records that no
local test publication was resolved — it is not a provenance failure. `gh attestation
verify` bound that JAR (with its sources and javadoc jars) to a SLSA v1 provenance
statement signed by `.github/workflows/gradle_plugin_publish.yml` at `refs/tags/21.6.1`,
source commit `c58aad458a72710a6a75c70c6805ed97a922b265`.

The hardening template gate is gone. 21.5.37 removed `agentsTemplateInSync` from `check`,
deleted `hardeningAgentTemplateDiff`, and made the `hardening-template` digest marker
inert, so `AGENTS.md` dropped its marker (digest `714041431f01`) and the 267-line bounded
block was replaced by the 45 lines the installed `:sava-core:hardeningAgentTemplate`
prints. Nothing checks that copy any more; `AGENTS.md` says when to re-take it. The same
release made timeout membership lines hand-maintained records and added the stale-row
rule — a member whose line-less coordinate has left the population is removed by hand
after one fresh history-free run with valid committed provenance omits it — which both
modules' `config/pitest/README.md` now state in place of the three-consecutive-quiet-runs
prose; the quiet-streak rule for a member whose mutant is still generated is unchanged.
Clean certification and `fuzzAll` also now refuse source-set inputs (and fuzz seed-corpus
files) that the captured tree does not bind, naming each path, so the local scratch
driver `Integ.java` moved out of `sava-rpc/src/main/java` into `sava-rpc/scratch/`, where
the existing `Integ.*` ignore rule still covers it (the directory itself is not ignored);
two Finder `.DS_Store` files were also removed from `sava-rpc/src/test`, as hygiene rather
than a refusal, since Gradle's default excludes keep them out of source-set inputs. With
nothing named `Integ` compiling, sava-rpc's `recompileExcludes` and the client suite's
`Integ*` exclusion were dead and were removed.
`:sava-rpc:mutationOwnershipAudit` reports 286 production classes owned, 0 declined.

The toolchain is unchanged — PIT 1.30.0 and ArcMutate base 1.7.2 were already the
21.5.35 configuration, and every suite carrying records is stamped with them — so no
`BaselineRebase` was expected or needed.

Publishing changed in 21.6.0. `gradle/aggregation/build.gradle.kts` now wires the modules
into `centralPortalAggregation` (was `nmcpAggregation`), and the hand-written
`publishToGitHubPackages` task is gone because the plugin registers it: its `--dry-run`
graph lists `:sava-core:uploadToGitHubPackages`, `:sava-rpc:uploadToGitHubPackages` and
`:aggregation:publishToGitHubPackages` with no deprecation line, and
`:aggregation:publishAggregationToCentralPortal --dry-run` still configures, so
`publish.yml` is unchanged. The Central bundle drops `.sha512` by default and keeps the
`.md5` and `.sha1` Central requires — measured on the upstream scratch clone as 40 files
becoming 30 unsigned and 50 becoming 40 signed against Central's monthly allowance — and
javadoc jars no longer carry `legal/dejavufonts.md`. A module's `publish` uploads to
GitHub Packages, as it did before 21.6.0 through the Maven repository, so no publish task
in this pass ran without `--dry-run`.

`test --rerun check` executed 1,723 tests — sava-core 767, sava-rpc 941, sava-vanity 15 —
with 0 failures and 0 errors and every test task executed; the two skips are the
environment-gated `LiveV1ValidatorCheck` and `LiveMainNetDriftCheck`. `-p jmh jmhClasses`
also passed; `--warning-mode all` on that build shows one Gradle 11 deprecation,
`Configuration.setVisible(boolean)`, raised by the `me.champeau.jmh` plugin that
`software.sava.build.feature.jmh.gradle.kts` applies, reported upstream.

The release-checklist certification ran the same day from a clean detached worktree of
the adoption commit `50c9728` (the main tree still carried untracked files at the time):
`:hardeningCertifyAll` certified 17 suites in 12m 50s under `fresh-full-strict`, writing
schema-8 project receipts bound to that commit with `gitState clean` and the aggregate
manifest, with zero `RUN_ERROR` at a load average that started near 7 on 10 cores. It
ended with 19 advisory findings across 13 scopes, none failing the build: the two stale
audit rows (`ed25519` `pack25519` and `vanity` `formatCharOptions`, both `ORDER_IF`),
removed by hand in the follow-up commit under the one-run rule; line drift on 68 `accounts`,
6 `encoding`, 1 `meta`, 14 `sysvar`, 4 `token2022`, 23 `tx`, 7 `vanity`, 2 `client` and 51
`ws` accepted keys, which is the 2026-09-24 doc-comment trim moving lines and is a
`BaselineRetag` candidate per suite, not a record change; and prune-candidate previews
(`accounts` 4, `decimal` 2, `sysvar` 20, `client` 11, `responses` 4, `ws` 77 rows) that
a certification observation does not advance. The bounded `fuzzAll` campaign
(`-PmaxFuzzTime=120 -PmaxParallelFuzzTargets=1`, yesterday's bounds) followed in the
same worktree; its machine-local, git-ignored receipts under `.pitest-history/` record
their own outcomes.

## Released sava-build 21.5.35 — 2026-09-12

All three plugin pins now read the published `software.sava:sava-build:21.5.35`. In the
root build, `:sava-core:savaBuildIdentity` reported that resolved coordinate, the
Gradle-cache path of the loaded jar, and JAR SHA-256
`1502c1c61ac55bc3cb28d65332a80c15c97319f00df43b4f3ee60092bce6d844`; the separate JMH
build registers no identity task and was exercised by a fresh configure and compile
against the same pin. Every adoption invocation passed an empty `-PsavaBuildLocalRepo=`,
and the identity's "local override: not verified" line records that no local test
publication was resolved — it is not a provenance failure. `gh attestation verify` bound
that JAR (with its sources and javadoc jars) to a SLSA v1 provenance statement signed by
`.github/workflows/gradle_plugin_publish.yml` at `refs/tags/21.5.35`, source commit
`0624cb9e7e8c571d4bbf3ff73b6218763f824663`.

The installed template digest is unchanged at `714041431f01`:
`hardeningAgentTemplateDiff` reported that the bounded block matches, an independent
byte comparison of the printed block against `AGENTS.md` agreed, and
`agentsTemplateInSync` passed, so the marker was retained without a bullet-by-bullet
reconciliation.

Of the 21.5.33–21.5.35 changes, the ones that reach this repo are richer fuzz receipts
(schema 5, binding each target's retained logs and source identity), the aggregate
certification manifest's completion barrier, and reviewed key-subset pruning;
sava-build's CHANGELOG and the installed `hardeningHelp` are the authorities on the
details. Nothing in the range touches a baseline, a timeout set, or the PIT/ArcMutate
toolchain — sava-build's version catalog is unchanged across it — so no
`BaselineRebase` was expected.

`test --rerun check` executed 1,675 tests — sava-core 764, sava-rpc 896, sava-vanity 15 —
with 0 failures and 0 errors and no test task restored from cache; the two skips are the
environment-gated `LiveV1ValidatorCheck` and `LiveMainNetDriftCheck`. JMH compilation
also passed; no benchmark campaign was run. This entry records no mutation or fuzz
observation of its own: the release checklist's `:hardeningCertifyAll` and bounded
`fuzzAll` campaigns run against the commit that carries it, and their machine-local,
git-ignored receipts under `.pitest-history/` record their own outcomes.

## Released sava-build 21.5.32 — 2026-09-05

All three plugin pins now resolve the published `software.sava:sava-build:21.5.32`
artifact, including the separate JMH build. Dependency refresh confirmed the
GitHub Packages artifact; its JAR SHA-256 is
`ef174f509d8f83a84b6669e47b59d41a9619daa09d70824ce75ba5ed8dbb1a0f`.
Every adoption invocation explicitly cleared `savaBuildLocalRepo`. The installed
agent template was reviewed and synchronized at digest `714041431f01`.

The first public `:hardeningCertifyAll` invocation refused all 15 recorded
toolchain transitions together before child PIT execution. Each named suite then
received a full history-free observation and an individual `BaselineRebase` run,
moving PIT `1.25.9` to `1.30.0` and ArcMutate base `1.7.1` to `1.7.2`.
All 15 accepted CSVs remained byte-for-byte unchanged: **682 rows, 459 unique
line-less keys, and 375 existing `untriaged` rows**. No new acceptance debt was
observed. Duplicate siblings, reasons, timeout records, and the committed
ArcMutate certificate were preserved. Borsh and Crypto still have no accepted
records; they are part of the 17-suite certification inventory, not extra rebases.

The 15 initial transition observations produced **7,876 mutants**: 7,303 `KILLED`,
303 `SURVIVED`, 258 `NO_COVERAGE`, and 12 audited `TIMED_OUT`, with no invalid
outcomes or new unaudited timeouts. These are transition observations, not a
release certification. JMH compilation also passed; no benchmark campaign was run.
The existing local certification and fuzz receipts record their own later outcomes.

## sava-core

| Suite | Target | Notes |
| --- | --- | --- |
| `pitestBorsh` | `core.borsh.*` | Baseline empty — keep it that way. |
| `pitestEd25519` | `core.crypto.ed25519.*` | |
| `pitestEncoding` | `core.encoding.*` | |
| `pitestTx` | `core.tx.*`, `core.accounts.lookup.*` | Carries the largest triaged population. |
| `pitestToken2022` | `core.accounts.token.*` | |
| `pitestMeta` | `core.accounts.meta.*` | |
| `pitestDecimal` | `core.util.*` | |
| `pitestCrypto` | `core.crypto.*` | Excludes the `ed25519` subpackage, which has its own suite — the `crypto.*` wildcard spans dots. |
| `pitestVanity` | `core.accounts.vanity.*` | Widened from a `Subsequence*` allowlist 2026-08-04; its audited timeout set is the price (members and causes in `sava-core/config/pitest/README.md`). See below. |
| `pitestAccounts` | `core.accounts.*` | Top-level only: every sub-package with its own suite is subtracted, since the wildcard spans dots. |
| `pitestSysvar` | `core.accounts.sysvar.*` | Parsers over untrusted account data. |
| `pitestPbkdf` | `core.accounts.pbkdf.*` | Tests pin PBKDF2 to `MIN_ITERATIONS` and lock around Argon2id; keep that or the suite cost multiplies by mutant count. |
| `pitestPrimitives` | `core.rpc.*`, `core.programs.*`, `core.serial.*`, `core.zk.*` | The small cross-cutting types belonging to no larger package. |

### `pitestVanity` — the allowlist, retired 2026-08-04

This suite used to allowlist `core.accounts.vanity.Subsequence*` instead of taking
the package, on the argument that the mask workers search an unbounded loop, so
every mutant breaking the match predicate would run to the PIT timeout rather than
fail fast — a timeout window per such mutant. The note closed by naming the fix:
"giving the workers a bounded-attempts seam so a broken predicate fails fast;
`maxSearches` already exists for exactly that and could let the suite widen to the
package."

**It already had one.** `BaseMaskWorker.searchExhausted(attempts)` is that seam,
and its javadoc names tests as the reason it exists ("callers that cannot afford
that — tests, and any caller wanting a deadline — cap the number of key pairs
generated"). `MaskWorkerTests` has been driving every worker with a finite
`maxSearches` all along. The argument was stale rather than wrong: it described
the code before the seam landed and was never re-measured afterwards.

The committed audited-timeout set for the suite holds the
`MaskWorker`/`BeginsWithMaskWorker` search-loop keys, all `cause:liveness`, audited in
`sava-core/config/pitest/README.md` — that set, not a count, is the present price
of mutating the package, and widening the suite closed the last ownership gap in
this module.

Historical measurement, 2026-08-04, on the source of that date: **235 mutants,
73% detected, 9 timed out** — not a timeout per predicate-breaking mutant. Eight
of those nine were one family with one cause (the `for (;;)` search has exactly
two exits, and each mutant disables the cap that is the only one a test can
reach); the set has since narrowed as members were repaired or retired under the
plugin's fresh-evidence rules.

Reusable lesson: **an exception argued from a code property expires when that
property changes.** This one outlived its cause by however long it took someone to
re-run the measurement — which is the same rule the `pitestClient` transport
expiry taught, applied to a scope decision instead of an acceptance.

### `pitestDecimal` — plain `STRONGER` on purpose

`EXPERIMENTAL_BIG_DECIMAL` / `EXPERIMENTAL_BIG_INTEGER` were tried here and
generate **nothing**. They only rewrite the `(BigDecimal)BigDecimal` arithmetic
methods — add, subtract, multiply, divide, remainder, min, max, abs, negate,
plus — and this package's only arithmetic is `movePointLeft`/`movePointRight`,
which take an `int`. No package in the repo currently has a call site those
mutators can reach, so do not re-enable them on a hunch.

## sava-rpc

| Suite | Target | Notes |
| --- | --- | --- |
| `pitestResponses` | `json.http.response.*` | Accepted families are argued in `sava-rpc/config/pitest/README.md`. |
| `pitestClient` | `json.http.client.*` | Coverage debt cleared 2026-07-31; see below. |
| `pitestWs` | `json.http.ws.*` | Seeded at 50%, worked to 73% same day; see below. |
| `pitestEncoding` | `json.*`, `json.http.request.*` | Added 2026-08-04 to close ownership; subtracts the three sibling suites' packages, since the wildcard spans dots. |

### `pitestResponses` — invalid observation and successful retry, 2026-09-05

The first response-suite attempt during the compatibility cleanup review produced
605 mutation records: 596 `KILLED`, eight `SURVIVED`, and one `RUN_ERROR`.
Verification rejected the report and the build failed. The invalid record was
`software.sava.rpc.json.http.response.HighestSnapshotSlot.parse`,
`VoidMethodCallMutator`, removing the call to `JsonIterator.testObject` from the
single-argument parser. Its observed locator was source line 12, bytecode index 11,
block 1; those are diagnostic coordinates, not the baseline identity. The failed
XML was saved locally at `/private/tmp/sava-review-rpc-run-error.xml` before
retrying, preserving its method descriptor and mutation metadata for comparison.
That temporary capture supplements the durable coordinate recorded here.

A separate full history-free retry produced 605 mutants: 597 `KILLED`, eight
`SURVIVED`, and no invalid statuses. The same mutation descriptor, index, and block
were `KILLED` by `ParseRpcResponseTests.getHighestSnapshotSlot`; the ratchet passed.
This records a failed execution followed by a successful observation at the same
coordinate. It establishes neither load nor memory as the cause, and the failed
report supplies no baseline or certification evidence. No accepted or timeout
membership was changed on the strength of this incident.

### `pitestClient` — the debt is deliberate and documented

Registered over the whole package and worked from 54% to 89% rather than being
narrowed to fit. What remained after that was two dozen survivors (triaged for
equivalence) and 39 `NO_COVERAGE` — almost all the `sendPostRequestNoWrap` /
`sendGetRequestNoWrap` / `sendGetRequest` transport paths, which
`RpcRequestTests` never enters because it routes everything through
`sendPostRequest`.

**Coverage debt cleared 2026-07-31** by the scaffolding the acceptance named:
`JsonHttpClientTransportTests` (a local echo server answering with the method
and path it saw, so payload assertions pin the built request end to end;
wrapped-vs-no-wrap pinned by whether the parser receives a
`ReadHttpResponse`), plus `StubHttpResponse`-driven tests for the
never-constructed parser controllers and ordinary `registerRequest` cases for
the `Transaction`-taking simulate overloads. 581/601 (97%), zero
`NO_COVERAGE`, 20 baseline rows. The same pass withdrew the `checkResponse`
`< 200` "unreachable in-harness" acceptance — a 199 is constructible with the
stub the suite already owned; the raw-socket escape hatch was never needed.
The log-and-rethrow tails surfaced by the new coverage were first read as
logging-only, then killed the same day through the JUL backend (`TestLogs`,
the ws funnel's technique) once a second read noticed the logged status and
body are the *only* record of what the provider sent — the rethrown exception
is the JSON parser's own. One `# dead null arm` acceptance remains from that
family. Reasons are grouped by family in
`sava-rpc/config/pitest/README.md`.

Exclusions must name `*Check*` and `Stub*` as well as `*Test*`: test sources share
this package and shared fakes are named for their role. Trailing wildcards
throughout, per HARDENING.md — `*Check` would stop matching the moment a drift
check grows a nested helper. The verify task warns if this regresses.

**The builder's omitted-value branch — killed 2026-07-23.** The template's new
"build the subject inside the test body" rule sent a re-read through the one
`SolanaRpcClientBuilder` row in the baseline
(`createClient,31,RemoveConditionalMutator_EQUAL_ELSE`), which had been carried
with no written reason in the README. It was not equivalent and not the
field-initializer trap either: `SolanaRpcClientBuilderTests` already builds a
client per `@Test`, but *every one of them* passed an explicit `httpClient(...)`
so it could assert the instance came through, leaving the `this.httpClient ==
null` fallback — what an unconfigured client actually talks over — driven by no
test. `anOmittedHttpClientDefaultsToANewOne` builds without one and asserts the
client supplied its own; the class went to 29/29. The generalisation worth
keeping: a builder test that always configures a value cannot see the default it
replaces, so each defaulted field needs one build that omits it. The killed row
was then pruned from the `client` baseline with what is now
`pitestClientBaselinePrune` (then spelled `-PpruneMutationBaseline`).

### `pitestWs` — the clock seam, and the background-thread ceiling

Registered 2026-07-21 together with the `NanoClock` seam
(`SolanaRpcWebsocket.Builder#clock`, mirroring ravina's
`software.sava.services.core.NanoClock`): `SolanaJsonRpcWebsocket`'s reconnect
throttle and ping pacing previously read `System.currentTimeMillis()` directly,
so the package could not meet the determinism requirement and was left without
a suite. The clock lives in the `ws` package deliberately, so this suite
mutates it; `NanoClockTests` (ported from ravina) covers it, and the reconnect
tests step a `TestClock` over the throttle and ping windows instead of waiting.

Seeded at 50% detected (247 entries), worked the same day to 73% (138 entries)
— per-family acceptances and the remaining debt are in
`config/pitest/README.md`. The check-loop executor is injectable
(package-private setter on `SolanaRpcWebsocketBuilder`, reached by casting the
builder — deliberately not public API; null creates the classic dedicated
single-thread executor, tracked with `internalExecutor` so `close()` shuts
down only what it owns and merely signals an injected executor's loop to
return its thread). Landing the seam also fixed two real defects in the loop:
it busy-spun — lock, throttled no-op, unlock — for the whole window between a
subscription's send and its confirmation, and it never exited after `close()`,
stranding the non-daemon thread. Constructor-driven tests inject a
`RecordingExecutor` (captures the loop task, never runs it), so no background
thread races clock-stepped assertions; builder-path tests still run real
internal executors. `connect()`'s deferred branch has its own seam — a package-private
`scheduler(ScheduledExecutorService)` on the builder, null defaulting to the
classic `CompletableFuture.delayedExecutor` (the shared JDK delayer; the
check-loop executor cannot host deferred connects because its single thread
is occupied by the loop for the websocket's lifetime). With a
`RecordingScheduler` the window boundary, remaining-delay arithmetic, and
deferred `lastWrite` write were pinned deterministically, leaving one
classic-path body row (`lambda$connect$0`) accepted at the time; that mutation site
has since been removed. Fakes are named `Recording*` and excluded alongside `*Test*`
(which also matches `TestClock`).

The websocket subscribe pipeline (ready set, deadline floor, `registerAll` scopes,
opt-in batching with its loss fallback and single-subscribe budget; 2026-11-05 to
2026-11-07) met the gate after the local reviewer's "clean", history-free, on the tree
pushed: 1,527 mutants, 1,457 detected, 70 survived, every one an accepted row, 0
no-coverage, 3 timed out, the audited `runLoop` liveness set. The gate's first run on
the branch had reported 2 no-coverage mutants, the exception-path `unlock` copies of a
lock block nested inside `registerAll`'s exit `finally`, which javac duplicates onto
both exits of the `try`; the block moved into `wakeCheckLoop()`, where PIT folds the
copies as it does for every other lock block, and no run since has reported one. One
survivor was accepted while the branch was in review, a `MathMutator` on a
received-message count that an earlier draft of the batching fallback compared for
equality; the owner's fallback decision removed the count, and the row left through
`pitestWsBaselinePrune` before the push, two matching fresh history-free previews and
the writer's own run, so no row was added or removed on net. The writers refreshed the
line tags of 69 of the 70 rows from their own fresh runs; the pairing reports named
sibling keys with mixed labels, and the code text at every kept row's new line was
compared with the text at its old line and found identical, so no label rotated and
none was edited. One load flip is recorded in the README's ws history note, not
audited. `mutationOwnershipAudit`: 291 classes owned, 0 declined, the new nested
record `SentBatch` among them.

## sava-vanity

Has a test source set (`EntrypointTests` — system-property parsing, key-path
resolution; `VerifyKeyTests` — saved encrypted properties recovery, expected-address
matching, explicit legacy Docker password decoding, heap preflight, and signing checks
that require both verifiers to accept the original and reject a changed message;
`VerifyKeyLauncherTests` — the Bash launchers against isolated process stubs) but no
PIT suite. Injected verifier/signer failures are asserted through the command runner;
removing its signing block must fail those tests. The launcher tests run in the module's
ordinary `test` task, so `check` covers them: `LauncherHarness` copies `verifyKey.sh` and
`genKeys.sh` into a directory tree of hostile names and stubs `java`, `docker` and
`gradlew` with Bash scripts that record their arguments, the password variable and the
three JVM-option variables, distinguishing an unset variable from an empty one. Both
scripts, the host shell's version and the kernel release are declared inputs of `test`, so
an edited script or a different host shell re-runs it rather than restoring a cached result.
Launcher coverage includes the exact verifier module and local/Docker heap arguments,
overflow and final heap-option precedence, clearing runtime JVM environment overrides,
UTF-8 locale preflight, physical parent-directory resolution through symlinks and `..`,
and Docker rejection of commas, double quotes and newlines in key paths.
The cases that need a real terminal — the launcher's `-t` check before `docker run -it`
and the verifier's console prompt — use `Pty`, a pseudo-terminal opened through the FFM
linker (`posix_openpt` and friends in libc); `test` therefore grants native access to the
patched `software.sava.vanity` module and `testVerifyKeyRuntime`, which runs on the class
path, to `ALL-UNNAMED`, and no external utility such as `script(1)` or Python is involved. `:sava-vanity:check` and root `check` therefore
require a POSIX host with `/bin/bash`; Windows is unsupported. On Linux the test tasks
pin the test JVM's locale to `C.UTF-8`, because the JDK encodes child command lines and
environments with the locale's charset (`sun.jnu.encoding`, not overridable) and a
non-ASCII password would otherwise reach the launcher as `?` under `LC_ALL=C`; the
harness fails with that explanation when a JVM runs under another encoding.
The opt-in `testVerifyKeyRuntime` task runs `VerifyKeyRuntimeTests` (tagged `runtime`
and excluded from `test`) from the same source set on the class path against the built
jlink image, exercising the JVM's environment and real console input with public RFC
8032 fixtures generated in-process; `-PverifyKeyDockerImage=<existing-image>` adds
Docker and `-PverifyKeyRuntimeTimeout=<seconds>` widens the per-invocation bound. The
task builds the image, is never UP-TO-DATE, and needs Docker plus an existing explicitly
selected image for the Docker cases, which it does not build.
It is an application module whose `module-info` exports nothing, so its helpers are
package-private by choice rather than by accident.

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
- **Unowned packages — closed 2026-08-04, this edge is gone.** The candidate
  plugin's `mutationOwnershipAudit` put a number on what "deliberate scope decision"
  had been costing: **56 production classes** owned by no suite — 45 in sava-core
  (`accounts` 11, `accounts.vanity` 11, `accounts.sysvar` 9, `accounts.pbkdf` 6,
  `rpc` 3, `serial` 2, `programs` 2, `zk` 1) and 11 in sava-rpc
  (`json.PrivateKeyEncoding` and its nests, `json.PublicKeyEncoding`,
  `json.http.SolanaNetwork`, and six `json.http.request` enums). All 56 were
  closed by **targeting** them — four new sava-core suites, one new sava-rpc
  suite, and the `pitestVanity` widening — so the repo carries **no**
  `declineExclusionAudit` record and the audit reports 0 explicitly declined in
  both modules. The cost was 413 seeded `# untriaged` rows in sava-core and 17
  in sava-rpc, itemised in each module's `config/pitest/README.md` (sava-rpc's 17 were
  triaged and pruned on 2026-09-05, recorded in git history); that debt is
  now visible instead of invisible, which is the whole point. What a clean gate
  still says nothing about: **sava-vanity's application module**, which registers
  no suite at all.
- **The ws suites' timing seams have a background-thread ceiling** — the
  check-loop mutants that leave the loop no finite completion are the audited
  `cause:liveness` timeout set, not ordinary kills
  (`sava-rpc/config/pitest/README.md`, "Timed-out mutants (audited set)").
- **`pitestClient`'s 39 `NO_COVERAGE` transport rows — expired 2026-07-31.**
  The escape was attempted and it worked: the whole family fell to the
  transport harness (`pitestClient` section above), a same-day demonstration
  of why unreachable-has-an-expiry-date. The suite's remaining blind spot is
  the ordinary one — its argued acceptances, in `sava-rpc/config/pitest/README.md`;
  the parse-failure diagnostic logs are asserted through the JUL backend and no
  longer count among them.
- **Excluded main-source classes**: none. The git-ignored `Integ` driver lives
  in the test sources and is kept out of the recompile (below); fuzz harnesses
  are test-source and auto-excluded by the plugin.
- **No JPMS services** (verified 2026-07-22), so the class-path/module-path
  divergence PIT introduces is currently moot — revisit if a service is ever
  declared.

## Per-package hardening history

The per-surface notes — what each package's fuzz corpus covers and which
invariants are asserted where — live in the hardening sections of `AGAVE_SYNC.md`,
alongside the canonical sources they mirror. The reasoning behind accepted mutants
lives in each module's `config/pitest/README.md`.

## Mutation-testing campaign — 2026-10-07

The process had moved a long way since the baselines were seeded, so a read-only audit
of the whole setup against the 21.6.5 process ran first (six lenses: suite config,
debt inventory, audited timeouts, test determinism, fuzz, notes and docs; each finding
checked by two refuters). What it found, and what closed the same day:

- **Suite configuration.** The build-file `-PtrialMutators` hook reused the plugin's
  property and had overwritten the real reports of every suite it ran; it is gone and
  trials go through `pitestMutatorTrial`. The hand-written `*Fuzz*` exclusion globs
  duplicated the plugin's own harness exclusion and left. Test fakes named for their
  role are excluded by name with a trailing wildcard (`FixedSeedSecureRandom*`,
  `QuietWsLogging*`). `pbkdf` gained `EXPERIMENTAL_NAKED_RECEIVER` from the measurement
  recorded under "Mutator-set trials". The timeout-budget comments in both build files
  no longer quote measurements; the ranking is re-taken above.
- **Baselines.** The sava-rpc `client`, `ws` and `responses` records carried every row
  that had ever been killed or retired, because no writer could retire by key until
  21.6.2; the keyed prunes removed them, and only the three ws keys blocked by live or
  protected siblings remain (`sava-rpc/config/pitest/README.md`, "Retained rows and the
  writer gap"). The `# logging only` acceptance was killed through `TestLogs` on the
  same reading that had withdrawn the client log-and-rethrow acceptance. In sava-core
  the seeded `# untriaged` debt of `accounts`, `sysvar`, `pbkdf` and `vanity` was
  worked down by a test campaign per package (every builder setter, the ranged and
  `char[]` key overloads, key-pair validation; sysvar write round trips at two offsets;
  the properties and JSON envelope forms, the password guard, salt and IV draws and key
  wipes; the generator API on an inline executor) and the unscoped prunes retired what
  died. `sysvar` now detects its whole population, so its prune removed the record and
  its provenance pair together (the no-record state `primitives` and rpc `encoding`
  already sit in); `pbkdf` keeps only argued families.
  The four `accounts` tombstones left once the two uncalled private `verifySignature`
  overloads holding their keys' live siblings were deleted.
- **Audited timeouts.** `ws` `closed ORDER_ELSE` never met the liveness precondition
  (a synchronous reader existed) and left the audited set; the two `runLoop` members
  now carry the synchronous-reader argument they owed. `AddressLookupTableOverlay`
  `keysToString` was refactored from an offset cursor to a counted range, so the tx
  suite has no member. The four `vanity` members and the `Jex.isValid` member are
  killed deterministically by draw and call budgets on the test fakes; their lines
  wait on the three-run quiet notice. `Ed25519Util.scalarMultBase IncrementsMutator`'s
  argument was corrected to the int wraparound it really is, and the owner chose the
  refactor: the comb walk is driven by a window index into a constant shift table, so a
  reversed or overrun step subscripts outside it and throws on its first bad window
  (verified with instrumented traces identical to the old walk over the RFC 8032
  vectors, and hand-applied mutants dying in milliseconds).
- **Determinism.** The Base58 and Jex differentials draw from fixed seeds; the pbkdf
  tests take salt and IV from a seeded fake; `PreV1InterfaceShapeTests` resets its key
  counter per test; `SignerTest` no longer derives at default PBKDF2 cost in a loop
  whose subject is a refusal.
- **Fuzz.** `TransactionSkeletonFuzz` judges each parse path on its own, so one
  tolerated throw no longer skips every cross-path check, and it cross-checks the fee
  payer against the signer keys and the included accounts. That found a header
  declaring zero required signatures reading the blockhash as its fee payer and
  shifting every account down a slot (`NoSignerHeaderTests`); the guard that refuses it
  mirrors the one `#58` added for the opposite contradiction. Jazzer `slow-unit-*`
  artifacts are ignored so a slow input cannot refuse a fuzz receipt.
- **Licensed engine as the population of record.** The baselines were first written
  under the stock engine, and a dozen or so rows (nine ws, one client, one responses,
  plus the ws rows blocked at the same keys) had no licensed counterpart and were
  reported unmatched on every run under a rule that absence under one toolchain is not
  a kill. The owner settled on 2026-10-07 that the licensed toolchain is the
  population of record, so those rows left through the unscoped prune writer after
  two matching previews per suite; `AGENTS.md` carries the rule. Two rows that had
  carried retained labels matched live licensed mutants all along and were relabelled
  into the families that argue them (the sava-rpc README's ws history note).
- **Vanity counter.** The campaign's generator tests showed `numSearched` leaving out
  every matched key (a worker flushed its misses on a match and never the match) and
  the last `checkFound` stretch of a worker stopped by another worker's find. Both
  now count, so the CLI's `[numSearched, numSearched + numThreads * checkFound)` range
  holds; the owner asked for the fix.
- **Transport tests on the seam.** The four real-clock tests in
  `JsonHttpClientTransportTests` (sleeps, elapsed-time checks, 200 ms timeouts, bounded
  gets) now drive the deadline through the package-private scheduler seam with a
  recording scheduler and an observing `HttpClient`: which routes arm the timer, with
  what delay, and what firing it does are assertions, and a stalled body is released by
  the test instead of timed. The four went from about three seconds to milliseconds;
  the owner chose this over excluding them from the suites.
- **Oracle slice 1.** The `# literal return equivalent`, `# capacity math` and
  `# request debug only` families name their oracles (`SubscriptionResultContractTests`,
  `ReassemblyCapacityTests`, `JsonHttpClientRequestTests`), with the shape-search
  discipline applied to each claim. Two outcomes were not acceptances: the ws
  `ensureCapacity` shift sibling turns doubling into an exact fit (a complexity change,
  not a constant factor) and is killed through a package-private capacity seam; and
  `JsonUtil.toJsonIntArray`'s sizing hint wrapped at the top of its domain (an
  `OutOfMemoryError` from 2^29 - 1 elements, a `NegativeArraySizeException` from 2^29),
  fixed with a long computation clamped at the VM's array limit and pinned at the
  boundary, which kills the responses `# capacity math` family outright. Later slices
  take the remaining owed families.
- **Docs.** `AGAVE_SYNC.md`, `CONVENTIONS.md` and this file lost stale counts, a weekly
  fuzz schedule that no longer exists, a claim that no test starts a thread, and
  pointers at retired families; `CONVENTIONS.md` gained the log and clock seams and the
  decrypt key-array zeroing trap.

### `RUN_ERROR` under external load — 2026-10-07

Three consecutive runs of the responses suite that afternoon (17:18, 17:29, 17:30)
each ended with one `RUN_ERROR`, at a different coordinate every time
(`EpochSchedule.parse` `NullReturnValsMutator`, `LatestBlockHash$Parser.test`
`RemoveConditionalMutator_EQUAL_IF`, `InflationGovernor$Parser.test` `SwitchMutator`),
PIT's only words being "Minion did not start or died during analysis", with no minion
output and no `hs_err` file. The machine's load at the three starts was 32, 49 and 45
on ten cores, and swap stood at 6.5 of 8 GiB with 1.4 million pageouts, all from other
processes (two IDEs at 4.3 and 3.7 GiB resident, a browser, an indexer). Earlier the
same day the same shape had appeared once in ws (`NanoClock$1.nanoTime`) and twice more
in responses, each time under a load of 25 to 38 while agents ran tests, and each time
the quiet re-run was clean. A clean responses run sampled every two seconds showed
PIT's own footprint: the plugin's four worker threads give at most six JVMs (the main
process, the coverage minion and four mutation minions), peaking at 620 MiB for one
process and 1.8 GiB in aggregate, with swap flat, while the load from outside swung
between 10 and 68.

Reading, per `HARDENING.md` ("Invalid execution outcomes are not mutation results"):
a generic minion death whose coordinate moves run to run is an aggregate-contention
observation, not a repeatable coordinate; the environment was oversubscribed three to
seven times and swapping, and PIT's own memory is a small fraction of the machine's,
so neither `threads` nor `minionJvmArgs` is retuned. Responses shows it first because
it has the largest test set and fixtures, so its minions take longest to start. The
operational rule that follows: take previews, prunes and gates when `vm.loadavg` is
under about ten, and when a `RUN_ERROR` lands, record the coordinate and the load and
retake the observation quiet instead of retrying under the same load. Every record
written that day came from a clean run.

**Superseded 2026-11-20, for a `RUN_ERROR`.** Do not wait for the load to fall before
retrying one. Since sava-build 21.8.9 (`91ec659`, `851c042`) the instruction is the one
in `AGENTS.md` ("Verifying your own work"): copy the attempt's `pitest.stderr.log` and
write the coordinate down, read the log before the coordinate, and re-run once,
history-free, without waiting for a quiet machine, unless the refusal says the run was
already the plugin's own repeat, in which case read both attempts' logs first. The deaths
above have the shape that sava-build's casebook ("The minion PIT never heard from") later
showed, on macOS, to come from a port collision rather than from load: there, load
explained nothing, and such a row names the mutant PIT marked as it launched the minion,
not one whose tests ran. Whether these October deaths had that cause was not checked. The
reading above stands as the record of that day, not as guidance.

### Open items after the campaign

- **Oracle slices 2 and later: done the same evening.** Every accepted family in the
  sava-rpc README now names its oracle. The pass ran as six worktree-isolated agents,
  each followed by a refuter that tried to construct counterexamples and hand-applied
  every claimed kill; the refuters overturned five ws acceptances (now killed, listed in
  the rpc README's ws history notes), corrected the wording of a dozen more, and found
  three defects in production that the fixes below closed with regression tests: the
  account notification path scanned the rest of `result` for `subscription`, so a
  member of that name inside `result` redirected the notification to another
  registration; a keyed notification whose `params` lacked `result` or whose `result`
  lacked `context` was scanned past its end, so a top-level member could be delivered
  under a registration; and the generic `subscribe` accepted a null key late enough to
  leave an empty namespace resident. Four rows of one ws key had carried another
  construct's label since the positional retags and were relabelled by hand.
- **Untriaged remainders: done the same evening.** The accounts and vanity rows were
  triaged row by row with the same agent-and-refuter shape. accounts: every
  `Signer.fromProperties` and `encryptKey` branch, `PublicKeyBytes`, `readPubKey`, `l`,
  `createProgramAddress`, `createDedicatedSigner` and `createPDA` are killed; the
  `validateKeyPair` calls on pairs the method itself derived and the decrypted-secret
  wipe are argued (three families). vanity: the `queueResult` self-checks and key-file
  branches, the poll branch and `clearSecrets` are killed, two of them through a test
  that briefly installs a rejecting Ed25519 provider (`@Isolated`); the refuter's
  long-tail counterexample turned the two packed-offset acceptances into kills; one
  library self-check is argued. The owner's "later" became "now" when asked why items
  stayed open.
- **Timeouts that were kills in disguise.** The new ws tests changed the order in which
  PIT reaches the tests covering three long-killed mutants, and three older classes
  parked under them instead of failing: unbounded `join()`s on connect attempts that a
  dropped completion bridge never settles, and two parked-cycle tests whose helper thread
  waits on a lifecycle lock that a dropped `unlock()` leaves held. Each now asserts the
  attempt is settled before joining (the repository's own idiom, applied everywhere the
  attempt is synchronous; the one real 25 ms wait is bounded), or that the test thread
  holds no lock before starting the helper. The ws suite is back to its three audited
  members; the lesson is that a test which can only pass or hang is a timeout waiting
  for a reordering.
- **Quiet retirements: done.** The four vanity cap members, `Jex.isValid`
  `IncrementsMutator` and the two `scalarMultBase` members read `KILLED` on every fresh
  run (five to seven in a row) and under the quality gate, the verify emitted its
  three-run quiet notice for each, and the membership lines were removed by hand with
  their arguments moved to History; the vanity and encoding audit files went with their
  last lines, and `pow2523` is the ed25519 suite's one member.
- **`generateTestSupport`: closed, stays off.** The hand-rolled harnesses (the request
  tests' loopback `HttpServer` base, the transport and cancellation sockets, the
  websocket lifecycle threads and recording executors) are deterministic,
  mutation-tested and specific to what they drive; the generated `ConcurrencyHarness` /
  `Ports` / `LoopbackHttpServer` / `JulRecorder` set adds no capability sava lacks and
  migrating onto it would be churn without a defect behind it. Turn it on only when a
  new harness is needed, and then for that harness.
- **JDK 26 stall path: closed by design.** The JDK's own timeout ending a stalled body at
  one request timeout is the JDK's contract and is observable only with a real wait,
  which the suites forbid; sava's part of it, the timeout carried on the built request,
  is asserted directly by the transport tests. Nothing to revisit unless the toolchain
  moves to JDK 26 and that behaviour becomes sava's to pin.

Decided by the owner the same day: the zero-signer fee-payer guard stays; the
real-clock transport pins in `JsonHttpClientTransportTests` are rewritten onto the
scheduler seam; `scalarMultBase`'s window walk is refactored onto an array index; the
sava-rpc families whose oracle is still "owed" are worked in slices, cheapest first;
the remaining `# untriaged` rows in `accounts` and `vanity` wait for the reviewer and
gate on this range. `generateTestSupport` was closed as recorded above; nothing from the
campaign is still open.

### Review delta — 2026-10-07

The local reviewer's pass over the range returned five findings, each confirmed against
the source and fixed on top of it; none was refuted. One acceptance was wrong: pbkdf's
`# wipe preceded by the JCE` held only on paths that reach `Cipher.init`, and a null IV
throws from the `GCMParameterSpec` constructor first, so on that path the `finally` wipe
is the only zeroing, a recording derivation observes it, and the new test kills the mutant
(the pbkdf History entry has the detail). Three ws rows carried another construct's label:
the retag taken after the parser fixes had rotated two rows of the `onWholeMessage`
`EQUAL_IF` key again, and the surviving `recordFailedPing` row kept its killed sibling's
label, which the README label check accepted because that literal still stands in a
History note. Two scans caught nothing else and are the check to repeat after every retag
or prune: each row's tagged source line against the construct its family argues, and each
label against the README with the History sections excluded. A candidate for sava-build,
not done here: the label check itself should skip History. The zero-signer finding's two
inputs are committed as seeds (`no_signers_*` under `fuzz/txSkeleton`) that
`NoSignerHeaderTests` asserts byte for byte and the generated replay feeds to the harness
on every `check`; and two javadocs were qualified (`toJsonIntArray`'s `String`-limit bound
is the worst case, and a duplicate subscription is the same key at the same commitment, or
under the same notification method).

## Mutator-set trials

`STRONGER` is the default everywhere. Per HARDENING.md ("the mutator set bounds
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
not fluent receivers. In the 2026-07-22 trial, 219 of the
248 fires died against existing tests on the first run; new tests killed 14
more, and 15 were accepted with reasons (9 in `client`'s documented
never-entered transport family, 1 `responses` position-equivalent, 5 `ws`
fallback-funnel redundancies — each in its module's `config/pitest/README.md`).
The kills closed three real gaps, all same-day: response parsers' unknown-field
`ji.skip()` branches were only ever exercised with nothing after the skipped
value (`skippedValuesLeaveTheIteratorAligned` now trails every skip with a
field that must still parse), websocket notification parsing was never fed
reordered-field messages (`reorderedNotificationFields`,
`unknownGenericSubscriptionIdUnsubscribes` — which also killed three
previously accepted rows), and `InstructionRecord.toString`'s
`indent(4).stripTrailing()` formatting was covered but unasserted.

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

## Multiset baseline migration — 2026-07-23

The plugin's ratchet compared baseline rows as a *set* until 2026-07-23; it now
compares multisets, because one compound condition emits a mutant per operand or
branch direction at the same `class,method,line,mutator` key (and a single
`MathMutator` key can cover two different operations on one line). A collapsed
row meant a killed sibling could regress to `SURVIVED` and be absorbed by its
already-accepted twin — a hole in the ratchet, not an ergonomic nit.

Migrating all twelve suites materialized **18 previously absorbed copies**, and
nothing else: every one sat at a coordinate already in the baseline, no suite
gained a new coordinate.

*Postscript (line-less keys, 2026-08-01):* the multiset doctrine is unchanged
and the key it applies to is now `class,method,mutator,STATUS` — lines left
identity entirely, so the copies above are told apart by their `# line` tags
rather than by the key. Sibling copies still repeat legitimately and still
must never be hand-deduped.

| Suite | Copies | Where |
| --- | --- | --- |
| `ed25519` | 1 | `car25519:367` — the two `long -` → `+` bias terms |
| `encoding` | 4 (+1) | `Base58` `toLimbs:116/129/142`, `beginMutableEncode:377`; the extra is a `limbsLength:94` copy that had been reading `TIMED_OUT` |
| `client` | 1 | `checkResponse:32` — **killable, not equivalent** (below) |
| `ws` | 9 | `removeDanglingSub:363` (×2), `lambda$queueUnsubscribe$0:384`, `onClose:1061`, `programSubscribe:555`, `handlePendingSubscriptions:1004`, `ensureCapacity:928` |
| `responses` | 3 | `toJsonIntArray:57`, `RpcCustomError.parseError:58/66` |

Seventeen were the opposite operand of an already-triaged condition and joined
their existing family notes. The eighteenth was not: `client`
`BaseJsonRpcResponseParser.checkResponse:32`'s second
`RemoveConditionalMutator_ORDER_IF` is the `>= 300` operand, and the harness had
no case where an HTTP failure status carries a well-formed `result` envelope.
`resultEnvelopeUnderANonSuccessStatusIsRejected` pins that contract (the status
vetoes the body) and killed both it and the `ConditionalsBoundaryMutator` row on
the same line — the 300 case separates `>= 300` from `> 300`. So the migration
converted one silent acceptance into a test and shrank the `client` baseline by
a row. Details in the git history of `sava-rpc/config/pitest/README.md`.

`ws` was refreshed with the union writer, not the full
rewrite: its accepted `checkCycle:235` `unlock()` row read
`TIMED_OUT` in the migration run (removing an `unlock()` in a `finally` wedges a
later test rather than failing it), and a plain refresh would have dropped
flip insurance on the strength of a load-dependent detection.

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
`mutation.configureEach`. The factor went **up** while the constant went down on
purpose: load inflates a test in proportion to its own runtime, so proportional
headroom is the safe kind, and even the slowest suite keeps ~8× its quiet
runtime.

Measured, all twelve suites re-run against the migrated baselines: **every
status identical** to the default-timeout run, and the whole set finished in
3m06 against 8m47 (both `--continue`, both modules in parallel, so treat the
totals as indicative). The clean single-suite A/B is `encoding`, run alone
back-to-back with the report deleted between: **27s → 17s (-37%)**, same
1048/1072, same 24 survived, same 2 timed out. `client` (41s → 33s) and `ws`
(57s → 45s) came in at the ~20% the shared casebook predicts. `SURVIVED -> TIMED_OUT` drift in the verify output (the plugin stashes
each run's statuses under `<module>/.pitest-history/<suite>.statuses` and names
each newcomer's origin) is the signal that the constant went too low; raise it
back before suspecting the code. The exceptions this section first named have moved
on: `encoding` `Base58.limbsLength:94`, whose mutant inflated the allocation estimate
and flipped between `SURVIVED` and `TIMED_OUT`, was killed on 2026-08-05 by a value
oracle (`Base58LimbBoundTests`), and the `ws` check-loop mutants then read as detected
*by* timing out are now either killed or audited. Each module's
`config/pitest/README.md`, "Timed-out mutants (audited set)", holds the timeouts in
force and their causes.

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

The multi-second outlier the audit found that day, `SignerTest`'s PBKDF2
missing-property loop deriving six times at the default iteration count, was
cut to the minimum count the same day: its subject is the refusal, which runs
before any derivation. What remains above the plugin's 250 ms advisory is
memory-hard Argon2id at its default parameters: in `pbkdf` that is the subject of
the round trip, while the `accounts` missing-property loop still derives at the
default cost only because the minimum Argon2id parameters are package-private
constants of the pbkdf package (a small follow-up). Both run under the `argon2id`
resource lock. The budget argument is
unchanged: the factor scales with the test, so these suites keep the same
proportional headroom as the fast ones, and no `SURVIVED -> TIMED_OUT` drift has
appeared in any of them. The sava-rpc suites' slowest tests were the real-clock
transport pins in `JsonHttpClientTransportTests` (about a second each) until the same
day's rewrite onto the scheduler seam took them to milliseconds.

## Plugin knobs and generated scaffolding — what this repo uses

- **`recompileExcludes = listOf("Integ.java")` (sava-rpc).** The git-ignored
  `Integ.java` driver lives in sava-rpc's test sources, in its own package
  (`software.sava.rpc.json.http.client`), where it compiles but never reaches the
  jar or the ownership audit; the knob keeps it out of the PIT/Jazzer recompiles,
  so a checkout with it mutates the same classes as CI. A clean certification or
  fuzz campaign still refuses a git-ignored file in the main or test sources
  (sava-build 21.5.37+), so certify and fuzz from a clean `git worktree add
  --detach` of the commit, which has none, as the 21.6.1 adoption did. It sat in
  `sava-rpc/scratch/` from 2026-09-25 until it moved back on 2026-09-26.
- **`-PmutateOnly=<class-glob>`** is the iteration loop for killing a cluster
  (tests still run in full; the report is stamped `.scoped` and cannot touch a
  baseline). `pitest<Suite>Debt` ranks the remaining debt by class.
- **`generateTestSupport` stays off, for now.** The generated `ConcurrencyHarness` /
  `Ports` / `LoopbackHttpServer` / `JulRecorder` set has no consumer here because
  the tests that need such things predate it and roll their own: the request tests
  extend a base that starts a real `HttpServer` on a loopback port, the transport
  and cancellation tests open their own sockets, and the websocket lifecycle tests
  start checker threads and a fixed pool. The mutation-tested determinism story is
  still seams (`RecordingExecutor`, `RecordingScheduler`, `TestClock`), and the
  client parsers are driven through `StubHttpResponse`. Whether the hand-rolled
  harnesses should move onto the generated set is an open owner decision
  (audit, 2026-10-07); do not turn it on speculatively.

## Arcmutate incremental analysis — licensed 2026-08-03

Support landed in the sava-build plugin 2026-07-21 (licence requested from
arcmutate the same day — free for open-source projects). The signed OSS
certificate arrived 2026-08-03 and is committed at the repo root as
`arcmutate-licence.txt` with a `.gitignore` allow-rule, which is safe because it
is a signed certificate rather than a secret: its only fields are `expires`,
`keyVersion`, `packages` (`software.sava.*`), `type` (`OSSS`) and `signature`,
with no private subscription download endpoint anywhere in it — do not paste one
into this repo either. It expires 15/08/2027. Activation is the file's
presence: history files appear at
`<module>/.pitest-history/<suite>.hist` (git-ignored, survive `clean`), and each
assisted summary carries a `[history]` marker. Anything that writes or certifies
the record disables reuse by itself — `hardeningCertify` automatically, the
per-suite writer tasks by refusing a history-assisted report — so
`-PnoMutationHistory` is only the explicit override for other fresh runs. Wiring
was verified end-to-end with a dummy
licence file before the real one: config cache invalidates on the file appearing,
`com.arcmutate:base:1.7.1` resolves, PIT runs with `+arcmutate_history`, and
arcmutate's signature check rejects the dummy. A DIY changed-classes-only mode was
considered and declined: subsumed by history, and the savings did not survive
arithmetic (the coverage phase and JVM floor dominate every suite under ~30s).

**The licence changes the mutant population, and every baseline here predates it.**
Measured 2026-08-04 on identical `ws` code, holding everything but the certificate
constant: **605 mutants unlicensed, 573 licensed** — a 32-mutant difference, of
which 7 are rows this repo has accepted (all `RemoveConditional*` survivors in
`ensureCapacity`, `handlePendingSubscriptions` ×2, `lambda$queueUnsubscribe$0` ×2,
`onText`, `onWholeMessage`). The licensed run reports them as unmatched and offers
them as prune candidates; they are not kills, and pruning them would delete
argued acceptances that reappear the moment the certificate is absent or expires.
Read the first licensed run of any suite as a toolchain diff, not as source churn.

**That reading is now machine-checked rather than remembered.** Each record carries a
`<suite>-pitest-toolchain.tsv` sidecar binding PIT, the JUnit plugin, the ordered tool
artifacts, the ArcMutate base, and the certificate's own hash and expiry (2027-08-15),
so licence renewal, expiry, appearance or disappearance is an announced toolchain
transition that `pitest<Suite>BaselineRebase` adopts deliberately — it can no longer
arrive disguised as a pile of unexplained prune candidates. This repo asked for that
binding after measuring the 605/573 gap; it landed in 21.5.22. The stamp and sidecar are
tool-authored: a hand-written one without its pair is a *torn* record and fails closed.
`-PnoMutationHistory` disables history reuse only and keeps `com.arcmutate:base` on the
tool classpath, so ordinary, history-free and certification runs share one licensed
population — the earlier 21.5.20 behaviour, where the flag silently dropped ArcMutate and
measured a third population, is fixed. Mode snapshots and convergence runs taken under
that old pin with the licence present are still void; re-derive them if ever needed.

## Convergence check — 2026-07-21 (pre-release)

Ran HARDENING.md's convergence method across all 11 suites: two solo passes
with report directories deleted between (so Gradle could not serve a stale
report), then both modules' `qualityGate`, diffed per-mutant on
`(class, method, line, mutator)` with duplicate keys compared as counted sets.

**6,129 mutants × 2 comparisons: zero flips crossing the
`SURVIVED`/`NO_COVERAGE` boundary**, and the accepted-row sweep found all 179
baseline rows matching a real unkilled mutant in every run — no stale
acceptances widening the gate. Two flips within detected statuses, neither
able to move the ratchet:

- `ed25519` `Ed25519Util.M:563` (duplicate-keyed `MathMutator` pair): one of
  the two reported `RUN_ERROR` instead of `KILLED` under full-gate load.
- `vanity` `SubsequenceRecord.formatCharOptions:148`: `TIMED_OUT` ↔ `KILLED`
  between solo runs — ordinary timing jitter on a detected mutant.

## Mode comparison — 2026-07-22 (scripted)

The hand-run procedure above is now sava-build's
`pitestModeSnapshot -PpitestMode=<label>` / `pitestModeCompare` pair; first
scripted runs, per module (quiet all-suites pass stashed as `solo`, then
`qualityGate` stashed as `gate`):

- **sava-core** (9 suites): zero boundary flips, zero dead baseline rows, one
  benign flip — `formatCharOptions:148` `KILLED` ↔ `TIMED_OUT` again, the
  same known flapper, classified as unable to move the ratchet.
- **sava-rpc** (3 suites): zero boundary flips; one benign flip —
  `client` `BaseJsonRpcResponseParser.checkResponse:31` `EQUAL_IF` read
  `RUN_ERROR` solo / `KILLED` gate (first `RUN_ERROR` seen in a *quiet* run;
  one-off until it repeats on the same mutant). The dead-row sweep named
  exactly the six ws flip-insurance halves (`run:205/214/215/218/224`) —
  every key read identically in both modes, so the quiet halves matched
  nothing. Evidence recorded in the ws README; the unions stay until
  repeated re-measures stay quiet (casebook: flip insurance that outlived
  its cause).

## ws check-loop flip family — resolved by removing the cause (2026-07-22)

Rather than wait out the re-measure criterion, the cause was removed the same
day: the `run` loop's body is now the package-private `checkCycle(long
awaitNanos)` seam (`awaitNanos <= 0` never parks), and three deterministic
lifecycle tests drive the interior inline — retry-window resend, socketless
no-op, and the unhandled-exception funnel, whose ERROR record is asserted
through System.Logger's JUL backend (`testModuleInfo` gained
`requires("java.logging")`; `RecordingWebSocket` gained a synchronous
`throwText`). The refactor shifted every ws line below `run()`: the churn
classifier read it as `123 shifted, 0 newly covered, 1 unexplained` — the one
unexplained being the `unlock()` removal, which moved methods (`run` →
`checkCycle`) and was accepted with a reason (cross-thread-only observable;
a timing harness one call does not earn). Baseline went 140 → 130: all
eleven `run`-family rows out (six insurance halves, five live halves — four
now killed, one relocated and accepted). Post-refactor
`pitestModeCompare` (solo vs `qualityGate`): **zero flips of any kind, zero
dead rows** across all three suites, and ws's permanent 6-stale warning is
gone. The `run` while-condition forced-always-true mutant remains `TIMED_OUT`
(detected, stable in both modes) — nontermination is inherently PIT-timeout
territory.

Two transient failures were later root-caused from the Gradle daemon logs
(`~/.gradle/daemon/<version>/daemon-<pid>.out.log` keeps full build output
even when the invoking shell discarded it — check there before calling any
failure unexplained):

- The first solo `pitestEncoding` invocation of the day exited 1 with no
  report: PIT's coverage minion started, waited 10s on its socket for the
  controller's handshake, hit `SocketTimeoutException`, and died
  (`MINION_DIED`). Known intermittent PIT failure mode, upstream, no exposed
  knob for the handshake timeout (`--timeoutConst` is per-mutant, unrelated).
  Remedy: re-run the suite. Every subsequent run (solo ×2, full gate) was
  identical, so it cannot poison a result — only fail a build.
- A `:sava-core:test` run (2026-07-20) failed with `java.io.EOFException`:
  the forked test-worker JVM died abruptly — no `hs_err` dump, no crash
  report, so external kill or hard abort, cause unrecoverable. One-shot.

Neither is a sava defect. Both signatures, the daemon-log recovery recipe, and
the decision *not* to auto-retry `MINION_DIED` in the plugin (declined
2026-07-21 — at ~1 per 100 suite runs a retry mostly masks environment
sickness) are recorded in sava-build's HARDENING.md under "Transient
infrastructure failures". The verify task's missing-report error now says the
run may have just failed (it previously said "run pitestEncoding first",
burying the real error above it).

## Fuzz corpus replay (resolved 2026-07-21; generated 2026-07-22)

The shared doc expects committed seed corpora to be replayed inside `check`.
sava-core's `fuzz/token2022` (2 seeds) and `fuzz/txSkeleton` (4 seeds) were
read only by their fuzz harnesses, so they could rot between fuzz runs.
First closed with a hand-written replay test per corpus, following
json-iterator's `TestFuzzCorpusReplay`; those were deleted 2026-07-22 in
favour of the plugin's `generateFuzzReplayTests`, which now generates an
equivalent-or-stricter test per `seedCorpus` target (classpath-resource
resolution, regular files only, fails — not skips — on a missing or empty
corpus). The generated test lands in the harness's package, so the `*Test*`
wildcards feed it to the matching PIT suite and the corpus doubles as a
mutant oracle — verified 2026-07-22: `pitestToken2022` and `pitestTx` green
against unchanged baselines after the deletion. Seed provenance moved to
`sava-core/src/test/resources/fuzz/README.md`, next to (never inside) the
corpus directories. New seeds — including minimized fuzz findings — replay
automatically.

### `base58` and `borsh` gain regression corpora, 2026-07-25

sava-build `575d292` made `generateFuzzReplayTests` name every target that
declares no `seedCorpus`; here that was `base58` and `borsh`, both skipped
deliberately because their formats — ASCII text, and a `u32` length prefix —
are reachable from scratch, so seeds buy no coverage.

That reasoning was right and is beside the point. It answers the **bootstrap**
question (does a mutator need help finding valid inputs?) when the rule these
targets were failing is the **regression** one: a fuzz finding is closed by a
committed seed *plus* a named test, and a target with no corpus has nowhere to
put the seed. Committing crash reproducers and replaying them in ordinary CI is
the settled practice elsewhere — OSS-Fuzz/ClusterFuzz regression testing, Go's
`testdata/fuzz` — and it is independent of whether the format needs
bootstrapping. So both targets now carry a corpus (6 and 7 seeds), and the
build-file comments say which job each corpus does, because the old comments
would otherwise read as an argument against seeds that are there for a
different reason.

Measured, not assumed:

- **No mutation gain.** `pitestEncoding` 1048/1072 with 24 survived and 2 timed
  out — identical to the pre-corpus numbers; `pitestBorsh` stayed 1070/1070 with
  its baseline still empty. The `encoding` survivors are the documented
  allocation-sizing and chunking equivalents, which no input can kill, so this
  was the expected result rather than a disappointment. The one baseline row
  reported stale is the standing `limbsLength:94` `SURVIVED`/`TIMED_OUT`
  flipper — **not** pruned, per the rule above.
- **Every seed earns its place.** `fuzzBase58Minimize` 6 → 6 and
  `fuzzBorshMinimize` 7 → 7, both 0-removed, each seed contributing distinct
  coverage features. The two `Minimize` tasks also now run at all, which they
  could not before.
- The replay is cheap and real: `BorshFuzzSeedReplayTest` is the
  largest-coverage test in its suite at 320 blocks.

The value delivered is a home for future findings and deterministic
`check`-time execution of both harnesses — not a tighter ratchet. Do not expect
seeds to move these two baselines.

### Three new fuzz targets: ed25519, responses, ws — 2026-07-31

The fuzz roster grew from four targets to seven, and a weekly `fuzz.yml`
workflow (ported from ix-proxy's) was added to soak all of them on a schedule.
The schedule was removed in `3d61a76` (2026-08-04): the workflow is manual dispatch
only, exploration rather than release evidence (`AGENTS.md`). The seed corpora and
what each seed pins are in each module's `src/test/resources/fuzz/README.md`.

- **`fuzzEd25519`** (sava-core) — differential over the first 32 bytes as
  both a point encoding and a keygen seed: `isNotOnCurve` against
  BouncyCastle where it has a verdict and a BigInteger decompression
  reference where it does not (non-canonical y, BC's small-order reject set),
  `generatePublicKey` against BouncyCastle's, sign-bit invariance throughout.
  A regression corpus in the base58/borsh sense: the structured subspaces are
  finite and enumerated as seeds; coverage guidance has nothing to steer by
  in branch-poor limb arithmetic, so the campaign's value is volume against
  rare-carry and signed-digit-recoding bugs, which have no branch signature.
- **`fuzzResponses`** (sava-rpc) — the http half of the untrusted-node
  surface: a selector byte routes the body through the same
  envelope-gate-plus-parser controllers `SolanaJsonRpcClient` holds, over 14
  parser families. Contract "garbage in -> RuntimeException out", plus one
  asserted invariant: the controllers are shared static state applied
  concurrently in production, so the same body must classify identically on
  repeat application — a disagreement is a stateful parser predicate.
- **`fuzzWs`** (sava-rpc) — hostile framing against `onText`'s fragment
  reassembly (carved split points and all four CharBuffer copy flavors) and
  the notification dispatch behind it, with every channel subscribed and
  confirmed in a fixed preamble. Fresh websocket per input, or crashes become
  input-order-dependent. Beyond Jazzer's own no-hang/no-Error checks, the
  harness asserts the reassembly state machine always recovers: after the
  fuzzed frames and a flush, a canonical notification must either dispatch or
  draw the unknown-id auto-unsubscribe — exactly one, never neither.

Finding from the same review, closed same day: `ensureCapacity`
(SolanaJsonRpcWebsocket) doubled the reassembly buffer with no upper bound,
so a server that never sends a `last` frame grew it until OOM. The fuzzer
could not have surfaced this — a carve harness's growth is bounded by its
input length — which is why it was recorded as a review finding rather than
waited for. Closed by `maxMessageLength`: builder-configurable
(`Builder.maxMessageLength`, default 2^26 chars — a 128 MiB buffer, ~5x a
10 MiB account's base64), enforced on the whole prospective message in
`onText` regardless of framing. Overflow is connection-fatal, not a parse
failure: partial message dropped, connection aborted, routed through the
same `onError` seam a transport error takes (default log-and-close, or the
caller's reconnect policy). Pinned by `MessageSizeCapTests` (both boundary
sides, recovery after abort, builder validation and fluent identity). The
`fuzzWs` maxLen of 16384 sits far under the default cap, so the harness
still reaches the growth arithmetic and its large seed replays it inside
`check`.

Ratchet effects of the same pass, all verified green: the ws and client
suites gained `*Fuzz*` exclusions (the sava-core suites always had them, and all
seven globs left on 2026-10-07 once the plugin excluded harness classes itself —
harnesses are killers, not mutant population); the ws seed replay joining
`pitestWs`'s targetTests newly covered previously-unobserved `onText`
interiors, and the six unexplained rows it surfaced were all killed with
named tests (`notificationDispatchFlushesPendingSubscriptions`,
`dispatchFailureReachesExceptionSubscribers`,
`wholeArrayBackedNotificationDispatchesInPlace`,
`largeArrayLessNotificationGrowsTheBuffer`,
`slicedNonLastFragmentAccumulatesFromItsArrayOffset`) rather than accepted —
the ws baseline shrank 139 → 131 rows across the refresh and a follow-up
prune, including all four old `onText` NO_COVERAGE rows. The
`Builder.maxMessageLength` members are abstract rather than
default-with-throw (Jim: no external Builder implementation exists to keep
compiling — only the unpublished helius client, which wraps rather than
implements), so unlike `Builder.clock`'s default they contribute no
unreachable interface-default mutant at all; the row its briefly-default
getter seeded was pruned once the member went abstract.
The refresh's PAIRING OUTLIER warnings on `close`/`handlePendingSubscriptions`
were verified as crosswise pairing of ambiguous same-mutator siblings — the
per-method line-less multiset is identical on both sides of the diff.

Review follow-ups (same day, from the commit review): `ensureCapacity` now
clamps the doubling overshoot to `maxMessageLength` — the `onText` gate
guarantees `minCapacity <= cap`, so the clamp never under-allocates, and
without it the buffer could reach nearly twice a caller-set cap (the
javadoc's "128 MiB buffer" only held for the default). Footprint-only:
`Math.min` generates no mutants under STRONGER, so the fix cost a pure
34-row drift refresh. `fuzz.yml` (here and in ix-proxy) gained `--continue`
— a crashing target no longer skips the remaining targets, and the
nonzero exit still fires the findings upload — plus a step-level
`timeout-minutes` scaled from `max-fuzz-time`: a job-level timeout marks the
job *cancelled*, which skips the `if: failure()` upload, while a step-level
one fails the step and the upload fires. Declined: shrinking the reassembly
buffer after a large message — high-water retention is arguably right for
streams that regularly carry large accounts, and the clamp bounds the worst
case at the cap. The inverted `BREAKING CHANGE` footer on 1611541 (test/CI
prerequisites, not a consumer-visible change — while bcf991b's actual
interface addition carries no note) is published history: remediate by
editing the changelog in the release-please PR rather than rewriting main.
Also declined: `default` bodies for the two `SolanaRpcWebsocket.Builder`
methods bcf991b added. Adding an abstract method to a published interface
breaks external implementors at compile and link time, and release-please's
always-bump-patch ships it as a patch — but every implementor of `Builder`
is one we develop, so the additive form buys nothing over the plain
abstract declaration. Treat `Builder` as sava-implemented: if that ever
stops being true, this is the decision to revisit.

### JDK Ed25519 differential target — 2026-08-12

`fuzzEd25519Jdk` is a separate 32-byte target for RFC 8032 public-key
derivation interoperability. It supplies each fuzz input to SunEC's Ed25519
key-pair generator as its random seed, then refuses to trust the result unless
the provider requested exactly 32 bytes once and the generated
`EdECPrivateKey` exposes exactly the same seed. Sava's compressed public key
must then equal the encoded SunEC `EdECPoint` byte for byte.

It is separate from `fuzzEd25519` because the predicates are different:
SunEC implements RFC 8032's canonical point-decoding rules, while Solana PDA
membership uses curve25519-dalek decompression semantics. A JDK point parser is
therefore not an oracle for `isNotOnCurve`. The targets also use separate
committed corpora so either minimize task can rewrite its own corpus without
discarding seeds that only exercise the other's oracle paths. The manual fuzz
workflow and its timeout budget cover this target too.

Property: every 32-byte RFC 8032 seed derives the same compressed public key in
Sava and SunEC | Oracle: SunEC key generation, conditioned on exact seed
consumption and private-seed readback | Outcome: missing JDK differential
coverage closed without changing production behavior.

### Direct Solana Ed25519 curve conformance — 2026-08-13

`SolanaEd25519CurveConformanceTests` consumes a committed 1,364-row fixture generated
from the semantic versions pinned by Agave v4.2.0: `solana-pubkey` 4.2.0's host
`bytes_are_curve_point` and `solana-curve25519` 4.0.1's `validate_edwards`, which is the
Edwards backend called by Agave's `SyscallCurvePointValidation`. The locked generator is
kept under `sava-core/src/test/solana/ed25519-vectors`; Gradle consumes only its TSV and
therefore adds neither Rust nor network access to `check`.

The fixture covers the base point and all-`ff` sentinels, all eight dalek torsion
encodings, both sign bits for reduced y values 0..18 and non-canonical y values
p..p+18, low and high field boundaries, every one-hot y bit, and 512 fixed-domain
SHA-256 encodings. Generation fails if the SDK predicate and Agave runtime backend
disagree. Both wrappers currently use the same pinned dalek decompressor; their equality
checks wrapper parity, while the existing `BigInteger` oracle remains the independent
mathematical differential. This is semantic backend conformance, not an SBF ABI,
memory-translation, compute-metering, or feature-activation integration test.

Property: Sava's `isNotOnCurve` is the logical negation of Solana's PDA curve-membership
predicate for every pinned encoding | Oracle: `solana-pubkey` 4.2.0 and Agave v4.2.0's
locked `solana-curve25519` 4.0.1 Edwards backend | Outcome: missing direct upstream
conformance coverage closed without changing production behavior.

### Seeded-account compatibility follow-up — 2026-08-13

Property: the seed bytes carried in `AccountWithSeed` match the UTF-8 bytes hashed by
Solana's `create_with_seed` | Oracle: `solana-address::Address::create_with_seed` and the
already-pinned Rust Unicode vectors | Outcome: the String metadata factory still used
lossy US-ASCII after derivation moved to UTF-8; production fixed.

Property: the off-curve ASCII helper returns a seed the System Program can accept |
Oracle: Solana's 32-byte complete-seed limit and `IllegalOwner` PDA-marker guard |
Outcome: the helper allowed a 32-byte base plus its nonce and marker-suffixed owners;
production now reserves the nonce byte, accepts at most 31 caller bytes, and applies the
same owner guard while retaining its documented ASCII encoding and 127..0 search.

Property: every String seed accepted by Sava's UTF-8 seeded-account factories has the same
lossless UTF-8 representation as a Rust `str` | Oracle:
`solana-address::Address::create_with_seed` accepts `&str`, whose valid-UTF-8 invariant
excludes unpaired UTF-16 surrogates | Outcome: Java's default UTF-8 encoder silently
replaced an unpaired surrogate with `?`, so `PublicKey.createWithSeed` could hash a different
seed and `AccountWithSeed.createAccount(..., String, ...)` could carry those substituted
bytes; `PublicKey.createWithSeed` and `AccountWithSeed.createAccount(..., String, ...)` now
reject such values.

The remaining length-validation asymmetry also follows upstream: `Address::create_with_seed`
enforces the 32-byte limit while `solana_system_interface::create_account_with_seed`
serializes its `&str` without a length check and leaves `MaxSeedLengthExceeded` to the
System Program's runtime re-derivation. Sava therefore validates in `PublicKey.createWithSeed`
but deliberately does not add a String-only limit to the metadata factory.

Release-note requirement for this cluster: the release-please PR must state that
`PublicKey.createWithSeed` and `AccountWithSeed.createAccount(..., String, ...)` now encode
non-ASCII seeds as UTF-8, so derived addresses and carried seed bytes may change and the
`createWithSeed` 32-byte limit is measured in UTF-8 bytes. It must also state that
`PublicKey.createWithSeed` and `AccountWithSeed.createAccount(..., String, ...)` reject
unpaired UTF-16 surrogates instead of substituting `?`, and that
`createOffCurveAccountWithAsciiSeed` now accepts at most 31 US-ASCII-encoded base-seed bytes
because its nonce is part of the complete seed, and rejects owners ending in the PDA marker.
Its documented ASCII encoding itself did not change.

### Direct legacy transaction and signing conformance — 2026-08-13

`LegacyMessageConformanceTests` consumes eleven committed vectors emitted by the locked
Rust generator under `sava-core/src/test/solana/legacy-message-vectors`. The executable
oracles are `solana-message` 4.5.0 `Message::new_with_blockhash`,
`solana-transaction` 4.2.0 `VersionedTransaction::try_new`, its wincode round trip, and
fixed-seed Solana Ed25519 signatures, all from the crate versions in the current local
solana-sdk checkout at `7e8f4a52f044e7729406bd24ae7c586de92e7f58`. The fixture also
records the official Kit v7.0.0 release commit and functions reviewed through read-only
GitHub source access; Kit was not executed and is not represented as a byte oracle.

Public Sava compilation is compared semantically because its published equal-category
account order follows HashMap encounter order, Rust uses BTreeMap address-byte order, and
Kit uses its address comparator. The already-ordered Sava compiler overload is separately
checked byte for byte, preserving valid existing transaction IDs while still covering
promotion, header roles, duplicate instruction indexes, ShortU16 127/128 boundaries,
exactly 256 indexed accounts, and raw account index 255. Zero-lookup v0 vectors also pin
the shared signature discriminator boundary and raw-u8 program-index parser without
exercising lookup-table semantics.

Property: a signer overload that promises key matching never writes an unrelated slot,
and a collection rejected during assignment validation leaves every signature untouched |
Oracle: Solana `VersionedTransaction::try_new` key-to-slot reordering plus fixed Rust Ed25519 bytes |
Outcome: production bugs fixed for singleton matching and complete collection prevalidation;
the published `SequencedCollection` positional contract remains pinned.

Property: positional signing accepts exactly the required-signature slots, and a failed
signing attempt cannot contaminate the next signature from the same signer | Oracle: the
transaction header's required-signature count plus an independent JDK Ed25519 verifier |
Outcome: out-of-range positions could overwrite later transaction bytes, and SunEC retained
an updated message after an output-write failure; both production paths now fail without
poisoning transaction or signer state. If provider reinitialization also fails, the thrown
diagnostic retains that reset failure as its cause and the triggering signing failure as
suppressed evidence.

Property: the fixture makes Solana's account/header and 127/128-signature validity
boundaries visible without turning Sava's published transaction builder into a validator |
Oracle: Solana `CompiledKeys::try_into_message_components` u8 conversions and the current
`VersionedTransaction` wincode reader's discriminator contract, executed for legacy and
zero-lookup v0 at 127/128 by the generator | Outcome: Sava's existing permissive narrowing
behavior is pinned deliberately so callers can construct invalid transactions for analysis;
the RPC remains the submission-validity authority.

Property: compiled instruction program IDs are raw unsigned bytes, not ShortU16 values |
Oracle: Solana `CompiledInstruction { program_id_index: u8 }` and the committed Rust
index-255 message | Outcome: production parser bug fixed across skeleton traversal and all
instruction accessors.

Property: every public instruction view either resolves a program index from the statically
included account keys or rejects it | Oracle: Agave legacy/v0 message sanitization and the
existing broad `parseInstructions` bounds behavior | Outcome: narrow skeleton views could
assemble an attacker-selected public key from later message bytes for an out-of-range index;
all views now agree. Program index zero remains parseable deliberately for offline analysis
of unsanitized messages.

Property: a parsed transaction becomes a mutable signing object only when its serialized
signature slots equal the message header's required-signature count and the count uses the
one-byte prefix assumed by mutable signing | Oracle: the two wire counts plus Sava's
`TransactionRecord` layout, whose signing methods address slots from byte one | Outcome:
deserialization and every read-only skeleton view remain permissive, while all three
mutable-transaction creation paths now reject mismatches, noncanonical aliases, and counts
requiring a multi-byte prefix before exposing bytes that signing could overwrite.

Release-note requirement for this cluster: the release-please PR must state that converting a
malformed `TransactionSkeleton` to a mutable `Transaction` now throws `IllegalStateException`
when the serialized signature count and message-header signer count differ, or when the count
does not have the one-byte prefix required by mutable signing. Parsing and read-only analysis
of the same bytes remain supported.

### Direct Token-2022 and sysvar layout conformance — 2026-08-13

The locked generator under `sava-core/src/test/solana/upstream-layout-vectors` resolves
the exact Token-2022, sysvar, and wincode versions selected by the current local Agave and
solana-sdk checkouts. Five committed TSVs cover all 29 extension ordinals and fixed sizes,
short/long TLV verdicts, non-default values, TokenMetadata's paired forward/reverse
additional-metadata order, accepted trailing bytes and canonical repack, largest `u16`
value and first overflow, nine zero-copy Bool
fields, unsigned EpochRewards `u128`, strict wincode bools, Rent's checked integer and
unsigned-u64/f64 boundaries, and complete SPL-packed Mint and Account images with thirteen
extension instances and non-default values in every valued extension. The Java tests hash the
generator, manifest, lock, and toolchain; the generator checks the semantic crates'
checksums and reproduces the fixtures byte for byte with `--locked --check`.

Property: a TLV value is confined to its declared slice and fixed extensions have their
canonical Rust size | Oracle: `spl-token-2022-interface` 3.1.1
`BaseStateWithExtensions::get_extension` | Outcome: malformed known extensions could read
the following entry or accept the wrong size, while a zero-length TokenMetadata entry was
silently dropped; production parser and writer fixed. TokenMetadata is variable length:
the pinned `spl-token-metadata-interface` 1.0.1 unchecked Borsh reader accepts a complete
value followed by bytes inside the declared slice, so Sava now accepts that input and
canonicalizes it without the ignored suffix when written. This is read-side parity, not
a newly identified on-chain producer: the reviewed Token-2022 v3.1.1 initialization and reallocation
paths allocate the exact canonical packed length.

Property: every TokenMetadata string accepted by Sava is valid Borsh UTF-8 | Oracle:
pinned `borsh` 1.8.0 decodes `String` with strict `String::from_utf8` | Outcome: Java's
replacement decoder could turn malformed bytes into U+FFFD and, when the TLV declaration
provided enough trailing space, accept a value Rust rejects; all TokenMetadata strings
now use strict UTF-8 decoding.

Property: Sava parses and reproduces complete extended Mint and Account state, not only
isolated TLV payloads | Oracle: Agave's account-decoder test construction pattern executed
through pinned SPL `StateWithExtensionsMut`/`StateWithExtensions`, plus captured mainnet
PYUSD and confidential-account bytes | Outcome: added full base-header, account-type,
multi-extension ordering/value, digest, and byte-for-byte serialization coverage.

Property: valid TokenMetadata preserves the ordered, unique additional-metadata pairs it
received on the wire | Oracle: `spl-token-metadata-interface` 1.0.1 models the field as an
ordered `Vec<(String, String)>`, requires programs to avoid duplicate keys, and updates an
existing key in place | Outcome: `Map.ofEntries` randomized parsed entry order per JVM;
parsing now returns an insertion-ordered immutable map and rejects duplicate keys directly.

Property: every canonical Token-2022 account has at most one TLV entry for each nonzero raw
extension type, and Sava must either represent every input entry or reject the image | Oracle: SPL's
mutable construction refuses an already-initialized extension, while Sava's published
`Set<TokenExtension>` cannot losslessly represent duplicate equal entries | Outcome: the
parser now rejects a repeated nonzero raw `u16` type before known/unknown dispatch. Type zero
remains the padding/Uninitialized sentinel. This is a
canonical-construction and lossless-representation rule; SPL's raw read-side parser is not
claimed to sanitize duplicate entries.

Release-note requirement for this cluster: the release-please PR must state that Token-2022
TLV parsing now rejects wrong fixed lengths, empty TokenMetadata values, and duplicate nonzero
raw extension types that were previously accepted or silently collapsed. It must also state
that
parsed TokenMetadata retains the on-wire additional-metadata order, making valid unique-key
canonical metadata serialization deterministic and byte-preserving. A complete
TokenMetadata Borsh value followed by bytes inside its declared TLV slice is now accepted,
matching the pinned Rust reader, but writing its typed value emits canonical Borsh without
that suffix. Malformed UTF-8 in any TokenMetadata
string now throws instead of being replaced with U+FFFD, matching pinned Borsh. Duplicate
metadata keys already threw before this change and remain rejected; do not describe that
path as newly throwing.

Property: every nonzero Token-2022 zero-copy Bool byte means true | Oracle:
`solana-zero-copy`'s `unaligned::Bool` through nine pinned Rust values | Outcome: Java had
treated only byte `1` as true; all affected readers fixed.

Property: EpochRewards points span unsigned `u128`, and wincode Bool accepts only bytes
0/1 | Oracle: pinned `solana-epoch-rewards`, `solana-epoch-schedule`, and wincode 0.6.1 |
Outcome: signed high-bit points and permissive bool decoding were production bugs; fixed.

Property: Rent minimum-balance validation and fallback preserve Rust's wrapped `u64`,
`f64`, and saturating cast domains | Oracle: `solana-rent` 4.4.0
`try_minimum_balance`, including zero, 2^63, and 2^64 boundaries | Outcome: negative and
oversized data/rates were unchecked and a high-bit wrapped product widened as a negative
Java double; production fixed.

### Strict Borsh strings and byte-accurate nested-vector cursors — 2026-08-14

Property: a Java value accepted by the Borsh string writers represents a Rust `String`
without substitution | Oracle: Rust strings contain valid Unicode scalar values and Borsh
serializes their UTF-8 bytes | Outcome: Java's default encoder silently replaced an
unpaired UTF-16 surrogate with `?`; `Borsh.getBytes`, `len`, and all string writers now
throw `IllegalArgumentException` instead. Valid surrogate pairs retain their canonical
UTF-8 round trip.

Property: Borsh string readers accept exactly valid UTF-8 and nested-vector cursors advance
by bytes consumed from the input | Oracle: Rust `String::from_utf8` is strict, while Borsh
container offsets are defined by the encoded length prefixes | Outcome: Java's replacement
decoder could expand malformed bytes when re-encoded, and
`readMultiDimensionStringVector` used that expanded length to move its cursor. A crafted
image could therefore fabricate a later row from bytes outside the actual row boundary.
String decoding is now strict and the matrix reader advances directly by consumed wire
bytes.

Release-note requirement for this cluster: the release-please PR must state that Borsh
string readers now throw on malformed UTF-8, while `Borsh.getBytes`, `len`, and string
writers throw on unpaired UTF-16 surrogates that were previously replaced with `?`.

### RPC compressed accounts and current response fields — 2026-08-13

`base64+zstd` account data is now decoded before factories receive it and expansion is
bounded at Solana's 10 MiB account-data maximum. Sava defines a streaming
`ZstdDecompressor` SPI instead of imposing a runtime zstd dependency; program-account
requests reject the compressed encoding before HTTP dispatch unless an implementation was
supplied. An offline test replays a live finalized `getProgramAccounts` capture and asserts
the exact public builder selector plus an independently decompressed SHA-256 digest.
Malformed frames, missing decoders, and a 10 MiB + 1 expansion probe pin the failure paths.

Property: compressed account payloads produce the same bounded bytes as Agave's account
decoder without forcing a zstd library on every consumer | Oracle: live RPC capture, zstd
1.5.7 verification, and Agave's 10 MiB account limit | Outcome: Java previously returned
compressed frame bytes as account data; production fixed through an explicit caller-supplied
decoder.

Direct parser users can provide the same SPI through
`AccountInfo.parseAccounts(ji, context, factory, zstdDecompressor)`; the three-argument
overload and `JsonUtil.parseEncodedData` intentionally have no decoder and reject
`base64+zstd`. A pass-through decoder preserves the old raw-frame behavior for callers
which need it. The client still rejects a missing decoder synchronously before constructing
its `CompletableFuture`; that fail-fast timing is part of the request-validation contract.

Release-note requirement for this cluster: the release-please PR must state that
`TxReward.commission()` contains basis points when `commissionBps()` is true (rather than
the prior percentage unit), and that `RewardType.DEACTIVATED_STAKE` is a new enum constant
which already-compiled exhaustive switches may need to handle. The repository's
`always-bump-patch` policy does not make those compatibility notes optional; it only keeps
the resulting release version at patch granularity.

Property: full block requests accept the transaction versions this library models, and
rewards retain current variants/fields | Oracle: Agave `RpcBlockConfig`, transaction-status
client types, and Solana SDK `RewardType` | Outcome: full blocks omitted
`maxSupportedTransactionVersion: 0`, while `DeactivatedStake` and basis-point commissions were
dropped; production fixed with the old `TxReward` constructor retained and the same value-plus-unit
representation used by `InflationReward`.

### HTTP body differential fuzzing — 2026-09-15

`fuzzHttpBody` exercises `JsonHttpClient.readBody` through both byte-array and
fragmented-stream bodies. Its synthetic regression seeds replay inside `check`.
The input selects encoding/header shapes, stream read sizes, gzip member splits,
and controlled corruptions; the harness generates compressed bytes from at most
8 KiB of raw payload, so decompressed output stays bounded. This target covers
finite in-memory streams, while the transport tests own deadlines and connection
cancellation.

Property: plain and valid gzip bodies recover the original bytes independently
of body representation, read fragmentation, or Content-Length hints | Oracle:
the raw payload retained separately from the supplied wire body | Outcome:
missing assertions added through generated round trips, including concatenated
gzip members and empty payloads.

Property: corrupt gzip magic, CRC, and truncated trailers fail through the
existing I/O exception wrapper on both routes | Oracle: controlled damage to
an otherwise valid generated member and the existing `UncheckedIOException`
contract | Outcome: missing assertions added; unexpected exception types and
accepted corruptions fail the harness.

The existing empty *wire-body* distinction remains explicit: an empty byte array
marked gzip is returned unchanged, while an empty gzip input stream fails. The
declaration and `emptyGzipBodyBehaviourDependsOnItsRepresentation` now record both
paths. A valid gzip member encoding an empty payload still decodes successfully
through both representations.

Validation: the RPC `check` executed 912 passing tests with two live-network
checks skipped. All 68 focused JsonHttpClient tests, including corpus replay,
passed on JDK 25 and JDK 26. Isolated negative controls showed the harness rejects
in-place mutation of a plain body and bypassed gzip decoding on each route for
both valid and corrupt inputs. Fresh, full, history-free `pitestClient` observed
597 killed and the same seven accepted survivors from 604 mutants, with no
uncovered mutants, timeouts, or invalid outcomes. The prescribed retag writer
refreshed the `# line` tags of the two rows this report gated (`newPostRequest`,
`readInputStream`) without changing any accepted row's meaning. The three
`# killed retained` JsonHttpClient rows (`gzipBufferSize`, both `wrapResponseParser`)
keep the tags of their last gated observation, which this branch's source additions
have since displaced: retag cannot reach rows the report does not match, and
baseline identity is line-less, so the stale tags are cosmetic until a selective
writer exists.

The final local campaign used the seed corpus as committed that day and the retained
local working corpus, with a 120-second budget and one target running:

```sh
NO_DNA=1 ./gradlew :sava-rpc:fuzzHttpBody -PmaxFuzzTime=120 -PmaxParallelFuzzTargets=1
```

Jazzer completed 11,162,719 executions in 121 seconds, with no findings and a
successful task exit. Its reported random seed was 631708680. This is development
evidence for the bounded HTTP-body target; the repository-wide release campaign
remains owned by the release checklist. The manual fuzz workflow now sizes its
step timeout from the length of its single target list instead of a hand-bumped
multiplier, so registering a target there cannot leave the budget behind; targets
run sequentially under the plugin's default parallelism of one.

Review follow-ups, closed 2026-09-16. Property: a comma-folded
`Content-Encoding: identity, gzip` field value, which an intermediary may produce
from two field lines (RFC 9110 §8.4), selects inflation exactly as the two lines
do | Oracle: java.net.http hands a folded list over as one value, so the RFC's
list syntax and the existing repeated-field-line test are the reference |
Outcome: production bug — `isGzipEncoded` matched whole values only and handed
the parser still-compressed bytes; fixed by scanning the list in place for a
`gzip` element, or its legacy alias `x-gzip` (§8.4.1.3), with no allocation from a
provider-sized header; pinned by `gzipIsFoundInAFoldedEncodingList`, folded and
aliased encoding shapes in the harness, and the `gzip_folded_encoding` and
`gzip_x_alias` seeds. Property: bytes after a complete
gzip member that start no member are dropped silently on both routes | Oracle:
`GZIPInputStream` on JDK 25, 26, and 27 | Outcome: accepted JDK behaviour, now
named in `readBody`'s javadoc and pinned by
`bytesAfterACompleteGzipMemberThatStartNoMemberAreDroppedSilently`. The scheduler
seam gained its positive half,
`anAcceptedSubmissionArmsOneDeadlineOnTheInjectedScheduler`: one timer, twice the
built request's timeout, released when the response settles. The harness's
`available()` rationale now records the JDK split it actually covers (25.0.2
reads ahead unconditionally; 26 and 27 only when `available()` reports bytes or
the inflater holds more than 26 leftover bytes), the corpus is
labelled regression rather than bootstrap, the Content-Length javadoc sits on the
overload that reads the header, and the stale `# killed retained` line tags are
named above.

Validation: 71 focused JsonHttpClient tests, including seed replay, passed on
JDK 25 and JDK 26; `docsInSync` and `agentsTemplateInSync` passed.
Fresh, full, history-free `pitestClient` observed 630 mutants, 623 killed and the
same seven accepted survivors, with no uncovered mutants or timeouts; every
mutant of the rewritten encoding scan is killed by the body tests (the first pass
left one alive -- the `gzip` suffix check replaced with true -- until four-character
and `x-` near misses joined the negatives), and `pitestClientBaselineRetag`
refreshed the two gated rows' line tags while preserving all 18 rows. A 60-second
`fuzzHttpBody` campaign (`-PmaxParallelFuzzTargets=1`, Jazzer seed 4269373147)
completed 4,980,641 executions with no findings.
