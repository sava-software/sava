package software.sava.core.accounts.pbkdf;

import software.sava.core.accounts.PublicKey;
import software.sava.core.tx.SignatureScheme;

import java.util.Base64;
import java.util.Properties;

/// @param signatureScheme the scheme of the encrypted key, written to key files as `signatureScheme`.
///                        Null for an Ed25519 key or a secret that is not a signing key, and then
///                        nothing is written.
public record EncryptionEnvelope(KeyDerivation keyDerivation,
                                 byte[] aad,
                                 byte[] salt,
                                 byte[] iv,
                                 byte[] cipherText,
                                 SignatureScheme signatureScheme) {

  public EncryptionEnvelope(final KeyDerivation keyDerivation,
                            final byte[] aad,
                            final byte[] salt,
                            final byte[] iv,
                            final byte[] cipherText) {
    this(keyDerivation, aad, salt, iv, cipherText, null);
  }

  public byte[] decrypt(final char[] password) {
    return PBKDFEncryption.decrypt(
        password,
        keyDerivation,
        aad,
        salt,
        iv,
        cipherText
    );
  }

  public void addProperties(final Properties properties) {
    if (signatureScheme != null) {
      properties.put("signatureScheme", signatureScheme.name());
    }
    keyDerivation.addProperties(properties);
    final var encoder = Base64.getEncoder();
    if (aad != null && aad.length > 0) {
      properties.put("aad", encoder.encodeToString(aad));
    }
    properties.put("salt", encoder.encodeToString(salt));
    properties.put("iv", encoder.encodeToString(iv));
    properties.put("secret", encoder.encodeToString(cipherText));
  }

  public String toPropertiesString() {
    return toPropertiesString((String) null);
  }

  public String toPropertiesString(final PublicKey publicKey) {
    return toPropertiesString("pubKey=" + publicKey.toBase58());
  }

  public String toPropertiesString(final String prefix) {
    final var encoder = Base64.getEncoder();
    return String.format(
        """
            %s
            %s%s
            %ssalt=%s
            iv=%s
            secret=%s
            """,
        prefix == null || prefix.isBlank() ? "" : prefix.strip(),
        signatureScheme == null ? "" : "signatureScheme=" + signatureScheme.name() + '\n',
        keyDerivation.toPropertiesString().strip(),
        aad == null || aad.length == 0 ? "" : "aad=" + encoder.encodeToString(aad) + '\n',
        encoder.encodeToString(salt),
        encoder.encodeToString(iv),
        encoder.encodeToString(cipherText)
    );
  }

  public String toJson() {
    return toJson((String) null);
  }

  public String toJson(final PublicKey publicKey) {
    return toJson(String.format("""
        "pubKey": "%s",
        """, publicKey.toBase58()
    ));
  }

  /// Serializes the envelope with KDF parameters in a nested JSON object named `kdf`.
  ///
  /// @param prefix optional raw JSON members to prepend; a nonblank fragment must be
  ///               valid object members ending with a comma, not a quoted string
  public String toJson(final String prefix) {
    final var encoder = Base64.getEncoder();
    return String.format(
        """
            {
            %s
              %s"kdf": %s,
              %s"salt": "%s",
              "iv": "%s",
              "secret": "%s"
            }""",
        prefix == null ? "" : prefix.indent(2).strip(),
        signatureScheme == null ? "" : "\"signatureScheme\": \"" + signatureScheme.name() + "\",\n  ",
        keyDerivation.toJson().indent(2).strip(),
        aad == null || aad.length == 0 ? "" : "\"aad\": \"" + encoder.encodeToString(aad) + "\",\n  ",
        encoder.encodeToString(salt),
        encoder.encodeToString(iv),
        encoder.encodeToString(cipherText)
    );
  }
}
