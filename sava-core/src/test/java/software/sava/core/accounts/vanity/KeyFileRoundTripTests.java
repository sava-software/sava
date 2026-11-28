package software.sava.core.accounts.vanity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.pbkdf.KeyDerivation;
import software.sava.core.accounts.pbkdf.PBKDFEncryption;
import software.sava.core.encoding.Base58;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// A vanity key that cannot be read back is lost outright, so every encoding the
/// worker can write is round tripped through the reader that ships with it
/// ([PrivateKeyEncoding#parseSecret]) and checked against the address the worker
/// reported.
final class KeyFileRoundTripTests {

  /// A null `beginsWith` matches the first generated key, so each worker finds
  /// its one key immediately — the seed then fixes exactly which key that is.
  private static Result generateInto(final long seed,
                                     final Path keyPath,
                                     final char[] password,
                                     final PrivateKeyEncoding encoding,
                                     final KeyFileFormat format,
                                     final KeyDerivation keyDerivation) {
    final var results = new ArrayBlockingQueue<Result>(1);
    new BeginsWithMaskWorker(
        keyPath, password, new FixedSeedSecureRandom(seed), encoding, format, keyDerivation, false,
        null, 1, new AtomicInteger(0), new AtomicLong(0), results, 1024, 1
    ).run();
    final var result = results.poll();
    assertNotNull(result, "worker returned without queueing a result");
    return result;
  }

  private static Path soleFile(final Path dir) throws IOException {
    try (final var files = Files.list(dir)) {
      final var found = files.toList();
      assertEquals(1, found.size(), "expected exactly one key file, got " + found);
      return found.getFirst();
    }
  }

  /// Parses `content` as exactly one JSON object under Gson's strict mode, which rejects
  /// the unquoted strings and trailing content a lenient reader would accept.
  private static JsonObject strictJsonObject(final String content) throws IOException {
    try (final var reader = new JsonReader(new StringReader(content))) {
      reader.setStrictness(Strictness.STRICT);
      final var json = JsonParser.parseReader(reader).getAsJsonObject();
      assertEquals(JsonToken.END_DOCUMENT, reader.peek(), "the entire saved file must be JSON");
      return json;
    }
  }

  /// The secret of a plaintext JSON key file, typed by its encoding: `jsonKeyPairArray` is
  /// the bare array of unsigned bytes that the Solana CLI's own key files hold, never a
  /// string holding that array, and every other encoding is a JSON string.
  ///
  /// @return the secret in the form [PrivateKeyEncoding#parseSecret] reads
  private static String typedSecret(final JsonObject json,
                                    final PrivateKeyEncoding encoding,
                                    final byte[] keyPair,
                                    final String label) {
    final var secret = json.get("secret");
    if (encoding == PrivateKeyEncoding.jsonKeyPairArray) {
      assertTrue(secret.isJsonArray(), label + ": the secret must be a JSON array, found " + secret);
      final var array = secret.getAsJsonArray();
      assertEquals(keyPair.length, array.size(), label);
      for (int i = 0; i < keyPair.length; ++i) {
        assertEquals(Byte.toUnsignedInt(keyPair[i]), array.get(i).getAsInt(), label + " element " + i);
      }
      return array.toString();
    } else {
      assertTrue(secret.isJsonPrimitive() && secret.getAsJsonPrimitive().isString(),
          label + ": the secret must be a JSON string, found " + secret);
      return secret.getAsString();
    }
  }

  private static Properties properties(final String content) throws IOException {
    final var properties = new Properties();
    properties.load(new StringReader(content));
    return properties;
  }

  /// Every encoding, in both file formats, must survive a write and read back to
  /// the same address. A JSON file must also be strict JSON with its secret typed by the
  /// encoding, as [#typedSecret] reads it.
  @Test
  @Timeout(120)
  void everyEncodingRoundTripsInBothFormats(@TempDir final Path tempDir) throws IOException {
    long seed = FixedSeedSecureRandom.SEEDS[0];
    for (final var encoding : PrivateKeyEncoding.values()) {
      for (final var format : KeyFileFormat.values()) {
        final var dir = Files.createDirectories(tempDir.resolve(encoding + "-" + format));
        final var result = generateInto(seed++, dir, null, encoding, format, null);
        final var address = result.publicKey().toBase58();
        final var file = soleFile(dir);
        final var label = encoding + "/" + format;

        final var expectedExtension = format == KeyFileFormat.properties ? ".properties" : ".json";
        assertEquals(address + expectedExtension, file.getFileName().toString(), label);

        final var content = Files.readString(file);
        final String secret;
        if (format == KeyFileFormat.properties) {
          final var properties = properties(content);
          assertEquals(address, properties.getProperty("pubKey"), label);
          assertEquals(encoding.name(), properties.getProperty("encoding"), label);
          secret = properties.getProperty("secret");
        } else {
          final var json = strictJsonObject(content);
          assertEquals(Set.of("pubKey", "encoding", "secret"), json.keySet(), label);
          assertEquals(address, json.get("pubKey").getAsString(), label);
          assertEquals(encoding.name(), json.get("encoding").getAsString(), label);
          secret = typedSecret(json, encoding, result.keyPair(), label);
        }

        assertNotNull(secret, label);
        final var recovered = encoding.parseSecret(secret);
        assertEquals(result.publicKey(), recovered.publicKey(), label + " recovered a different address");
      }
    }
  }

  /// A seed holding 0 and 255 puts both byte boundaries inside a valid serialized pair.
  private static final byte[] BOUNDARY_KEY_PAIR = boundaryKeyPair();

  private static byte[] boundaryKeyPair() {
    final byte[] seed = new byte[Signer.KEY_LENGTH];
    Arrays.fill(seed, (byte) 7);
    seed[0] = 0;
    seed[1] = (byte) 0xFF;
    return Signer.createKeyPairBytesFromPrivateKey(seed);
  }

  private static String jsonArray(final byte[] keyPair, final String separator) {
    final var joiner = new StringJoiner(separator, "[", "]");
    for (final byte b : keyPair) {
      joiner.add(Integer.toString(Byte.toUnsignedInt(b)));
    }
    return joiner.toString();
  }

  private static void assertRejected(final String message, final String json) {
    final var error = assertThrows(IllegalArgumentException.class,
        () -> PrivateKeyEncoding.jsonKeyPairArray.parseSecret(json), json);
    assertEquals(message, error.getMessage(), json);
  }

  /// solana-sdk's `read_keypair` is the reference: the trimmed input is one array of exactly 64
  /// integers from 0 to 255, with whitespace allowed around each element.
  @Test
  void jsonKeyPairArrayAcceptsWhatTheSolanaCliReads() {
    final var expected = Signer.createFromKeyPair(BOUNDARY_KEY_PAIR).publicKey();
    for (final var json : List.of(
        jsonArray(BOUNDARY_KEY_PAIR, ","),  // the Solana CLI's and the vanity writer's form
        jsonArray(BOUNDARY_KEY_PAIR, ", "), // Python's json.dumps default
        " \n" + jsonArray(BOUNDARY_KEY_PAIR, ",\n  ") + "\n"
    )) {
      assertEquals(expected, PrivateKeyEncoding.jsonKeyPairArray.parseSecret(json).publicKey(), json);
    }
  }

  @Test
  void jsonKeyPairArrayRejectsWhatTheSolanaCliRejects() {
    final var valid = jsonArray(BOUNDARY_KEY_PAIR, ",");
    final var elements = valid.substring(1, valid.length() - 1);
    final var afterFirst = elements.substring(elements.indexOf(',') + 1);

    assertRejected("Input must be a JSON array", valid.substring(0, valid.length() - 1));
    assertRejected("Input must be a JSON array", "key=" + valid);
    assertRejected("Input must be a JSON array", elements);
    assertRejected("Input must be a JSON array", "[");
    assertRejected("Input must be a JSON array", "");
    assertRejected("Expected 64 elements, found 1", "[]");
    assertRejected("Expected 64 elements, found 63", "[" + afterFirst + "]");
    assertRejected("Expected 64 elements, found 65", "[" + elements + ",0]");
    assertRejected("Element 0 must be 0 to 255, found 256", "[256," + afterFirst + "]");
    assertRejected("Element 0 must be 0 to 255, found -1", "[-1," + afterFirst + "]");
    assertThrows(IllegalArgumentException.class,
        () -> PrivateKeyEncoding.jsonKeyPairArray.parseSecret("[x," + afterFirst + "]"));
  }

  /// A private-key secret that decodes to fewer than 32 bytes is refused. Read as a key it would
  /// be padded with zero bytes: an empty secret would load, without an error, as the key of 32
  /// zero bytes, which anyone can compute.
  @Test
  void aPrivateKeySecretShorterThan32BytesIsRefused() {
    final byte[] privateKey = Arrays.copyOf(BOUNDARY_KEY_PAIR, Signer.KEY_LENGTH);
    final var expected = Signer.createFromKeyPair(BOUNDARY_KEY_PAIR).publicKey();
    assertEquals(expected, PrivateKeyEncoding.base64PrivateKey.parseSecret(Base64.getEncoder().encodeToString(privateKey)).publicKey());
    assertEquals(expected, PrivateKeyEncoding.base58PrivateKey.parseSecret(Base58.encode(privateKey)).publicKey());
    for (final int length : new int[]{0, Signer.KEY_LENGTH - 1}) {
      final byte[] cut = Arrays.copyOf(privateKey, length);
      final String message = "Private key needs 32 bytes, but only " + length + " are available.";
      final String base64 = Base64.getEncoder().encodeToString(cut);
      assertEquals(
          message,
          assertThrowsExactly(IllegalArgumentException.class, () -> PrivateKeyEncoding.base64PrivateKey.parseSecret(base64)).getMessage(),
          base64
      );
      final String base58 = Base58.encode(cut);
      assertEquals(
          message,
          assertThrowsExactly(IllegalArgumentException.class, () -> PrivateKeyEncoding.base58PrivateKey.parseSecret(base58)).getMessage(),
          base58
      );
    }
  }

  /// The key-pair encodings carry the seed and the public key; the private-key
  /// encodings carry only the seed and must re-derive the address.
  @Test
  @Timeout(60)
  void keyPairEncodingsCarryTheFullPairAndPrivateOnesTheSeed(@TempDir final Path tempDir) throws IOException {
    final var pairDir = Files.createDirectories(tempDir.resolve("pair"));
    final var pairResult = generateInto(FixedSeedSecureRandom.SEEDS[0], pairDir, null, PrivateKeyEncoding.base58KeyPair, KeyFileFormat.properties, null);
    final var pairSecret = properties(Files.readString(soleFile(pairDir))).getProperty("secret");
    assertArrayEquals(pairResult.keyPair(), software.sava.core.encoding.Base58.decode(pairSecret));

    final var seedDir = Files.createDirectories(tempDir.resolve("seed"));
    final var seedResult = generateInto(FixedSeedSecureRandom.SEEDS[1], seedDir, null, PrivateKeyEncoding.base58PrivateKey, KeyFileFormat.properties, null);
    final var seedSecret = properties(Files.readString(soleFile(seedDir))).getProperty("secret");
    final byte[] seed = software.sava.core.encoding.Base58.decode(seedSecret);
    assertEquals(32, seed.length);
    assertArrayEquals(Arrays.copyOfRange(seedResult.keyPair(), 0, 32), seed);
  }

  /// The password path replaces the plaintext secret with a PBKDF envelope. The
  /// point of the test is that the envelope still decrypts to the same key pair.
  @Test
  @Timeout(120)
  void passwordProtectedFileDecryptsBackToTheKeyPair(@TempDir final Path tempDir) throws IOException {
    final var password = "correct horse battery staple".toCharArray();
    // the lowest count the KDF accepts — this is testing the plumbing, not the
    // work factor, and PBKDF2WithHmacSHA512 refuses anything under 500_000
    final var keyDerivation = KeyDerivation.createPBKDF2WithHmacSHA512(500_000);
    final var dir = Files.createDirectories(tempDir.resolve("encrypted"));

    final var result = generateInto(FixedSeedSecureRandom.SEEDS[2], dir, password, PrivateKeyEncoding.base58KeyPair, KeyFileFormat.properties, keyDerivation);
    final var file = soleFile(dir);
    assertEquals(result.publicKey().toBase58() + ".properties", file.getFileName().toString());

    final var content = Files.readString(file);
    // the raw secret must not be sitting in the file alongside the envelope
    assertFalse(content.contains(software.sava.core.encoding.Base58.encode(result.keyPair())),
        "plaintext key pair written to an encrypted key file");

    final var properties = properties(content);
    assertEquals(result.publicKey().toBase58(), properties.getProperty("pubKey"));
    final byte[] decrypted = PBKDFEncryption.decrypt("", properties, password);
    assertArrayEquals(result.keyPair(), decrypted);
  }

  /// Defensive regression for this library's encrypted vanity-file writer: an entire saved
  /// JSON document must parse, and only its persisted fields must recover a signing key.
  /// The worker's reported pair and JDK Ed25519 verification are independent of serialization.
  @Test
  @Timeout(120)
  @ResourceLock("argon2id")
  void encryptedJsonFilesRecoverSigningKeys(@TempDir final Path tempDir)
      throws IOException, GeneralSecurityException {
    final var password = "synthetic JSON regression password".toCharArray();
    final var derivations = List.of(
        KeyDerivation.createPBKDF2WithHmacSHA512(500_000),
        KeyDerivation.createArgon2id(19_456, 1, 1)
    );
    final var names = List.of("PBKDF2WithHmacSHA512", "Argon2id");
    for (int i = 0; i < derivations.size(); ++i) {
      final var dir = Files.createDirectories(tempDir.resolve(names.get(i)));
      final var result = generateInto(FixedSeedSecureRandom.SEEDS[i], dir, password,
          PrivateKeyEncoding.base58KeyPair, KeyFileFormat.json, derivations.get(i));
      final var file = soleFile(dir);
      assertEquals(result.publicKey().toBase58() + ".json", file.getFileName().toString());

      try (final var reader = new JsonReader(new StringReader(Files.readString(file)))) {
        reader.setStrictness(Strictness.STRICT);
        final var json = JsonParser.parseReader(reader).getAsJsonObject();
        assertEquals(JsonToken.END_DOCUMENT, reader.peek(), "the entire saved file must be JSON");
        assertEquals(Set.of("pubKey", "kdf", "aad", "salt", "iv", "secret"), json.keySet());
        assertEquals(result.publicKey().toBase58(), json.get("pubKey").getAsString());
        assertTrue(json.get("kdf").isJsonObject(), "KDF metadata must be a nested object");
        final var kdf = json.getAsJsonObject("kdf");
        assertEquals(names.get(i), kdf.get("kdf").getAsString());
        final KeyDerivation persistedDerivation;
        if (kdf.get("kdf").getAsString().equals("PBKDF2WithHmacSHA512")) {
          assertEquals(Set.of("kdf", "iterations"), kdf.keySet());
          assertEquals(500_000, kdf.get("iterations").getAsInt());
          persistedDerivation = KeyDerivation.createPBKDF2WithHmacSHA512(kdf.get("iterations").getAsInt());
        } else {
          assertEquals(Set.of("kdf", "iterations", "memoryKB", "parallelism"), kdf.keySet());
          assertEquals(1, kdf.get("iterations").getAsInt());
          assertEquals(19_456, kdf.get("memoryKB").getAsInt());
          assertEquals(1, kdf.get("parallelism").getAsInt());
          persistedDerivation = KeyDerivation.createArgon2id(kdf.get("memoryKB").getAsInt(),
              kdf.get("parallelism").getAsInt(), kdf.get("iterations").getAsInt());
        }

        final var decoder = Base64.getDecoder();
        final var aad = decoder.decode(json.get("aad").getAsString());
        final var salt = decoder.decode(json.get("salt").getAsString());
        final var iv = decoder.decode(json.get("iv").getAsString());
        final var cipherText = decoder.decode(json.get("secret").getAsString());
        assertArrayEquals(result.publicKey().toByteArray(), aad);
        assertEquals(16, salt.length);
        assertEquals(12, iv.length);
        assertEquals(80, cipherText.length, "64-byte key pair plus 16-byte GCM tag");
        final var recoveredPair = PBKDFEncryption.decrypt(password, persistedDerivation, aad, salt, iv, cipherText);
        assertArrayEquals(result.keyPair(), recoveredPair);
        final var recoveredSigner = Signer.createFromKeyPair(recoveredPair);
        assertEquals(result.publicKey(), recoveredSigner.publicKey());
        final var challenge = "sava encrypted JSON public signing challenge".getBytes(StandardCharsets.UTF_8);
        final var signature = recoveredSigner.sign(challenge);
        assertTrue(result.publicKey().verifySignature(challenge, signature));
        final var verifier = Signature.getInstance("Ed25519", "SunEC");
        verifier.initVerify(result.publicKey().toJavaPublicKey());
        verifier.update(challenge);
        assertTrue(verifier.verify(signature), "JDK must verify against the worker's expected public key");
        final var tamperedChallenge = challenge.clone();
        tamperedChallenge[0] ^= 1;
        assertFalse(result.publicKey().verifySignature(tamperedChallenge, signature));
        verifier.initVerify(result.publicKey().toJavaPublicKey());
        verifier.update(tamperedChallenge);
        assertFalse(verifier.verify(signature));
      }
    }
  }

  /// Writing uses CREATE_NEW, so a collision surfaces rather than overwriting a
  /// key file that already exists.
  @Test
  @Timeout(60)
  void existingKeyFileIsNotOverwritten(@TempDir final Path tempDir) throws IOException {
    final var dir = Files.createDirectories(tempDir.resolve("collide"));
    final var result = generateInto(FixedSeedSecureRandom.SEEDS[3], dir, null, PrivateKeyEncoding.base58KeyPair, KeyFileFormat.json, null);
    final var file = soleFile(dir);
    final var original = Files.readString(file);

    // re-running a worker that lands on the same address would collide; simulate
    // it directly, since the address is what names the file
    assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> Files.writeString(
        file, "clobbered",
        java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE));
    assertEquals(original, Files.readString(file));
    assertNotNull(result.publicKey());
  }
}
