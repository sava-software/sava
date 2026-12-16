package software.sava.core.accounts.vanity;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.crypto.RecordingSha512;

import java.lang.reflect.Field;
import java.security.DigestException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class BaseMaskWorkerSecretClearingTest {

  private static byte[] secretField(final BaseMaskWorker worker,
                                    final String name) throws ReflectiveOperationException {
    final Field field = BaseMaskWorker.class.getDeclaredField(name);
    field.setAccessible(true);
    return (byte[]) field.get(worker);
  }

  /// The worker's digest keeps the last seed and its hash until it is reset, and a reset after
  /// `digest(...)` cannot be read back from the worker's own digest, so the clearing is checked on
  /// a digest that records its calls. `mutablePublicKey` holds the clamped scalar while a
  /// derivation runs, and still does when one is cut short before the worker overwrites it.
  @Test
  void clearSecretsResetsTheDigestAndZeroesTheSeedItsHashAndTheScalar() throws DigestException {
    final var digest = new RecordingSha512();
    final byte[] privateKey = new byte[32];
    Arrays.fill(privateKey, (byte) 7);
    final byte[] mutableKeyPair = new byte[64];
    digest.update(privateKey, 0, 32);
    digest.digest(mutableKeyPair, 0, 64);
    assertFalse(Arrays.equals(new byte[64], mutableKeyPair));
    final byte[] mutablePublicKey = Arrays.copyOf(mutableKeyPair, 32);

    BaseMaskWorker.clearSecrets(digest, privateKey, mutableKeyPair, mutablePublicKey);

    assertEquals(List.of("update", "digest", "reset"), digest.calls());
    assertArrayEquals(new byte[32], privateKey);
    assertArrayEquals(new byte[64], mutableKeyPair);
    assertArrayEquals(new byte[32], mutablePublicKey);
  }

  @Test
  void secretsClearedAfterRun() throws ReflectiveOperationException {
    final var found = new AtomicInteger(0);
    final var searched = new AtomicLong(0);
    final var results = new ArrayBlockingQueue<Result>(1);

    // A null `beginsWith` matches the very first generated key, so the worker
    // finds its single key and terminates immediately.
    final var worker = new BeginsWithMaskWorker(
        null,
        null,
        new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0]),
        null,
        null,
        null,
        false,
        null,
        1,
        found,
        searched,
        results,
        1,
        Long.MAX_VALUE
    );

    worker.run();

    assertEquals(1, found.get());
    assertEquals(1, results.size());

    // The per-worker scratch buffers holding secret material must be zeroed.
    assertArrayEquals(new byte[32], secretField(worker, "privateKey"));
    assertArrayEquals(new byte[64], secretField(worker, "mutableKeyPair"));
  }

  /// The tail worker has its own `run` and its own `finally`, so its buffers are checked on
  /// both ways a search ends: by finding a key and by reaching the attempt cap.
  @Test
  void maskWorkerSecretsClearedAfterFindingAndAfterExhaustingItsCap() throws ReflectiveOperationException {
    final var results = new ArrayBlockingQueue<Result>(1);
    final var finder = new MaskWorker(
        null, null, new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0], 64), null, null, null, false,
        null, Subsequence.create("z", false, false, false),
        1, new AtomicInteger(0), new AtomicLong(0), results, 16, 64
    );
    finder.run();
    final var result = results.poll();
    assertNotNull(result, "a one-character tail is reached within the cap");
    // the seed buffer held this key's seed when the search ended
    assertFalse(Arrays.equals(new byte[32], Arrays.copyOf(result.keyPair(), 32)));
    assertArrayEquals(new byte[32], secretField(finder, "privateKey"));
    assertArrayEquals(new byte[64], secretField(finder, "mutableKeyPair"));

    final var unsatisfiable = Subsequence.create("savasava", true, false, false);
    final var entropy = new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0], 32);
    final var exhausted = new MaskWorker(
        null, null, entropy, null, null, null, false,
        null, unsatisfiable, 1, new AtomicInteger(0), new AtomicLong(0), results, 16, 16
    );
    exhausted.run();
    assertTrue(results.isEmpty());
    assertEquals(16, entropy.draws(), "the search ended at its cap");
    assertArrayEquals(new byte[32], secretField(exhausted, "privateKey"));
    assertArrayEquals(new byte[64], secretField(exhausted, "mutableKeyPair"));
    // the search for a tail of eight characters leaves the last key partly encoded in this array
    assertArrayEquals(new byte[32], secretField(exhausted, "mutablePublicKey"));
  }

  /// [ProgramAddressWorker] has its own `run` and `finally`.
  @Test
  void programAddressWorkerSecretsClearedAfterFindingAndAfterExhaustingItsCap() throws ReflectiveOperationException {
    final var program = PublicKey.fromBase58Encoded("Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm");
    final var results = new ArrayBlockingQueue<Result>(1);
    final var finder = new ProgramAddressWorker(
        null, null, new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0], 64), null, null, null, false,
        program, List.of(), List.of(), null, AddressMatcher.create(null, null),
        1, new AtomicInteger(0), new AtomicLong(0), results, 16, 64
    );
    finder.run();
    final var result = results.poll();
    assertNotNull(result, "with nothing to match, a key is found within the cap");
    assertFalse(Arrays.equals(new byte[32], Arrays.copyOf(result.keyPair(), 32)));
    assertArrayEquals(new byte[32], secretField(finder, "privateKey"));
    assertArrayEquals(new byte[64], secretField(finder, "mutableKeyPair"));

    final var unsatisfiable = Subsequence.create("savasava", true, false, false);
    final var entropy = new FixedSeedSecureRandom(FixedSeedSecureRandom.SEEDS[0], 32);
    final var exhausted = new ProgramAddressWorker(
        null, null, entropy, null, null, null, false,
        program, List.of(), List.of(), unsatisfiable, AddressMatcher.create(unsatisfiable, null),
        1, new AtomicInteger(0), new AtomicLong(0), results, 16, 16
    );
    exhausted.run();
    assertTrue(results.isEmpty());
    assertEquals(16, entropy.draws(), "the search ended at its cap");
    assertArrayEquals(new byte[32], secretField(exhausted, "privateKey"));
    assertArrayEquals(new byte[64], secretField(exhausted, "mutableKeyPair"));
  }
}
