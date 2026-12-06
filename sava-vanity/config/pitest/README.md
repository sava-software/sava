# Mutation-testing records — `sava-vanity`

The arguments in force behind this module's mutation record, each kept current in place. The
policy is sava-build's `HARDENING.md`; `./gradlew :sava-vanity:hardeningHelp` prints the
mechanics installed in this checkout.

## Suites

`pitestLauncher` mutates the launcher's classes against its in-process tests:
`EntrypointTests`, `HostEncodingTests` and `VerifyKeyTests`. `VerifyKeyLauncherTests` and
`VerifyKeyRuntimeTests` drive the shell wrappers and a built image in other processes, where
PIT sees nothing, so they are not target tests.

Mutators: `STRONGER,EXPERIMENTAL_NAKED_RECEIVER`. The candidate was measured with
`pitestMutatorTrial` on 2026-12-06 and fired: 12 generated, 8 of them killed by the tests of
that day. `EXPERIMENTAL_BIG_INTEGER` was not trialed, since no class here names a Big type.

No fuzz target is registered. Everything the launcher reads is the operator's own: system
properties, arguments, a password and a key file. Nothing reaches it from a peer.

## launcher (`pitestLauncher`)

### Families

- `# exit shell` — `Entrypoint.main` and `VerifyKey.main` each call a `run` method that
  returns a status and exit with it when it is not zero. These are untested lines, not
  equivalents: a test that reaches the exit with a non-zero status ends its own JVM, and
  under the mutant that exits on zero a passing run would too. Property: the process's exit
  status is the run's status. Oracle: the status `run` returns, which the in-process tests
  assert for each outcome. Invalidated by: anything in either `main` beyond building `run`'s
  arguments and exiting. Covers: `Entrypoint.main` x3 and `VerifyKey.main` x3, the non-zero
  test in both directions and the exit call.
- `# console adapter` — the forms of `readPassword` that are given no password source hand
  the process's own environment variable and console to the forms that take them as
  arguments. A test JVM has no console and cannot set its own environment, so these lines run
  only as far as the refusal for a missing console: what lies behind it is untested, and a
  mutant that always refuses cannot be told apart there. The module's build takes the variable
  out of the test and PIT workers' environment, so the tests of that refusal see it whatever
  the operator's shell exports; they still skip in a JVM with a console attached, and the
  mutants they kill then read as unkilled. Property: a password comes from the environment
  variable when it holds one and from the console otherwise, and without either the run is
  refused. Oracle: the argument-taking forms and `Entrypoint.promptForPassword`, which the
  tests drive with every source. Invalidated by: a decision in an adapter about a password's
  content, or a third source. Covers: `Entrypoint.readPassword` (the module-name form's return) and its lambdas
  (the no-console test, the console branch's return, the prompt's return and the notice's
  `printf`); `VerifyKey.readPassword` (the no-argument form's return) and its lambda (the
  no-console test and the prompt's return).
- `# unobservable wipe` — `VerifyKey.legacyDockerPassword` zeroes the byte array behind the
  buffer it encoded the password into. The buffer is created and dropped inside the method,
  so no caller can see whether it was zeroed. Property: the returned characters, which the
  tests assert; the wipe itself has no oracle. Invalidated by: the buffer leaving the method,
  returned, stored or passed on. Covers: `VerifyKey.legacyDockerPassword`, the `Arrays.fill`
  in its `finally`.
- `# decoder-backed check` — `VerifyKey.run` bounds the expected address at 32 to 44
  characters before decoding it and then requires that the decoded key encode back to the
  same string. `PublicKey.fromBase58Encoded` already refuses every string outside that bound,
  since none decodes to exactly 32 bytes, and accepts no string that is not its key's own
  encoding, so removing either half of the bound or the re-encoding test changes no outcome:
  the refusal comes from the decoder instead, through the same `catch`, with the same line
  and status. What the upper bound does change is how much the decoder does for an over-long
  argument before refusing it, which no test observes; the operating system bounds an
  argument's length. Checked by decoding about two million random and crafted strings, among
  them over-long ones, leading-`1` paddings and non-ASCII lookalikes of base58 characters.
  Oracle: the status and the line printed for a refused address. Invalidated by: a change to
  `PublicKey.fromBase58Encoded` or `Base58` that accepts an over-long or non-canonical string.
  Covers: `VerifyKey.run`, the lower and the upper length test and the re-encoding test.

### Audited timeouts

None.

### Declined and untriaged debt

None.
