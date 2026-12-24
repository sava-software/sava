package software.sava.core.tx;

/// Where one signer's signature goes in a serialized transaction, and the message bytes it signs.
///
/// @param scheme the scheme the transaction expects this signer to use. It is
///               [SignatureScheme#ED25519] for a signer that was never declared to the [TxBuilder],
///               whatever that signer's own scheme is.
public record SignatureSlot(SignatureScheme scheme, int messageOffset, int messageLength, int signatureOffset) {

  public int signatureLength() {
    return scheme.signatureLength();
  }

  /// Copies `signature` into `serialized` at [#signatureOffset()].
  ///
  /// @throws IllegalArgumentException if `signature` is not [#signatureLength()] bytes long; nothing
  ///                                  is written
  public void write(final byte[] serialized, final byte[] signature) {
    final int signatureLength = signatureLength();
    if (signature.length != signatureLength) {
      throw new IllegalArgumentException(String.format(
          "A %d byte signature does not fit a %d byte signature slot.", signature.length, signatureLength
      ));
    }
    System.arraycopy(signature, 0, serialized, signatureOffset, signatureLength);
  }
}
