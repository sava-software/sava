package software.sava.core.tx;

/// A SIMD-0759 signature scheme: a typed signature entry is the scheme's id, its bump, its public
/// key and its signature, each of a fixed length per scheme.
public enum SignatureScheme {

  ED25519(0x00, 0, 0, 64),
  ML_DSA_44(0x01, 1, 1_312, 2_420);

  // Ids are assigned from zero, in declaration order.
  private static final SignatureScheme[] BY_ID = values();

  private final int id;
  private final int publicKeyLength;
  private final int signatureOffset;
  private final int signatureLength;

  SignatureScheme(final int id, final int bumpLength, final int publicKeyLength, final int signatureLength) {
    this.id = id;
    this.publicKeyLength = publicKeyLength;
    this.signatureOffset = 1 + bumpLength + publicKeyLength;
    this.signatureLength = signatureLength;
  }

  /// Returns the scheme with the given id byte, or `null` if there is none.
  static SignatureScheme fromId(final byte id) {
    final int i = id & 0xFF;
    return i < BY_ID.length ? BY_ID[i] : null;
  }

  int id() {
    return id;
  }

  int signatureLength() {
    return signatureLength;
  }

  int entryLength() {
    return signatureOffset + signatureLength;
  }

  int publicKeyLength() {
    return publicKeyLength;
  }

  int signatureOffset() {
    return signatureOffset;
  }
}
