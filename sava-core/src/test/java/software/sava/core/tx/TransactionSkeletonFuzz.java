package software.sava.core.tx;

import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.digests.Blake3Digest;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithContext;
import org.bouncycastle.crypto.signers.MLDSASigner;
import software.sava.core.accounts.MlDsa44;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.lookup.AddressLookupTable;
import software.sava.core.accounts.meta.AccountMeta;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.Supplier;

import static software.sava.core.accounts.PublicKey.PUBLIC_KEY_LENGTH;
import static software.sava.core.accounts.lookup.AddressLookupTable.LOOKUP_TABLE_META_SIZE;

/// Jazzer entry point for transaction wire parsing, the widest untrusted-input surface in
/// the library (RPC responses, user-pasted base64). The malformed-input contract is
/// "garbage in -> RuntimeException out": any [RuntimeException] from deserialization or the
/// offset-walking parsers is tolerated. Jazzer still flags what that contract does not
/// permit — hangs (its own timeout), stack/heap exhaustion, and any non-[RuntimeException]
/// throwable — and this harness adds the cross-method structural invariants that must hold
/// whenever the parses they compare succeed, each judged independently of the others.
///
/// Seeded from real legacy, versioned (lookup-table), v1 and v2 transactions plus a real
/// lookup-table account under src/test/resources/fuzz/txSkeleton — the header, offsets, and
/// lengths must all agree before any body-walking runs, so a from-scratch mutator never
/// reaches these paths. The corpus also carries the zero-signer regression pair the fee-payer
/// cross-checks found (`NoSignerHeaderTests`). Every input is also fed to
/// [AddressLookupTable#read] (see [#fuzzLookupTable]), the other untrusted account-data parser
/// on the versioned path.
///
/// Deliberately free of Jazzer imports so it compiles with the regular test sources.
///
/// Run with `./gradlew :sava-core:fuzzTxSkeleton [-PmaxFuzzTime=<seconds>]`.
public final class TransactionSkeletonFuzz {

  public static void fuzzerTestOneInput(final byte[] data) {
    fuzzLookupTable(data);
    fuzzSkeleton(data);
  }

  private static final PublicKey TABLE_ADDRESS = PublicKey.createPubKey(new byte[PUBLIC_KEY_LENGTH]);

  /// AddressLookupTable.read consumes untrusted account data (RPC responses) and versioned
  /// transaction parsing resolves indexes through the result, so it shares this harness and
  /// its seed corpus (alt_account is a real mainnet table). Same malformed-input contract as
  /// the skeleton. When a parse succeeds, the eager reverse-lookup view and the lazy overlay
  /// view walk the same bytes by different code paths and must agree on every accessor.
  private static void fuzzLookupTable(final byte[] data) {
    final AddressLookupTable table;
    try {
      table = AddressLookupTable.read(TABLE_ADDRESS, data);
    } catch (final RuntimeException tolerated) {
      return;
    }
    if (table == null) {
      if (data.length != 0) {
        throw new AssertionError("read returned null for non-empty data");
      }
      return;
    }

    final int numAccounts = table.numAccounts();
    if (numAccounts != (data.length - LOOKUP_TABLE_META_SIZE) >> 5) {
      throw new AssertionError("numAccounts != floor((length - meta) / 32)");
    }
    if (table.length() != data.length) {
      throw new AssertionError("length != data.length");
    }
    if (table.withReverseLookup() != table) {
      throw new AssertionError("withReverseLookup on an indexed table is not identity");
    }

    final var overlay = AddressLookupTable.readWithoutReverseLookup(TABLE_ADDRESS, data);
    if (overlay.numAccounts() != numAccounts
        || overlay.length() != data.length
        || !Arrays.equals(overlay.discriminator(), table.discriminator())
        || overlay.deactivationSlot() != table.deactivationSlot()
        || overlay.lastExtendedSlot() != table.lastExtendedSlot()
        || overlay.lastExtendedSlotStartIndex() != table.lastExtendedSlotStartIndex()
        || !Objects.equals(overlay.authority(), table.authority())
        || overlay.isActive() != table.isActive()) {
      throw new AssertionError("overlay view disagrees with indexed view on metadata");
    }
    if (!overlay.withReverseLookup().equals(table)) {
      throw new AssertionError("overlay.withReverseLookup() != read(...)");
    }

    final var unique = table.uniqueAccounts();
    if (!unique.equals(overlay.uniqueAccounts())
        || table.numUniqueAccounts() != unique.size()
        || overlay.numUniqueAccounts() != unique.size()) {
      throw new AssertionError("unique account views disagree");
    }

    for (int i = 0; i < numAccounts; ++i) {
      final var key = table.account(i);
      if (!key.equals(overlay.account(i))) {
        throw new AssertionError("account " + i + " disagrees between views");
      }
      if (!unique.contains(key)) {
        throw new AssertionError("account " + i + " missing from uniqueAccounts");
      }
      final int index = table.indexOf(key);
      // indexOf resolves to the first occurrence of a duplicated key
      if (index < 0 || index > i || !table.account(index).equals(key)) {
        throw new AssertionError("indexOf(account(" + i + ")) = " + index);
      }
      if (overlay.indexOf(key) != index) {
        throw new AssertionError("overlay.indexOf disagrees at " + i);
      }
      if (!table.containKey(key) || !overlay.containKey(key)) {
        throw new AssertionError("containKey false for account " + i);
      }
      if (table.indexOfOrThrow(key) != (byte) index || overlay.indexOfOrThrow(key) != (byte) index) {
        throw new AssertionError("indexOfOrThrow disagrees with indexOf at " + i);
      }
    }

    // a key absent from the table must be reported missing by both views
    final byte[] probeBytes = new byte[PUBLIC_KEY_LENGTH];
    if (numAccounts > 0) {
      System.arraycopy(data, LOOKUP_TABLE_META_SIZE, probeBytes, 0, PUBLIC_KEY_LENGTH);
    }
    probeBytes[0] ^= 1;
    final var probe = PublicKey.createPubKey(probeBytes);
    final boolean present = unique.contains(probe);
    if ((table.indexOf(probe) >= 0) != present
        || (overlay.indexOf(probe) >= 0) != present
        || table.containKey(probe) != present
        || overlay.containKey(probe) != present) {
      throw new AssertionError("membership of probe key disagrees with uniqueAccounts");
    }
    if (!present) {
      try {
        table.indexOfOrThrow(probe);
        throw new AssertionError("indexOfOrThrow returned for a missing key");
      } catch (final IllegalStateException expectedContract) {
      }
    }

    // write copies the account data back out verbatim
    final byte[] out = new byte[data.length + 2];
    final int written = table.write(out, 1);
    if (written != data.length || !Arrays.equals(out, 1, 1 + written, data, 0, data.length)) {
      throw new AssertionError("write did not round-trip the account data");
    }
  }

  private static void fuzzSkeleton(final byte[] data) {
    final TransactionSkeleton skeleton;
    try {
      skeleton = TransactionSkeleton.deserializeSkeleton(data);
    } catch (final RuntimeException tolerated) {
      return;
    }

    // Version discrimination is a pure boolean pair over one field; the two views must
    // never agree, independent of any offset walking.
    if (skeleton.isLegacy() == skeleton.isVersioned()) {
      throw new AssertionError("isLegacy and isVersioned agree for: " + skeleton.id());
    }
    if (skeleton.numSigners() != skeleton.numSignatures()) {
      throw new AssertionError("numSigners != numSignatures");
    }
    // numAccounts counts included accounts plus every lookup-table index; it can never be
    // fewer than the directly included accounts.
    if (skeleton.numAccounts() < skeleton.numIncludedAccounts()) {
      throw new AssertionError("numAccounts < numIncludedAccounts");
    }
    if (skeleton.numIndexedAccounts() != skeleton.numAccounts() - skeleton.numIncludedAccounts()) {
      throw new AssertionError("numIndexedAccounts inconsistent with numAccounts - numIncludedAccounts");
    }

    // The parsers walk raw offsets, so a malformed body may throw on any of them — tolerated.
    // Each path is attempted on its own, so one tolerated throw cannot cancel the checks between
    // the paths that did succeed; every check below runs whenever all of its inputs parsed. A
    // violation is an AssertionError, which [#orNull] does not catch, and so surfaces as a finding.
    final var accounts = orNull(skeleton::parseAccounts);
    final var instructions = accounts == null ? null : orNull(() -> skeleton.parseInstructions(accounts));
    final var signerAccounts = orNull(skeleton::parseSignerAccounts);
    final var signerKeys = orNull(skeleton::parseSignerPublicKeys);
    final var nonSignerAccounts = orNull(skeleton::parseNonSignerAccounts);
    final var nonSignerKeys = orNull(skeleton::parseNonSignerPublicKeys);
    final var programAccounts = orNull(skeleton::parseProgramAccounts);
    final var withoutAccounts = orNull(skeleton::parseInstructionsWithoutAccounts);
    final var compiled = orNull(skeleton::parseCompiledInstructions);
    final var serializedLen = orNull(skeleton::serializedInstructionsLength);
    final var feePayer = orNull(skeleton::feePayer);
    orNull(skeleton::id);
    orNull(skeleton::base58BlockHash);

    if (accounts != null && accounts.length != skeleton.numIncludedAccounts()) {
      throw new AssertionError("parseAccounts length != numIncludedAccounts");
    }
    if (instructions != null && instructions.length != skeleton.numInstructions()) {
      throw new AssertionError("parseInstructions length != numInstructions");
    }
    if (withoutAccounts != null && withoutAccounts.length != skeleton.numInstructions()) {
      throw new AssertionError("parseInstructionsWithoutAccounts length != numInstructions");
    }
    if (programAccounts != null && programAccounts.length != skeleton.numInstructions()) {
      throw new AssertionError("parseProgramAccounts length != numInstructions");
    }
    if (serializedLen != null && serializedLen < 0) {
      throw new AssertionError("serializedInstructionsLength is negative: " + serializedLen);
    }
    if (signerAccounts != null && signerKeys != null) {
      if (signerAccounts.length != signerKeys.length) {
        throw new AssertionError("signer accounts and keys differ in length");
      }
      for (int i = 0; i < signerKeys.length; ++i) {
        if (!signerAccounts[i].publicKey().equals(signerKeys[i])) {
          throw new AssertionError("signer account " + i + " disagrees with signer key");
        }
      }
    }
    // signers + non-signers partition the included accounts exactly.
    if (accounts != null && signerAccounts != null && nonSignerAccounts != null
        && signerAccounts.length + nonSignerAccounts.length != accounts.length) {
      throw new AssertionError("signers + non-signers != included accounts");
    }
    if (nonSignerAccounts != null && nonSignerKeys != null && nonSignerAccounts.length != nonSignerKeys.length) {
      throw new AssertionError("non-signer accounts and keys differ in length");
    }
    // The instruction program of each instruction must be one of the transaction's
    // accounts; parseInstructions resolves it by index, parseProgramAccounts re-reads it.
    if (instructions != null && programAccounts != null) {
      for (int i = 0; i < programAccounts.length; ++i) {
        if (!instructions[i].programId().publicKey().equals(programAccounts[i])) {
          throw new AssertionError("program account " + i + " disagrees between parse paths");
        }
      }
    }
    // parseCompiledInstructions walks the instruction bytes the resolving parsers walk, by its own
    // loop and without resolving an account, so it must place each instruction where they do.
    if (compiled != null) {
      if (compiled.length != skeleton.numInstructions()) {
        throw new AssertionError("parseCompiledInstructions length != numInstructions");
      }
      final byte[] wire = skeleton.data();
      for (int i = 0; i < compiled.length; ++i) {
        final var instruction = compiled[i];
        if (withoutAccounts != null && (withoutAccounts[i].offset() != instruction.dataOffset()
            || withoutAccounts[i].len() != instruction.dataLength())) {
          throw new AssertionError("compiled instruction " + i + " disagrees with parseInstructionsWithoutAccounts on its data");
        }
        // A program that parseProgramAccounts resolved is an included account.
        if (programAccounts != null && accounts != null
            && !programAccounts[i].equals(accounts[instruction.programIndex()].publicKey())) {
          throw new AssertionError("compiled instruction " + i + " disagrees with parseProgramAccounts on its program");
        }
        if (instructions != null) {
          final var resolved = instructions[i].accounts();
          if (resolved.size() != instruction.numAccounts()) {
            throw new AssertionError("compiled instruction " + i + " disagrees with parseInstructions on its account count");
          }
          // An index a lookup table would load resolves to null without the tables.
          for (int a = 0; a < resolved.size(); ++a) {
            final int index = wire[instruction.accountsOffset() + a] & 0xFF;
            if (resolved.get(a) != (index < accounts.length ? accounts[index] : null)) {
              throw new AssertionError("compiled instruction " + i + " disagrees with parseInstructions on account " + a);
            }
          }
        }
      }
    }
    // The fee payer is the first address and the first signer — Solana's message sanitizer
    // requires at least one writable signer to pay — so a fee payer that resolves at all must
    // head both the signer keys and the included accounts, and every signer must have an address.
    if (feePayer != null) {
      if (skeleton.numSigners() > skeleton.numIncludedAccounts()) {
        throw new AssertionError("feePayer resolved although numSigners > numIncludedAccounts");
      }
      if (signerKeys != null && (signerKeys.length == 0 || !feePayer.equals(signerKeys[0]))) {
        throw new AssertionError("feePayer is not parseSignerPublicKeys()[0]");
      }
      if (accounts != null && (accounts.length == 0 || !feePayer.equals(accounts[0].publicKey()))) {
        throw new AssertionError("feePayer is not parseAccounts()[0]");
      }
    }

    // Versioned transactions with lookup tables have a whole second offset-walking parser
    // (parseAccounts(Map)) that the no-table paths above never reach. Drive it with
    // synthetic 256-entry tables so any in-band byte index resolves, keeping the check
    // sound: a successful parse must still yield exactly numAccounts entries.
    final var tableKeys = skeleton.lookupTableAccounts();
    if (skeleton.isVersioned() && tableKeys.length > 0) {
      try {
        final var tables = new HashMap<PublicKey, AddressLookupTable>(tableKeys.length);
        for (final var key : tableKeys) {
          tables.put(key, syntheticTable(key));
        }
        final var withTables = skeleton.parseAccounts(tables);
        if (withTables.length != skeleton.numAccounts()) {
          throw new AssertionError("parseAccounts(tables) length != numAccounts");
        }
      } catch (final RuntimeException tolerated) {
        // a malformed lookup-table section reached by a valid header — tolerated
      }
    }

    // By class, not by version(): the legacy reader also reads 2, from a message framed as v0
    // whose version byte says so.
    if (skeleton instanceof V2TransactionSkeleton) {
      fuzzV2(skeleton, accounts, instructions, compiled);
    }
  }

  /// A SIMD-0759 v2 transaction carries the v1 message under its own version byte, so the v1
  /// reader must read the same message from the same bytes under v1's; its id is the hash of that
  /// message; once its instructions parse, a mutable transaction shares its bytes if they end with
  /// one whole signature entry per signer, and is refused if not; and a builder prototyped from it
  /// builds v2.
  private static void fuzzV2(final TransactionSkeleton skeleton,
                             final AccountMeta[] accounts,
                             final Instruction[] instructions,
                             final CompiledInstruction[] compiled) {
    final byte[] v1Data = skeleton.data().clone();
    v1Data[0] = (byte) 0x81;
    final var v1 = TransactionSkeleton.deserializeSkeleton(v1Data);
    if (v1.version() != 1) {
      throw new AssertionError("the v1 twin of a v2 transaction is not read as v1");
    }
    if (v1.numSignatures() != skeleton.numSignatures() || v1.numAccounts() != skeleton.numAccounts()) {
      throw new AssertionError("v2 header counts differ from the same message read as v1");
    }
    if (!Arrays.equals(accounts, orNull(v1::parseAccounts))) {
      throw new AssertionError("v2 accounts differ from the same message read as v1");
    }
    if (!Arrays.equals(compiled, orNull(v1::parseCompiledInstructions))) {
      throw new AssertionError("v2 instructions differ from the same message read as v1");
    }
    if (!Objects.equals(orNull(skeleton::priorityFeeLamports), orNull(v1::priorityFeeLamports))
        || !Objects.equals(orNull(skeleton::computeUnitLimit), orNull(v1::computeUnitLimit))
        || !Objects.equals(orNull(skeleton::accountDataSizeLimit), orNull(v1::accountDataSizeLimit))
        || !Objects.equals(orNull(skeleton::heapSize), orNull(v1::heapSize))) {
      throw new AssertionError("v2 ConfigValues differ from the same message read as v1");
    }
    final Integer messageEnd = orNull(() -> skeleton.instructionsOffset() + skeleton.serializedInstructionsLength());
    final String id = orNull(skeleton::id);
    if (messageEnd == null || messageEnd > skeleton.data().length) {
      if (id != null) {
        throw new AssertionError("a v2 transaction cut short of its message has an id");
      }
    } else {
      final var blake3 = new Blake3Digest(256);
      final byte[] domain = "solana-tx-message-v1".getBytes(StandardCharsets.US_ASCII);
      blake3.update(domain, 0, domain.length);
      blake3.update(skeleton.data(), 0, messageEnd);
      final byte[] hash = new byte[32];
      blake3.doFinal(hash, 0);
      if (!HexFormat.of().formatHex(hash).equals(id)) {
        throw new AssertionError("a v2 id is not the hash of its message");
      }
    }
    // The static form finds the message end from the raw bytes; it must agree, refusals included.
    final byte[] staticId = orNull(() -> Transaction.getId(skeleton.data()));
    if (!Objects.equals(id, staticId == null ? null : HexFormat.of().formatHex(staticId))) {
      throw new AssertionError("Transaction.getId and id() disagree for a v2 transaction");
    }
    final TxBuilder prototype = orNull(skeleton::prototypeTransaction);
    if (prototype != null) {
      final Transaction built = orNull(prototype::createTransaction);
      if (built != null && built.version() != 2) {
        throw new AssertionError("a v2 transaction prototypes a builder of v" + built.version());
      }
    }
    if (instructions == null) {
      return;
    }
    // Where the last instruction ends, because the skeleton's own message end is checked here too.
    final int instructionsEnd = compiled.length == 0
        ? skeleton.instructionsOffset()
        : compiled[compiled.length - 1].dataOffset() + compiled[compiled.length - 1].dataLength();
    final var slots = v2SignatureSlots(skeleton.data(), instructionsEnd, skeleton.numSignatures());
    final Transaction transaction;
    try {
      transaction = skeleton.createTransaction();
    } catch (final IllegalStateException refused) {
      if (slots != null) {
        throw new AssertionError("a v2 transaction with one whole entry per signer is refused", refused);
      }
      return;
    }
    if (slots == null) {
      throw new AssertionError("a v2 transaction without one whole entry per signer is accepted");
    }
    if (transaction.serialized() != skeleton.data()) {
      throw new AssertionError("a v2 transaction does not share its skeleton's bytes");
    }
    final var signers = skeleton.parseSignerPublicKeys();
    for (int i = 0; i < slots.length; ++i) {
      if (!slots[i].equals(transaction.signatureSlot(i)) || !slots[i].equals(skeleton.signatureSlot(i))) {
        throw new AssertionError("the signature of signer " + i + " of a v2 transaction is misplaced");
      }
      final boolean mlDsa44 = slots[i].scheme() == SignatureScheme.ML_DSA_44;
      if (slots[i].signatureLength() != (mlDsa44 ? 2_420 : 64)) {
        throw new AssertionError("the signature of signer " + i + " of a v2 transaction has another length");
      }
      if (mlDsa44) {
        fuzzExternalMu(skeleton.data(), slots[i], signers[i]);
      }
    }
  }

  /// BouncyCastle computes the mu of a message from the public key and the context alone, as the
  /// caller of a signing service does. The context is the signer's address, and then one of any length.
  private static void fuzzExternalMu(final byte[] data, final SignatureSlot slot, final PublicKey signer) {
    final int publicKeyOffset = slot.signatureOffset() - 1_312;
    final byte[] publicKey = Arrays.copyOfRange(data, publicKeyOffset, slot.signatureOffset());
    final var key = new SignerKey(SignatureScheme.ML_DSA_44, signer, data[publicKeyOffset - 1], publicKey, 0);
    if (!Arrays.equals(
        expectedMu(publicKey, signer.toByteArray(), data, slot),
        MlDsa44.externalMu(key, data, slot.messageOffset(), slot.messageLength())
    )) {
      throw new AssertionError("externalMu differs from BouncyCastle's mu of the same message");
    }
    final byte[] context = Arrays.copyOf(publicKey, data[slot.signatureOffset()] & 0xFF);
    if (!Arrays.equals(
        expectedMu(publicKey, context, data, slot),
        MlDsa44.externalMu(key, context, data, slot.messageOffset(), slot.messageLength())
    )) {
      throw new AssertionError("externalMu differs from BouncyCastle's mu with a context of " + context.length + " bytes");
    }
  }

  private static byte[] expectedMu(final byte[] publicKey,
                                   final byte[] context,
                                   final byte[] data,
                                   final SignatureSlot slot) {
    final var mlDsa = new MLDSASigner();
    final var parameters = new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, publicKey);
    mlDsa.init(false, new ParametersWithContext(parameters, context));
    mlDsa.update(data, slot.messageOffset(), slot.messageLength());
    try {
      return mlDsa.generateMu();
    } catch (final CryptoException e) {
      throw new AssertionError(e);
    }
  }

  /// Returns where each signer's signature is, or `null` unless `data` ends with exactly one whole
  /// entry per signer. The lengths are SIMD-0759's written out, because [SignatureScheme]'s are
  /// what this checks.
  private static SignatureSlot[] v2SignatureSlots(final byte[] data, final int messageEnd, final int numSigners) {
    final var slots = new SignatureSlot[numSigners];
    int entry = messageEnd;
    for (int i = 0; i < numSigners; ++i) {
      if (entry >= data.length) {
        return null;
      }
      switch (data[entry]) {
        case 0 -> { // Ed25519: scheme, signature
          slots[i] = new SignatureSlot(SignatureScheme.ED25519, 0, messageEnd, entry + 1);
          entry += 1 + 64;
        }
        case 1 -> { // ML-DSA-44: scheme, bump, public key, signature
          slots[i] = new SignatureSlot(SignatureScheme.ML_DSA_44, 0, messageEnd, entry + 1 + 1 + 1_312);
          entry += 1 + 1 + 1_312 + 2_420;
        }
        default -> {
          return null;
        }
      }
    }
    return entry == data.length ? slots : null;
  }

  /// Runs one parse path under the malformed-input contract: a [RuntimeException] is tolerated and
  /// reported as `null`, so the caller skips only the checks that need this result.
  private static <T> T orNull(final Supplier<T> parse) {
    try {
      return parse.get();
    } catch (final RuntimeException tolerated) {
      return null;
    }
  }

  private static AddressLookupTable syntheticTable(final PublicKey address) {
    final byte[] tableData = new byte[LOOKUP_TABLE_META_SIZE + (256 * PUBLIC_KEY_LENGTH)];
    // distinct, deterministic non-zero account bytes so each index maps to its own key
    for (int i = 0; i < 256; ++i) {
      tableData[LOOKUP_TABLE_META_SIZE + (i * PUBLIC_KEY_LENGTH)] = (byte) i;
      tableData[LOOKUP_TABLE_META_SIZE + (i * PUBLIC_KEY_LENGTH) + 1] = (byte) (i ^ 0x5A);
    }
    return AddressLookupTable.readWithoutReverseLookup(address, tableData);
  }

  private TransactionSkeletonFuzz() {
  }
}
