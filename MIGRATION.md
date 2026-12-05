# v0 transaction creation is deprecated

Deprecated for removal in the release after 25.13.4. Nothing changes behaviour in that
release: everything below works as before until it is removed. sava keeps reading v0:
parsing v0 messages with `TransactionSkeleton`, resolving the addresses they load, and
reading lookup-table accounts. Nothing in `software.sava.core.accounts.lookup` is deprecated.

| Deprecated API | Instead |
| --- | --- |
| `Transaction.createTx` overloads taking an `AddressLookupTable` or `LookupTableAccountMeta[]` | Build v1 with `TxBuilder`. |
| `TransactionSkeleton.createTransaction` overloads taking an `AddressLookupTable` or `LookupTableAccountMeta[]` | Build v1 from the parsed message with `prototypeTransaction(Instruction[])`, which needs any accounts its instructions load from lookup tables resolved first. That is a new message, so every signer signs it. Or keep the v0 bytes. To add a signature to a message others have already signed, leave the message as it is and fill the slot with the static `Transaction.sign(signer, bytes, msgOffset, msgLen, sigOffset)`. Replacing the blockhash with `Transaction.setBlockHash(bytes, hash)` invalidates every signature already in the bytes: every signer then signs again, with `Transaction.signInOrder(signers, bytes)` in message order. These static forms check less than the wrapped transaction did: `setBlockHash` does not check the hash's length, and the offset form of `sign` writes wherever `sigOffset` points. |
| `Transaction.lookupTable()` and `tableAccountMetas()` | None. Without v0 creation a transaction has no table to report. |
| `LookupTableAccountMeta` | None. It exists for v0 creation. |
| `Instruction.serialize(byte[], int, AccountIndexLookupTableEntry[])` | Nothing in sava calls it. `Transaction.createTx` calls `Instruction.serialize(byte[], int, Map)`, which does not check that an index fits in one byte, where the deprecated overload throws: check the indexes that go into the map. |

One thing will change at the removal with no compile error to announce it:
`TransactionSkeleton.createTransaction()` and `createTransaction(AccountMeta[])` wrap a
parsed v0 message today as they do a legacy or v1 one. For a v0 message they will throw
`IllegalStateException`.

# Migrating from 25.10.0 to 25.11.0

25.11.0 introduces transaction format v1 and removes APIs that were already
deprecated in 25.10.0. These removals are intentional breaking changes.
Applications using them need source changes and recompilation. Legacy and v0
transaction factories remained available in 25.11.0; the v0 ones have since been
deprecated, as the section above says. The deprecated RecentBlockhashes sysvar
accessors also remain.

| Removed API | Replacement |
| --- | --- |
| `PublicKey.verifySignature` overloads taking a `String` signature | Pass the decoded signature as `byte[]`. |
| `Hmac.hmacSHA512(byte[], byte[])` | Obtain a `Mac` from `Hmac.hmacSHA512()`, initialize it with the key, and authenticate the message. |
| `Token2022.extensions()` and `Token2022Account.extensions()` | Use `tokenExtensions()`, which returns a `Set<TokenExtension>`. |
| `ExtensionType` and `TokenExtension.extensionType()` | Use concrete extension types for dispatch and `ordinal()` for the on-chain type ID. |
| `RpcEncoding.base58` | Request `RpcEncoding.base64`, or `base64_zstd` where supported. |
| `Transaction.MAX_SERIALIZED_LENGTH` | Use the transaction's `exceedsSizeLimit()` method. |

## Instructions in hash-based collections

For valid data spans, factory-created instructions now hash their data by content,
consistently with `equals`. Equal instructions can be used interchangeably as `HashMap` keys and
`HashSet` entries even when backed by different arrays or offsets. Hash values change;
do not persist them as identifiers. Keep the retained account list, public keys, and
data unchanged while an instruction is stored in a hash-based collection. Copy mutable
inputs before construction if their original owners will reuse them.

## JSON key import

`PrivateKeyEncoding.fromJsonPrivateKey` accepts `secret`, `encoding`, and the
optional `pubKey` in any order. Valid objects that previously failed because
`secret` preceded `encoding` now import successfully. A supplied public key is
still checked against the imported key, and successful imports leave the iterator
after the object so an enclosing array or object can continue. Objects with a
secret but no encoding now report the missing encoding with `IllegalStateException`.
Unrecognized fields are skipped, including nested objects and arrays. When encoding
is present but secret is absent, the exception now correctly names the missing
`secret` field.

## Signature verification

A signature is binary data. Decode a textual signature using its actual encoding
before passing it to the existing byte-array overload. For example, for a base58
signature:

```java
boolean valid = publicKey.verifySignature(message, Base58.decode(signatureBase58));
```

The removed overload encoded the signature string as UTF-8. That cannot generally
preserve an Ed25519 signature. The overloads accepting a `String` message remain.

## HMAC-SHA512

Initialize the retained factory's `Mac` explicitly:

```java
var mac = Hmac.hmacSHA512();
mac.init(new SecretKeySpec(key, "HmacSHA512"));
byte[] digest = mac.doFinal(data);
```

`SecretKeySpec` is in `javax.crypto.spec`. Handle or declare the checked
`InvalidKeyException` from `Mac.init`. This preserves the key/data roles of the
removed overload in 25.10.0. Older versions of that overload used the second
argument as the key; consumers preserving that historical output must initialize
with that argument instead.

## Token-2022 extensions

The map keyed by `ExtensionType` is removed. Iterate `tokenExtensions()` and match
the concrete type, for example:

```java
for (var extension : token2022.tokenExtensions()) {
  if (extension instanceof TransferFeeConfig transferFees) {
    // Use transferFees here.
  }
}
```

`ordinal()` is the stable on-chain numeric type ID, not an index into a Java enum.
Known extensions retain their existing IDs and serialized layouts. Unknown type
IDs remain represented by `UnknownTokenExtension`, including their raw bytes, so
consumers should preserve them when reading and writing accounts.

## RPC encodings and transaction limits

Base58 account data in RPC responses remains readable. Removing the request enum
member does not remove the response decoder. `RpcEncoding.parseEncoding` now
returns `null` for `"base58"`, just as it does for other unsupported request names.

The single transaction-size constant could not describe every transaction format.
It carried plain `@Deprecated` in 25.10.0, without `forRemoval = true`, so builds
that checked only removal warnings did not receive advance notice of this removal.
`exceedsSizeLimit()` applies the built-in transaction's limit: 1,232 bytes for
legacy/v0 and 4,096 bytes for v1. Its interface default retains the 1,232-byte
compatibility limit for third-party implementations. A transaction fitting its
format's size limit does not imply that the destination cluster accepts that format.

## Newly deprecated transaction signing APIs

These methods remain available with their existing behavior for this release, but
are now marked `@Deprecated(forRemoval = true)`.

The `SequencedCollection<Signer>` overloads of `sign` and `signAndBase64Encode` sign
positionally. A `List<Signer>` selects these overloads even when the caller expects
the by-key behavior of `sign(Collection<Signer>)`.

Use the explicit names to choose the behavior:

```java
tx.signInOrder(signers); // Preserves positional signing; supply message signer order.
tx.signByKey(signers);   // Matches required signer keys, regardless of list order.
```

Both families include blockhash and Base64 conveniences, such as
`signInOrderAndBase64Encode(recentBlockHash, signers)` and
`signByKeyAndBase64Encode(recentBlockHash, signers)`. The static raw-buffer helpers
use `Transaction.signInOrder(...)` and `Transaction.signInOrderAndBase64Encode(...)`.
Transaction-aware positional overloads retain count validation without checking each
signer's key against its slot; the explicit-offset helper trusts the supplied spans.
By-key signing validates the complete assignment before writing signatures.

The existing single-signer, explicit-index, and `Collection<Signer>` overloads remain
undeprecated. Named instance positional aliases delegate to the corresponding existing overload,
including custom convenience overrides. New instance methods have defaults, so existing
`Transaction` implementations do not need additional method overrides.

Migrate callers before the deprecated overload is removed. A recompiled `tx.sign(list)`
would then select the retained `sign(Collection<Signer>)` overload and change to by-key
signing without a compilation error. `signInOrder` makes the positional choice durable.

Implementors must still provide `sign(SequencedCollection<Signer>)` in this release:
it remains abstract and the new defaults preserve dispatch to existing overrides.
Implementing or overriding a removal-deprecated method can produce a compiler removal
warning; use a method-level `@SuppressWarnings("removal")` for that compatibility
implementation. At eventual removal, move its positional implementation to
`signInOrder(SequencedCollection<Signer>)`, and move any overridden positional
conveniences to their corresponding named methods. Do not drop the old overrides
while supporting releases that still require them.

The RPC conveniences taking a `SequencedCollection<Signer>` also sign positionally.
To submit a transaction signed by key through the existing RPC API, use:

```java
rpcClient.sendTransaction(tx.signByKeyAndBase64Encode(recentBlockHash, signers));
```
