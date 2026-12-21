package software.sava.core.tx;

/// Where one signer's signature goes in a serialized transaction, and the message bytes it signs.
public record SignatureSlot(int messageOffset, int messageLength, int signatureOffset, int signatureLength) {

  /// Copies `signature` into `serialized` at [#signatureOffset()].
  ///
  /// @throws IllegalArgumentException if `signature` is not [#signatureLength()] bytes long; nothing
  ///                                  is written
  public void write(final byte[] serialized, final byte[] signature) {
    if (signature.length != signatureLength) {
      throw new IllegalArgumentException(String.format(
          "A %d byte signature does not fit a %d byte signature slot.", signature.length, signatureLength
      ));
    }
    System.arraycopy(signature, 0, serialized, signatureOffset, signatureLength);
  }
}
