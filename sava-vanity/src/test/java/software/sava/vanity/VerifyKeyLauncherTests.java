package software.sava.vanity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.sava.vanity.Subprocess.Terminal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static software.sava.vanity.LauncherHarness.*;

/// Defensive regressions for `verifyKey.sh` and `genKeys.sh` with synthetic paths, passwords
/// and process stubs. The launchers decide which runtime starts, with which heap and
/// environment, and whether a password may be prompted for, so each wrong branch here would
/// hand a real key or password to the wrong place. No Docker, Gradle, Java or user key file
/// is invoked or read.
final class VerifyKeyLauncherTests {

  @TempDir
  Path temporary;

  private LauncherHarness harness;

  @BeforeEach
  void createIsolatedLaunchers() throws Exception {
    harness = new LauncherHarness(temporary);
  }

  private static String[] withBuild(final String... options) {
    final var all = new ArrayList<String>();
    all.add("--build");
    all.addAll(List.of(options));
    return all.toArray(String[]::new);
  }

  @Test
  void exactKeyPathsAndCdpath() throws Exception {
    for (final var name : new String[]{"filename\n", "filename\n\n", "space ; $(not-executed) * [x]", "-leading"}) {
      final var directory = harness.root().resolve("parent\n\n").resolve("inner space");
      Files.createDirectories(directory);
      final var key = directory.resolve(name);
      Files.writeString(key, "synthetic");
      for (final var selected : new Path[]{key, harness.root().relativize(key)}) {
        harness.resetCalls();
        final var result = harness.invoke(selected);
        assertEquals(0, result.status(), result.err());
        final var call = harness.calls().getFirst();
        assertEquals(List.of(key.toString(), ADDRESS), call.lastArgs(2), name);
        harness.assertModule(call);
        assertEquals("", result.out());
      }
    }
  }

  @Test
  void localPhysicalKeyDirectoryKeepsTrailingNewlines() throws Exception {
    final var directory = harness.root().resolve("physical parent\n\n");
    Files.createDirectory(directory);
    final var alias = harness.root().resolve("key-parent-alias");
    Files.createSymbolicLink(alias, directory);
    final var target = directory.resolve("target.properties");
    Files.writeString(target, "synthetic");
    // Preserve the supplied basename even when the file itself is a symlink.
    final var key = directory.resolve("key-link\n\n");
    Files.createSymbolicLink(key, target.getFileName());
    final var result = harness.invoke(alias.resolve(key.getFileName()));
    assertEquals(0, result.status(), result.err());
    assertEquals(List.of(key.toString(), ADDRESS), harness.calls().getFirst().lastArgs(2));
  }

  @Test
  void symlinkLauncherPreservesNewlineTarget() throws Exception {
    final var launcher = harness.root().resolve("launcher");
    final var middle = harness.root().resolve("middle\n");
    Files.createSymbolicLink(middle, harness.root().relativize(harness.wrapper()));
    Files.createSymbolicLink(launcher, middle.getFileName());
    final var result = harness.invokeLauncher(launcher);
    assertEquals(0, result.status(), result.err());
    assertEquals("java", harness.calls().getFirst().program());
  }

  @Test
  void keyDirectoryResolvesSymlinksBeforeParentSegments() throws Exception {
    final var physical = harness.root().resolve("physical");
    Files.createDirectories(physical.resolve("inner"));
    final var alias = harness.root().resolve("alias");
    Files.createSymbolicLink(alias, physical.resolve("inner"));
    final var key = physical.resolve("key.properties");
    Files.writeString(key, "physical fixture");
    Files.writeString(harness.root().resolve(key.getFileName()), "different lexical fixture");
    final var selected = alias.resolve("..").resolve(key.getFileName());
    for (final var options : new String[][]{{}, {"--docker"}}) {
      harness.resetCalls();
      final var result = harness.invoke(selected, Map.of(PASSWORD_ENV, PASSWORD), options);
      assertEquals(0, result.status(), result.err());
      final var run = harness.calls().getLast();
      harness.assertModule(run);
      if (options.length > 0) {
        assertTrue(run.args().contains("type=bind,source=" + key + ",target=/key.properties,readonly"), run.args()::toString);
      } else {
        assertEquals(List.of(key.toString(), ADDRESS), run.lastArgs(2));
      }
    }
  }

  @Test
  void invalidJvmOptionsNeverBuildOrRun() throws Exception {
    Files.delete(harness.java());
    for (final var option : new String[]{"", " \t\r\n", "-version", "--dry-run", "--list-modules", "-X",
        "-cp elsewhere", "@args", "-Dfile.encoding=UTF-8", "-m other/main",
        "-jar other.jar", "-Xmx0", "-Xmx000m", "-Xmx-1g", "-Xmx1.5g",
        "-Xmx1gb", "-Xms", "-Xmx512m -version", "-server;touch bad"}) {
      harness.assertRejected(harness.invoke("--build", "--jvm=" + option), "--jvm=" + option);
    }
  }

  @Test
  void heapWhitelistAliasAndConvenience() throws Exception {
    final var result = harness.invoke("--jvmArgs=-server\t-Xms16M\n-Xmx2G", "--maxHeap=3g");
    assertEquals(0, result.status(), result.err());
    assertEquals(List.of("-server", "-Xms16M", "-Xmx2G", "-Xmx3g"), harness.calls().getFirst().args().subList(0, 4));
    for (final var size : new String[]{"", "0", "000G", "-1", "1.5g", "2T", "1g -version"}) {
      harness.resetCalls();
      harness.assertRejected(harness.invoke("--maxHeap=" + size), "--maxHeap=" + size);
    }
  }

  @Test
  void defaultsAndExitStatus() throws Exception {
    final var result = harness.invoke(Map.of("STUB_EXIT", "1"));
    assertEquals(1, result.status(), result.err());
    final var call = harness.calls().getFirst();
    assertEquals(List.of("-server", "-Xms64m", "-Xmx512m", "-m"), call.args().subList(0, 4));
    harness.assertModule(call);
  }

  @Test
  void heapOverflowAndFinalIncoherenceRejectedBeforeBuild() throws Exception {
    Files.delete(harness.java());
    for (final var options : new String[][]{
        {"--maxHeap=32m"},
        {"--jvm=-Xms1g", "--maxHeap=512m"},
        {"--jvm=-Xms512m -Xmx64m"},
        {"--maxHeap=9223372036854775808"},
        {"--maxHeap=8589934592g"},
        {"--jvm=-Xmx9007199254740992k"},
        {"--jvm=-Xms8796093022208m"},
        {"--maxHeap=" + "9".repeat(200)}}) {
      harness.assertRejected(harness.invoke(withBuild(options)), String.join(" ", options));
    }
  }

  @Test
  void finalHeapOptionsWinAndLeadingZeroSizesAreDecimal() throws Exception {
    for (final var options : new String[][]{
        {"--jvm=-Xms1g -Xms00016m -Xmx8m -Xmx00032m"},
        {"--jvm=-Xms1g -Xms16m -Xmx8m", "--maxHeap=32m"},
        {"--maxHeap=32m", "--jvm=-Xms16m -Xmx8m"},
        {"--jvm=-Xms16m -Xmx8m", "--maxHeap=8m", "--maxHeap=32m"},
        {"--jvm=-Xms00000000000000000016m -Xmx032m"},
        {"--jvm=-Xms16m -Xmx9223372036854775807"},
        {"--jvm=-Xms16m -Xmx9007199254740991k"},
        {"--jvm=-Xms16m -Xmx8796093022207m"},
        {"--jvm=-Xms16m -Xmx8589934591g"}}) {
      harness.resetCalls();
      final var result = harness.invoke(options);
      assertEquals(0, result.status(), () -> String.join(" ", options) + ": " + result.err());
      harness.assertModule(harness.calls().getFirst());
    }
  }

  @Test
  void localEncryptionRejectsNonUtf8LocaleBeforeBuild() throws Exception {
    for (final var locale : new String[]{"C", "POSIX"}) {
      for (final var generatorOptions : new String[][]{{"--encrypt"}, {"--passwordEnv=TEST_PASSWORD"}}) {
        harness.resetCalls();
        final var result = harness.invokeGenerator(Map.of("LC_ALL", locale, "TEST_PASSWORD", PASSWORD), withBuild(generatorOptions));
        harness.assertRejected(result, locale + ' ' + String.join(" ", generatorOptions));
        assertTrue(result.err().contains("UTF-8 locale"), result.err());
      }
      harness.resetCalls();
      final var result = harness.invoke(Map.of("LC_ALL", locale), "--build");
      harness.assertRejected(result, locale);
      assertTrue(result.err().contains("UTF-8 locale"), result.err());
    }
  }

  @Test
  void localEncryptionRejectsFailedLocaleProbe() throws Exception {
    harness.writeExecutable(harness.bin().resolve("locale"), "#!/bin/bash\nexit 1\n");
    harness.assertRejected(harness.invoke("--build"), "verifier");
    harness.assertRejected(harness.invokeGenerator(Map.of(), "--build", "--encrypt"), "generator");
  }

  @Test
  void dockerAndUnencryptedGeneratorAllowNonUtf8HostLocale() throws Exception {
    for (final var locale : new String[]{"C", "POSIX"}) {
      final var environment = Map.of("LC_ALL", locale, PASSWORD_ENV, PASSWORD);
      for (final var options : new String[][]{{"--docker"}, {"--docker=synthetic:test", "--encrypt"}, {"--encrypt=false"}}) {
        harness.resetCalls();
        final var result = options[0].equals("--docker")
            ? harness.invoke(environment, options)
            : harness.invokeGenerator(environment, options);
        assertEquals(0, result.status(), () -> locale + ' ' + String.join(" ", options) + ": " + result.err());
        assertFalse(harness.calls().isEmpty(), () -> locale + ' ' + String.join(" ", options) + ": nothing was launched");
      }
    }
  }

  /// Whether either stream shows the password: as it is, quoted, or as xtrace prints the
  /// right-hand side of a comparison, with a backslash before every character.
  private static boolean showsPassword(final Subprocess.Result result) {
    final var asciiPrefix = PASSWORD.substring(0, PASSWORD.indexOf('é'));
    for (final var stream : new String[]{result.out(), result.err()}) {
      if (stream.contains(PASSWORD) || stream.contains(asciiPrefix) || stream.replace("\\", "").contains(asciiPrefix)) {
        return true;
      }
    }
    return false;
  }

  /// `genKeys.sh` hands the runtime `sigVerify` as a boolean it has checked. A bare `--sigVerify`
  /// asks for verification, as a bare `--build` or `--encrypt` asks for theirs. A value the script
  /// does not know is refused before anything is built or launched: the runtime would read most such
  /// values as `false` and save keys it never verified.
  @Test
  void generatorSigVerifyIsABooleanFlag() throws Exception {
    final var property = "-Dsoftware.sava.vanity.sigVerify=";
    final var expected = Map.of(
        "--sigVerify", "true", "--sv", "true", "--sigVerify=", "true", "--sigVerify=1", "true", "--sigVerify=true", "true",
        "--sigVerify=0", "false", "--sigVerify=false", "false"
    );
    for (final var flag : expected.entrySet()) {
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of(), flag.getKey());
      assertEquals(0, result.status(), () -> flag.getKey() + ": " + result.err());
      final var run = harness.calls().getLast();
      assertEquals("java", run.program(), flag.getKey());
      assertTrue(run.args().contains(property + flag.getValue()), () -> flag.getKey() + ": " + run.args());
    }

    // not given: the property is passed empty, which leaves the runtime its own default
    harness.resetCalls();
    assertEquals(0, harness.invokeGenerator(Map.of()).status());
    final var notGiven = harness.calls().getLast();
    assertTrue(notGiven.args().contains(property), notGiven.args()::toString);

    for (final var flag : List.of("--sigVerify=TRUE", "--sigVerify=yes", "--sv=2")) {
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of(), flag);
      harness.assertRejected(result, flag);
      assertTrue(result.out().contains("sigVerify=[0|1]"), () -> flag + ": " + result.out());
    }
  }

  /// A search by program address starts from its own main class, in the local image and in
  /// Docker: a runtime built before that search existed fails to start, where it would ignore the
  /// program and its seeds. Naming either flag selects it, with an empty value too, so that the
  /// runtime refuses what is missing.
  ///
  /// `genKeys.sh` splits its launch line on spaces, so a seed with one is refused: it would
  /// arrive as two arguments.
  @Test
  void generatorPassesTheProgramAndItsSeeds() throws Exception {
    final var program = "-Dsoftware.sava.vanity.program=";
    final var seeds = "-Dsoftware.sava.vanity.seeds=";
    final var byKey = List.of("-m", "software.sava.vanity/software.sava.vanity.Entrypoint");
    final var byProgramAddress = List.of("-m", "software.sava.vanity/software.sava.vanity.ProgramAddressEntrypoint");
    assertEquals(0, harness.invokeGenerator(
            Map.of(), "--program=Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm", "--seeds=string:programmatic-signer,key"
        ).status()
    );
    final var given = harness.calls().getLast();
    assertEquals("java", given.program());
    assertTrue(given.args().contains(program + "Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm"), given.args()::toString);
    assertTrue(given.args().contains(seeds + "string:programmatic-signer,key"), given.args()::toString);
    assertEquals(byProgramAddress, given.args().subList(given.args().size() - 2, given.args().size()));

    harness.resetCalls();
    assertEquals(0, harness.invokeGenerator(Map.of()).status());
    final var notGiven = harness.calls().getLast();
    assertTrue(notGiven.args().contains(program), notGiven.args()::toString);
    assertTrue(notGiven.args().contains(seeds), notGiven.args()::toString);
    assertEquals(byKey, notGiven.args().subList(notGiven.args().size() - 2, notGiven.args().size()));

    for (final var flags : List.of(
        List.of("--program=", "--seeds="), List.of("--program="), List.of("--seeds="), List.of("--seeds=key"),
        List.of("--docker", "--seeds=key")
    )) {
      harness.resetCalls();
      assertEquals(0, harness.invokeGenerator(Map.of(), flags.toArray(String[]::new)).status(), flags::toString);
      final var named = harness.calls().getLast().args();
      assertEquals(byProgramAddress, named.subList(named.size() - 2, named.size()), flags::toString);
    }
    harness.resetCalls();
    assertEquals(0, harness.invokeGenerator(Map.of(), "--docker").status());
    final var docker = harness.calls().getLast().args();
    assertEquals(byKey, docker.subList(docker.size() - 2, docker.size()));

    for (final var flag : List.of(
        "--seeds=string:a b,key", "--seeds=key,string:a\tb", "--seeds", "--program",
        "--program= Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm"
    )) {
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of(), flag);
      harness.assertRejected(result, flag);
    }
  }

  /// A bare `--docker`, under any of its names, runs `genKeys.sh` in the image its build makes,
  /// `sava-vanity:local`, as a bare `--docker` does for `verifyKey.sh`. The flag itself is not
  /// taken for the image's name.
  @Test
  void generatorBareDockerFlagSelectsTheLocalImage() throws Exception {
    final var images = Map.of(
        "--docker", "sava-vanity:local", "--d", "sava-vanity:local", "--dockerImage", "sava-vanity:local",
        "--docker=synthetic:test", "synthetic:test"
    );
    for (final var flag : images.entrySet()) {
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of(), flag.getKey());
      assertEquals(0, result.status(), () -> flag.getKey() + ": " + result.err());
      final var calls = harness.calls();
      assertEquals(2, calls.size(), calls::toString);
      assertEquals(List.of("image", "inspect", flag.getValue()), calls.get(0).args(), flag.getKey());
      final var run = calls.get(1);
      assertEquals("docker", run.program(), flag.getKey());
      assertEquals("run", run.args().getFirst(), flag.getKey());
      // the image is the last Docker argument: the runtime's own arguments follow it
      assertEquals("-server", run.args().get(run.indexOf(flag.getValue()) + 1), () -> flag.getKey() + ": " + run.args());
    }

    // with a build asked for, the bare flag also names the image that is built
    harness.resetCalls();
    assertEquals(0, harness.invokeGenerator(Map.of(), "--docker", "--build").status());
    final var built = harness.calls();
    assertEquals(2, built.size(), built::toString);
    assertEquals("build", built.get(0).args().getFirst());
    assertEquals("sava-vanity:local", built.get(0).args().get(built.get(0).indexOf("-t") + 1));
    assertEquals("-server", built.get(1).args().get(built.get(1).indexOf("sava-vanity:local") + 1));
  }

  /// Only a run that encrypts with Argon2id derives a key, so only that run gets the heap
  /// `genKeys.sh` sizes for its derivations; every other run keeps the default heap. Argon2id is
  /// the default `kdf`, encrypting or not.
  @Test
  void generatorSizesTheHeapOnlyForARunThatEncryptsWithArgon2id() throws Exception {
    record Run(boolean sized, String... options) {
    }
    final var runs = List.of(
        new Run(true, "--kdf=argon2id", "--numThreads=2", "--passwordEnv=TEST_PASSWORD"),
        new Run(false, "--kdf=argon2id", "--numThreads=2"),
        new Run(false, "--kdf=argon2id", "--numThreads=2", "--encrypt=false"),
        new Run(false, "--kdf=pbkdf2", "--numThreads=2", "--passwordEnv=TEST_PASSWORD")
    );
    for (final var run : runs) {
      final var context = String.join(" ", run.options());
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of("TEST_PASSWORD", PASSWORD), run.options());
      assertEquals(0, result.status(), () -> context + ": " + result.err());
      // sized: 262144 KB for each of the two threads, plus 128 MiB
      final var heap = run.sized() ? List.of("-Xms640M", "-Xmx640M") : List.of("-Xms64M", "-Xmx128M");
      assertEquals(heap, harness.calls().getLast().args().subList(1, 3), context);
      assertEquals(run.sized(), result.out().contains("Sizing JVM heap"), () -> context + ": " + result.out());
    }
  }

  /// With no `--numThreads`, the heap follows the host's processor count, halved as the runtime
  /// halves it. `sysctl` gives the count on macOS. Linux has a `sysctl` that does not know
  /// `hw.ncpu`, so `nproc` answers there, and a host where neither answers is sized for one
  /// thread. A probe that fails does not end the script.
  @Test
  void generatorSizesTheHeapFromTheHostProcessorCount() throws Exception {
    record Host(String sysctl, String nproc, String heap) {
    }
    final var hosts = List.of(
        new Host("echo 12", "exit 1", "1664M"), // six threads of 262144 KB, plus 128 MiB
        new Host("exit 1", "echo 8", "1152M"),  // four threads
        new Host("exit 1", "exit 1", "384M")    // one thread
    );
    for (final var host : hosts) {
      harness.resetCalls();
      harness.writeExecutable(harness.bin().resolve("sysctl"), "#!/bin/bash\n" + host.sysctl() + '\n');
      harness.writeExecutable(harness.bin().resolve("nproc"), "#!/bin/bash\n" + host.nproc() + '\n');
      final var result = harness.invokeGenerator(Map.of("TEST_PASSWORD", PASSWORD), "--kdf=argon2id", "--passwordEnv=TEST_PASSWORD");
      assertEquals(0, result.status(), () -> host + ": " + result.err());
      assertEquals(List.of("-Xms" + host.heap(), "-Xmx" + host.heap()), harness.calls().getLast().args().subList(1, 3), host::toString);
    }
  }

  /// A flag that takes a value is refused when it is named without one, before anything is built
  /// or launched. Taken as written, its value would be its own name: `--outDir` alone would save
  /// the keys in a directory called `--outDir`.
  @Test
  void generatorRefusesAValueFlagNamedWithoutItsValue() throws Exception {
    final var flags = List.of(
        "--outDir", "--o", "--prefix", "--p", "--suffix", "--s", "--numThreads", "--nt", "--numKeys", "--nk",
        "--checkFound", "--cf", "--logDelay", "--ld", "--keyFormat", "--kf", "--jvm", "--jvmArgs"
    );
    for (final var flag : flags) {
      harness.resetCalls();
      final var result = harness.invokeGenerator(Map.of(), flag);
      harness.assertRejected(result, flag);
      assertTrue(result.out().contains("'" + flag + "=VALUE' requires a value."), () -> flag + ": " + result.out());
    }
  }

  /// The password `--password` reads is the one that was typed: its leading and trailing spaces
  /// and tabs are part of it, as they are when the runtime reads a password from its console,
  /// which is how a saved key is verified later.
  @Test
  void generatorKeepsTheEdgesOfATypedPassword() throws Exception {
    // the second is all edge: the script used to read it as empty and ask again
    for (final var typed : List.of("  " + PASSWORD + " \t", " \t ")) {
      harness.resetCalls();
      final var result = harness.invokeGeneratorTyping(typed + '\n' + typed + '\n', "--password");
      assertEquals(0, result.status(), result.err());
      final var run = harness.calls().getLast();
      assertEquals("java", run.program());
      assertEquals(typed, run.password());
    }
  }

  /// `genKeys.sh` exports the password as `SAVA_VANITY_ENCRYPT_PASSWORD` before it builds the
  /// local runtime. The build has no use for it, so `gradlew` is started with that variable
  /// unset, and the runtime after it still gets it.
  @Test
  void generatorDoesNotPassItsPasswordExportToTheBuild() throws Exception {
    final var result = harness.invokeGenerator(Map.of("TEST_PASSWORD", PASSWORD), "--build", "--passwordEnv=TEST_PASSWORD");
    assertEquals(0, result.status(), result.err());
    final var calls = harness.calls();
    assertEquals(2, calls.size(), calls::toString);
    assertEquals("gradlew", calls.get(0).program());
    assertNull(calls.get(0).password(), "the build must not inherit the script's export");
    assertEquals("java", calls.get(1).program());
    assertEquals(PASSWORD, calls.get(1).password());
  }

  /// `genKeys.sh` traces its launch with `set -x`, and a trace prints the operands of every test
  /// it evaluates. Nothing after that line may read the password itself: not one the caller
  /// already exported, and not one named by `--passwordEnv`; not in the Docker branch, with the
  /// image present or built first, and not in the local one. The runtime is still handed the
  /// password in its environment, Docker by the variable's name, and never among the arguments.
  @Test
  void generatorTraceOmitsThePassword() throws Exception {
    final var sources = Map.of(
        "--encrypt", Map.of(PASSWORD_ENV, PASSWORD),
        "--passwordEnv=TEST_PASSWORD", Map.of("TEST_PASSWORD", PASSWORD)
    );
    final var launches = new String[][]{{"--docker=synthetic:test"}, {"--docker=synthetic:test", "--build"}, {}, {"--build"}};
    for (final var source : sources.entrySet()) {
      for (final var launch : launches) {
        final var options = new ArrayList<>(List.of(launch));
        options.add(source.getKey());
        final var context = String.join(" ", options);
        final boolean docker = launch.length > 0 && launch[0].startsWith("--docker");
        harness.resetCalls();
        final var result = harness.invokeGenerator(source.getValue(), options.toArray(String[]::new));
        assertEquals(0, result.status(), () -> context + ": " + result.err());
        assertTrue(result.err().contains(docker ? "+ docker run" : "/bin/java "), () -> context + ": the launch is traced: " + result.err());
        assertFalse(showsPassword(result), () -> context + ": the trace must not print the password");

        final var run = harness.calls().getLast();
        assertEquals(docker ? "docker" : "java", run.program(), context);
        assertEquals(PASSWORD, run.password(), context);
        assertFalse(run.args().contains(PASSWORD), () -> context + ": the password must never be an argument");
        if (docker) {
          assertEquals("run", run.args().getFirst(), context);
          assertEquals(PASSWORD_ENV, run.args().get(run.indexOf("-e") + 1), context);
          assertFalse(run.args().contains("-it"), () -> context + ": a supplied password needs no terminal");
        }
      }
    }

    // with no password to hand over, or an empty one, the runtime prompts: a terminal, no variable
    for (final var environment : List.of(Map.<String, String>of(), Map.of(PASSWORD_ENV, ""))) {
      harness.resetCalls();
      final var prompting = harness.invokeGenerator(environment, "--docker=synthetic:test", "--encrypt");
      assertEquals(0, prompting.status(), prompting.err());
      final var run = harness.calls().getLast();
      assertEquals("run", run.args().getFirst());
      assertTrue(run.args().contains("-it"), () -> environment + ": a prompt needs a terminal: " + run.args());
      assertFalse(run.args().contains("-e"), () -> environment + ": no variable to hand over: " + run.args());
    }
  }

  /// A caller's `bash -x` does not make `genKeys.sh` print the password, which the script
  /// switches tracing off before it reads; the launch is still traced by the script, and the
  /// runtime is still handed the password. The refusals below do not repeat what they were given.
  @Test
  void generatorOmitsThePasswordFromACallersTraceAndFromTheseRefusals() throws Exception {
    final var sources = Map.of(
        "--encrypt", Map.of(PASSWORD_ENV, PASSWORD),
        "--passwordEnv=TEST_PASSWORD", Map.of("TEST_PASSWORD", PASSWORD)
    );
    for (final var source : sources.entrySet()) {
      harness.resetCalls();
      final var traced = harness.invokeGeneratorTracing(source.getValue(), source.getKey());
      assertEquals(0, traced.status(), () -> source.getKey() + ": " + traced.err());
      assertTrue(traced.err().contains("/bin/java "), () -> source.getKey() + ": the launch is traced: " + traced.err());
      assertFalse(showsPassword(traced), () -> source.getKey() + ": the caller's trace must not print the password");
      assertEquals(PASSWORD, harness.calls().getLast().password(), source.getKey());
    }

    // the password as the value of the flag that asks for encryption, under a mistyped flag,
    // where the name of a variable belongs (one that is no name, and one that could be), and bare
    final var asAName = "synthetic_password_typed_as_a_name";
    final var mistyped = Map.of(
        "--encrypt=" + PASSWORD, "'--encrypt=[0|1]' or [true|false].",
        "--pasword=" + PASSWORD, "Unsupported flag '--pasword'.",
        "--passwordEnv=" + PASSWORD, "'--passwordEnv=ENV_VAR_NAME' requires the name of an environment variable.",
        "--passwordEnv=" + asAName, "The environment variable named by '--passwordEnv' is empty or not set.",
        PASSWORD, "Unhandled argument, all flags must begin with '--'."
    );
    for (final var refused : mistyped.entrySet()) {
      for (final boolean trace : new boolean[]{false, true}) {
        final var context = refused.getValue() + (trace ? " (traced)" : "");
        harness.resetCalls();
        final var result = trace
            ? harness.invokeGeneratorTracing(Map.of(), refused.getKey())
            : harness.invokeGenerator(Map.of(), refused.getKey());
        assertNotEquals(0, result.status(), context);
        assertEquals(refused.getValue() + "\n", result.out(), context);
        assertFalse(showsPassword(result), () -> context + ": " + result.out() + result.err());
        assertFalse((result.out() + result.err()).contains(asAName), () -> context + ": " + result.out() + result.err());
        assertTrue(harness.calls().isEmpty(), () -> context + ": nothing may be launched");
      }
    }
  }

  @Test
  void missingAndDirectoryKeys() throws Exception {
    for (final var key : new Path[]{harness.root().resolve("missing"), harness.root()}) {
      harness.assertRejected(harness.invoke(key), 1, key.toString());
    }
  }

  @Test
  void explicitPasswordValidation() throws Exception {
    harness.assertRejected(harness.invoke("--passwordEnv=ABSENT_SYNTHETIC_PASSWORD"), "absent variable");
    harness.assertRejected(harness.invoke(Map.of("TEST_PASSWORD", ""), "--passwordEnv=TEST_PASSWORD"), "empty variable");
    harness.assertRejected(harness.invoke("--passwordEnv=BAD-NAME"), "invalid variable name");
  }

  @Test
  void implicitEmptyPasswordIsUnset() throws Exception {
    final var result = harness.invoke(Map.of(PASSWORD_ENV, ""));
    assertEquals(0, result.status(), result.err());
    assertNull(harness.calls().getFirst().password());
  }

  @Test
  void passwordAndLegacyFlagWithoutSecretOutput() throws Exception {
    final var result = harness.invokeTracing(Map.of("TEST_PASSWORD", PASSWORD), "--passwordEnv=TEST_PASSWORD", "--legacyDockerPassword");
    assertEquals(0, result.status(), result.err());
    final var call = harness.calls().getFirst();
    assertEquals(PASSWORD, call.password());
    assertEquals(List.of(harness.key().toString(), ADDRESS, "--legacy-docker-password"), call.lastArgs(3));
    assertFalse(result.outputContains(PASSWORD), "a traced launcher must not print the password");
    assertFalse(call.args().contains(PASSWORD), "the password must never be an argument");
  }

  @Test
  void dockerSafeArgumentsAndExactMount() throws Exception {
    final var key = harness.root().resolve("parent space").resolve("key space ; $()");
    Files.createDirectory(key.getParent());
    Files.writeString(key, "synthetic");
    final var result = harness.invoke(key, Map.of(PASSWORD_ENV, PASSWORD), "--docker", "--dockerUser=1001:2002", "--legacyDockerPassword");
    assertEquals(0, result.status(), result.err());
    final var calls = harness.calls();
    assertEquals(2, calls.size(), calls::toString);
    final var inspect = calls.get(0);
    final var run = calls.get(1);
    assertEquals(List.of("image", "inspect", "sava-vanity:local"), inspect.args());
    assertEquals(List.of("run", "--network", "none", "--rm",
            "-e", "JDK_JAVA_OPTIONS", "-e", "JAVA_TOOL_OPTIONS", "-e", "_JAVA_OPTIONS",
            "--user", "1001:2002",
            "-e", PASSWORD_ENV, "--mount",
            "type=bind,source=" + key + ",target=/key.properties,readonly",
            "sava-vanity:local"
        ), run.args().subList(0, 17)
    );
    assertEquals(List.of("-server", "-Xms64m", "-Xmx512m", "-m", MODULE), run.args().subList(17, 22));
    assertEquals(List.of("/key.properties", ADDRESS, "--legacy-docker-password"), run.lastArgs(3));
    assertEquals(PASSWORD, run.password());
    assertFalse(run.args().contains(PASSWORD), "the password must never be an argument");
    assertFalse(result.outputContains(PASSWORD), "the launcher must not print the password");
  }

  @Test
  void dockerCustomHeapOptionsAndModule() throws Exception {
    final var result = harness.invoke(Map.of(PASSWORD_ENV, PASSWORD), "--docker", "--jvmArgs=-server -Xms16M -Xmx2G", "--maxHeap=3g");
    assertEquals(0, result.status(), result.err());
    final var run = harness.calls().getLast();
    assertEquals(List.of("-server", "-Xms16M", "-Xmx2G", "-Xmx3g", "-m", MODULE, "/key.properties", ADDRESS),
        run.argsFrom(run.indexOf("sava-vanity:local") + 1)
    );
  }

  @Test
  void dockerPromptRequiresTerminalBeforeBuild() throws Exception {
    for (final var environment : List.of(Map.<String, String>of(), Map.of(PASSWORD_ENV, ""))) {
      final var result = harness.invoke(environment, "--docker", "--build");
      harness.assertRejected(result, environment.toString());
      assertTrue(result.err().contains("--passwordEnv"), result.err());
    }
  }

  @Test
  void dockerPromptWithTerminal() throws Exception {
    final var result = harness.invokeInTerminal(Terminal.STDIN_AND_STDOUT, Map.of(PASSWORD_ENV, ""), "--dockerImage=synthetic:test");
    assertEquals(0, result.status(), result.err());
    final var run = harness.calls().getLast();
    assertTrue(run.args().contains("-it"), run.args()::toString);
    assertFalse(run.args().contains(PASSWORD_ENV), "an unset password must not be forwarded by name");
    assertNull(run.password());
  }

  @Test
  void dockerPromptRequiresBothTerminalStreams() throws Exception {
    for (final var terminal : new Terminal[]{new Terminal(true, false, false), new Terminal(false, true, false)}) {
      final var result = harness.invokeInTerminal(terminal, Map.of(), "--docker", "--build");
      harness.assertRejected(result, terminal.toString());
      assertTrue(result.err().contains("--passwordEnv"), result.err());
    }
  }

  @Test
  void requestedBuildResolvesRepositoryFromLauncher() throws Exception {
    final var environment = jvmEnvironment("-Xlog:help");
    final var result = harness.invoke(environment, "--build");
    assertEquals(0, result.status(), result.err());
    final var calls = harness.calls();
    assertEquals(2, calls.size(), calls::toString);
    final var build = calls.get(0);
    final var run = calls.get(1);
    assertEquals("gradlew", build.program());
    assertEquals(List.of(":sava-vanity:image"), build.args());
    assertEquals(environment, build.jvmEnvironment(), "build-time tuning keeps the caller's JVM options");
    assertEquals("java", run.program());
    assertEquals(unsetJvmEnvironment(), run.jvmEnvironment(), "the verifier runtime must not inherit JVM options");
  }

  @Test
  void dockerJvmEnvironmentClearedOnlyForRuntime() throws Exception {
    final var environment = jvmEnvironment("-Xlog:help");
    final var withPassword = new HashMap<>(environment);
    withPassword.put(PASSWORD_ENV, PASSWORD);
    final var result = harness.invoke(withPassword, "--docker", "--build");
    assertEquals(0, result.status(), result.err());
    final var calls = harness.calls();
    assertEquals(2, calls.size(), calls::toString);
    final var build = calls.get(0);
    final var run = calls.get(1);
    assertEquals("build", build.args().getFirst());
    assertEquals(environment, build.jvmEnvironment());
    assertEquals("run", run.args().getFirst());
    assertEquals(unsetJvmEnvironment(), run.jvmEnvironment());
    for (final var name : JVM_ENV) {
      assertEquals("-e", run.args().get(run.indexOf(name) - 1), name);
    }
  }

  @Test
  void invalidDockerUserAndMountPaths() throws Exception {
    for (final var option : new String[]{"--dockerUser=1", "--dockerUser=-1:2", "--dockerUser=user:group",
        "--dockerUser=1:2:3", "--dockerUser=1:2 --privileged"}) {
      harness.assertRejected(harness.invoke(Map.of(PASSWORD_ENV, PASSWORD), "--docker", option), option);
    }
    harness.assertRejected(harness.invoke("--dockerUser=1:2"), "--dockerUser without Docker");
    for (final var name : new String[]{"comma,key", "quote\"key", "newline\nkey", "trailing\n"}) {
      final var key = harness.root().resolve(name);
      Files.writeString(key, "synthetic");
      final var result = harness.invoke(key, Map.of(PASSWORD_ENV, PASSWORD), "--docker", "--build");
      harness.assertRejected(result, name);
      assertTrue(result.err().contains("use local verification"), result.err());
    }
  }
}
