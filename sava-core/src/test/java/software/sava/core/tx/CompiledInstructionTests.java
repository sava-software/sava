package software.sava.core.tx;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class CompiledInstructionTests {

  private static PublicKey key(final int fill) {
    final byte[] bytes = new byte[PublicKey.PUBLIC_KEY_LENGTH];
    Arrays.fill(bytes, (byte) fill);
    return PublicKey.createPubKey(bytes);
  }

  private static int assertAgreesWithTheResolvedView(final byte[] transaction, final String id) {
    final var skeleton = TransactionSkeleton.deserializeSkeleton(transaction);
    final var accounts = skeleton.parseAccounts();
    final var resolved = skeleton.parseInstructions(accounts);
    final var compiled = skeleton.parseCompiledInstructions();
    assertEquals(resolved.length, compiled.length, id);
    int numAccounts = 0;
    for (int i = 0; i < compiled.length; ++i) {
      final var instruction = compiled[i];
      assertEquals(resolved[i].programId().publicKey(), accounts[instruction.programIndex()].publicKey(), id);
      final var resolvedAccounts = resolved[i].accounts();
      assertEquals(resolvedAccounts.size(), instruction.numAccounts(), id);
      for (int a = 0; a < instruction.numAccounts(); ++a) {
        assertSame(resolvedAccounts.get(a), accounts[transaction[instruction.accountsOffset() + a] & 0xFF], id);
      }
      assertEquals(resolved[i].offset(), instruction.dataOffset(), id);
      assertEquals(resolved[i].len(), instruction.dataLength(), id);
      numAccounts += instruction.numAccounts();
    }
    return numAccounts;
  }

  @Test
  void aV1MessagesInstructionsAreReadInPlace() {
    final var messages = MessageBuilderTests.devnetMessages();
    assertEquals(35, messages.size());
    int numAccounts = 0;
    for (final var signed : messages) {
      numAccounts += assertAgreesWithTheResolvedView(signed.message(), signed.transaction());
    }
    assertTrue(numAccounts > messages.size());
  }

  /// A compact-u16 legacy data length takes one more byte for 200 than for 100, and the first of
  /// its bytes is the length itself below 256 but not for 300.
  @Test
  void aLegacyTransactionsInstructionsAreReadInPlace() {
    final var program = key(41);
    for (final int dataLength : new int[]{0, 100, 200, 300}) {
      final byte[] data = new byte[dataLength];
      Arrays.fill(data, (byte) 7);
      final var transaction = Transaction.createTx(key(40), List.of(
              Instruction.createInstruction(program, List.of(AccountMeta.createWrite(key(42)), AccountMeta.createRead(key(43)), AccountMeta.createWrite(key(42))), data),
              Instruction.createInstruction(key(44), List.of(AccountMeta.createRead(key(43))), new byte[]{9})
          )
      );
      transaction.setRecentBlockHash(new byte[Transaction.BLOCK_HASH_LENGTH]);
      final byte[] serialized = transaction.serialized();
      final var skeleton = TransactionSkeleton.deserializeSkeleton(serialized);
      assertTrue(skeleton.isLegacy());
      assertEquals(4, assertAgreesWithTheResolvedView(serialized, "data of " + dataLength));
      final var compiled = skeleton.parseCompiledInstructions();
      assertEquals(dataLength, compiled[0].dataLength());
      assertEquals(9, serialized[compiled[1].dataOffset()]);
    }
  }

  /// 130 account indexes take a two-byte compact-u16 count.
  @Test
  void aLegacyInstructionOfManyAccountsIsReadInPlace() {
    final var transaction = Transaction.createTx(key(40), List.of(
            Instruction.createInstruction(key(41), Collections.nCopies(130, AccountMeta.createWrite(key(42))), new byte[]{7}),
            Instruction.createInstruction(key(44), List.of(AccountMeta.createRead(key(43))), new byte[]{9})
        )
    );
    transaction.setRecentBlockHash(new byte[Transaction.BLOCK_HASH_LENGTH]);
    final byte[] serialized = transaction.serialized();
    assertEquals(131, assertAgreesWithTheResolvedView(serialized, "130 accounts"));
    final var compiled = TransactionSkeleton.deserializeSkeleton(serialized).parseCompiledInstructions();
    assertEquals(130, compiled[0].numAccounts());
    assertEquals(7, serialized[compiled[0].dataOffset()]);
    assertEquals(9, serialized[compiled[1].dataOffset()]);
  }

  /// An index no account of the transaction answers is returned as the bytes hold it, where the
  /// resolving readers refuse it.
  @Test
  void anAccountIndexPastTheAccountsIsReturnedAsWritten() {
    final var transaction = Transaction.createTx(key(40), List.of(
            Instruction.createInstruction(key(41), List.of(AccountMeta.createWrite(key(42))), new byte[]{7})
        )
    );
    transaction.setRecentBlockHash(new byte[Transaction.BLOCK_HASH_LENGTH]);
    final byte[] serialized = transaction.serialized();
    final var intact = TransactionSkeleton.deserializeSkeleton(serialized).parseCompiledInstructions()[0];
    serialized[intact.accountsOffset()] = (byte) 0xFF;

    final var skeleton = TransactionSkeleton.deserializeSkeleton(serialized);
    assertEquals(intact, skeleton.parseCompiledInstructions()[0]);
    final var accounts = skeleton.parseAccounts();
    assertThrows(IndexOutOfBoundsException.class, () -> skeleton.parseInstructions(accounts));
  }
}
