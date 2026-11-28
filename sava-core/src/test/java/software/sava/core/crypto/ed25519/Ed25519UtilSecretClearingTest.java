package software.sava.core.crypto.ed25519;

import org.junit.jupiter.api.Test;
import software.sava.core.crypto.Hash;
import software.sava.core.crypto.RecordingSha512;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

/// What key derivation leaves behind. The overloads without a digest make their own SHA-512
/// digest and scratch arrays, which hold the private key, its hash and the secret scalar, so no
/// caller can clear them: [Ed25519Util#generatePublicKeyAndClear] does, on every path. The
/// seven-argument overload works on the caller's digest and arrays and clears none of them.
final class Ed25519UtilSecretClearingTest {

  // RFC 8032, section 7.1, TEST 1.
  private static final byte[] PRIVATE_KEY = HexFormat.of().parseHex(
      "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
  private static final byte[] PUBLIC_KEY = HexFormat.of().parseHex(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");

  @Test
  void theDerivationThatOwnsItsDigestResetsItAndZeroesBothScratchArrays() {
    final var digest = new RecordingSha512();
    final byte[] publicKey = new byte[32];
    final byte[] mutablePublicKey = new byte[32];
    final byte[] mutableKeyPair = new byte[64];

    Ed25519Util.generatePublicKeyAndClear(digest, PRIVATE_KEY, 0, publicKey, 0, mutablePublicKey, mutableKeyPair);

    assertArrayEquals(PUBLIC_KEY, publicKey);
    assertEquals(List.of("update", "digest", "reset"), digest.calls());
    assertArrayEquals(new byte[32], mutablePublicKey, "the clamped scalar is zeroed");
    assertArrayEquals(new byte[64], mutableKeyPair, "the hash of the private key is zeroed");
  }

  @Test
  void itClearsWhenTheDerivationThrowsAfterTheScalarIsComputed() {
    // Control: with a 31-byte output the seven-argument overload throws after it has written the
    // hash and the scalar, and leaves both where they are.
    final byte[] scalar = new byte[32];
    final byte[] hash = new byte[64];
    assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Ed25519Util.generatePublicKey(
        Hash.sha512Digest(), PRIVATE_KEY, 0, new byte[31], 0, scalar, hash
    ));
    assertFalse(Arrays.equals(new byte[32], scalar));
    assertFalse(Arrays.equals(new byte[64], hash));

    final var digest = new RecordingSha512();
    final byte[] mutablePublicKey = new byte[32];
    final byte[] mutableKeyPair = new byte[64];
    assertThrowsExactly(ArrayIndexOutOfBoundsException.class, () -> Ed25519Util.generatePublicKeyAndClear(
        digest, PRIVATE_KEY, 0, new byte[31], 0, mutablePublicKey, mutableKeyPair
    ));
    assertEquals(List.of("update", "digest", "reset"), digest.calls());
    assertArrayEquals(new byte[32], mutablePublicKey);
    assertArrayEquals(new byte[64], mutableKeyPair);
  }

  @Test
  void aPrivateKeyTooShortThrowsAndTheDigestIsStillReset() {
    // MessageDigest.update checks the length before it hands the engine anything.
    final var digest = new RecordingSha512();
    assertThrowsExactly(IllegalArgumentException.class, () -> Ed25519Util.generatePublicKeyAndClear(
        digest, new byte[31], 0, new byte[32], 0, new byte[32], new byte[64]
    ));
    assertEquals(List.of("reset"), digest.calls());
  }

  @Test
  void theOverloadsWithoutADigestDeriveTheKey() {
    final byte[] publicKey = new byte[32];
    Ed25519Util.generatePublicKey(PRIVATE_KEY, publicKey);
    assertArrayEquals(PUBLIC_KEY, publicKey);

    final byte[] padded = new byte[40];
    System.arraycopy(PRIVATE_KEY, 0, padded, 5, 32);
    final byte[] out = new byte[36];
    Ed25519Util.generatePublicKey(padded, 5, out, 3);
    assertArrayEquals(PUBLIC_KEY, Arrays.copyOfRange(out, 3, 35));
  }

  @Test
  void theSevenArgumentOverloadClearsNothingOfTheCallers() {
    final var digest = new RecordingSha512();
    final byte[] publicKey = new byte[32];
    final byte[] mutablePublicKey = new byte[32];
    final byte[] mutableKeyPair = new byte[64];

    Ed25519Util.generatePublicKey(digest, PRIVATE_KEY, 0, publicKey, 0, mutablePublicKey, mutableKeyPair);

    assertArrayEquals(PUBLIC_KEY, publicKey);
    assertEquals(List.of("update", "digest"), digest.calls(), "the caller's digest is not reset");
    assertFalse(Arrays.equals(new byte[32], mutablePublicKey), "the scalar is left for the caller to clear");
    assertFalse(Arrays.equals(new byte[64], mutableKeyPair), "the hash is left for the caller to clear");
  }
}
