package software.sava.core.tx;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.crypto.Hash;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.SignatureScheme.ED25519;
import static software.sava.core.tx.SignatureScheme.ML_DSA_44;
import static software.sava.core.tx.SignatureSlotTests.edgenet;

/// The keys of the ML-DSA-44 entries that a validator accepted or simulated, in
/// `tx/v2-edgenet-transactions.tsv` and the `v2_*` fuzz seeds, walked by hand: a scheme byte, a
/// bump, a 1,312-byte public key and a 2,420-byte signature after the message, where an Ed25519
/// entry is a scheme byte and a 64-byte signature.
final class SignerKeyTests {

  private static final int PUBLIC_KEY_LENGTH = 1_312;
  private static final int ML_DSA_44_ENTRY = 3_734;

  private static byte[] referenceSeed() {
    final byte[] seed = new byte[32];
    for (int i = 0; i < seed.length; ++i) {
      seed[i] = (byte) i;
    }
    return seed;
  }

  private static byte[] publicKey(final SignerKey key) {
    return Arrays.copyOfRange(key.publicKey(), key.publicKeyOffset(), key.publicKeyOffset() + PUBLIC_KEY_LENGTH);
  }

  private static byte[] referencePublicKey() {
    return publicKey(Signer.createDeterministicMlDsa44Signer(referenceSeed()).key());
  }

  /// Each ML-DSA-44 entry's key derives its signer's address at the entry's bump, which is the
  /// canonical one.
  private static void assertEntryKeys(final String name, final byte[] data) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final var signers = skeleton.parseSignerPublicKeys();
    int entry = skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
    for (final var signer : signers) {
      if (data[entry] == 0) {
        entry += 65;
        continue;
      }
      final int bump = data[entry + 1] & 0xFF;
      final byte[] publicKey = Arrays.copyOfRange(data, entry + 2, entry + 2 + PUBLIC_KEY_LENGTH);
      final var created = SignerKey.create(ML_DSA_44, publicKey, bump);
      assertEquals(signer, created.address(), name);
      assertEquals(bump, created.bump(), name);
      final var found = SignerKey.find(ML_DSA_44, publicKey);
      assertEquals(signer, found.address(), name);
      assertEquals(bump, found.bump(), name);
      assertSame(publicKey, found.publicKey());
      assertEquals(0, found.publicKeyOffset());
      final var viewed = SignerKey.view(ML_DSA_44, signer, data, entry);
      assertEquals(bump, viewed.bump(), name);
      assertSame(data, viewed.publicKey());
      assertEquals(entry + 2, viewed.publicKeyOffset(), name);
      entry += ML_DSA_44_ENTRY;
    }
  }

  @Test
  void eachMlDsa44EntryKeyDerivesItsSignersAddress() throws IOException {
    for (final var name : List.of(
        "t2_mldsa_deterministic", "t3_mldsa_randomised", "t4_mldsa_then_ed25519", "t5_ed25519_then_mldsa",
        "t6_mixed_over_4096", "t7_two_mldsa", "t8_over_8192", "n1_empty_context", "s2_mldsa_full_entry_zero_signature"
    )) {
      assertEntryKeys(name, edgenet(name));
    }
    for (final var name : List.of("v2_mldsa44", "v2_mldsa44_ed25519", "v2_mldsa44_bump254")) {
      assertEntryKeys(name, V2TransactionSkeletonTests.seed(name));
    }
  }

  @Test
  void theBump254SeedsKeyHasNoBump255() throws IOException {
    final byte[] data = V2TransactionSkeletonTests.seed("v2_mldsa44_bump254");
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    final int entry = skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
    assertEquals(1, data[entry]);
    assertEquals(254, data[entry + 1] & 0xFF);
    final byte[] publicKey = Arrays.copyOfRange(data, entry + 2, entry + 2 + PUBLIC_KEY_LENGTH);
    assertEquals(254, SignerKey.find(ML_DSA_44, publicKey).bump());
    assertEquals(skeleton.feePayer(), SignerKey.create(ML_DSA_44, publicKey, 254).address());
    assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ML_DSA_44, publicKey, 255));
  }

  /// The reference seed's address, from `MlDsa44Tests`, is at bump 253.
  @Test
  void theReferenceSeedsKeyIsAtBump253() {
    final byte[] publicKey = referencePublicKey();
    final var key = SignerKey.find(ML_DSA_44, publicKey);
    assertEquals("ANs5WiVVQwFjf89gEkMyDbSHCfKm2UznpRjMCkhfaRGz", key.address().toBase58());
    assertEquals(253, key.bump());
    assertEquals(ML_DSA_44, key.scheme());
    assertEquals(key.address(), SignerKey.create(ML_DSA_44, publicKey, 253).address());
    // the two bumps the search passed over
    assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ML_DSA_44, publicKey, 255));
    assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ML_DSA_44, publicKey, 254));

    // a lower bump has an address of its own, bump 0 among them: the derivation written out,
    // which gives the reference address at the reference bump
    assertEquals(key.address(), derivedPoint(publicKey, 253));
    assertEquals(derivedPoint(publicKey, 252), SignerKey.create(ML_DSA_44, publicKey, 252).address());
    assertEquals(derivedPoint(publicKey, 0), SignerKey.create(ML_DSA_44, publicKey, 0).address());
  }

  /// The point a typed signer's seeds hash to for one bump, which is its address where it lies off
  /// the ed25519 curve.
  private static PublicKey derivedPoint(final byte[] publicKey, final int bump) {
    final var sha256 = Hash.sha256Digest();
    sha256.update("typed-signer".getBytes(US_ASCII));
    sha256.update((byte) 1); // ML-DSA-44's scheme id
    sha256.update(Hash.sha256(publicKey));
    sha256.update((byte) bump);
    sha256.update(SolanaAccounts.MAIN_NET.systemProgram().toByteArray());
    sha256.update("ProgramDerivedAddress".getBytes(US_ASCII));
    return PublicKey.createPubKey(sha256.digest());
  }

  @Test
  void anEd25519KeyOrAPublicKeyOfAnotherLengthIsRefused() {
    final byte[] publicKey = referencePublicKey();
    final String ed25519 = "An Ed25519 signer's key is its address.";
    assertEquals(ed25519, assertThrows(IllegalArgumentException.class, () -> SignerKey.find(ED25519, new byte[32])).getMessage());
    assertEquals(ed25519, assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ED25519, new byte[32], 255)).getMessage());
    for (final int length : new int[]{PUBLIC_KEY_LENGTH - 1, PUBLIC_KEY_LENGTH + 1}) {
      final byte[] wrong = Arrays.copyOf(publicKey, length);
      final String expected = "A public key of ML_DSA_44 is 1312 bytes, not " + length + ".";
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> SignerKey.find(ML_DSA_44, wrong)).getMessage());
      assertEquals(expected, assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ML_DSA_44, wrong, 253)).getMessage());
    }
  }

  @Test
  void aBumpWhoseAddressIsOnTheCurveIsRefused() {
    final byte[] publicKey = referencePublicKey();
    assertEquals(
        "The ML_DSA_44 typed signer address of bump 255 lies on the ed25519 curve.",
        assertThrows(IllegalArgumentException.class, () -> SignerKey.create(ML_DSA_44, publicKey, 255)).getMessage()
    );
  }

  @Test
  void anEd25519SignersKeyIsItsAddress() {
    final byte[] privateKey = new byte[Signer.KEY_LENGTH];
    Arrays.fill(privateKey, (byte) 3);
    final var signer = Signer.createFromPrivateKey(privateKey);
    final var key = signer.key();
    assertEquals(ED25519, key.scheme());
    assertEquals(signer.publicKey(), key.address());
  }

  /// The reference seed's public key hashes as in `MlDsa44Tests`.
  @Test
  void anMlDsa44SignersKeyIsItsTypedSignerKey() {
    final var signer = Signer.createDeterministicMlDsa44Signer(referenceSeed());
    final var key = signer.key();
    assertEquals(ML_DSA_44, key.scheme());
    assertEquals(ML_DSA_44, Signer.createMlDsa44Signer(referenceSeed()).key().scheme());
    assertEquals(signer.publicKey(), key.address());
    assertEquals(253, key.bump());
    assertEquals(
        "7b23206e4dcccb0e31ebf5983ea3690ef755e204341c8e726e7f8ec177869ca7",
        HexFormat.of().formatHex(Hash.sha256(publicKey(key)))
    );
  }
}
