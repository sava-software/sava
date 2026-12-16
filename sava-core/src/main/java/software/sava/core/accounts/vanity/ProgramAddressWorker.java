package software.sava.core.accounts.vanity;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.pbkdf.KeyDerivation;
import software.sava.core.crypto.Hash;
import software.sava.core.encoding.Base58;

import java.nio.file.Path;
import java.security.DigestException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static software.sava.core.accounts.PublicKey.PUBLIC_KEY_LENGTH;

/// [PublicKey#findProgramAddress] takes the highest bump whose hash is off the curve.
/// A curve check costs more than deriving the key, so only matching hashes among the first
/// [#BUMPS] bumps are checked against `findProgramAddress`.
final class ProgramAddressWorker extends BaseMaskWorker {

  /// Bumps hashed for each key, from 255 down. A key's address lies at the `n`th with a chance
  /// of `2^-n`, so eight reach all but one key in 256, and a ninth would cost more hashes than
  /// the keys it reaches are worth.
  static final int BUMPS = 8;

  private static final byte[] MARKER = "ProgramDerivedAddress".getBytes(US_ASCII);

  private final PublicKey programId;
  private final List<byte[]> seedsBeforeKey;
  private final List<byte[]> seedsAfterKey;
  private final AddressMatcher matcher;
  private final MessageDigest sha256 = Hash.sha256Digest();
  private final byte[] preimage;
  private final int keyOffset;
  private final int bumpOffset;
  private final byte[] address;
  private int keyStart;

  ProgramAddressWorker(final Path keyPath,
                       final char[] password,
                       final SecureRandom secureRandom,
                       final PrivateKeyEncoding privateKeyEncoding,
                       final KeyFileFormat keyFileFormat,
                       final KeyDerivation keyDerivation,
                       final boolean sigVerify,
                       final PublicKey programId,
                       final List<byte[]> seedsBeforeKey,
                       final List<byte[]> seedsAfterKey,
                       final Subsequence beginsWith,
                       final AddressMatcher matcher,
                       final long find,
                       final AtomicInteger found,
                       final AtomicLong searched,
                       final Queue<Result> results,
                       final int checkFound,
                       final long maxSearches) {
    super(keyPath, password, secureRandom, privateKeyEncoding, keyFileFormat, keyDerivation, sigVerify, beginsWith, find, found, searched, results, checkFound, maxSearches);
    this.programId = programId;
    this.seedsBeforeKey = seedsBeforeKey;
    this.seedsAfterKey = seedsAfterKey;
    this.matcher = matcher;

    int keyOffset = 0;
    for (final byte[] seed : seedsBeforeKey) {
      keyOffset += seed.length;
    }
    int bumpOffset = keyOffset + PUBLIC_KEY_LENGTH;
    for (final byte[] seed : seedsAfterKey) {
      bumpOffset += seed.length;
    }
    final byte[] preimage = new byte[bumpOffset + 1 + PUBLIC_KEY_LENGTH + MARKER.length];
    int offset = 0;
    for (final byte[] seed : seedsBeforeKey) {
      System.arraycopy(seed, 0, preimage, offset, seed.length);
      offset += seed.length;
    }
    offset += PUBLIC_KEY_LENGTH;
    for (final byte[] seed : seedsAfterKey) {
      System.arraycopy(seed, 0, preimage, offset, seed.length);
      offset += seed.length;
    }
    programId.write(preimage, bumpOffset + 1);
    System.arraycopy(MARKER, 0, preimage, bumpOffset + 1 + PUBLIC_KEY_LENGTH, MARKER.length);
    this.preimage = preimage;
    this.keyOffset = keyOffset;
    this.bumpOffset = bumpOffset;
    this.address = new byte[PUBLIC_KEY_LENGTH];
  }

  static List<byte[]> seeds(final List<byte[]> seedsBeforeKey, final byte[] key, final List<byte[]> seedsAfterKey) {
    final var seeds = new ArrayList<>(seedsBeforeKey);
    seeds.add(key);
    seeds.addAll(seedsAfterKey);
    return seeds;
  }

  private boolean encodeMatch() {
    System.arraycopy(mutablePublicKey, 0, preimage, keyOffset, PUBLIC_KEY_LENGTH);
    for (int bump = 255; bump > 255 - BUMPS; --bump) {
      preimage[bumpOffset] = (byte) bump;
      sha256.update(preimage);
      try {
        sha256.digest(address, 0, PUBLIC_KEY_LENGTH);
      } catch (final DigestException e) {
        throw new RuntimeException(e);
      }
      if (matcher.matches(address)
          && PublicKey.findProgramAddress(seeds(seedsBeforeKey, mutablePublicKey, seedsAfterKey), programId).nonce() == bump) {
        keyStart = Base58.mutableEncode(address, encoded);
        return true;
      }
    }
    return false;
  }

  @Override
  public void run() {
    try {
      long start = System.currentTimeMillis();
      long attempts = 0;
      for (int i = 0; ; ) {
        generateKeyPair();
        ++attempts;

        if (encodeMatch()) {
          queueResult(start, keyStart);
          // the misses since the last flush, and the match itself
          searched.getAndAccumulate(i + 1, SUM);
          if (foundHitLimitOrInterrupted()) {
            return;
          } else {
            i = 0;
            start = System.currentTimeMillis();
          }
        } else if (++i == checkFound) {
          if (foundLimitOrInterrupted()) {
            return;
          } else {
            i = 0;
          }
        }
        if (searchExhausted(attempts)) {
          searched.getAndAccumulate(i, SUM);
          return;
        }
      }
    } finally {
      clearSecrets();
    }
  }
}
