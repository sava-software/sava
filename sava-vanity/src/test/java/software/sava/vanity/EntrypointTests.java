package software.sava.vanity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.vanity.Result;
import software.sava.core.accounts.vanity.Subsequence;
import software.sava.core.accounts.vanity.VanityAddressGenerator;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// The CLI's configuration surface. Every knob a user can set arrives as a system
/// property and is parsed here, so a wrong default or a silently swallowed value
/// changes what gets generated and where it is written.
final class EntrypointTests {

  private static final String MODULE = "test.sava.vanity";

  private final List<String> setProperties = new ArrayList<>();

  private void property(final String name, final String value) {
    final var key = MODULE + '.' + name;
    setProperties.add(key);
    System.setProperty(key, value);
  }

  /// System properties are process wide, so nothing may leak between tests.
  @AfterEach
  void clearProperties() {
    setProperties.forEach(System::clearProperty);
    setProperties.clear();
  }

  @Test
  void encryptionIsRequestedUnlessUnsetOrFalse() {
    assertFalse(Entrypoint.encryptionRequested(MODULE));
    property("encrypt", "false");
    assertFalse(Entrypoint.encryptionRequested(MODULE));
    property("encrypt", "FALSE");
    assertFalse(Entrypoint.encryptionRequested(MODULE));
    property("encrypt", "true");
    assertTrue(Entrypoint.encryptionRequested(MODULE));
    property("encrypt", "");
    assertTrue(Entrypoint.encryptionRequested(MODULE), "any value but false asks for a password, as before");
  }

  @Test
  void intPropFallsBackWhenUnsetOrBlank() {
    assertEquals(7, Entrypoint.intProp(MODULE, "absent", 7));
    property("blank", "");
    assertEquals(7, Entrypoint.intProp(MODULE, "blank", 7));
    property("whitespace", "   ");
    assertEquals(7, Entrypoint.intProp(MODULE, "whitespace", 7));
  }

  @Test
  void intPropParsesSetValues() {
    property("threads", "12");
    assertEquals(12, Entrypoint.intProp(MODULE, "threads", 1));
    property("negative", "-3");
    assertEquals(-3, Entrypoint.intProp(MODULE, "negative", 1));
    property("zero", "0");
    assertEquals(0, Entrypoint.intProp(MODULE, "zero", 1));
  }

  /// A malformed number is a startup failure rather than a silent fallback — the
  /// user asked for a specific value and did not get it.
  @Test
  void intPropRejectsGarbage() {
    property("garbage", "twelve");
    assertThrows(NumberFormatException.class, () -> Entrypoint.intProp(MODULE, "garbage", 1));
    property("overflow", "99999999999999");
    assertThrows(NumberFormatException.class, () -> Entrypoint.intProp(MODULE, "overflow", 1));
  }

  @Test
  void boolPropFallsBackWhenUnsetOrBlank() {
    assertTrue(Entrypoint.boolProp(MODULE, "absent", true));
    assertFalse(Entrypoint.boolProp(MODULE, "absent", false));
    property("blank", "  ");
    assertTrue(Entrypoint.boolProp(MODULE, "blank", true));
  }

  /// Boolean.parseBoolean is lenient: anything that is not "true" is false. Pinned
  /// because a user typing `yes` gets false rather than an error.
  @Test
  void boolPropIsLenientAboutNonTrueValues() {
    property("t", "true");
    assertTrue(Entrypoint.boolProp(MODULE, "t", false));
    property("upper", "TRUE");
    assertTrue(Entrypoint.boolProp(MODULE, "upper", false));
    property("mixed", "TrUe");
    assertTrue(Entrypoint.boolProp(MODULE, "mixed", false));

    for (final String value : new String[]{"yes", "1", "on", "false", "no"}) {
      property("v", value);
      assertFalse(Entrypoint.boolProp(MODULE, "v", true), value + " parses as false");
    }
  }

  @Test
  void durationPropFallsBackWhenUnsetOrBlank() {
    assertEquals(Duration.ofSeconds(5), Entrypoint.durationProp(MODULE, "absent", Duration.ofSeconds(5)));
    property("blank", "");
    assertEquals(Duration.ofSeconds(5), Entrypoint.durationProp(MODULE, "blank", Duration.ofSeconds(5)));
  }

  /// The "PT" prefix is optional, so `30s` and `PT30S` both work.
  @Test
  void durationPropAcceptsBareAndPrefixedValues() {
    property("bare", "30S");
    assertEquals(Duration.ofSeconds(30), Entrypoint.durationProp(MODULE, "bare", Duration.ZERO));
    property("prefixed", "PT30S");
    assertEquals(Duration.ofSeconds(30), Entrypoint.durationProp(MODULE, "prefixed", Duration.ZERO));
    property("minutes", "5M");
    assertEquals(Duration.ofMinutes(5), Entrypoint.durationProp(MODULE, "minutes", Duration.ZERO));
    property("compound", "1H30M");
    assertEquals(Duration.ofMinutes(90), Entrypoint.durationProp(MODULE, "compound", Duration.ZERO));
  }

  /// The prefix check is case sensitive, so a lowercase `pt30s` becomes `PTpt30s`
  /// and fails to parse rather than being accepted.
  @Test
  void durationPropRejectsMalformedValues() {
    property("lower", "pt30s");
    assertThrows(DateTimeParseException.class, () -> Entrypoint.durationProp(MODULE, "lower", Duration.ZERO));
    property("garbage", "soon");
    assertThrows(DateTimeParseException.class, () -> Entrypoint.durationProp(MODULE, "garbage", Duration.ZERO));
    property("empty-unit", "30");
    assertThrows(DateTimeParseException.class, () -> Entrypoint.durationProp(MODULE, "empty-unit", Duration.ZERO));
  }

  @Test
  void maybePluralAddsAnSExceptForOne() {
    assertEquals("1 key", Entrypoint.maybePlural(1, "key"));
    assertEquals("0 keys", Entrypoint.maybePlural(0, "key"));
    assertEquals("2 keys", Entrypoint.maybePlural(2, "key"));
    assertEquals("1000000 keys", Entrypoint.maybePlural(1_000_000, "key"));
  }

  /// Counts are unsigned — the searched counter is a u64 in spirit, so a value
  /// past Long.MAX_VALUE must print as a large positive number, not a negative.
  @Test
  void maybePluralPrintsCountsUnsigned() {
    assertEquals("18446744073709551615 keys", Entrypoint.maybePlural(-1L, "key"));
    assertEquals("9223372036854775808 keys", Entrypoint.maybePlural(Long.MIN_VALUE, "key"));
  }

  @Test
  void formatDurationStripsThePrefixAndSubSecondPrecision() {
    assertEquals("0S", Entrypoint.formatDuration(Duration.ZERO));
    assertEquals("30S", Entrypoint.formatDuration(Duration.ofSeconds(30)));
    assertEquals("1M30S", Entrypoint.formatDuration(Duration.ofSeconds(90)));
    assertEquals("1H", Entrypoint.formatDuration(Duration.ofHours(1)));
    // milliseconds are truncated away rather than rounded
    assertEquals("1S", Entrypoint.formatDuration(Duration.ofMillis(1_999)));
    assertEquals("0S", Entrypoint.formatDuration(Duration.ofMillis(999)));
  }

  @Test
  void readKeyPathRequiresAnOutputDirectory() {
    final var ex = assertThrows(IllegalStateException.class,
        () -> Entrypoint.readKeyPath(MODULE, null, null)
    );
    assertTrue(ex.getMessage().contains("outDir"), ex.getMessage());

    property("outDir", "  ");
    final var blank = assertThrows(IllegalStateException.class,
        () -> Entrypoint.readKeyPath(MODULE, null, null)
    );
    assertTrue(blank.getMessage().contains("output directory"), blank.getMessage());
  }

  @Test
  void readKeyPathCreatesTheDirectory(@TempDir final Path tempDir) {
    final var target = tempDir.resolve("keys");
    property("outDir", target.toString());

    final var keyPath = Entrypoint.readKeyPath(MODULE, null, null);
    assertEquals(target, keyPath);
    assertTrue(Files.isDirectory(keyPath));
  }

  /// The search terms become directory names so runs do not overwrite each other.
  /// A prefix and a suffix nest rather than concatenating.
  @Test
  void readKeyPathNamesDirectoriesAfterTheSearchTerms(@TempDir final Path tempDir) {
    property("outDir", tempDir.toString());
    final var begins = Subsequence.create("sava", true, false, false);
    final var ends = Subsequence.create("xyz", true, false, false);

    assertEquals(tempDir.resolve("sava_"), Entrypoint.readKeyPath(MODULE, begins, null));
    assertEquals(tempDir.resolve("_xyz"), Entrypoint.readKeyPath(MODULE, null, ends));
    assertEquals(tempDir.resolve("sava_").resolve("_xyz"), Entrypoint.readKeyPath(MODULE, begins, ends));

    assertTrue(Files.isDirectory(tempDir.resolve("sava_").resolve("_xyz")));
  }

  @Test
  void readKeyPathIsIdempotent(@TempDir final Path tempDir) {
    property("outDir", tempDir.toString());
    final var first = Entrypoint.readKeyPath(MODULE, null, null);
    final var second = Entrypoint.readKeyPath(MODULE, null, null);
    assertEquals(first, second);
    assertTrue(Files.isDirectory(second));
  }

  /// A run whose search loop never ends keeps printing progress lines; past this many bytes the
  /// captured stream fails the test instead of letting it hang.
  private static final int OUTPUT_LIMIT = 256 << 10;

  private static final class BoundedOutput extends OutputStream {

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    @Override
    public void write(final int b) {
      write(new byte[]{(byte) b}, 0, 1);
    }

    @Override
    public void write(final byte[] b, final int off, final int len) {
      if (bytes.size() + len > OUTPUT_LIMIT) {
        fail("the run kept printing past " + OUTPUT_LIMIT + " bytes");
      }
      bytes.write(b, off, len);
    }
  }

  /// Runs `action` with System.out captured and returns what it printed.
  private static String captureOut(final Executable action) throws Throwable {
    final var output = new BoundedOutput();
    final var original = System.out;
    System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
    try {
      action.execute();
    } finally {
      System.setOut(original);
    }
    return output.bytes.toString(StandardCharsets.UTF_8);
  }

  /// One worker, results checked every few keys, and no progress line within a test's lifetime.
  private void quickSearch(final Path outDir) {
    property("outDir", outDir.toString());
    property("numThreads", "1");
    property("checkFound", "4");
    property("logDelay", "1M");
  }

  /// The defaults the launcher documents for a pattern: case-insensitive, with 1337 numbers
  /// and letters.
  private static Subsequence defaultPattern(final String pattern) {
    return Subsequence.create(pattern, false, true, true);
  }

  private static String header(final String threads, final String keys, final long combinations, final String pattern) {
    return "\n" + threads + " searching for " + keys + " against " + combinations
        + " Base58 character combinations of " + pattern + "\n\n";
  }

  private static List<String> foundAccounts(final String out) {
    final var accounts = new ArrayList<String>();
    final var matcher = Pattern.compile("^Found account \\[(\\w+)] in ", Pattern.MULTILINE).matcher(out);
    while (matcher.find()) {
      accounts.add(matcher.group(1));
    }
    return accounts;
  }

  private static List<Path> files(final Path dir) throws IOException {
    try (final var stream = Files.list(dir)) {
      return stream.sorted().toList();
    }
  }

  private static Properties load(final Path file) throws IOException {
    final var properties = new Properties();
    try (final Reader reader = Files.newBufferedReader(file)) {
      properties.load(reader);
    }
    return properties;
  }

  @Test
  void noPasswordIsReadUnlessEncryptionIsRequested() {
    assertNull(Entrypoint.readPassword(MODULE));
    property("encrypt", "false");
    assertNull(Entrypoint.readPassword(MODULE));
  }

  /// Without the environment variable and without a console there is nowhere to read a password
  /// from, so the run is refused rather than generating keys unencrypted. The module's build keeps
  /// the variable out of the JVMs it starts, so there this test always runs; one started any other
  /// way may have it set.
  @Test
  void encryptionWithoutAPasswordSourceIsRefused() {
    final var environment = System.getenv("SAVA_VANITY_ENCRYPT_PASSWORD");
    assumeTrue(environment == null || environment.isEmpty(), "the password variable is set");
    assumeTrue(System.console() == null, "a console is attached");
    property("encrypt", "true");
    assertThrows(IllegalStateException.class, () -> Entrypoint.readPassword(MODULE));
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void runRequiresAPrefixOrSuffixBeforeWritingAnything(@TempDir final Path tempDir) {
    final var outDir = tempDir.resolve("keys");
    quickSearch(outDir);
    final var ex = assertThrows(IllegalStateException.class, () -> captureOut(() -> Entrypoint.run(MODULE, null, false)));
    assertEquals("Must configure a prefix or suffix.", ex.getMessage());
    assertFalse(Files.exists(outDir), "nothing may be written without a search term");
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void runWritesExactlyTheRequestedNumberOfKeysForAPrefix(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("prefix", "a");
    property("numKeys", "2");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final var pattern = defaultPattern("a");
    assertTrue(out.startsWith("Character options for prefix:" + System.lineSeparator()
        + pattern.charOptionsTable() + System.lineSeparator()), out
    );
    assertTrue(out.contains(header("1 thread", "2 keys", pattern.numCombinations(), "a...")), out);
    final var accounts = foundAccounts(out);
    assertEquals(2, accounts.size(), out);
    final var keyDir = tempDir.resolve("a_");
    assertEquals(2, files(keyDir).size());
    for (final var account : accounts) {
      assertTrue("aA4".indexOf(account.charAt(0)) >= 0, account);
      final var key = load(keyDir.resolve(account + ".properties"));
      assertEquals(account, key.getProperty("pubKey"));
      assertEquals("base64KeyPair", key.getProperty("encoding"));
    }
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void runSearchesForASuffixAlone(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final var pattern = defaultPattern("a");
    assertTrue(out.startsWith("Character options for suffix:" + System.lineSeparator()), out);
    assertTrue(out.contains(header("1 thread", "1 key", pattern.numCombinations(), "...a")), out);
    final var accounts = foundAccounts(out);
    assertEquals(1, accounts.size(), out);
    final var account = accounts.getFirst();
    assertTrue("aA4".indexOf(account.charAt(account.length() - 1)) >= 0, account);
    assertEquals(List.of(tempDir.resolve("_a").resolve(account + ".properties")), files(tempDir.resolve("_a")));
  }

  /// A prefix and a suffix must both match, so the combinations multiply.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void runWithAPrefixAndASuffixCountsTheirCombinedCombinations(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("prefix", "a");
    property("suffix", "b");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final long combinations = (long) defaultPattern("a").numCombinations() * defaultPattern("b").numCombinations();
    assertTrue(out.contains(header("1 thread", "1 key", combinations, "a...b")), out);
    final var accounts = foundAccounts(out);
    assertEquals(1, accounts.size(), out);
    assertTrue(Files.isRegularFile(tempDir.resolve("a_").resolve("_b").resolve(accounts.getFirst() + ".properties")));
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void runWritesTheRequestedKeyAndFileFormats(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");
    property("keyFormat", "base58PrivateKey");
    property("keyFileFormat", "json");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final var account = foundAccounts(out).getFirst();
    final var json = Files.readString(tempDir.resolve("_a").resolve(account + ".json"));
    assertTrue(json.contains("\"pubKey\": \"" + account + '"'), json);
    assertTrue(json.contains("\"encoding\": \"base58PrivateKey\""), json);
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void blankFormatsAndKdfFallBackToTheDefaults(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");
    property("keyFormat", " ");
    property("keyFileFormat", " ");
    property("kdf", " ");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final var account = foundAccounts(out).getFirst();
    final var key = load(tempDir.resolve("_a").resolve(account + ".properties"));
    assertEquals("base64KeyPair", key.getProperty("encoding"));
  }

  /// genKeys.sh sizes its heap by "the Java default of half the available processors (at least
  /// 1)" and passes the option empty when it is not given.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void theDefaultThreadCountIsHalfTheProcessors(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("numThreads", "");
    property("suffix", "a");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    final int threads = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    final var expected = threads == 1 ? "1 thread" : threads + " threads";
    assertTrue(out.contains(header(expected, "1 key", defaultPattern("a").numCombinations(), "...a")), out);
  }

  private void assertKdfRefused(final Path tempDir, final Class<? extends Throwable> type) {
    quickSearch(tempDir);
    property("suffix", "a");
    assertThrows(type, () -> captureOut(() -> Entrypoint.run(MODULE, null, false)));
  }

  private void assertKdfAccepted(final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");
    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));
    assertEquals(1, foundAccounts(out).size(), out);
  }

  /// Unencrypted runs derive nothing, so these check the KDF choice without paying for one: an
  /// unsupported name and a partial Argon2id set are the launcher's refusals, and out-of-range
  /// values reach the library, which rejects them.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void anUnsupportedKdfIsRefused(@TempDir final Path tempDir) {
    property("kdf", "scrypt");
    assertKdfRefused(tempDir, IllegalStateException.class);
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void pbkdf2IterationsReachTheLibrary(@TempDir final Path tempDir) {
    for (final var name : new String[]{"PBKDF2", "pbkdf2", " "}) {
      property("kdf", name);
      property("kdfIterations", "1");
      assertKdfRefused(tempDir, IllegalArgumentException.class);
    }
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void pbkdf2IgnoresArgon2idParameters(@TempDir final Path tempDir) throws Throwable {
    property("kdf", "Pbkdf2");
    property("kdfMemoryKB", "1");
    assertKdfAccepted(tempDir);
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void argon2idWithoutParametersIsAccepted(@TempDir final Path tempDir) throws Throwable {
    property("kdf", "Argon2id");
    assertKdfAccepted(tempDir);
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void argon2idParametersAreAllOrNothing(@TempDir final Path tempDir) {
    final var names = new String[]{"kdfMemoryKB", "kdfParallelism", "kdfIterations"};
    final var values = new String[]{"19456", "1", "1"};
    for (int given = 0; given < names.length; ++given) {
      // one parameter alone, then the other two without it
      clearProperties();
      property("kdf", "argon2id");
      property(names[given], values[given]);
      assertKdfRefused(tempDir, IllegalStateException.class);
      clearProperties();
      property("kdf", "argon2id");
      for (int other = 0; other < names.length; ++other) {
        if (other != given) {
          property(names[other], values[other]);
        }
      }
      assertKdfRefused(tempDir, IllegalStateException.class);
    }
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void argon2idWithAllThreeParametersReachesTheLibrary(@TempDir final Path tempDir) {
    property("kdf", "argon2id");
    property("kdfMemoryKB", "1");
    property("kdfParallelism", "1");
    property("kdfIterations", "1");
    assertKdfRefused(tempDir, IllegalArgumentException.class);
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void argon2idWithAllThreeValidParametersIsAccepted(@TempDir final Path tempDir) throws Throwable {
    property("kdf", "argon2id");
    property("kdfMemoryKB", "19456");
    property("kdfParallelism", "1");
    property("kdfIterations", "1");
    assertKdfAccepted(tempDir);
  }

  /// A positive iteration count selects PBKDF2 at that cost, here the library's minimum.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(120)
  void aPbkdf2IterationCountReachesTheKeyFile(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");
    property("kdfIterations", "500000");

    final var out = captureOut(() -> Entrypoint.run(MODULE, "launcher-test-password".toCharArray(), false));

    final var account = foundAccounts(out).getFirst();
    final var key = load(tempDir.resolve("_a").resolve(account + ".properties"));
    assertEquals("PBKDF2WithHmacSHA512", key.getProperty("kdf"));
    assertEquals("500000", key.getProperty("iterations"));
  }

  /// A generator whose polls are scripted: null is a poll that timed out. Each poll searches
  /// eight more keys.
  private static final class Scripted implements VanityAddressGenerator {

    private final Iterator<Result> polls;
    private final List<Long> timeouts = new ArrayList<>();

    Scripted(final Result... polls) {
      this.polls = Arrays.asList(polls).iterator();
    }

    @Override
    public Result poll(final long timeout, final TimeUnit timeUnit) {
      timeouts.add(timeUnit.toNanos(timeout));
      return polls.next();
    }

    @Override
    public long numSearched() {
      return timeouts.size() * 8L;
    }

    @Override
    public int numFound() {
      throw new UnsupportedOperationException();
    }

    @Override
    public void breakOut() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Result take() {
      throw new UnsupportedOperationException();
    }
  }

  /// A progress line, with its counts in the digits of the locale the launcher formats them in.
  private static String progress(final long found, final long from, final long to, final String elapsed) {
    return String.format("Found %,d key(s) out of [%,d, %,d) in %s\n", found, from, to, elapsed);
  }

  /// The progress line reports the keys found so far, the window being searched (from the count
  /// searched to that plus one stretch of checkFound keys per thread, here three of four) and the
  /// time since the report began, here 40.5 seconds a poll. The report ends with the last
  /// requested key, without another poll.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void aPollThatTimesOutPrintsAProgressLineUntilTheRequestedKeysAreFound() throws Throwable {
    final var first = new Result(PublicKey.createPubKey(new byte[32]), new byte[64], 2_500);
    final var keyBytes = new byte[32];
    Arrays.fill(keyBytes, (byte) 7);
    final var second = new Result(PublicKey.createPubKey(keyBytes), new byte[64], 61_000);
    final var generator = new Scripted(null, null, first, null, second);
    final LongSupplier clock = () -> 1_000_000_007L + generator.timeouts.size() * 40_500_000_000L;

    final var out = captureOut(() -> Entrypoint.report(generator, null, 7, 3, 4, 2, clock));

    assertEquals(progress(0, 8, 20, "40S")
        + progress(0, 16, 28, "1M21S")
        + "Found account [" + first.publicKey() + "] in 2S\n"
        + progress(1, 32, 44, "2M42S")
        + "Found account [" + second.publicKey() + "] in 1M1S\n", out
    );
    assertEquals(List.of(7L, 7L, 7L, 7L, 7L), generator.timeouts);
  }

  private static final String PROGRAM = "Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm";
  private static final String COLD_KEY = "CoLdbXsasikBa1rB1ynf4GcGzuH2521vPGiwxnr2Z6D5";

  /// Seeds use the Solana CLI's notation, with `key` where the generated key's address goes.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void theSeedsAreReadOnEitherSideOfTheKey() throws Throwable {
    final var seeds = "string:programmatic-signer,hex:0aFF,string:a:b,key,pubkey:" + COLD_KEY + ",string:,string:\u00e9";
    property("program", ' ' + PROGRAM + ' ');
    property("seeds", seeds);
    final Entrypoint.ProgramAddress[] read = new Entrypoint.ProgramAddress[1];
    final var out = captureOut(() -> read[0] = Entrypoint.programAddress(MODULE));
    assertEquals(
        "Matching the address program " + PROGRAM + " derives from the seeds " + seeds + System.lineSeparator(),
        out
    );
    assertEquals(PublicKey.fromBase58Encoded(PROGRAM), read[0].programId());
    assertEquals(3, read[0].seedsBeforeKey().size());
    assertArrayEquals("programmatic-signer".getBytes(StandardCharsets.US_ASCII), read[0].seedsBeforeKey().getFirst());
    assertArrayEquals(new byte[]{0x0a, (byte) 0xff}, read[0].seedsBeforeKey().get(1));
    assertArrayEquals(new byte[]{'a', ':', 'b'}, read[0].seedsBeforeKey().getLast());
    assertEquals(3, read[0].seedsAfterKey().size());
    assertArrayEquals(PublicKey.fromBase58Encoded(COLD_KEY).toByteArray(), read[0].seedsAfterKey().getFirst());
    assertEquals(0, read[0].seedsAfterKey().get(1).length);
    assertArrayEquals(new byte[]{(byte) 0xc3, (byte) 0xa9}, read[0].seedsAfterKey().getLast());

    property("seeds", "key");
    captureOut(() -> read[0] = Entrypoint.programAddress(MODULE));
    assertTrue(read[0].seedsBeforeKey().isEmpty());
    assertTrue(read[0].seedsAfterKey().isEmpty());
  }

  /// The expected address is `COLD_KEY`'s programmatic signer on devnet under Anza's Ed25519
  /// Programmatic Signer.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void aKeysProgramAddressIsDerivedFromTheSeedsAroundIt() throws Throwable {
    property("program", PROGRAM);
    property("seeds", "string:programmatic-signer,key");
    final Entrypoint.ProgramAddress[] read = new Entrypoint.ProgramAddress[1];
    captureOut(() -> read[0] = Entrypoint.programAddress(MODULE));
    final var coldKey = PublicKey.fromBase58Encoded(COLD_KEY);
    final var derived = read[0].derive(coldKey);
    assertEquals("9ZFa5G57tEe3hAgbvtpS43gJqqn1xm56uWNgVK1PY8SW", derived.publicKey().toBase58());
    assertEquals(255, derived.nonce());

    property("seeds", "hex:01,key,pubkey:" + PROGRAM + ",string:x");
    final Entrypoint.ProgramAddress[] around = new Entrypoint.ProgramAddress[1];
    captureOut(() -> around[0] = Entrypoint.programAddress(MODULE));
    final var program = PublicKey.fromBase58Encoded(PROGRAM);
    assertEquals(
        PublicKey.findProgramAddress(List.of(new byte[]{1}, coldKey.toByteArray(), program.toByteArray(), new byte[]{'x'}), program).publicKey(),
        around[0].derive(coldKey).publicKey()
    );

    final var result = new Result(coldKey, new byte[64], 2_500);
    final var generator = new Scripted(result);
    final var out = captureOut(() -> Entrypoint.report(generator, read[0], 7, 3, 4, 1, () -> 0L));
    assertEquals(
        "Found account [CoLdbXsasikBa1rB1ynf4GcGzuH2521vPGiwxnr2Z6D5] with program address"
            + " [9ZFa5G57tEe3hAgbvtpS43gJqqn1xm56uWNgVK1PY8SW] and bump 255 in 2S\n",
        out
    );
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void seedsThatCannotDeriveAnAddressAreRefused(@TempDir final Path tempDir) throws Throwable {
    assertTrue(assertThrows(IllegalStateException.class, () -> Entrypoint.programAddress(MODULE)).getMessage().contains(".program"));
    property("program", "  ");
    property("seeds", "");
    assertTrue(assertThrows(IllegalStateException.class, () -> Entrypoint.programAddress(MODULE)).getMessage().contains(".program"));
    property("seeds", "key");
    assertTrue(assertThrows(IllegalStateException.class, () -> Entrypoint.programAddress(MODULE)).getMessage().contains(".program"));
    property("program", PROGRAM);
    property("seeds", " ");
    assertTrue(assertThrows(IllegalStateException.class, () -> Entrypoint.programAddress(MODULE)).getMessage().contains(".seeds"));

    for (final var seeds : List.of("string:a", "string:a,string:b", "key,key", "key,string:a,key")) {
      property("seeds", seeds);
      final var out = captureOut(() -> assertThrows(IllegalStateException.class, () -> Entrypoint.programAddress(MODULE), seeds));
      assertEquals("", out);
    }
    for (final var seeds : List.of(
        "key,programmatic-signer", "key,utf8:a", "key,:a", "key,", ",key", "key,hex:0g", "Key",
        "key,string:" + "a".repeat(33),
        "key" + ",string:a".repeat(15)
    )) {
      property("seeds", seeds);
      final var out = captureOut(() -> assertThrows(IllegalArgumentException.class, () -> Entrypoint.programAddress(MODULE), seeds));
      assertEquals("", out);
    }
    property("seeds", "key" + ",string:a".repeat(14));
    captureOut(() -> assertNotNull(Entrypoint.programAddress(MODULE)));

    for (final var seed : List.of("pubkey:1", "pubkey:notbase58!", "hex:0aF")) {
      property("seeds", "string:a,key," + seed);
      final var refusal = assertThrows(IllegalArgumentException.class, () -> Entrypoint.programAddress(MODULE), seed);
      assertTrue(refusal.getMessage().startsWith("The value of the seed '" + seed + "' cannot be read: "), refusal.getMessage());
      assertNotNull(refusal.getCause());
    }
    property("seeds", "string:a,key,u8:1");
    assertTrue(assertThrows(IllegalArgumentException.class, () -> Entrypoint.programAddress(MODULE))
        .getMessage().startsWith("'u8:1' is not a seed: "));
    property("seeds", "key");
    property("program", " notbase58! ");
    final var refusal = assertThrows(IllegalArgumentException.class, () -> Entrypoint.programAddress(MODULE));
    assertTrue(refusal.getMessage().startsWith("The program's address 'notbase58!' cannot be read: "), refusal.getMessage());
    property("program", PROGRAM);

    final var outDir = tempDir.resolve("keys");
    quickSearch(outDir);
    property("prefix", "a");
    property("seeds", "string:a");
    assertThrows(IllegalStateException.class, () -> captureOut(() -> Entrypoint.run(MODULE, null, true)));
    assertFalse(Files.exists(outDir), "nothing may be written for seeds that are refused");
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(120)
  void runSearchesByProgramAddress(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("prefix", "A");
    property("pCaseSensitive", "true");
    property("p1337Letters", "false");
    property("numKeys", "2");
    property("program", PROGRAM);
    property("seeds", "string:programmatic-signer,key,pubkey:" + COLD_KEY);

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, true));

    assertTrue(out.contains(
            "Matching the address program " + PROGRAM + " derives from the seeds string:programmatic-signer,key,pubkey:"
                + COLD_KEY + System.lineSeparator()
        ), out
    );
    assertTrue(out.contains("\n1 thread searching for 2 keys against 1 Base58 character combination of A...\n\n"), out);
    final var matcher = Pattern
        .compile("^Found account \\[(\\w+)] with program address \\[(\\w+)] and bump (\\d+) in ", Pattern.MULTILINE)
        .matcher(out);
    final var program = PublicKey.fromBase58Encoded(PROGRAM);
    final var seed = "programmatic-signer".getBytes(StandardCharsets.US_ASCII);
    int found = 0;
    while (matcher.find()) {
      final var key = PublicKey.fromBase58Encoded(matcher.group(1));
      final var derived = PublicKey.findProgramAddress(
          List.of(seed, key.toByteArray(), PublicKey.fromBase58Encoded(COLD_KEY).toByteArray()), program
      );
      assertEquals(derived.publicKey().toBase58(), matcher.group(2));
      assertEquals(derived.nonce(), Integer.parseInt(matcher.group(3)));
      assertTrue(matcher.group(2).startsWith("A"), out);
      assertEquals(matcher.group(1), load(tempDir.resolve("A_").resolve(matcher.group(1) + ".properties")).getProperty("pubKey"));
      ++found;
    }
    assertEquals(2, found, out);
    assertEquals(2, files(tempDir.resolve("A_")).size());
  }

  /// The launcher's entry point reads its properties under the module's name; without a search
  /// term it refuses to start.
  @Test
  @ResourceLock(Resources.SYSTEM_PROPERTIES)
  void mainWithoutASearchTermRefusesToStart() {
    final var moduleName = Entrypoint.class.getModule().getName();
    assumeTrue(System.getProperty(moduleName + ".prefix") == null && System.getProperty(moduleName + ".suffix") == null
        && System.getProperty(moduleName + ".encrypt") == null, "the launcher's own properties are set"
    );
    final var original = System.getProperty(HostEncoding.PROPERTY);
    try {
      System.setProperty(HostEncoding.PROPERTY, "UTF-8");
      final var ex = assertThrows(IllegalStateException.class, Entrypoint::main);
      assertEquals("Must configure a prefix or suffix.", ex.getMessage());
    } finally {
      if (original == null) {
        System.clearProperty(HostEncoding.PROPERTY);
      } else {
        System.setProperty(HostEncoding.PROPERTY, original);
      }
    }
  }

  /// Each main class starts its own search. With a search term and nothing else, the search by
  /// the key's own address gets as far as its output directory, and the search by program address
  /// stops at its program.
  @Test
  @ResourceLock(Resources.SYSTEM_PROPERTIES)
  @ResourceLock(Resources.SYSTEM_OUT)
  void eachMainClassStartsItsOwnSearch() {
    final var moduleName = Entrypoint.class.getModule().getName();
    assumeTrue(
        Stream.of("prefix", "suffix", "encrypt", "outDir", "program", "seeds")
            .allMatch(property -> System.getProperty(moduleName + '.' + property) == null),
        "the launcher's own properties are set"
    );
    final var original = System.getProperty(HostEncoding.PROPERTY);
    try {
      System.setProperty(HostEncoding.PROPERTY, "UTF-8");
      System.setProperty(moduleName + ".prefix", "a");
      final var byKey = assertThrows(IllegalStateException.class, () -> captureOut(Entrypoint::main));
      assertEquals(
          "An output directory is required so the generated keys are saved to disk; "
              + "set the " + moduleName + ".outDir system property.",
          byKey.getMessage()
      );
      final var byProgramAddress = assertThrows(
          IllegalStateException.class, () -> captureOut(ProgramAddressEntrypoint::main)
      );
      assertEquals(
          "A search by program address needs the program; set the " + moduleName + ".program system property.",
          byProgramAddress.getMessage()
      );
    } finally {
      System.clearProperty(moduleName + ".prefix");
      if (original == null) {
        System.clearProperty(HostEncoding.PROPERTY);
      } else {
        System.setProperty(HostEncoding.PROPERTY, original);
      }
    }
  }

  /// A console whose entries are scripted: it records each prompt and keeps the arrays it hands
  /// out, as a console owns the ones it returns.
  private static final class Typed implements Function<String, char[]> {

    private final String[] entries;
    private final List<String> prompts = new ArrayList<>();
    private final List<char[]> handedOut = new ArrayList<>();

    Typed(final String... entries) {
      this.entries = entries;
    }

    @Override
    public char[] apply(final String prompt) {
      final var entry = entries[prompts.size()];
      prompts.add(prompt);
      final char[] typed = entry == null ? null : entry.toCharArray();
      handedOut.add(typed);
      return typed;
    }

    void assertEveryEntryWasWiped() {
      for (final char[] typed : handedOut) {
        if (typed != null) {
          assertArrayEquals(new char[typed.length], typed);
        }
      }
    }
  }

  @Test
  void aPasswordInTheEnvironmentIsUsedWithoutAskingTheConsole() {
    final char[] password = Entrypoint.readPassword("from the environment", () -> fail("asked the console"));
    assertArrayEquals("from the environment".toCharArray(), password);
  }

  @Test
  void withoutAPasswordInTheEnvironmentTheConsoleIsAsked() {
    assertArrayEquals("typed".toCharArray(), Entrypoint.readPassword(null, "typed"::toCharArray));
    assertArrayEquals("typed".toCharArray(), Entrypoint.readPassword("", "typed"::toCharArray));
  }

  @Test
  void aPasswordIsEnteredAndThenConfirmed() {
    final var typed = new Typed("typed", "typed");
    final var notices = new ArrayList<String>();

    final char[] password = Entrypoint.promptForPassword(typed, notices::add);

    assertArrayEquals("typed".toCharArray(), password);
    assertEquals(List.of("Enter encryption password: ", "Confirm encryption password: "), typed.prompts);
    assertEquals(List.of(), notices);
    typed.assertEveryEntryWasWiped();
  }

  /// The returned password is a copy: the console's own arrays are wiped, whether or not the
  /// two entries matched.
  @Test
  void aTypedPasswordIsAskedAgainUntilItsConfirmationMatches() {
    final var typed = new Typed("first", "second", "third", null, "fourth", "fourth");
    final var notices = new ArrayList<String>();

    final char[] password = Entrypoint.promptForPassword(typed, notices::add);

    assertArrayEquals("fourth".toCharArray(), password);
    assertEquals(6, typed.prompts.size());
    assertEquals(
        List.of("Passwords did not match, please try again.", "Passwords did not match, please try again."),
        notices
    );
    typed.assertEveryEntryWasWiped();
  }

  /// An entry ended by end of input comes back as null and is asked again like an empty one, so
  /// a console that stays at end of input is asked without end.
  @Test
  void anEmptyOrAbsentPasswordIsAskedAgain() {
    final var typed = new Typed("", "", null, null, "", "confirmation", "typed", "typed");
    final var notices = new ArrayList<String>();

    final char[] password = Entrypoint.promptForPassword(typed, notices::add);

    assertArrayEquals("typed".toCharArray(), password);
    assertEquals(8, typed.prompts.size());
    assertEquals(
        List.of("Password must not be empty.", "Password must not be empty.", "Password must not be empty."),
        notices
    );
    typed.assertEveryEntryWasWiped();
  }

  /// The scripts' status for a host that cannot carry a password is 2, and the host is answered
  /// before any password is read.
  @Test
  void anEncryptedRunIsRefusedOnAHostWithoutUtf8BeforeAPasswordIsRead() throws InterruptedException {
    property("encrypt", "true");
    final var err = new ByteArrayOutputStream();

    final int status = Entrypoint.run(
        MODULE, "ISO-8859-1", () -> fail("a password was read"), new PrintStream(err, true, StandardCharsets.UTF_8), false
    );

    assertEquals(2, status);
    assertEquals(HostEncoding.refusal("ISO-8859-1") + System.lineSeparator(), err.toString(StandardCharsets.UTF_8));
  }

  /// An unencrypted run reads no password, so the host's encoding is not its concern: it gets as
  /// far as the search, which here has nothing to search for.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void anUnencryptedRunDoesNotAskTheHost() {
    final var err = new ByteArrayOutputStream();

    final var ex = assertThrows(IllegalStateException.class, () -> captureOut(() -> Entrypoint.run(
            MODULE, "ISO-8859-1", () -> null, new PrintStream(err, true, StandardCharsets.UTF_8), false
        ))
    );

    assertEquals("Must configure a prefix or suffix.", ex.getMessage());
    assertEquals(0, err.size());
  }

  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  void thePasswordIsWipedWhenTheRunFails() {
    property("encrypt", "true");
    final char[] password = "wiped".toCharArray();

    assertThrows(IllegalStateException.class, () -> captureOut(() -> Entrypoint.run(
            MODULE, "UTF-8", () -> password, new PrintStream(OutputStream.nullOutputStream()), false
        ))
    );

    assertArrayEquals(new char[5], password);
  }

  /// The password reaches the search before it is wiped: the key file the run writes decrypts
  /// with it. Argon2id at the library's minimum cost keeps the derivation short.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void aCompletedRunEncryptsWithThePasswordAndThenWipesIt(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("suffix", "a");
    property("encrypt", "true");
    property("kdf", "argon2id");
    property("kdfMemoryKB", "19456");
    property("kdfParallelism", "1");
    property("kdfIterations", "1");
    final char[] password = "launcher-test-password".toCharArray();
    final int[] status = {-1};

    final var out = captureOut(() -> status[0] = Entrypoint.run(
        MODULE, "UTF-8", () -> password, new PrintStream(OutputStream.nullOutputStream()), false
    ));

    assertEquals(0, status[0]);
    assertArrayEquals(new char[password.length], password);
    final var account = foundAccounts(out).getFirst();
    final var key = load(tempDir.resolve("_a").resolve(account + ".properties"));
    final var signer = Signer.fromProperties(key, "launcher-test-password".toCharArray());
    assertEquals(account, signer.publicKey().toBase58());
  }

  /// genKeys.sh passes the prefix option whether or not one was given.
  @Test
  @ResourceLock(Resources.SYSTEM_OUT)
  @Timeout(60)
  void aBlankPrefixMeansNoPrefix(@TempDir final Path tempDir) throws Throwable {
    quickSearch(tempDir);
    property("prefix", " ");
    property("suffix", "a");

    final var out = captureOut(() -> Entrypoint.run(MODULE, null, false));

    assertTrue(out.startsWith("Character options for suffix:" + System.lineSeparator()), out);
    assertEquals(1, foundAccounts(out).size(), out);
  }
}
