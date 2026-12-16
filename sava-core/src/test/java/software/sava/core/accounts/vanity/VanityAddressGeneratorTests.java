package software.sava.core.accounts.vanity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.crypto.Hash;
import software.sava.core.encoding.Base58;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.concurrent.TimeUnit.NANOSECONDS;
import static org.junit.jupiter.api.Assertions.*;

/// Drives [VanityAddressGenerator#createGenerator] end to end on a fixed seed.
///
/// The executor runs each worker inline on the test thread the moment it is submitted, so the
/// whole search is over by the time `createGenerator` returns: no threads, no waiting, and any
/// exception a worker throws (a full queue, a broken attempt cap tripping the draw budget)
/// fails the test directly. Every search is bounded by a finite `maxSearches` and every
/// entropy source by a draw budget above it.
///
/// Results are checked by re-deriving them, never against golden addresses: the public key is
/// recomputed from the returned private half and the mask is checked on its full base58 form.
final class VanityAddressGeneratorTests {

  private static final int CHECK_FOUND = 4;

  /// Caps the satisfiable searches; far above what the fixed seeds need, so it only stops a
  /// worker whose match path is broken.
  private static final long MAX_SEARCHES = 10_000L;

  /// Records every submitted worker and, when asked to, runs it before returning.
  private static final class InlineExecutor extends AbstractExecutorService {

    private final boolean runWorkers;
    private final List<Runnable> submitted = new ArrayList<>();

    InlineExecutor(final boolean runWorkers) {
      this.runWorkers = runWorkers;
    }

    @Override
    public void execute(final Runnable command) {
      submitted.add(command);
      if (runWorkers) {
        command.run();
      }
    }

    @Override
    public void shutdown() {
    }

    @Override
    public List<Runnable> shutdownNow() {
      return List.of();
    }

    @Override
    public boolean isShutdown() {
      return false;
    }

    @Override
    public boolean isTerminated() {
      return false;
    }

    @Override
    public boolean awaitTermination(final long timeout, final TimeUnit unit) {
      return true;
    }
  }

  /// Hands each worker its own fixed seed, in order, with a draw budget.
  private static final class SeededFactory implements SecureRandomFactory {

    private final long maxDraws;
    private final List<FixedSeedSecureRandom> created = new ArrayList<>();

    SeededFactory(final long maxDraws) {
      this.maxDraws = maxDraws;
    }

    @Override
    public SecureRandom createSecureRandom() {
      final var secureRandom = new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[created.size()], maxDraws);
      created.add(secureRandom);
      return secureRandom;
    }

    long draws() {
      long draws = 0;
      for (final var secureRandom : created) {
        draws += secureRandom.draws();
      }
      return draws;
    }
  }

  private static VanityAddressGenerator create(final SeededFactory factory,
                                               final InlineExecutor executor,
                                               final int numThreads,
                                               final Subsequence beginsWith,
                                               final Subsequence endsWith,
                                               final long findKeys,
                                               final long maxSearches) {
    return VanityAddressGenerator.createGenerator(
        null, null, factory, null, null, null, false,
        executor, numThreads, beginsWith, endsWith, findKeys, CHECK_FOUND, maxSearches
    );
  }

  /// Polls every queued result off a generator whose search is over, then checks it is empty.
  private static List<Result> drain(final VanityAddressGenerator generator) throws InterruptedException {
    final var drained = new ArrayList<Result>();
    for (Result result; (result = generator.poll(0, NANOSECONDS)) != null; ) {
      drained.add(result);
    }
    assertNull(generator.take(), "a drained generator must have nothing left to take");
    return drained;
  }

  /// The result is a genuine key pair: its public half is the key derived from its private
  /// half, and [Result#publicKey] is that key. The search ran inside this test, so its
  /// duration is non-negative and far below a day.
  private static String assertGenuine(final Result result) {
    final var keyPair = result.keyPair();
    assertEquals(64, keyPair.length);
    final var derived = Signer.createFromPrivateKey(Arrays.copyOfRange(keyPair, 0, 32)).publicKey();
    assertEquals(derived, result.publicKey());
    assertEquals(PublicKey.readPubKey(keyPair, 32), result.publicKey());
    assertTrue(result.durationMillis() >= 0 && result.durationMillis() < Duration.ofDays(1).toMillis(),
        "implausible search duration: " + result.durationMillis()
    );
    return result.publicKey().toBase58();
  }

  /// One worker, a reachable prefix and a finite cap: the search queues exactly `findKeys`
  /// distinct results, each beginning with the mask, and the generator's found count says so.
  ///
  /// `numSearched` is every key the workers generated, matches included: the draws the seeded
  /// sources made are the exact count. The CLI prints it as the low end of
  /// `[numSearched, numSearched + numThreads * checkFound)`, the width being the stretch a
  /// still-running worker has not flushed yet.
  @Test
  @Timeout(60)
  void aBoundedSearchQueuesFindKeysResultsThatMatchThePrefix() throws InterruptedException {
    final var factory = new SeededFactory(2 * MAX_SEARCHES);
    final var executor = new InlineExecutor(true);
    final var beginsWith = Subsequence.create("a", false, false, false);

    final var generator = create(factory, executor, 1, beginsWith, null, 3, MAX_SEARCHES);

    assertEquals(1, executor.submitted.size());
    final var worker = assertInstanceOf(BeginsWithMaskWorker.class, executor.submitted.getFirst());
    assertSame(factory.created.getFirst(), worker.secureRandom());
    assertEquals(3, generator.numFound());
    assertEquals(3, worker.found().get());

    final var results = drain(generator);
    assertEquals(3, results.size());
    final var addresses = new HashSet<String>();
    for (final var result : results) {
      final var address = assertGenuine(result);
      assertTrue(address.startsWith("a") || address.startsWith("A"), address);
      addresses.add(address);
    }
    assertEquals(3, addresses.size(), "the search queued the same key twice");

    assertEquals(factory.draws(), generator.numSearched(), "every generated key, the matches included");
  }

  /// An `endsWith` mask selects the tail worker, and every result ends with the mask;
  /// `numSearched` is every generated key, as for the prefix worker.
  @Test
  @Timeout(60)
  void anEndsWithSearchQueuesResultsThatMatchTheTail() throws InterruptedException {
    final var factory = new SeededFactory(2 * MAX_SEARCHES);
    final var executor = new InlineExecutor(true);
    final var endsWith = Subsequence.create("z", false, false, false);

    final var generator = create(factory, executor, 1, null, endsWith, 2, MAX_SEARCHES);

    assertInstanceOf(MaskWorker.class, executor.submitted.getFirst());
    assertEquals(2, generator.numFound());
    final var results = drain(generator);
    assertEquals(2, results.size());
    for (final var result : results) {
      final var address = assertGenuine(result);
      assertTrue(address.endsWith("z") || address.endsWith("Z"), address);
    }
    assertEquals(factory.draws(), generator.numSearched(), "every generated key, the matches included");
  }

  /// Every thread gets its own worker and its own entropy source, and a worker that reaches
  /// `maxSearches` stops queueing, so fewer than `findKeys` results arrive, as the overload's
  /// javadoc says. With no mask every key matches, which makes the count exact: each of the
  /// workers queues one result per attempt, all of which the queue must hold undrained.
  @Test
  @Timeout(60)
  void aCappedSearchStopsShortOfFindKeysOnEveryWorker() throws InterruptedException {
    final var factory = new SeededFactory(4);
    final var executor = new InlineExecutor(true);

    final var generator = create(factory, executor, 2, null, null, 5, 2);

    assertEquals(2, executor.submitted.size());
    assertEquals(2, factory.created.size());
    assertNotSame(factory.created.get(0), factory.created.get(1));
    for (int i = 0; i < 2; ++i) {
      final var worker = assertInstanceOf(BeginsWithMaskWorker.class, executor.submitted.get(i));
      assertSame(factory.created.get(i), worker.secureRandom());
      assertEquals(2, factory.created.get(i).draws());
    }
    assertEquals(4, generator.numFound());

    final var results = drain(generator);
    assertEquals(4, results.size());
    final var addresses = new HashSet<String>();
    for (final var result : results) {
      addresses.add(assertGenuine(result));
    }
    assertEquals(4, addresses.size(), "the workers queued the same key twice");
  }

  /// `findKeys` is an `int` count in a `long` parameter; one past [Integer#MAX_VALUE] is
  /// rejected before any worker is created or started.
  @Test
  void findKeysAboveIntegerMaxIsRejectedBeforeAnyWorkerStarts() {
    final var factory = new SeededFactory(0);
    final var executor = new InlineExecutor(true);

    assertThrows(IllegalArgumentException.class,
        () -> create(factory, executor, 1, null, null, Integer.MAX_VALUE + 1L, 1)
    );
    assertTrue(factory.created.isEmpty());
    assertTrue(executor.submitted.isEmpty());
  }

  /// [Integer#MAX_VALUE] itself is a legal `findKeys`. The mask is unsatisfiable, so the worker
  /// runs to its cap, finds nothing, and counts every key it generated exactly once.
  @Test
  @Timeout(60)
  void findKeysOfIntegerMaxIsAccepted() throws InterruptedException {
    final var factory = new SeededFactory(32);
    final var executor = new InlineExecutor(true);
    final var beginsWith = Subsequence.create("savasava", true, false, false);

    final var generator = create(factory, executor, 1, beginsWith, null, Integer.MAX_VALUE, 16);

    assertNotNull(generator);
    assertEquals(0, generator.numFound());
    assertEquals(16, factory.draws());
    assertEquals(16, generator.numSearched());
    assertTrue(drain(generator).isEmpty());
  }

  /// The overload without `maxSearches` searches uncapped, so it still ends only by finding.
  @Test
  @Timeout(60)
  void theUncappedOverloadEndsOnceFindKeysAreFound() throws InterruptedException {
    final var factory = new SeededFactory(4);
    final var executor = new InlineExecutor(true);

    final var generator = VanityAddressGenerator.createGenerator(
        null, null, factory, null, null, null, false,
        executor, 1, null, null, 1, CHECK_FOUND
    );

    assertNotNull(generator);
    assertEquals(1, generator.numFound());
    assertEquals(1, factory.draws());
    final var results = drain(generator);
    assertEquals(1, results.size());
    assertGenuine(results.getFirst());
  }

  /// The overload without a factory draws from [SecureRandomFactory#DEFAULT], the platform's
  /// strong source, one instance per worker. The workers are recorded but not run, so nothing
  /// is drawn from it.
  @Test
  void theDefaultOverloadGivesEachWorkerAStrongSecureRandom() throws Exception {
    final var executor = new InlineExecutor(false);

    final var generator = VanityAddressGenerator.createGenerator(
        null, null, null, null, null, false,
        executor, 2, null, Subsequence.create("z", false, false, false), 1, CHECK_FOUND
    );

    assertNotNull(generator);
    assertEquals(0, generator.numFound());
    assertEquals(0, generator.numSearched());
    assertEquals(2, executor.submitted.size());
    final var strongAlgorithm = SecureRandom.getInstanceStrong().getAlgorithm();
    final var first = assertInstanceOf(MaskWorker.class, executor.submitted.get(0)).secureRandom();
    final var second = assertInstanceOf(MaskWorker.class, executor.submitted.get(1)).secureRandom();
    assertEquals(strongAlgorithm, first.getAlgorithm());
    assertEquals(strongAlgorithm, second.getAlgorithm());
    assertNotSame(first, second);
  }

  private static final PublicKey PROGRAM = PublicKey.fromBase58Encoded("Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm");
  private static final byte[] SEED = "programmatic-signer".getBytes(US_ASCII);

  private record Derived(PublicKey key, String address, int bump) {
  }

  private static List<Derived> derive(final int numKeys,
                                      final List<byte[]> seedsBeforeKey,
                                      final List<byte[]> seedsAfterKey) {
    return derive(0, numKeys, seedsBeforeKey, seedsAfterKey);
  }

  private static List<Derived> derive(final int worker,
                                      final int numKeys,
                                      final List<byte[]> seedsBeforeKey,
                                      final List<byte[]> seedsAfterKey) {
    final var secureRandom = new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[worker]);
    final var derived = new ArrayList<Derived>(numKeys);
    for (int i = 0; i < numKeys; ++i) {
      final byte[] privateKey = new byte[32];
      secureRandom.nextBytes(privateKey);
      final var key = Signer.createFromPrivateKey(privateKey).publicKey();
      final var seeds = new ArrayList<>(seedsBeforeKey);
      seeds.add(key.toByteArray());
      seeds.addAll(seedsAfterKey);
      final var address = PublicKey.findProgramAddress(seeds, PROGRAM);
      derived.add(new Derived(key, address.publicKey().toBase58(), address.nonce()));
    }
    return derived;
  }

  /// One worker's search over its first `numKeys` keys, every match queued.
  private static List<PublicKey> search(final int numKeys,
                                        final List<byte[]> seedsBeforeKey,
                                        final List<byte[]> seedsAfterKey,
                                        final Subsequence beginsWith,
                                        final Subsequence endsWith) throws InterruptedException {
    final var factory = new SeededFactory(numKeys);
    final var executor = new InlineExecutor(true);
    final var generator = VanityAddressGenerator.createGenerator(
        null, null, factory, null, null, null, false,
        executor, 1, PROGRAM, seedsBeforeKey, seedsAfterKey, beginsWith, endsWith, Integer.MAX_VALUE, numKeys, numKeys
    );
    final var worker = assertInstanceOf(ProgramAddressWorker.class, executor.submitted.getFirst());
    assertSame(factory.created.getFirst(), worker.secureRandom());
    assertEquals(numKeys, factory.draws());
    assertEquals(numKeys, generator.numSearched());
    final var results = drain(generator);
    assertEquals(results.size(), generator.numFound());
    final var keys = new ArrayList<PublicKey>(results.size());
    for (final var result : results) {
      assertGenuine(result);
      keys.add(result.publicKey());
    }
    return keys;
  }

  /// The lowest of the eight bumps a worker hashes for a key.
  private static final int LOWEST_BUMP = 248;

  private static List<PublicKey> matching(final List<Derived> derived, final Predicate<String> matches) {
    return derived.stream()
        .filter(key -> key.bump >= LOWEST_BUMP && matches.test(key.address))
        .map(Derived::key)
        .toList();
  }

  /// A program address before its bump is settled; the key's address is the one at its bump.
  private static String hashed(final List<byte[]> seedsBeforeKey,
                               final PublicKey key,
                               final List<byte[]> seedsAfterKey,
                               final int bump) {
    final var preimage = new ByteArrayOutputStream();
    seedsBeforeKey.forEach(preimage::writeBytes);
    preimage.writeBytes(key.toByteArray());
    seedsAfterKey.forEach(preimage::writeBytes);
    preimage.write(bump);
    preimage.writeBytes(PROGRAM.toByteArray());
    preimage.writeBytes("ProgramDerivedAddress".getBytes(US_ASCII));
    return Base58.encode(Hash.sha256(preimage.toByteArray()));
  }

  /// The key's seed is first, last and between others, so each layout of the hashed bytes is
  /// derived.
  @Test
  @Timeout(120)
  void aSearchByProgramAddressFindsTheKeysWhoseAddressMatches() throws InterruptedException {
    final int numKeys = 3_000;
    final var other = new byte[]{1, 2, 3};

    var derived = derive(numKeys, List.of(SEED), List.of());
    var expected = matching(derived, address -> address.startsWith("A"));
    assertTrue(expected.size() > 100);
    for (final var key : derived) {
      assertEquals(key.address, hashed(List.of(SEED), key.key, List.of(), key.bump));
    }
    // A matching hash above the key's bump is on the curve. One below it is not its address either.
    assertTrue(derived.stream().anyMatch(key -> !key.address.startsWith("A") && IntStream.range(key.bump + 1, 256)
        .anyMatch(bump -> hashed(List.of(SEED), key.key, List.of(), bump).startsWith("A"))));
    assertTrue(derived.stream().anyMatch(key -> !key.address.startsWith("A") && IntStream.range(LOWEST_BUMP, key.bump)
        .anyMatch(bump -> hashed(List.of(SEED), key.key, List.of(), bump).startsWith("A"))));
    assertEquals(expected, search(numKeys, List.of(SEED), List.of(), Subsequence.create("A", true, false, false), null));

    derived = derive(numKeys, List.of(), List.of(other));
    expected = matching(derived, address -> address.endsWith("z") || address.endsWith("Z"));
    assertTrue(expected.size() > 50);
    assertEquals(expected, search(numKeys, List.of(), List.of(other), null, Subsequence.create("z", false, false, false)));

    derived = derive(numKeys, List.of(SEED, other), List.of(PROGRAM.toByteArray(), other));
    expected = matching(derived, address -> address.startsWith("A") && address.endsWith("z"));
    assertFalse(expected.isEmpty());
    assertEquals(expected, search(
            numKeys, List.of(SEED, other), List.of(PROGRAM.toByteArray(), other),
            Subsequence.create("A", true, false, false), Subsequence.create("z", true, false, false)
        )
    );
  }

  /// Without a search term, every key at or above the lowest hashed bump is found.
  @Test
  @Timeout(120)
  void aKeyWhoseAddressLiesBelowTheHashedBumpsIsNotFound() throws InterruptedException {
    final int numKeys = 3_000;
    final var derived = derive(numKeys, List.of(SEED), List.of());
    assertTrue(derived.stream().anyMatch(key -> key.bump == LOWEST_BUMP));
    assertTrue(derived.stream().anyMatch(key -> key.bump == LOWEST_BUMP - 1));
    assertTrue(derived.stream().anyMatch(key -> key.bump < LOWEST_BUMP - 1));

    assertEquals(matching(derived, _ -> true), search(numKeys, List.of(SEED), List.of(), null, null));
  }

  @Test
  @Timeout(60)
  void aSearchByProgramAddressEndsOnceFindKeysAreFound() throws InterruptedException {
    final var first = derive(2, List.of(SEED), List.of());
    assertTrue(first.stream().allMatch(key -> key.bump >= LOWEST_BUMP));
    final var factory = new SeededFactory(2 * CHECK_FOUND);
    final var executor = new InlineExecutor(true);

    final var generator = VanityAddressGenerator.createGenerator(
        null, null, factory, null, null, null, false,
        executor, 1, PROGRAM, List.of(SEED), List.of(), null, null, 2, CHECK_FOUND, 2 * CHECK_FOUND
    );

    assertEquals(2, generator.numFound());
    assertEquals(2, factory.draws());
    assertEquals(2, generator.numSearched());
    assertEquals(first.stream().map(Derived::key).toList(), drain(generator).stream().map(Result::publicKey).toList());
  }

  /// The queue holds a stretch of results for each worker.
  @Test
  @Timeout(60)
  void eachThreadSearchesByProgramAddressFromItsOwnSource() throws InterruptedException {
    final var expected = new ArrayList<PublicKey>();
    for (int worker = 0; worker < 2; ++worker) {
      for (final var key : derive(worker, 2, List.of(SEED), List.of())) {
        assertTrue(key.bump >= LOWEST_BUMP);
        expected.add(key.key);
      }
    }
    final var factory = new SeededFactory(4);
    final var executor = new InlineExecutor(true);

    final var generator = VanityAddressGenerator.createGenerator(
        null, null, factory, null, null, null, false,
        executor, 2, PROGRAM, List.of(SEED), List.of(), null, null, 5, 2, 2
    );

    assertEquals(2, executor.submitted.size());
    assertNotSame(factory.created.get(0), factory.created.get(1));
    assertEquals(4, generator.numFound());
    assertEquals(expected, drain(generator).stream().map(Result::publicKey).toList());
  }

  @Test
  @Timeout(60)
  void aWorkerStopsAtTheEndOfAStretchOnceAnotherHasFoundTheKeys() {
    final var beginsWith = Subsequence.create("savasava", true, false, false);
    final var secureRandom = new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0], 2 * CHECK_FOUND);
    final var searched = new AtomicLong();
    final var worker = new ProgramAddressWorker(
        null, null, secureRandom, null, null, null, false,
        PROGRAM, List.of(SEED), List.of(), beginsWith, AddressMatcher.create(beginsWith, null),
        1, new AtomicInteger(1), searched, new ArrayBlockingQueue<>(1), CHECK_FOUND, MAX_SEARCHES
    );

    worker.run();

    assertEquals(CHECK_FOUND, secureRandom.draws());
    assertEquals(CHECK_FOUND, searched.get());
  }

  /// Seeds are refused as [PublicKey#findProgramAddress] refuses them, the key's included.
  @Test
  void seedsFindProgramAddressRefusesAreRefusedBeforeAnyWorkerStarts() {
    final var factory = new SeededFactory(0);
    final var executor = new InlineExecutor(true);
    final var fifteen = new ArrayList<byte[]>();
    for (int i = 0; i < PublicKey.MAX_SEEDS - 1; ++i) {
      fifteen.add(new byte[]{(byte) i});
    }
    for (final var seeds : List.of(
        List.of(new byte[PublicKey.MAX_SEED_LENGTH + 1]),
        fifteen
    )) {
      assertThrows(IllegalArgumentException.class, () -> VanityAddressGenerator.createGenerator(
              null, null, factory, null, null, null, false,
              executor, 1, PROGRAM, seeds, List.of(), null, null, 1, CHECK_FOUND, 1
          )
      );
      assertThrows(IllegalArgumentException.class, () -> VanityAddressGenerator.createGenerator(
              null, null, factory, null, null, null, false,
              executor, 1, PROGRAM, List.of(), seeds, null, null, 1, CHECK_FOUND, 1
          )
      );
    }
    assertThrows(IllegalArgumentException.class, () -> VanityAddressGenerator.createGenerator(
            null, null, factory, null, null, null, false,
            executor, 1, PROGRAM, List.of(), List.of(), null, null, Integer.MAX_VALUE + 1L, CHECK_FOUND, 1
        )
    );
    final var foreign = AddressMatcherTests.foreign(Subsequence.create("A", true, false, false));
    assertThrows(IllegalArgumentException.class, () -> VanityAddressGenerator.createGenerator(
            null, null, factory, null, null, null, false,
            executor, 1, PROGRAM, List.of(), List.of(), foreign, null, 1, CHECK_FOUND, 1
        )
    );
    assertThrows(IllegalArgumentException.class, () -> VanityAddressGenerator.createGenerator(
            null, null, factory, null, null, null, false,
            executor, 1, PROGRAM, List.of(), List.of(), null, foreign, 1, CHECK_FOUND, 1
        )
    );
    assertTrue(factory.created.isEmpty());
    assertTrue(executor.submitted.isEmpty());
  }

  /// The search is capped at the key it is to find, so one that misses it finds nothing.
  @Test
  @Timeout(60)
  void aKeyFoundByItsProgramAddressIsSavedUnderItsOwn(@TempDir final Path keyPath) throws InterruptedException, IOException {
    final var expected = matching(derive(200, List.of(SEED), List.of()), address -> address.startsWith("A")).getFirst();
    final int attempts = 1 + derive(200, List.of(SEED), List.of()).stream().map(Derived::key).toList().indexOf(expected);
    final var factory = new SeededFactory(attempts);
    final var executor = new InlineExecutor(true);
    final var generator = VanityAddressGenerator.createGenerator(
        keyPath, null, factory, PrivateKeyEncoding.base58KeyPair, KeyFileFormat.json, null, true,
        executor, 1, PROGRAM, List.of(SEED), List.of(), Subsequence.create("A", true, false, false), null, 1, CHECK_FOUND, attempts
    );
    final var results = drain(generator);
    assertEquals(1, results.size());
    final var key = results.getFirst().publicKey();
    assertEquals(expected, key);
    assertEquals(attempts, factory.draws());
    try (final var files = Files.list(keyPath)) {
      assertEquals(List.of(key.toBase58() + ".json"), files.map(file -> file.getFileName().toString()).toList());
    }
  }
}
