package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;

import java.util.SequencedCollection;

/// Builds a SIMD-0385 v1 message for signing and carrying as data. The caller supplies the
/// lifetime. The message has no ConfigValues or signature block. Use [TxBuilder] for transactions.
///
/// Accounts from instructions and [#addAccount(AccountMeta)] are merged and ordered as in
/// [TxBuilder#createTransaction()]. No transaction limit is applied; the recipient enforces its own.
public interface MessageBuilder {

  static MessageBuilder createBuilder() {
    return new MessageBuilderImpl();
  }

  /// Names the account at index 0 and makes it a writable signer, as the format requires of that
  /// account; on a transaction it is the fee payer. Without one, or with null, a writable signer of
  /// the instructions or of [#addAccount(AccountMeta)] comes first when there is one.
  MessageBuilder firstSigner(final PublicKey firstSigner);

  /// Sets the 32 bytes of the lifetime field, retaining the array without copying it. The field is
  /// zero when none is set.
  ///
  /// @throws IllegalArgumentException if `lifetimeSpecifier` is not 32 bytes
  MessageBuilder lifetimeSpecifier(final byte[] lifetimeSpecifier);

  MessageBuilder addInstruction(final Instruction instruction);

  MessageBuilder addInstructions(final SequencedCollection<Instruction> instructions);

  /// Adds an account to the message whether or not an instruction names it. Its roles are merged
  /// with those the instructions give it.
  MessageBuilder addAccount(final AccountMeta account);

  /// @throws IllegalArgumentException if instructions were supplied only as an empty collection
  /// @throws IllegalStateException    if no instruction was added, no account is a writable signer,
  ///                                  an instruction's program is the account at index 0, or a
  ///                                  count or length does not fit its wire field
  byte[] serializeMessage();
}
