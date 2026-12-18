package software.sava.core.tx;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.crypto.Hash;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.core.accounts.meta.AccountMeta.*;

/// [MessageBuilder] against bytes no Sava code produced: v1 messages that authorities signed and
/// the Ed25519 Programmatic Signer verified on devnet
/// (`tx/programmatic-signer-devnet-messages.tsv`, whose header says how they were captured), and
/// the execution message of that program's CLI golden, whose printed next nonce is a SHA-256 over
/// the message (solana-program/programmatic-signer at aabffedc,
/// `clients/cli/tests/goldens/transaction-approval.txt`).
///
/// The builder orders accounts inside a role as it pleases, so a signed message is rewritten byte
/// for byte through the writer the builder ends in, over the message's own account order, and
/// rebuilt through the builder for its accounts, roles and instructions.
final class MessageBuilderTests {

  private static final String DEVNET_MESSAGES = "/tx/programmatic-signer-devnet-messages.tsv";
  private static final int DEVNET_MESSAGE_COUNT = 35;
  private static final int LIFETIME_OFFSET = 8;

  private static final PublicKey PROGRAMMATIC_SIGNER = PublicKey.fromBase58Encoded("Ed255nx6SsXdu34c2k3tJV8qcitpg2CHbW1bmPNLpsDm");
  private static final PublicKey SYSTEM_PROGRAM = PublicKey.fromBase58Encoded("11111111111111111111111111111111");

  private static PublicKey key(final int fill) {
    final byte[] bytes = new byte[PublicKey.PUBLIC_KEY_LENGTH];
    Arrays.fill(bytes, (byte) fill);
    return PublicKey.createPubKey(bytes);
  }

  private static PublicKey key(final int fill, final int last) {
    final byte[] bytes = new byte[PublicKey.PUBLIC_KEY_LENGTH];
    Arrays.fill(bytes, (byte) fill);
    bytes[PublicKey.PUBLIC_KEY_LENGTH - 1] = (byte) last;
    return PublicKey.createPubKey(bytes);
  }

  record SignedMessage(String transaction, byte[] message, List<Signature> signatures) {
  }

  record Signature(int accountIndex, byte[] signature) {
  }

  static List<SignedMessage> devnetMessages() {
    final var messages = new ArrayList<SignedMessage>();
    final List<String> lines;
    try (final var input = MessageBuilderTests.class.getResourceAsStream(DEVNET_MESSAGES)) {
      assertNotNull(input, DEVNET_MESSAGES);
      lines = new String(input.readAllBytes(), UTF_8).lines().toList();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    for (final var line : lines) {
      if (line.startsWith("#")) {
        continue;
      }
      final var columns = line.split("\t");
      assertEquals(3, columns.length, line);
      final var signatures = Arrays.stream(columns[2].split(",")).map(entry -> {
        final int colon = entry.indexOf(':');
        return new Signature(Integer.parseInt(entry.substring(0, colon)), Base64.getDecoder().decode(entry.substring(colon + 1)));
      }).toList();
      messages.add(new SignedMessage(columns[0], Base64.getDecoder().decode(columns[1]), signatures));
    }
    return messages;
  }

  private static TxBuilderImpl writer(final byte[] lifetimeSpecifier, final Instruction... instructions) {
    final var writer = new TxBuilderImpl(false, 0, 0);
    writer.lifetimeSpecifier(lifetimeSpecifier);
    writer.addInstructions(instructions);
    return writer;
  }

  @Test
  void everyMessageAnAuthoritySignedIsRewrittenOverItsOwnAccountOrder() {
    final var messages = devnetMessages();
    assertEquals(DEVNET_MESSAGE_COUNT, messages.size());
    for (final var signed : messages) {
      final var skeleton = TransactionSkeleton.deserializeSkeleton(signed.message());
      final var accounts = skeleton.parseAccounts();
      final var written = writer(skeleton.blockHash(), skeleton.parseInstructions(accounts)).serializeMessage(accounts);
      assertArrayEquals(signed.message(), written, signed.transaction());
      assertFalse(signed.signatures().isEmpty(), signed.transaction());
      for (final var signature : signed.signatures()) {
        assertTrue(
            accounts[signature.accountIndex()].publicKey().verifySignature(written, signature.signature()),
            signed.transaction()
        );
      }
    }
  }

  private record Role(boolean signer, boolean write) {
  }

  private static Map<PublicKey, Role> roles(final AccountMeta[] accounts) {
    final var roles = HashMap.<PublicKey, Role>newHashMap(accounts.length);
    for (final var account : accounts) {
      assertNull(roles.put(account.publicKey(), new Role(account.signer(), account.write())));
    }
    return roles;
  }

  private record Named(PublicKey program, List<PublicKey> accounts, String data) {
  }

  private static List<Named> named(final Instruction[] instructions) {
    return Arrays.stream(instructions).map(instruction -> new Named(
        instruction.programId().publicKey(),
        instruction.accounts().stream().map(AccountMeta::publicKey).toList(),
        Base64.getEncoder().encodeToString(instruction.copyData())
    )).toList();
  }

  /// The builder is given what a caller has: the instructions, the first signer, and each account
  /// no instruction names. A caller's instructions do not flag a fee payer as parsing flags account
  /// 0, so that account is read as a writable signer and only the first signer puts it first.
  @Test
  void everyMessageAnAuthoritySignedIsRebuiltWithItsAccountsRolesAndInstructions() {
    int withUnnamedAccounts = 0;
    int withSeveralWritableSigners = 0;
    for (final var signed : devnetMessages()) {
      final var skeleton = TransactionSkeleton.deserializeSkeleton(signed.message());
      final var accounts = skeleton.parseAccounts();
      final var unflagged = accounts.clone();
      unflagged[0] = createWritableSigner(accounts[0].publicKey());
      final var instructions = skeleton.parseInstructions(unflagged);
      if (Arrays.stream(accounts).filter(account -> account.signer() && account.write()).count() > 1) {
        ++withSeveralWritableSigners;
      }
      final var namedAccounts = new HashSet<PublicKey>();
      for (final var instruction : instructions) {
        namedAccounts.add(instruction.programId().publicKey());
        for (final var account : instruction.accounts()) {
          namedAccounts.add(account.publicKey());
        }
      }
      final var builder = MessageBuilder.createBuilder()
          .firstSigner(accounts[0].publicKey())
          .lifetimeSpecifier(skeleton.blockHash())
          .addInstructions(Arrays.asList(instructions));
      boolean unnamed = false;
      for (final var account : accounts) {
        if (!namedAccounts.contains(account.publicKey())) {
          unnamed = true;
          builder.addAccount(createMeta(account.publicKey(), account.write(), account.signer()));
        }
      }
      if (unnamed) {
        ++withUnnamedAccounts;
      }
      final byte[] built = builder.serializeMessage();

      // Version, header, configuration mask, lifetime and both counts.
      assertArrayEquals(Arrays.copyOf(signed.message(), 42), Arrays.copyOf(built, 42), signed.transaction());
      assertEquals(signed.message().length, built.length, signed.transaction());
      final var rebuilt = TransactionSkeleton.deserializeSkeleton(built);
      final var rebuiltAccounts = rebuilt.parseAccounts();
      assertEquals(accounts[0].publicKey(), rebuiltAccounts[0].publicKey(), signed.transaction());
      assertEquals(roles(accounts), roles(rebuiltAccounts), signed.transaction());
      assertEquals(named(instructions), named(rebuilt.parseInstructions(rebuiltAccounts)), signed.transaction());
    }
    assertEquals(DEVNET_MESSAGE_COUNT - 1, withUnnamedAccounts);
    assertEquals(6, withSeveralWritableSigners);
  }

  private static Instruction consumeNonce(final PublicKey authority, final PublicKey nonceAccount) {
    return Instruction.createInstruction(
        PROGRAMMATIC_SIGNER,
        List.of(createReadOnlySigner(authority), createWrite(nonceAccount)),
        new byte[]{4}
    );
  }

  private static Instruction transfer(final PublicKey source, final PublicKey destination, final long lamports) {
    final byte[] data = new byte[12];
    data[0] = 2;
    for (int i = 0; i < Long.BYTES; ++i) {
      data[4 + i] = (byte) (lamports >>> (i << 3));
    }
    return Instruction.createInstruction(
        SYSTEM_PROGRAM,
        List.of(createWritableSigner(source), createWrite(destination)),
        data
    );
  }

  private static final String COLD_TRANSFER = "4Dj8HaMJ1KWvXDPkri7cUBB9";
  private static final PublicKey COLD_KEY = PublicKey.fromBase58Encoded("CoLdbXsasikBa1rB1ynf4GcGzuH2521vPGiwxnr2Z6D5");
  private static final PublicKey COLD_KEY_SIGNER = PublicKey.fromBase58Encoded("9ZFa5G57tEe3hAgbvtpS43gJqqn1xm56uWNgVK1PY8SW");
  private static final PublicKey COLD_NONCE_ACCOUNT = PublicKey.fromBase58Encoded("FG79JH8GsqJWk553WaKxBEajDeuoPdKx2cRxaykV1jJ5");
  private static final PublicKey COLD_DESTINATION = PublicKey.fromBase58Encoded("Hot1SAVKAXxtRRJ5reXFiZSh7iVo5y9CRmYgCgrQZqbP");
  private static final PublicKey COLD_NONCE = PublicKey.fromBase58Encoded("4Vxjr9iJqFPZWeaYJEkh1vndsr4wQJVFEEQ2A3MTwyYp");

  private static SignedMessage coldTransfer() {
    return devnetMessages().stream()
        .filter(message -> message.transaction().startsWith(COLD_TRANSFER))
        .findFirst().orElseThrow();
  }

  /// The message devnet transaction
  /// 4Dj8HaMJ1KWvXDPkri7cUBB9BnQ6yJExVXxQdMgjnHgM74bNjbQZH42CWdfQr2e1djJzqqEVDuAkYaptiBhLvY1x
  /// executed. The cold key signs it, and none of its instructions names the key.
  @Test
  void aTableWrittenByHandGivesTheBytesTheColdKeySigned() {
    final var signed = coldTransfer();
    final var written = writer(
        COLD_NONCE.toByteArray(),
        consumeNonce(COLD_KEY_SIGNER, COLD_NONCE_ACCOUNT),
        transfer(COLD_KEY_SIGNER, COLD_DESTINATION, 1_000_000_000L)
    ).serializeMessage(new AccountMeta[]{
        createWritableSigner(COLD_KEY_SIGNER),
        createReadOnlySigner(COLD_KEY),
        createWrite(COLD_NONCE_ACCOUNT),
        createWrite(COLD_DESTINATION),
        createRead(PROGRAMMATIC_SIGNER),
        createRead(SYSTEM_PROGRAM)
    });

    assertArrayEquals(signed.message(), written);
    assertEquals(259, written.length);
    assertTrue(COLD_KEY.verifySignature(written, signed.signatures().getFirst().signature()));
  }

  /// The source comes first without an explicit first signer because it is the only writable signer.
  @Test
  void aColdTransferIsBuiltFromItsInstructionsAndTheKeyThatSigns() {
    final byte[] built = MessageBuilder.createBuilder()
        .lifetimeSpecifier(COLD_NONCE.toByteArray())
        .addInstruction(consumeNonce(COLD_KEY_SIGNER, COLD_NONCE_ACCOUNT))
        .addInstruction(transfer(COLD_KEY_SIGNER, COLD_DESTINATION, 1_000_000_000L))
        .addAccount(createReadOnlySigner(COLD_KEY))
        .serializeMessage();

    final var signed = TransactionSkeleton.deserializeSkeleton(coldTransfer().message());
    final var signedAccounts = signed.parseAccounts();
    assertArrayEquals(Arrays.copyOf(coldTransfer().message(), 42), Arrays.copyOf(built, 42));
    assertEquals(259, built.length);
    final var rebuilt = TransactionSkeleton.deserializeSkeleton(built);
    final var accounts = rebuilt.parseAccounts();
    assertEquals(COLD_KEY_SIGNER, accounts[0].publicKey());
    assertEquals(COLD_KEY, accounts[1].publicKey());
    assertEquals(roles(signedAccounts), roles(accounts));
    assertEquals(named(signed.parseInstructions(signedAccounts)), named(rebuilt.parseInstructions(accounts)));
  }

  @Test
  void upstreamsGoldenMessageHashesToTheNextNonceItPrints() {
    final var programmaticSigner = PublicKey.fromBase58Encoded("5xD3ZyZHZSBDgSCtTjsmbTucZ858V9pd7vSQeDvKwPpN");
    final var nonceAccount = PublicKey.fromBase58Encoded("8qbHbw2BbbTHBW1sbeqakYXVKRQM8Ne7pLK7m6CVfeR");
    final var destination = PublicKey.fromBase58Encoded("CktRuQ2mttgRGkXJtyksdKHjUdc2C4TgDzyB98oEzy8");
    final byte[] expectedNonce = PublicKey.fromBase58Encoded("YMN9Qj5jPNp7j14VPcML1B6xGgcPWVZUGLFU3Mnyfaf").toByteArray();

    final var written = writer(
        expectedNonce,
        consumeNonce(programmaticSigner, nonceAccount),
        transfer(programmaticSigner, destination, 1)
    ).serializeMessage(new AccountMeta[]{
        createWritableSigner(programmaticSigner),
        createReadOnlySigner(PublicKey.fromBase58Encoded("AKnL4NNf3DGWZJS6cPknBuEGnVsV4A4m5tgebLHaRSZ9")),
        createWrite(nonceAccount),
        createWrite(destination),
        createRead(PROGRAMMATIC_SIGNER),
        createRead(SYSTEM_PROGRAM)
    });

    final byte[] tag = "spl-programmatic-signer::nonce::execute::v1".getBytes(US_ASCII);
    final byte[] preimage = new byte[tag.length + 4 * 32];
    System.arraycopy(tag, 0, preimage, 0, tag.length);
    PROGRAMMATIC_SIGNER.write(preimage, tag.length);
    nonceAccount.write(preimage, tag.length + 32);
    System.arraycopy(expectedNonce, 0, preimage, tag.length + 64, 32);
    System.arraycopy(Hash.sha256(written), 0, preimage, tag.length + 96, 32);
    assertEquals(
        "6h29nt6EtTM6LyAz6M5FjV9XPs78zk1jKzp8ddRyTD5h",
        PublicKey.createPubKey(Hash.sha256(preimage)).toBase58()
    );
  }

  private static final PublicKey PAYER = key(1);
  private static final PublicKey OTHER = key(2);
  private static final PublicKey PROGRAM = key(9);

  private static Instruction instruction(final AccountMeta... accounts) {
    return Instruction.createInstruction(PROGRAM, List.of(accounts), new byte[]{7});
  }

  @Test
  void theFirstSignerLeadsAsAWritableSigner() {
    final byte[] message = MessageBuilder.createBuilder()
        .firstSigner(OTHER)
        .addInstruction(instruction(createWritableSigner(PAYER), createRead(OTHER)))
        .serializeMessage();
    assertArrayEquals(new byte[]{2, 0, 1}, Arrays.copyOfRange(message, 1, 4));
    final var accounts = TransactionSkeleton.deserializeSkeleton(message).parseAccounts();
    assertEquals(OTHER, accounts[0].publicKey());
    assertEquals(PAYER, accounts[1].publicKey());
    assertEquals(PROGRAM, accounts[2].publicKey());

    final byte[] unnamed = MessageBuilder.createBuilder()
        .firstSigner(OTHER)
        .firstSigner(null)
        .addInstruction(instruction(createWritableSigner(PAYER), createRead(OTHER)))
        .serializeMessage();
    assertArrayEquals(new byte[]{1, 0, 2}, Arrays.copyOfRange(unnamed, 1, 4));
    assertEquals(PAYER, TransactionSkeleton.deserializeSkeleton(unnamed).parseAccounts()[0].publicKey());

    final byte[] added = MessageBuilder.createBuilder()
        .addInstruction(instruction(createReadOnlySigner(PAYER)))
        .addAccount(createWritableSigner(OTHER))
        .serializeMessage();
    assertArrayEquals(new byte[]{2, 1, 1}, Arrays.copyOfRange(added, 1, 4));
    assertEquals(OTHER, TransactionSkeleton.deserializeSkeleton(added).parseAccounts()[0].publicKey());
  }

  /// Instructions parsed from a transaction flag its fee payer, so a message or transaction built
  /// from two of them under a third key holds three flagged accounts. The key the builder was
  /// given leads and the others stay writable signers. Each key takes each part: the account map
  /// yields the three in an order of its own, so the given key is found first, second and third.
  @Test
  void theKeyABuilderIsGivenLeadsTheFeePayersOfParsedTransactions() {
    final var destination = key(3);
    final var keys = new PublicKey[]{PAYER, OTHER, key(5)};
    for (int round = 0; round < keys.length; ++round) {
      final var given = keys[round];
      final var paid = new PublicKey[]{keys[(round + 1) % keys.length], keys[(round + 2) % keys.length]};
      final var sources = new TransactionSkeleton[paid.length];
      final var parsedAccounts = new AccountMeta[paid.length];
      final var parsed = new ArrayList<Instruction>();
      for (int i = 0; i < paid.length; ++i) {
        sources[i] = TransactionSkeleton.deserializeSkeleton(TxBuilder.createBuilder()
            .feePayer(paid[i])
            .addInstruction(instruction(createWritableSigner(paid[i]), createWrite(destination)))
            .createTransaction()
            .serialized()
        );
        final var accounts = sources[i].parseAccounts();
        assertTrue(accounts[0].feePayer());
        parsedAccounts[i] = accounts[0];
        parsed.addAll(Arrays.asList(sources[i].parseInstructions(accounts)));
      }
      final var instructions = parsed.toArray(Instruction[]::new);
      final var expected = Map.of(
          given, new Role(true, true),
          paid[0], new Role(true, true),
          paid[1], new Role(true, true),
          destination, new Role(false, true),
          PROGRAM, new Role(false, false)
      );

      final var message = TransactionSkeleton.deserializeSkeleton(MessageBuilder.createBuilder()
          .firstSigner(given)
          .addInstructions(parsed)
          .serializeMessage()
      );
      final var messageAccounts = message.parseAccounts();
      assertEquals(given, messageAccounts[0].publicKey());
      assertEquals(expected, roles(messageAccounts));
      assertEquals(named(instructions), named(message.parseInstructions(messageAccounts)));

      final var added = TransactionSkeleton.deserializeSkeleton(MessageBuilder.createBuilder()
          .firstSigner(given)
          .addInstruction(instruction(createWrite(destination)))
          .addAccount(parsedAccounts[0])
          .addAccount(parsedAccounts[1])
          .serializeMessage()
      ).parseAccounts();
      assertEquals(given, added[0].publicKey());
      assertEquals(expected, roles(added));

      final var transaction = sources[0].prototypeTransaction()
          .addInstructions(sources[1].parseInstructions(sources[1].parseAccounts()))
          .feePayer(given)
          .createTransaction();
      assertEquals(given, transaction.feePayer().publicKey());
      final var built = TransactionSkeleton.deserializeSkeleton(transaction.serialized());
      final var builtAccounts = built.parseAccounts();
      assertEquals(given, builtAccounts[0].publicKey());
      assertEquals(expected, roles(builtAccounts));
      assertEquals(named(instructions), named(built.parseInstructions(builtAccounts)));

      // A derived transaction is built again from the same instructions.
      final var derived = transaction.appendIx(instruction(createRead(destination)));
      assertEquals(given, derived.feePayer().publicKey());
      final var rebuilt = TransactionSkeleton.deserializeSkeleton(derived.serialized()).parseAccounts();
      assertEquals(given, rebuilt[0].publicKey());
      assertEquals(expected, roles(rebuilt));
    }
  }

  @Test
  void anAddedAccountIsListedWithItsRolesAndThoseTheInstructionsGiveIt() {
    final var unnamedSigner = key(3);
    final var unnamed = key(4);
    final byte[] message = MessageBuilder.createBuilder()
        .addInstruction(instruction(createWritableSigner(PAYER), createWrite(OTHER)))
        .addAccount(createReadOnlySigner(OTHER))
        .addAccount(createReadOnlySigner(unnamedSigner))
        .addAccount(createRead(unnamed))
        .serializeMessage();
    assertArrayEquals(new byte[]{3, 1, 2}, Arrays.copyOfRange(message, 1, 4));
    assertEquals(Map.of(
            PAYER, new Role(true, true),
            OTHER, new Role(true, true),
            unnamedSigner, new Role(true, false),
            unnamed, new Role(false, false),
            PROGRAM, new Role(false, false)
        ), roles(TransactionSkeleton.deserializeSkeleton(message).parseAccounts())
    );
  }

  @Test
  void aMessageHasNoConfigValuesAndNoSignatureBlock() {
    final byte[] message = MessageBuilder.createBuilder()
        .addInstruction(instruction(createWritableSigner(PAYER)))
        .serializeMessage();
    assertArrayEquals(new byte[4], Arrays.copyOfRange(message, 4, 8));
    // Two addresses, one instruction header, one account index and one byte of data.
    assertEquals(42 + 2 * 32 + 4 + 1 + 1, message.length);
  }

  @Test
  void theLifetimeFieldIsTheCallersArrayAndZeroWhenUnset() {
    final var builder = MessageBuilder.createBuilder().addInstruction(instruction(createWritableSigner(PAYER)));
    assertArrayEquals(new byte[32], Arrays.copyOfRange(builder.serializeMessage(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32));

    final byte[] lifetime = new byte[32];
    Arrays.fill(lifetime, (byte) 5);
    builder.lifetimeSpecifier(lifetime);
    assertArrayEquals(lifetime, Arrays.copyOfRange(builder.serializeMessage(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32));
    lifetime[31] = 6;
    assertArrayEquals(lifetime, Arrays.copyOfRange(builder.serializeMessage(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32));

    assertThrows(IllegalArgumentException.class, () -> builder.lifetimeSpecifier(new byte[31]));
    assertThrows(IllegalArgumentException.class, () -> builder.lifetimeSpecifier(new byte[33]));
  }

  /// [TxBuilder#lifetimeSpecifier(byte\[\])], which the message builder sets through.
  @Test
  void aTransactionBuilderKeepsTheLifetimeAsSetAndWritesItToItsTransactions() {
    final var builder = TxBuilder.createBuilder()
        .feePayer(PAYER)
        .addInstruction(instruction(createWritableSigner(PAYER)));
    assertNull(builder.lifetimeSpecifier());
    assertArrayEquals(
        new byte[32],
        Arrays.copyOfRange(builder.createTransaction().serialized(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32)
    );

    final byte[] lifetime = new byte[32];
    Arrays.fill(lifetime, (byte) 5);
    assertSame(builder, builder.lifetimeSpecifier(lifetime));
    assertSame(lifetime, builder.lifetimeSpecifier());
    final var transaction = builder.createTransaction();
    assertArrayEquals(lifetime, Arrays.copyOfRange(transaction.serialized(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32));
    transaction.setRecentBlockHash(key(7).toByteArray());
    assertArrayEquals(
        key(7).toByteArray(),
        Arrays.copyOfRange(transaction.serialized(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32)
    );

    assertThrows(IllegalArgumentException.class, () -> builder.lifetimeSpecifier(new byte[31]));
    assertThrows(IllegalArgumentException.class, () -> builder.lifetimeSpecifier(new byte[33]));
    builder.lifetimeSpecifier(null);
    assertNull(builder.lifetimeSpecifier());
    assertArrayEquals(
        new byte[32],
        Arrays.copyOfRange(builder.createTransaction().serialized(), LIFETIME_OFFSET, LIFETIME_OFFSET + 32)
    );
  }

  /// A transaction is limited to 64 instructions, 64 accounts, 12 signatures and 4096 bytes.
  @Test
  void noLimitOfATransactionIsApplied() {
    final var signers = new AccountMeta[13];
    for (int i = 0; i < signers.length; ++i) {
      signers[i] = createWritableSigner(key(20 + i));
    }
    final var builder = MessageBuilder.createBuilder()
        .addInstruction(Instruction.createInstruction(PROGRAM, List.of(signers), new byte[2_000]));
    for (int i = 0; i < 64; ++i) {
      builder.addInstruction(instruction(signers));
    }
    for (int i = 0; i < 51; ++i) {
      builder.addAccount(createRead(key(60 + i)));
    }
    final byte[] message = builder.serializeMessage();
    assertEquals(13, message[1]);
    assertEquals(65, message[40]);
    assertEquals(65, message[41]);
    assertTrue(message.length > 4096);
  }

  @Test
  void aCountOrLengthBeyondItsWireFieldIsRefused() {
    final var instruction = instruction(createWritableSigner(PAYER));

    final var instructions = MessageBuilder.createBuilder();
    for (int i = 0; i < 255; ++i) {
      instructions.addInstruction(instruction);
    }
    assertEquals(255, instructions.serializeMessage()[40] & 0xFF);
    instructions.addInstruction(instruction);
    assertThrows(IllegalStateException.class, instructions::serializeMessage);

    final var accounts = MessageBuilder.createBuilder().addInstruction(instruction);
    for (int i = 0; i < 253; ++i) {
      accounts.addAccount(createRead(key(2, i)));
    }
    assertEquals(255, accounts.serializeMessage()[41] & 0xFF);
    accounts.addAccount(createRead(key(2, 253)));
    assertThrows(IllegalStateException.class, accounts::serializeMessage);

    final var repeated = new AccountMeta[256];
    Arrays.fill(repeated, createWritableSigner(PAYER));
    final byte[] most = MessageBuilder.createBuilder().addInstruction(instruction(Arrays.copyOf(repeated, 255))).serializeMessage();
    assertEquals(255, most[42 + 2 * 32 + 1] & 0xFF);
    final var tooMany = MessageBuilder.createBuilder().addInstruction(instruction(repeated));
    assertThrows(IllegalStateException.class, tooMany::serializeMessage);

    final var payer = List.of(createWritableSigner(PAYER));
    final byte[] longest = MessageBuilder.createBuilder()
        .addInstruction(Instruction.createInstruction(PROGRAM, payer, new byte[0xFFFF]))
        .serializeMessage();
    assertEquals(42 + 2 * 32 + 4 + 1 + 0xFFFF, longest.length);
    final var tooLong = MessageBuilder.createBuilder()
        .addInstruction(Instruction.createInstruction(PROGRAM, payer, new byte[0x1_0000]));
    assertThrows(IllegalStateException.class, tooLong::serializeMessage);
  }

  @Test
  void aProgramMayNotBeTheFirstAccount() {
    final var builder = MessageBuilder.createBuilder()
        .firstSigner(PROGRAM)
        .addInstruction(instruction(createWritableSigner(PAYER)));
    assertThrows(IllegalStateException.class, builder::serializeMessage);
  }

  @Test
  void aMessageNeedsAWritableSigner() {
    final var readOnlySigner = MessageBuilder.createBuilder()
        .addInstruction(instruction(createWrite(OTHER), createReadOnlySigner(PAYER)));
    assertThrows(IllegalStateException.class, readOnlySigner::serializeMessage);
    final var noSigner = MessageBuilder.createBuilder().addInstruction(instruction(createWrite(OTHER)));
    assertThrows(IllegalStateException.class, noSigner::serializeMessage);

    final byte[] named = readOnlySigner.firstSigner(PAYER).serializeMessage();
    assertArrayEquals(new byte[]{1, 0, 1}, Arrays.copyOfRange(named, 1, 4));
    final byte[] besideAReadOnlySigner = MessageBuilder.createBuilder()
        .addInstruction(instruction(createWritableSigner(PAYER), createReadOnlySigner(OTHER)))
        .serializeMessage();
    assertArrayEquals(new byte[]{2, 1, 1}, Arrays.copyOfRange(besideAReadOnlySigner, 1, 4));
  }

  @Test
  void instructionsAreRequired() {
    assertThrows(IllegalStateException.class, () -> MessageBuilder.createBuilder().serializeMessage());
    final var empty = MessageBuilder.createBuilder().addInstructions(List.of());
    assertThrows(IllegalArgumentException.class, empty::serializeMessage);
  }

  /// Several accounts share each unsigned role, so the order inside a role is compared too.
  @Test
  void aTransactionOfTheSameInstructionsCarriesTheSameMessage() {
    final var instruction = instruction(
        createWritableSigner(PAYER), createReadOnlySigner(key(4)),
        createWrite(OTHER), createWrite(key(10)), createWrite(key(11)), createWrite(key(12)), createWrite(key(13)),
        createRead(key(20)), createRead(key(21)), createRead(key(22))
    );
    final byte[] lifetime = key(6).toByteArray();
    final byte[] serialized = TxBuilder.createBuilder()
        .feePayer(PAYER)
        .computeUnitLimit(0)
        .accountDataSizeLimit(0)
        .lifetimeSpecifier(lifetime)
        .addInstruction(instruction)
        .createTransaction()
        .serialized();

    final byte[] message = MessageBuilder.createBuilder()
        .firstSigner(PAYER)
        .lifetimeSpecifier(lifetime)
        .addInstruction(instruction)
        .serializeMessage();
    assertEquals(serialized.length - 2 * Transaction.SIGNATURE_LENGTH, message.length);
    assertArrayEquals(message, Arrays.copyOf(serialized, message.length));
  }
}
