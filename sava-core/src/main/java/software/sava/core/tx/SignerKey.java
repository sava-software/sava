package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.core.crypto.Hash;

import java.util.List;

import static java.nio.charset.StandardCharsets.US_ASCII;

/// The public parts of a signer, enough to lay out its typed signature entry in a v2 transaction.
///
/// A typed (non-Ed25519) signer's address is a program derived address of the System Program over
/// `"typed-signer"`, its scheme's id, the SHA-256 hash of its public key and its bump, and lies off
/// the ed25519 curve.
public final class SignerKey {

  private static final byte[] TYPED_SIGNER_SEED = "typed-signer".getBytes(US_ASCII);
  private static final byte[][] SCHEME_SEEDS = new byte[SignatureScheme.values().length][];

  static {
    for (final var scheme : SignatureScheme.values()) {
      SCHEME_SEEDS[scheme.ordinal()] = new byte[]{(byte) scheme.id()};
    }
  }

  private final SignatureScheme scheme;
  private final PublicKey address;
  private final byte bump;
  private final byte[] publicKey;
  private final int publicKeyOffset;

  SignerKey(final SignatureScheme scheme,
            final PublicKey address,
            final byte bump,
            final byte[] publicKey,
            final int publicKeyOffset) {
    this.scheme = scheme;
    this.address = address;
    this.bump = bump;
    this.publicKey = publicKey;
    this.publicKeyOffset = publicKeyOffset;
  }

  /// A key that reads its public key from `data`, where the typed signer's entry begins at `entry`.
  /// Nothing is copied, so [#publicKey()] returns all of `data`. Never give such a key to a user.
  static SignerKey view(final SignatureScheme scheme, final PublicKey address, final byte[] data, final int entry) {
    return new SignerKey(scheme, address, data[entry + 1], data, entry + 2);
  }

  public static SignerKey ed25519(final PublicKey address) {
    return new SignerKey(SignatureScheme.ED25519, address, (byte) 0, null, 0);
  }

  private static byte[] hashPublicKey(final SignatureScheme scheme, final byte[] publicKey) {
    if (scheme == SignatureScheme.ED25519) {
      throw new IllegalArgumentException("An Ed25519 signer's key is its address.");
    }
    if (publicKey.length != scheme.publicKeyLength()) {
      throw new IllegalArgumentException(String.format(
          "A public key of %s is %d bytes, not %d.", scheme, scheme.publicKeyLength(), publicKey.length
      ));
    }
    return Hash.sha256(publicKey);
  }

  /// The key of a typed signer at the canonical bump, the one
  /// [PublicKey#findProgramAddress(List, PublicKey)] finds. Retains `publicKey` without copying it.
  ///
  /// @throws IllegalArgumentException if `scheme` is [SignatureScheme#ED25519] or `publicKey` is
  ///                                  not that scheme's public key length
  public static SignerKey find(final SignatureScheme scheme, final byte[] publicKey) {
    final var pda = PublicKey.findProgramAddress(
        List.of(TYPED_SIGNER_SEED, SCHEME_SEEDS[scheme.ordinal()], hashPublicKey(scheme, publicKey)),
        SolanaAccounts.MAIN_NET.systemProgram()
    );
    return new SignerKey(scheme, pda.publicKey(), (byte) pda.nonce(), publicKey, 0);
  }

  /// The key of a typed signer at `bump`. Retains `publicKey` without copying it.
  ///
  /// @throws IllegalArgumentException if `scheme` is [SignatureScheme#ED25519], `publicKey` is not
  ///                                  that scheme's public key length, or the address of that bump
  ///                                  lies on the ed25519 curve
  static SignerKey create(final SignatureScheme scheme, final byte[] publicKey, final int bump) {
    final var address = PublicKey.createProgramAddress(
        List.of(TYPED_SIGNER_SEED, SCHEME_SEEDS[scheme.ordinal()], hashPublicKey(scheme, publicKey), new byte[]{(byte) bump}),
        SolanaAccounts.MAIN_NET.systemProgram()
    );
    if (address == null) {
      throw new IllegalArgumentException(String.format(
          "The %s typed signer address of bump %d lies on the ed25519 curve.", scheme, bump
      ));
    }
    return new SignerKey(scheme, address, (byte) bump, publicKey, 0);
  }

  public SignatureScheme scheme() {
    return scheme;
  }

  public PublicKey address() {
    return address;
  }

  int bump() {
    return bump & 0xFF;
  }

  /// The raw public key, in the form that [#find(SignatureScheme, byte\[\])] takes. For an Ed25519 key,
  /// the 32 bytes of the address. Do not modify the array, which may not be a copy.
  public byte[] publicKey() {
    return publicKey == null ? address.toByteArray() : publicKey;
  }

  /// Writes this typed signer's scheme, bump and public key at `entry` in `out`, leaving its
  /// signature as it is, and returns the length of the whole entry.
  int write(final byte[] out, final int entry) {
    out[entry] = (byte) scheme.id();
    out[entry + 1] = bump;
    System.arraycopy(publicKey, publicKeyOffset, out, entry + 2, scheme.publicKeyLength());
    return scheme.entryLength();
  }
}
