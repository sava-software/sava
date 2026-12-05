package software.sava.core.tx;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.lookup.AccountIndexLookupTableEntry;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.encoding.CompactU16Encoding;
import software.sava.core.programs.Discriminator;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static software.sava.core.accounts.lookup.AccountIndexLookupTableEntry.indexOfOrThrow;
import static software.sava.core.accounts.lookup.AccountIndexLookupTableEntry.lookupAccountIndexOrThrow;
import static software.sava.core.encoding.CompactU16Encoding.getByteLen;
import static software.sava.core.tx.TxBuilderImpl.MERGE_ACCOUNT_META;

record InstructionRecord(AccountMeta programId,
                         List<AccountMeta> accounts,
                         byte[] data, int offset, int len) implements Instruction {

  @Override
  public Instruction extraAccounts(final List<AccountMeta> accounts) {
    final int numAccounts = accounts.size();
    if (numAccounts == 0) {
      return this;
    } else if (numAccounts == 1) {
      return extraAccount(accounts.getFirst());
    }
    final var joined = new AccountMeta[this.accounts.size() + numAccounts];
    int i = 0;
    for (final var account : this.accounts) {
      joined[i++] = account;
    }
    for (final var account : accounts) {
      joined[i++] = account;
    }
    return new InstructionRecord(programId, Arrays.asList(joined), data, offset, len);
  }

  @Override
  public Instruction extraAccount(final AccountMeta account) {
    if (account == null) {
      return this;
    }
    final var joined = new AccountMeta[this.accounts.size() + 1];
    int i = 0;
    for (final var a : this.accounts) {
      joined[i++] = a;
    }
    joined[i] = account;
    return new InstructionRecord(programId, Arrays.asList(joined), data, offset, len);
  }

  @Override
  public Instruction extraAccounts(final Collection<PublicKey> accounts,
                                   final Function<PublicKey, AccountMeta> metaFactory) {
    final int numAccounts = accounts.size();
    if (numAccounts == 0) {
      return this;
    }
    final var joined = new AccountMeta[this.accounts.size() + numAccounts];
    int i = 0;
    for (final var account : this.accounts) {
      joined[i++] = account;
    }
    for (final var account : accounts) {
      joined[i++] = metaFactory.apply(account);
    }
    return new InstructionRecord(programId, Arrays.asList(joined), data, offset, len);
  }

  @Override
  public Instruction extraAccount(final PublicKey account, final Function<PublicKey, AccountMeta> metaFactory) {
    if (account == null) {
      return this;
    }
    final var joined = new AccountMeta[this.accounts.size() + 1];
    int i = 0;
    for (final var a : this.accounts) {
      joined[i++] = a;
    }
    joined[i] = metaFactory.apply(account);
    return new InstructionRecord(programId, Arrays.asList(joined), data, offset, len);
  }

  @Override
  public int serializedLength() {
    final int numAccounts = accounts.size();
    return 1 // programId index
        + getByteLen(numAccounts) + numAccounts + getByteLen(len) + len;
  }

  @Override
  public int mergeAccounts(final Map<PublicKey, AccountMeta> accounts) {
    for (final var meta : this.accounts) {
      accounts.merge(meta.publicKey(), meta, MERGE_ACCOUNT_META);
    }
    accounts.merge(programId.publicKey(), programId, MERGE_ACCOUNT_META);
    return serializedLength();
  }

  @Override
  @SuppressWarnings("removal") // Required implementation of the retained array serializer.
  public int serialize(final byte[] out, int i, final AccountIndexLookupTableEntry[] accountIndexLookupTable) {
    final byte programIdIndex = lookupAccountIndexOrThrow(accountIndexLookupTable, programId.publicKey());
    if (programIdIndex == 0) {
      throw new IllegalStateException("An instruction program may not be the fee payer.");
    }
    out[i] = programIdIndex;
    ++i;
    i += CompactU16Encoding.encodeLength(out, i, accounts.size());
    for (final var account : accounts) {
      out[i++] = lookupAccountIndexOrThrow(accountIndexLookupTable, account.publicKey());
    }
    i += CompactU16Encoding.encodeLength(out, i, len);
    System.arraycopy(data, offset, out, i, len);
    return i + len;
  }

  @Override
  public int serialize(final byte[] out, int i, final Map<PublicKey, Integer> accountIndexLookupTable) {
    final byte programIdIndex = indexOfOrThrow(accountIndexLookupTable, programId.publicKey());
    if (programIdIndex == 0) {
      throw new IllegalStateException("An instruction program may not be the fee payer.");
    }
    out[i] = programIdIndex;
    ++i;
    i += CompactU16Encoding.encodeLength(out, i, accounts.size());
    for (final var account : accounts) {
      out[i++] = indexOfOrThrow(accountIndexLookupTable, account.publicKey());
    }
    i += CompactU16Encoding.encodeLength(out, i, len);
    System.arraycopy(data, offset, out, i, len);
    return i + len;
  }

  @Override
  public int[] discriminator(final int len) {
    final int[] discriminator = new int[len];
    for (int i = offset, d = 0; d < len; ++i, ++d) {
      discriminator[d] = data[i] & 0xFF;
    }
    return discriminator;
  }

  @Override
  public Discriminator wrapDiscriminator(final int len) {
    return Discriminator.createDiscriminator(Arrays.copyOfRange(data, offset, offset + len));
  }

  @Override
  public boolean beginsWith(final byte[] data) {
    final int len = data.length;
    if (len <= this.len) {
      return Arrays.equals(this.data, offset, offset + len, data, 0, len);
    } else {
      return false;
    }
  }

  @Override
  public byte[] copyData() {
    final byte[] data = new byte[len];
    System.arraycopy(this.data, offset, data, 0, len);
    return data;
  }

  @Override
  public boolean equals(final Object o) {
    if (o instanceof InstructionRecord ix) {
      return ix.len == len
          && programId.equals(ix.programId)
          && accounts.equals(ix.accounts)
          && Arrays.equals(ix.data, ix.offset, ix.offset + ix.len, data, offset, offset + len);
    } else {
      return false;
    }
  }

  @Override
  public int hashCode() {
    int result = 31 * Objects.hashCode(programId) + Objects.hashCode(accounts);
    if (data == null || offset < 0 || len < 0 || offset > data.length - len) {
      // Factories retain unvalidated spans. Keep their former component hash without reading data.
      result = 31 * result + Objects.hashCode(data);
      result = 31 * result + offset;
      return 31 * result + len;
    }
    result = 31 * result + len;
    for (int i = offset, end = offset + len; i < end; ++i) {
      result = 31 * result + data[i];
    }
    return result;
  }

  @Override
  public String toString() {
    final var accountsJson = accounts != null && !accounts.isEmpty()
        ? accounts.stream()
        .map(accountMeta -> accountMeta == null ? "?" : accountMeta.toString())
        .collect(Collectors.joining(",", "[", "]"))
        .indent(4).stripTrailing()
        : "[]";
    final var dataBase64 = data != null && len > 0
        ? Base64.getEncoder().encodeToString(Arrays.copyOfRange(data, offset, offset + len))
        : "";
    return String.format("""
            {
              "programId": "%s",
              "accounts": %s,
              "data": "%s"
            }""",
        programId.publicKey().toBase58(),
        accountsJson,
        dataBase64
    );
  }
}
