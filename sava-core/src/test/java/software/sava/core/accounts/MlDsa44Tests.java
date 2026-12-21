package software.sava.core.accounts;

import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import software.sava.core.crypto.Hash;
import software.sava.core.tx.SignerKey;
import software.sava.core.tx.Transaction;
import software.sava.core.tx.TransactionSkeleton;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.tx.SignatureScheme.ML_DSA_44;

/// Two outside anchors hold [MlDsa44] to SIMD-0759. The seed-to-address vector is the one
/// `seed_to_address_vectors` asserts in `ml-dsa-keypair/src/lib.rs` of
/// `blueshift-gg/solana-sdk@68650ae75301f169e060698457594c9339b1bb4f`, the SDK revision of the
/// validator that executed the `v2_*` seeds of `TransactionSkeletonFuzz`; those seeds supply typed
/// signatures that validator accepted.
final class MlDsa44Tests {

  // FIPS 204: an ML-DSA-44 public key and signature.
  private static final int PUBLIC_KEY_LENGTH = 1_312;
  private static final int SIGNATURE_LENGTH = 2_420;

  private static byte[] referenceSeed() {
    final byte[] seed = new byte[32];
    for (int i = 0; i < seed.length; ++i) {
      seed[i] = (byte) i;
    }
    return seed;
  }

  private static byte[] seed(final String name) throws IOException {
    try (final var in = MlDsa44Tests.class.getResourceAsStream("/fuzz/txSkeleton/" + name)) {
      assertNotNull(in, "seed " + name + " is committed");
      return in.readAllBytes();
    }
  }

  /// The public key of `seed` by the SIMD-0759 derivation written out: the ML-DSA-44 key
  /// generation seed is the SHA-256 of the domain and `seed`.
  private static byte[] derivedPublicKey(final byte[] seed) {
    final var sha256 = Hash.sha256Digest();
    sha256.update("solana-ml-dsa-44-key-derive-v1".getBytes(US_ASCII));
    return new MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_44, sha256.digest(seed)).getPublicKey();
  }

  @Test
  void aSeedDerivesTheReferenceImplementationsAddress() {
    final byte[] seed = referenceSeed();
    final var signer = Signer.createDeterministicMlDsa44Signer(seed).publicKey();
    assertEquals("ANs5WiVVQwFjf89gEkMyDbSHCfKm2UznpRjMCkhfaRGz", signer.toBase58());
    assertEquals(signer, Signer.createMlDsa44Signer(seed).publicKey());

    final byte[] publicKey = derivedPublicKey(seed);
    assertEquals(PUBLIC_KEY_LENGTH, publicKey.length);
    assertEquals(
        "7b23206e4dcccb0e31ebf5983ea3690ef755e204341c8e726e7f8ec177869ca7",
        HexFormat.of().formatHex(Hash.sha256(publicKey))
    );
    assertEquals(signer, SignerKey.find(ML_DSA_44, publicKey).address());
  }

  /// Where the reader says a v1 or v2 message ends and its signatures begin.
  private static int messageEnd(final byte[] data) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    return skeleton.instructionsOffset() + skeleton.serializedInstructionsLength();
  }

  /// Walks the typed signatures that follow a v2 message, one for each required signer in order,
  /// and returns whether each verifies over the message. An Ed25519 one is a scheme byte and a
  /// signature by the signer's address. An ML-DSA-44 one is a scheme byte, a bump, a public key and
  /// a signature: the key has to derive the signer's address, at the canonical bump in these
  /// transactions, and that address is the context the signature was made with.
  private static boolean[] verifyTypedSignatures(final byte[] data, final int messageEnd) {
    final var signers = TransactionSkeleton.deserializeSkeleton(data).parseSignerPublicKeys();
    final byte[] message = Arrays.copyOf(data, messageEnd);
    final boolean[] verified = new boolean[signers.length];
    int offset = messageEnd;
    for (int i = 0; i < signers.length; ++i) {
      final int scheme = data[offset++];
      if (scheme == 0) {
        final int end = offset + Transaction.SIGNATURE_LENGTH;
        verified[i] = signers[i].verifySignature(message, Arrays.copyOfRange(data, offset, end));
        offset = end;
      } else {
        assertEquals(1, scheme);
        ++offset; // the bump
        final int signatureOffset = offset + PUBLIC_KEY_LENGTH;
        final int end = signatureOffset + SIGNATURE_LENGTH;
        final byte[] publicKey = Arrays.copyOfRange(data, offset, signatureOffset);
        assertEquals(signers[i], SignerKey.find(ML_DSA_44, publicKey).address());

        final var verifier = new MLDSASigner();
        verifier.init(false, new ParametersWithContext(
                new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, Arrays.copyOfRange(data, offset, signatureOffset)),
                signers[i].toByteArray()
            )
        );
        verifier.update(message, 0, message.length);
        verified[i] = verifier.verifySignature(Arrays.copyOfRange(data, signatureOffset, end));
        offset = end;
      }
    }
    assertEquals(data.length, offset, "the typed signatures end with the transaction");
    return verified;
  }

  /// Each seed is a v2 transaction a validator executed. Its typed signatures verify over the
  /// message exactly as far as the reader says it runs, and not once its last byte is altered.
  /// `v2_mldsa44_bump254` is one whose address has no bump 255.
  @Test
  void theTypedSignaturesAValidatorAcceptedVerify() throws IOException {
    for (final var name : List.of("v2_ed25519", "v2_mldsa44", "v2_mldsa44_ed25519", "v2_mldsa44_bump254")) {
      final byte[] data = seed(name);
      final int messageEnd = messageEnd(data);
      for (final boolean verified : verifyTypedSignatures(data, messageEnd)) {
        assertTrue(verified, name);
      }

      final byte[] altered = data.clone();
      altered[messageEnd - 1] ^= 1;
      for (final boolean verified : verifyTypedSignatures(altered, messageEnd)) {
        assertFalse(verified, name);
      }
    }
  }
}
