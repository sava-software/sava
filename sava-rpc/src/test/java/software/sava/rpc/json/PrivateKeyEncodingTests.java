package software.sava.rpc.json;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import software.sava.core.accounts.Signer;
import software.sava.core.encoding.Base58;
import software.sava.core.encoding.Jex;
import software.sava.core.tx.SignatureScheme;
import systems.comodal.jsoniter.JsonIterator;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.StringJoiner;

import static org.junit.jupiter.api.Assertions.*;

final class PrivateKeyEncodingTests {

  // RFC 8032 section 7.1, test 1: public test material, also used by Ed25519UtilTests.
  private static final byte[] EXPECTED_PUBLIC_KEY = Jex.decode(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");

  private static String EXPECTED_PUB_KEY;

  private static String JSON_ARRAY;
  private static String BASE64_KEY_PAIR;
  private static String BASE64_PRIVATE_KEY;
  private static String BASE58_KEY_PAIR;
  private static String BASE58_PRIVATE_KEY;

  @BeforeAll
  static void setup() {
    final byte[] privateKey = Jex.decode(
        "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
    final byte[] keyPair = Arrays.copyOf(privateKey, Signer.KEY_LENGTH << 1);
    System.arraycopy(EXPECTED_PUBLIC_KEY, 0, keyPair, Signer.KEY_LENGTH, Signer.KEY_LENGTH);
    EXPECTED_PUB_KEY = Base58.encode(EXPECTED_PUBLIC_KEY);

    final var joiner = new StringJoiner(",", "[", "]");
    for (final byte b : keyPair) {
      joiner.add(Integer.toString(Byte.toUnsignedInt(b)));
    }
    JSON_ARRAY = joiner.toString();

    BASE64_KEY_PAIR = Base64.getEncoder().encodeToString(keyPair);
    BASE64_PRIVATE_KEY = Base64.getEncoder().encodeToString(privateKey);
    BASE58_KEY_PAIR = Base58.encode(keyPair);
    BASE58_PRIVATE_KEY = Base58.encode(privateKey);
  }

  private static void verifySigner(final Signer signer) {
    assertArrayEquals(EXPECTED_PUBLIC_KEY, signer.publicKey().copyByteArray());
  }

  // --- JSON object tests ---

  @Test
  void jsonKeyPairArrayFromJson() {
    final var json = String.format("""
        {"encoding":"jsonKeyPairArray","secret":%s}""", JSON_ARRAY);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void jsonKeyPairArrayFromJsonWithPubKey() {
    final var json = String.format("""
        {"encoding":"jsonKeyPairArray","secret":%s,"pubKey":"%s"}""", JSON_ARRAY, EXPECTED_PUB_KEY);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void base64PrivateKeyFromJson() {
    final var json = String.format("""
        {"encoding":"base64PrivateKey","secret":"%s"}""", BASE64_PRIVATE_KEY);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void base64KeyPairFromJson() {
    final var json = String.format("""
        {"encoding":"base64KeyPair","secret":"%s"}""", BASE64_KEY_PAIR);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void base58PrivateKeyFromJson() {
    final var json = String.format("""
        {"encoding":"base58PrivateKey","secret":"%s"}""", BASE58_PRIVATE_KEY);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void base58KeyPairFromJson() {
    final var json = String.format("""
        {"encoding":"base58KeyPair","secret":"%s"}""", BASE58_KEY_PAIR);
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  @Test
  void jsonArrayDirectParsing() {
    final var ji = JsonIterator.parse(JSON_ARRAY.getBytes(StandardCharsets.UTF_8));
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  private record JsonSecret(PrivateKeyEncoding encoding, String value) {

    String jsonValue() {
      return encoding == PrivateKeyEncoding.jsonKeyPairArray ? value : "\"%s\"".formatted(value);
    }
  }

  private static List<JsonSecret> encodedJsonSecrets() {
    return List.of(
        new JsonSecret(PrivateKeyEncoding.jsonKeyPairArray, JSON_ARRAY),
        new JsonSecret(PrivateKeyEncoding.base64PrivateKey, BASE64_PRIVATE_KEY),
        new JsonSecret(PrivateKeyEncoding.base64KeyPair, BASE64_KEY_PAIR),
        new JsonSecret(PrivateKeyEncoding.base58PrivateKey, BASE58_PRIVATE_KEY),
        new JsonSecret(PrivateKeyEncoding.base58KeyPair, BASE58_KEY_PAIR)
    );
  }

  private static void assertImportedSignerAndOuterArrayCursor(final JsonIterator ji, final String encoding) {
    verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(ji));
    assertTrue(ji.readArray(), encoding);
    assertEquals(73, ji.readInt(), encoding);
    assertFalse(ji.readArray(), encoding);
  }

  @Test
  void jsonEncodingBeforeSecretPreservesSignerAndOuterArrayCursor() {
    for (final var secret : encodedJsonSecrets()) {
      final var json = "[{\"pubKey\":\"%s\",\"encoding\":\"%s\",\"secret\":%s},73]"
          .formatted(EXPECTED_PUB_KEY, secret.encoding(), secret.jsonValue());
      final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
      assertTrue(ji.readArray());
      assertImportedSignerAndOuterArrayCursor(ji, secret.encoding().name());
    }
  }

  @Test
  void jsonSecretBeforeEncodingPreservesSignerAndOuterArrayCursor() {
    for (final var secret : encodedJsonSecrets()) {
      final var json = "[{\"pubKey\":\"%s\",\"secret\":%s,\"encoding\":\"%s\"},73]"
          .formatted(EXPECTED_PUB_KEY, secret.jsonValue(), secret.encoding());
      final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
      assertTrue(ji.readArray());
      assertImportedSignerAndOuterArrayCursor(ji, secret.encoding().name());
    }
  }

  @Test
  void jsonSecretBeforeEncodingWithoutPublicKeyPreservesOuterArrayCursor() {
    for (final var secret : encodedJsonSecrets()) {
      final var json = "[{\"secret\":%s,\"encoding\":\"%s\"},73]"
          .formatted(secret.jsonValue(), secret.encoding());
      final var ji = JsonIterator.parse(json);
      assertTrue(ji.readArray());
      assertImportedSignerAndOuterArrayCursor(ji, secret.encoding().name());
    }
  }

  @Test
  void jsonPublicKeyBetweenSecretAndEncodingPreservesSignerAndOuterArrayCursor() {
    for (final var secret : encodedJsonSecrets()) {
      final var json = "[{\"secret\":%s,\"pubKey\":\"%s\",\"encoding\":\"%s\"},73]"
          .formatted(secret.jsonValue(), EXPECTED_PUB_KEY, secret.encoding());
      final var ji = JsonIterator.parse(json);
      assertTrue(ji.readArray());
      assertImportedSignerAndOuterArrayCursor(ji, secret.encoding().name());
    }
  }

  @Test
  void jsonDeferredSecretRejectsAMismatchingPublicKeyAfterEncoding() {
    final String wrongPublicKey = "11111111111111111111111111111111";
    for (final var secret : encodedJsonSecrets()) {
      final var json = "{\"secret\":%s,\"encoding\":\"%s\",\"pubKey\":\"%s\"}"
          .formatted(secret.jsonValue(), secret.encoding(), wrongPublicKey);
      final var error = assertThrows(IllegalStateException.class,
          () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)), secret.encoding().name());
      assertEquals("[expected=%s] != [derived=%s]".formatted(wrongPublicKey, EXPECTED_PUB_KEY), error.getMessage());
    }
  }

  @Test
  void jsonSecretWithoutEncodingNamesTheRequiredEncoding() {
    for (final var secret : encodedJsonSecrets()) {
      final var json = "{\"secret\":%s}".formatted(secret.jsonValue());
      final var error = assertThrows(IllegalStateException.class,
          () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)), secret.encoding().name());
      assertEquals("Must configure 'encoding' field [jsonKeyPairArray, base64PrivateKey, base64KeyPair, base58PrivateKey, base58KeyPair, base64MlDsa44Seed]",
          error.getMessage());
    }
  }

  @Test
  void repeatedEncodingKeepsTheAlreadyImportedSignerForCompatibility() {
    // Preserve the handling shipped in 25.10.0; repeated fields are not a
    // recommended JSON representation, but a later encoding did not reinterpret a decoded key.
    final var json = "[{\"encoding\":\"base64PrivateKey\",\"secret\":\"%s\",\"encoding\":\"jsonKeyPairArray\"},73]"
        .formatted(BASE64_PRIVATE_KEY);
    final var ji = JsonIterator.parse(json);
    assertTrue(ji.readArray());
    assertImportedSignerAndOuterArrayCursor(ji, "base64PrivateKey");
  }

  @Test
  void repeatedEncodingBeforeSecretUsesTheLatestEncodingForCompatibility() {
    final var json = """
        [{"encoding":"jsonKeyPairArray","encoding":"base64PrivateKey","secret":"%s"},73]
        """.formatted(BASE64_PRIVATE_KEY);
    final var ji = JsonIterator.parse(json);
    assertTrue(ji.readArray());
    assertImportedSignerAndOuterArrayCursor(ji, "base64PrivateKey");
  }

  private static void assertUnknownValueDoesNotAffectImport(final String value) {
    final var encoding = "\"encoding\":\"base64PrivateKey\"";
    final var secret = "\"secret\":\"%s\"".formatted(BASE64_PRIVATE_KEY);
    for (final var knownFields : List.of(List.of(encoding, secret), List.of(secret, encoding))) {
      for (int position = 0; position <= knownFields.size(); ++position) {
        final var fields = new ArrayList<>(knownFields);
        fields.add(position, "\"metadata\":" + value);
        final var json = "[{" + String.join(",", fields) + "},73]";
        for (final var ji : List.of(JsonIterator.parse(json), JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8)))) {
          assertTrue(ji.readArray());
          assertImportedSignerAndOuterArrayCursor(ji, json);
        }
      }
    }
  }

  @Test
  void unknownScalarFieldsPreserveTheImportedSignerAndOuterArrayCursor() {
    for (final var value : List.of("\"memo\"", "73", "-1.25e2", "true", "false", "null")) {
      assertUnknownValueDoesNotAffectImport(value);
    }
  }

  @Test
  void unknownNestedFieldsCannotOverrideKeyFieldsOrConsumeTheOuterArray() {
    for (final var value : List.of("{}", "[]", """
        {"encoding":"jsonKeyPairArray","secret":"not a key","pubKey":"11111111111111111111111111111111"}
        """, """
        [{"secret":"not a key"},null,[3,true]]
        """)) {
      assertUnknownValueDoesNotAffectImport(value);
    }
  }

  @Test
  void unknownNestedFieldsCannotSupplyTheRequiredSecret() {
    final var json = """
        {"encoding":"base64PrivateKey","metadata":{"secret":"%s"}}
        """.formatted(BASE64_PRIVATE_KEY);
    final var error = assertThrows(IllegalStateException.class,
        () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)));
    assertEquals("Must configure 'secret' field", error.getMessage());
  }

  @Test
  void anUnrecognizedFieldCannotSupplyTheRequiredSecret() {
    final var json = "{\"encoding\":\"base64PrivateKey\",\"notSecret\":\"%s\"}"
        .formatted(BASE64_PRIVATE_KEY);
    assertThrows(RuntimeException.class,
        () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)));
  }

  @Test
  void aClosedKeyArrayCannotImportBytesThatFollowIt() {
    final String[] bytes = JSON_ARRAY.substring(1, JSON_ARRAY.length() - 1).split(",");
    // All 64 values would make a valid pair if concatenated. Closing the array after
    // 31 values must prevent later tokens from supplying the rest of that pair.
    final var malformed = "[" + String.join(",", Arrays.copyOfRange(bytes, 0, 31)) + "]"
        + String.join(",", Arrays.copyOfRange(bytes, 31, bytes.length)) + "]";
    assertThrows(IllegalArgumentException.class,
        () -> PrivateKeyEncoding.fromJsonArray(JsonIterator.parse(malformed)));
  }

  private static String keyPairArrayOfLength(final int length) {
    final String[] bytes = JSON_ARRAY.substring(1, JSON_ARRAY.length() - 1).split(",");
    final var joiner = new StringJoiner(",", "[", "]");
    for (int i = 0; i < length; ++i) {
      joiner.add(i < bytes.length ? bytes[i] : "0");
    }
    return joiner.toString();
  }

  // solana-sdk read_keypair: a key-pair array holds exactly 64 elements, else
  // "Expected 64 elements, found N". Longer arrays used to overrun the public key buffer.
  @Test
  void keyPairArraysMustHoldExactly64Elements() {
    for (final int length : new int[]{0, 1, 31, 32, 33, 63, 65, 66, 96, 128}) {
      final var json = keyPairArrayOfLength(length);
      final var expected = "Expected 64 elements, found " + length;
      final var direct = assertThrows(IllegalArgumentException.class,
          () -> PrivateKeyEncoding.fromJsonArray(json.getBytes(StandardCharsets.US_ASCII)));
      assertEquals(expected, direct.getMessage());
      final var parsed = assertThrows(IllegalArgumentException.class,
          () -> PrivateKeyEncoding.jsonKeyPairArray.parseSecret(json));
      assertEquals(expected, parsed.getMessage());
    }
    verifySigner(PrivateKeyEncoding.fromJsonArray(keyPairArrayOfLength(64).getBytes(StandardCharsets.US_ASCII)));
  }

  /// The second 32 elements are checked against the first: an array with one bit of its public
  /// half flipped is refused, not read as the key of its private half.
  @Test
  void aKeyPairArrayWhosePublicHalfIsWrongIsRefused() {
    final String[] bytes = JSON_ARRAY.substring(1, JSON_ARRAY.length() - 1).split(",");
    bytes[Signer.KEY_LENGTH] = Integer.toString(Integer.parseInt(bytes[Signer.KEY_LENGTH]) ^ 1);
    final String json = "[" + String.join(",", bytes) + "]";
    final var refused = assertThrowsExactly(
        IllegalStateException.class,
        () -> PrivateKeyEncoding.fromJsonArray(json.getBytes(StandardCharsets.US_ASCII))
    );
    assertEquals(
        "Expected public key does not match the derived public key " + EXPECTED_PUB_KEY,
        refused.getMessage()
    );
  }

  /// A key-pair array holds bytes. Each element is a number from 0 to 255, as the Solana CLI
  /// writes them, or from -128 to -1, the same byte as Java prints it, so an array printed from
  /// a `byte[]` reads as its key. Among the 64, an `int` outside -128 to 255 is not a byte and
  /// is refused on every route as it is read, with a message that gives its index and not its
  /// value.
  @Test
  void aKeyPairArrayElementThatIsNotAByteIsRefused() {
    final String[] bytes = JSON_ARRAY.substring(1, JSON_ARRAY.length() - 1).split(",");

    // The bounds. A private key that holds 0x80 and 0xff loads with those bytes spelled -128 and
    // 255, and one past either bound is refused, at the first element and at the last.
    final byte[] atTheBounds = new byte[Signer.KEY_LENGTH];
    atTheBounds[0] = (byte) 0x80;
    atTheBounds[1] = (byte) 0xff;
    final byte[] publicKey = Signer.createFromPrivateKey(atTheBounds).publicKey().copyByteArray();
    final var spelled = new StringJoiner(",", "[", "]").add("-128").add("255");
    for (int i = 2; i < Signer.KEY_LENGTH; ++i) {
      spelled.add("0");
    }
    for (final byte b : publicKey) {
      spelled.add(Integer.toString(Byte.toUnsignedInt(b)));
    }
    assertArrayEquals(
        publicKey, PrivateKeyEncoding.jsonKeyPairArray.parseSecret(spelled.toString()).publicKey().copyByteArray());
    for (final int index : new int[]{0, 63}) {
      for (final int value : new int[]{-129, 256}) {
        final String[] elements = bytes.clone();
        elements[index] = Integer.toString(value);
        assertNotAByte(index, "[" + String.join(",", elements) + "]");
      }
    }

    // of several, the first is the one named
    final String[] several = bytes.clone();
    several[7] = "300";
    several[40] = "-500";
    assertNotAByte(7, "[" + String.join(",", several) + "]");

    // every byte as Java prints one, with and without the space Arrays.toString adds
    for (final String separator : new String[]{", ", ","}) {
      final var signed = new StringJoiner(separator, "[", "]");
      int negative = 0;
      for (final String unsigned : bytes) {
        final byte b = (byte) Integer.parseInt(unsigned);
        negative += b < 0 ? 1 : 0;
        signed.add(Byte.toString(b));
      }
      assertTrue(negative > 0);
      verifySigner(PrivateKeyEncoding.jsonKeyPairArray.parseSecret(signed.toString()));
      verifySigner(PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(signed.toString())));
    }

    // refused where it stands: what the parser would refuse further on is not reached
    final String[] thenNull = bytes.clone();
    thenNull[3] = "300";
    thenNull[10] = "null";
    assertNotAByte(3, "[" + String.join(",", thenNull) + "]");

    // and the count is not yet known
    final String[] short63 = Arrays.copyOf(bytes, 63);
    short63[0] = "256";
    assertNotAByte(0, "[" + String.join(",", short63) + "]");
    final String[] long65 = Arrays.copyOf(bytes, 65);
    long65[64] = "0";
    long65[63] = "256";
    assertNotAByte(63, "[" + String.join(",", long65) + "]");

    // past the 64th an element is counted and not read as a byte
    long65[63] = bytes[63];
    long65[64] = "256";
    final var json = "[" + String.join(",", long65) + "]";
    final var refused = assertThrowsExactly(
        IllegalArgumentException.class, () -> PrivateKeyEncoding.jsonKeyPairArray.parseSecret(json));
    assertEquals("Expected 64 elements, found 65", refused.getMessage());
  }

  /// `array` is refused on every route that reads a key-pair array, naming element `index`.
  private static void assertNotAByte(final int index, final String array) {
    final var properties = new Properties();
    properties.setProperty("encoding", "jsonKeyPairArray");
    properties.setProperty("secret", array);
    final List<Executable> routes = List.of(
        () -> PrivateKeyEncoding.fromJsonArray(array.getBytes(StandardCharsets.US_ASCII)),
        () -> PrivateKeyEncoding.fromJsonArray(JsonIterator.parse(array)),
        () -> PrivateKeyEncoding.jsonKeyPairArray.parseSecret(array),
        () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(array), PrivateKeyEncoding.jsonKeyPairArray),
        () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(array)),
        () -> PrivateKeyEncoding.fromJsonPrivateKey(
            JsonIterator.parse("{\"encoding\":\"jsonKeyPairArray\",\"secret\":" + array + "}")),
        () -> PrivateKeyEncoding.fromJsonPrivateKey(
            JsonIterator.parse("{\"secret\":" + array + ",\"encoding\":\"jsonKeyPairArray\"}")),
        () -> PrivateKeyEncoding.fromProperties(properties)
    );
    for (int route = 0; route < routes.size(); ++route) {
      final String which = "route " + route + ", element " + index;
      final var refused = assertThrowsExactly(IllegalArgumentException.class, routes.get(route), which);
      assertEquals("Element " + index + " must be -128 to 255", refused.getMessage(), which);
    }
  }

  @Test
  void jsonObjectWithoutSecretOrEncodingNamesTheRequiredEncoding() {
    for (final var json : List.of("{}", "{\"pubKey\":\"%s\"}".formatted(EXPECTED_PUB_KEY))) {
      final var error = assertThrows(IllegalStateException.class,
          () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)));
      assertEquals("Must configure 'encoding' field [jsonKeyPairArray, base64PrivateKey, base64KeyPair, base58PrivateKey, base58KeyPair, base64MlDsa44Seed]",
          error.getMessage());
    }
  }

  @Test
  void jsonObjectWithEncodingButNoSecretNamesTheRequiredSecret() {
    final var ji = JsonIterator.parse("{\"encoding\":\"base64PrivateKey\"}");
    final var error = assertThrows(IllegalStateException.class, () -> PrivateKeyEncoding.fromJsonPrivateKey(ji));
    assertEquals("Must configure 'secret' field", error.getMessage());
  }

  // --- Properties tests ---

  @Test
  void jsonKeyPairArrayFromProperties() {
    final var props = new Properties();
    props.setProperty("encoding", "jsonKeyPairArray");
    props.setProperty("secret", JSON_ARRAY);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void base64PrivateKeyFromProperties() {
    final var props = new Properties();
    props.setProperty("encoding", "base64PrivateKey");
    props.setProperty("secret", BASE64_PRIVATE_KEY);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void base64KeyPairFromProperties() {
    final var props = new Properties();
    props.setProperty("encoding", "base64KeyPair");
    props.setProperty("secret", BASE64_KEY_PAIR);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void base58PrivateKeyFromProperties() {
    final var props = new Properties();
    props.setProperty("encoding", "base58PrivateKey");
    props.setProperty("secret", BASE58_PRIVATE_KEY);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void base58KeyPairFromProperties() {
    final var props = new Properties();
    props.setProperty("encoding", "base58KeyPair");
    props.setProperty("secret", BASE58_KEY_PAIR);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void fromPropertiesWithPrefix() {
    final var props = new Properties();
    props.setProperty("signer.encoding", "base58PrivateKey");
    props.setProperty("signer.secret", BASE58_PRIVATE_KEY);
    props.setProperty("signer.pubKey", EXPECTED_PUB_KEY);
    verifySigner(PrivateKeyEncoding.fromProperties("signer", props));
  }

  @Test
  void fromPropertiesWithDotSuffixedPrefix() {
    final var props = new Properties();
    props.setProperty("signer.encoding", "base64KeyPair");
    props.setProperty("signer.secret", BASE64_KEY_PAIR);
    verifySigner(PrivateKeyEncoding.fromProperties("signer.", props));
  }

  @Test
  void fromPropertiesWithPubKeyValidation() {
    final var props = new Properties();
    props.setProperty("encoding", "base58KeyPair");
    props.setProperty("secret", BASE58_KEY_PAIR);
    props.setProperty("pubKey", EXPECTED_PUB_KEY);
    verifySigner(PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void propertiesTreatBlankPrefixesAsUnprefixed() {
    final var props = new Properties();
    props.setProperty("encoding", "base64PrivateKey");
    props.setProperty("secret", BASE64_PRIVATE_KEY);
    for (final var prefix : List.of("", " ", "\t\n", "\u2003")) {
      verifySigner(PrivateKeyEncoding.fromProperties(prefix, props));
    }
  }

  @Test
  void propertiesStripWhitespaceAroundEncodingSecretAndPublicKey() {
    final var props = new Properties();
    props.setProperty("signer.encoding", "\u2003 base64PrivateKey\t");
    props.setProperty("signer.secret", "\n" + BASE64_PRIVATE_KEY + " \u2003");
    props.setProperty("signer.pubKey", "\t" + EXPECTED_PUB_KEY + "\u2003");
    verifySigner(PrivateKeyEncoding.fromProperties("signer", props));
  }

  @Test
  void propertiesRejectBlankEncodingWithThePropertyName() {
    for (final var blank : List.of("", " \t", "\u2003")) {
      final var props = new Properties();
      props.setProperty("signer.encoding", blank);
      props.setProperty("signer.secret", BASE64_PRIVATE_KEY);
      final var error = assertThrows(IllegalArgumentException.class,
          () -> PrivateKeyEncoding.fromProperties("signer", props));
      assertEquals("Missing required property: signer.encoding", error.getMessage());
    }
  }

  @Test
  void propertiesRejectBlankSecretWithThePropertyName() {
    for (final var blank : List.of("", " \t", "\u2003")) {
      final var props = new Properties();
      props.setProperty("signer.encoding", "base64PrivateKey");
      props.setProperty("signer.secret", blank);
      final var error = assertThrows(IllegalArgumentException.class,
          () -> PrivateKeyEncoding.fromProperties("signer", props));
      assertEquals("Missing required property: signer.secret", error.getMessage());
    }
  }

  @Test
  void fromPropertiesMissingEncoding() {
    final var props = new Properties();
    props.setProperty("secret", BASE58_PRIVATE_KEY);
    assertThrows(IllegalArgumentException.class, () -> PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void fromPropertiesMissingSecret() {
    final var props = new Properties();
    props.setProperty("encoding", "base58PrivateKey");
    assertThrows(IllegalArgumentException.class, () -> PrivateKeyEncoding.fromProperties(props));
  }

  @Test
  void fromPropertiesWrongPubKey() {
    final var props = new Properties();
    props.setProperty("encoding", "base58PrivateKey");
    props.setProperty("secret", BASE58_PRIVATE_KEY);
    props.setProperty("pubKey", "11111111111111111111111111111111");
    assertThrows(IllegalStateException.class, () -> PrivateKeyEncoding.fromProperties(props));
  }

  // --- JSON with wrong pubKey ---

  @Test
  void jsonWithWrongPubKeyThrows() {
    final var json = String.format("""
        {"encoding":"base58PrivateKey","secret":"%s","pubKey":"%s"}""",
        BASE58_PRIVATE_KEY, "11111111111111111111111111111111");
    final var ji = JsonIterator.parse(json.getBytes(StandardCharsets.UTF_8));
    assertThrows(IllegalStateException.class, () -> PrivateKeyEncoding.fromJsonPrivateKey(ji));
  }

  // --- parseSecret tests ---

  /// A private-key secret that decodes to fewer than 32 bytes is refused. Read as a key it would
  /// be padded with zero bytes: `"secret": ""` would load, without an error, as the key of 32
  /// zero bytes, which anyone can compute.
  @Test
  void aPrivateKeySecretShorterThan32BytesIsRefused() {
    final byte[] privateKey = Base64.getDecoder().decode(BASE64_PRIVATE_KEY);
    // the address of the key of 32 zero bytes: declaring it does not let an empty secret in
    final String zeroKeyPubKey = Signer.createFromPrivateKey(new byte[Signer.KEY_LENGTH]).publicKey().toBase58();
    for (final var encoding : List.of(PrivateKeyEncoding.base64PrivateKey, PrivateKeyEncoding.base58PrivateKey)) {
      for (final int length : new int[]{0, 31}) {
        final byte[] cut = Arrays.copyOf(privateKey, length);
        final String secret = encoding == PrivateKeyEncoding.base64PrivateKey
            ? Base64.getEncoder().encodeToString(cut)
            : Base58.encode(cut);
        final var refused = assertThrowsExactly(IllegalArgumentException.class, () -> encoding.parseSecret(secret));
        assertEquals("Private key needs 32 bytes, but only " + length + " are available.", refused.getMessage());
      }
      final String json = """
          {"pubKey":"%s","encoding":"%s","secret":""}""".formatted(zeroKeyPubKey, encoding);
      final var refused = assertThrowsExactly(
          IllegalArgumentException.class, () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)));
      assertEquals("Private key needs 32 bytes, but only 0 are available.", refused.getMessage());
    }
  }

  @Test
  void parseSecretJsonKeyPairArray() {
    verifySigner(PrivateKeyEncoding.jsonKeyPairArray.parseSecret(JSON_ARRAY));
  }

  @Test
  void parseSecretBase64PrivateKey() {
    verifySigner(PrivateKeyEncoding.base64PrivateKey.parseSecret(BASE64_PRIVATE_KEY));
  }

  @Test
  void parseSecretBase64KeyPair() {
    verifySigner(PrivateKeyEncoding.base64KeyPair.parseSecret(BASE64_KEY_PAIR));
  }

  @Test
  void parseSecretBase58PrivateKey() {
    verifySigner(PrivateKeyEncoding.base58PrivateKey.parseSecret(BASE58_PRIVATE_KEY));
  }

  @Test
  void parseSecretBase58KeyPair() {
    verifySigner(PrivateKeyEncoding.base58KeyPair.parseSecret(BASE58_KEY_PAIR));
  }

  /// JSON matches an encoding's name in a list kept by hand, which the compiler does not check.
  @Test
  void jsonKnowsEveryEncoding() {
    for (final var encoding : PrivateKeyEncoding.values()) {
      final var json = "{\"encoding\":\"%s\"}".formatted(encoding);
      final var failure = assertThrowsExactly(IllegalStateException.class,
          () -> PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse(json)), json);
      assertEquals("Must configure 'secret' field", failure.getMessage());
    }
  }

  // --- ML-DSA-44 ---

  /// The seed and address are the reference implementation's, as in sava-core's `MlDsa44Tests`.
  @Test
  void anMlDsa44SeedReadsAsItsSignerFromEverySource() {
    final byte[] seed = Jex.decode("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
    final var address = "ANs5WiVVQwFjf89gEkMyDbSHCfKm2UznpRjMCkhfaRGz";
    final var secret = Base64.getEncoder().encodeToString(seed);

    final var properties = new Properties();
    properties.setProperty("encoding", "base64MlDsa44Seed");
    properties.setProperty("secret", secret);
    properties.setProperty("pubKey", address);

    for (final var signer : List.of(
        PrivateKeyEncoding.base64MlDsa44Seed.parseSecret(secret),
        PrivateKeyEncoding.fromProperties(properties),
        PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse("""
            {"pubKey":"%s","encoding":"base64MlDsa44Seed","secret":"%s"}""".formatted(address, secret))),
        PrivateKeyEncoding.fromJsonPrivateKey(JsonIterator.parse("""
            {"secret":"%s","encoding":"base64MlDsa44Seed"}""".formatted(secret)))
    )) {
      assertEquals(SignatureScheme.ML_DSA_44, signer.scheme());
      assertEquals(address, signer.publicKey().toBase58());
      // fresh randomness in each signature
      final byte[] message = {(byte) 0x82};
      assertFalse(Arrays.equals(signer.sign(message), signer.sign(message)));
    }
  }
}
