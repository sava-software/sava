package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.meta.AccountMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.SequencedCollection;

final class MessageBuilderImpl implements MessageBuilder {

  private final TxBuilderImpl txBuilder;
  private final List<AccountMeta> accounts;

  MessageBuilderImpl() {
    // Messages have no ConfigValues or strict transaction limits.
    this.txBuilder = new TxBuilderImpl(false, 0, 0);
    this.accounts = new ArrayList<>();
  }

  @Override
  public MessageBuilder firstSigner(final PublicKey firstSigner) {
    txBuilder.feePayer(firstSigner);
    return this;
  }

  @Override
  public MessageBuilder lifetimeSpecifier(final byte[] lifetimeSpecifier) {
    txBuilder.lifetimeSpecifier(lifetimeSpecifier);
    return this;
  }

  @Override
  public MessageBuilder addInstruction(final Instruction instruction) {
    txBuilder.addInstruction(instruction);
    return this;
  }

  @Override
  public MessageBuilder addInstructions(final SequencedCollection<Instruction> instructions) {
    txBuilder.addInstructions(instructions);
    return this;
  }

  @Override
  public MessageBuilder addAccount(final AccountMeta account) {
    accounts.add(account);
    return this;
  }

  @Override
  public byte[] serializeMessage() {
    return txBuilder.serializeMessage(accounts);
  }
}
