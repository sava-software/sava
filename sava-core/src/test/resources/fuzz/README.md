# Seed corpora

Each directory here is a fuzz target's committed seed corpus (`seedCorpus` in
`sava-core/build.gradle.kts`), replayed on every `check` by a plugin-generated
`<Harness>SeedReplayTest` in the harness's package — so the corpus cannot rot
between fuzz runs, and under PIT the replay participates as a killer. New
seeds, including minimized fuzz findings, replay automatically; a fuzz finding
is only closed by a committed seed here **plus** a named regression test.

This file lives next to the corpus directories, never inside one: every file
inside a corpus directory is fed to the harness as a seed.

Two different jobs are collected here, and the distinction decides whether a
seed earns its place. `token2022` and `txSkeleton` are **bootstrap** corpora:
their formats (TLV chains, header/offset/length agreement) are ones a mutator
starting from nothing would take a long time to assemble, so the seeds buy
coverage. `base58`, `borsh`, `ed25519`, and `ed25519-jdk` are **regression**
corpora: those input spaces are reachable from scratch in seconds, so the seeds
buy no coverage — they exist so a finding has somewhere to land, and so the
harness runs deterministically inside `check` instead of only during a campaign.
Judge a proposed seed against the job its corpus does.

## `base58` — [Base58Fuzz](../../java/software/sava/core/encoding/Base58Fuzz.java)

Regression corpus. The harness is differential — every decode and encode
variant must agree, and an input either round trips canonically or is rejected
by all of them — so each seed pins an agreement, not merely the absence of a
crash:

- `system_program_id` — 32 `1` characters, the System Program id: an all-zero
  key, which is the leading-zero convention in both directions at once.
- `token_program_id` — the Token Program id: a dense 32-byte key with no
  leading zeros, exercising the full limb chain.
- `leading_zeros_mixed` — leading zero bytes followed by content, where the
  `1` run and the limb chain must agree on where one ends and the other begins.
- `non_base58_alphabet` — `0OIl`, the four excluded characters: the rejection
  path, and the input that must make `nonBase58` report an index.
- `single_digit` — the shortest input that still decodes; drives the split
  encode's `maxLen` from `data[0]`.
- `high_bytes_key` — 32 `0xFF` bytes: rejected as text, but the encode
  direction's widest carry chain.

## `borsh` — [BorshFuzz](../../java/software/sava/core/borsh/BorshFuzz.java)

Regression corpus. The first byte selects the array families' `fixedLength`;
the rest is the vector payload. Whenever a read succeeds, re-serializing must
consume exactly the promised `len*` bytes and re-read equal:

- `byte_vector` — a well-formed `u32` prefix and payload, the simplest
  agreement between the two.
- `string_vector` — two length-prefixed strings, one empty: the nested prefix
  chain, where outer count and inner lengths must both be honoured.
- `string_invalid_utf8` — invalid UTF-8 coverage input. Fuzz replay permits its
  rejection as a malformed-input outcome; `malformedUtf8StringsAreRejected` is
  the named strict-decoding oracle.
- `u128_vector` — the `BigInteger` element path, 16 bytes with the high bit set.
- `oversized_length_prefix` — a `u32` count of five with only four payload bytes:
  the allocation guard, the invariant this harness exists for. The smallest
  invalid count keeps allocations bounded when PIT removes that guard; the
  named `corruptVectorLengthsAreRejectedBeforeAllocation` and
  `corruptReferenceVectorLengthsAreRejectedBeforeAllocation` tests retain the
  `Integer.MAX_VALUE` cases.
- `empty_vector` — a zero-length vector, the boundary where an off-by-one in
  the prefix arithmetic is invisible to every larger case.
- `int_matrix` — two 2-element vectors: the multi-dimension reader, whose outer
  and inner counts are separate prefixes.

## `ed25519` — [Ed25519Fuzz](../../java/software/sava/core/crypto/ed25519/Ed25519Fuzz.java)

Regression corpus. Every input is one 32-byte point encoding and one keygen
seed at once, and the harness is differential over Solana's PDA membership and
keygen semantics — sava must agree with
BouncyCastle where BouncyCastle has a verdict, with a BigInteger decompression
reference where it does not, and with itself under a sign-bit flip — so each
seed pins one oracle path:

- `base_point` — the ed25519 base point: the canonical on-curve verdict
  BouncyCastle and sava share.
- `small_order_identity` — y = 1, the identity: on-curve for sava (dalek
  semantics), rejected up front by BouncyCastle, so the reference owns it.
- `small_order_order8` — an order-8 torsion point: the other
  BouncyCastle-reject-set shape, dense rather than degenerate.
- `boundary_p_minus_one` — y = p - 1: the largest canonical y, also in
  BouncyCastle's reject set.
- `non_canonical_p` — y = p, the smallest non-canonical encoding: must
  decompress as its reduced form, y = 0.
- `high_bytes` — 32 `0xFF` bytes: non-canonical y with the sign bit set, and
  the keygen seed with every clamp bit initially wrong.
- `rfc8032_seed` — RFC 8032 test vector 1's seed: the keygen agreement on a
  pinned known answer.
- `all_zero` — 32 zero bytes: y = 0 (reject-set path) and the degenerate
  keygen seed.

## `ed25519-jdk` — [Ed25519JdkFuzz](../../java/software/sava/core/crypto/ed25519/Ed25519JdkFuzz.java)

Regression corpus. Every input is an RFC 8032 seed. Sava's compressed public
key must exactly match SunEC's after the harness verifies that SunEC consumed
that exact seed. This target deliberately makes no JDK/Solana curve-membership
comparison, and its corpus is separate so minimizing it cannot remove a seed
needed by `Ed25519Fuzz`'s PDA oracle paths:

- `ascii_seed` — 31 printable ASCII bytes plus a line feed: one deterministic,
  full-length seed; Ed25519 seeds have no structural validity constraints.

## `token2022` — [Token2022Fuzz](../../java/software/sava/core/accounts/token/Token2022Fuzz.java)

Bootstrap corpus. Real TLV chains that from-scratch tests don't assemble,
giving PIT's mutants the same round-trip oracle as the fuzzer:

- `pyusd_mint` — raw 866-byte mainnet account data for the PYUSD mint
  `2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo`, captured from RPC. It has
  8 non-default extensions including embedded TokenMetadata and is replayed by the
  named PYUSD parser regression as well as the fuzz harness.
- `confidential_account` — raw 469-byte mainnet account data for
  `A9JXuXgm62QG3kTT5waRdEMiGw1w7TY2ovs8MoFWetmZ`, captured from RPC. It has
  ImmutableOwner and a populated ConfidentialTransferAccount and is replayed by the
  named confidential-account regression as well as the fuzz harness.
- `extension_free_mint` — the first 82 bytes of `pyusd_mint`, which is a complete
  legal mint: `Mint::LEN` with no remainder at all, so `type_and_tlv_indices`
  answers `None` and there is no account-type byte to read. Both readers used to
  index past the end of a buffer this shape.
- `pre_init_metadata_pointer_mint` — 234 bytes: a zeroed 82-byte base, the 83-byte
  padding, an `AccountType::Uninitialized` byte, and one MetadataPointer TLV entry.
  Extension initializers run before `InitializeMint`, so this is what a mint looks
  like between `InitializeMetadataPointer` and the instruction that initializes its
  base. Reproduced from the official interface crate's `unpack_uninitialized` /
  `init_extension` path. The program does not require extension and base
  initialization to occur in one transaction, so this state can persist across
  transactions. The current mainnet corpus has no such capture, and the node's
  `jsonParsed` decoder excludes uninitialized bases.
- `pre_init_immutable_owner_account` — 170 bytes: the token-account half of the same
  lifecycle stage, an `InitializeImmutableOwner` before `InitializeAccount`.
  Reproduced the same way, for the same reason.
- `pre_init_transfer_fee_and_pointer_mint` — 346 bytes: two initializers already run
  before the base, TransferFeeConfig then MetadataPointer, so the TLV chain rather
  than a single entry is walked at this lifecycle stage. Reproduced the same way.
- `multisig_length_mint` — 357 bytes: the real PYUSD base mint state, a
  MetadataPointer, and a TokenMetadata whose 37-character name lands the account
  exactly on `Multisig::LEN`. The program's `adjust_len_for_multisig` allocates two
  extra zero bytes at that size, so this is what such an account looks like on
  chain, and it is the one length where sizing and writing must not agree with the
  naive sum. Synthesised from the PYUSD capture rather than captured: the boundary
  is a function of the name length, so no real mint need sit on it.
- `extension_free_token_account` — the first 165 bytes of `confidential_account`,
  the same shape for `Account::LEN`. It is also the last length at which a *mint*'s
  remainder is too short to hold the account-type byte, so the two readers
  deliberately disagree about it: the account reader decodes it, the mint reader
  rejects it.

These bootstrap captures predate slot/date metadata. The PYUSD address, complete 866-byte
layout, and embedded metadata are independently pinned as real mainnet data by
[Wormhole at e3e9e696](https://github.com/wormhole-foundation/wormhole/blob/e3e9e69686b668ee00b58b676081ae2c10f7babd/solana/modules/token_bridge/token_metadata_parser/src/lib.rs#L584)
and by a full RPC envelope in
[marginfi-v2 at 4bd57850](https://github.com/mrgnlabs/marginfi-v2/blob/4bd57850e689447fdd7bd300c6e2a8553cd9c25f/tests/fixtures/pyusd_mint.json).

## `txSkeleton` — [TransactionSkeletonFuzz](../../java/software/sava/core/tx/TransactionSkeletonFuzz.java)

Bootstrap corpus, plus one regression pair. Real transactions whose
header/offset/length agreement a from-scratch test doesn't assemble, a real
lookup-table account, and the inputs of the one finding closed so far:

- `legacy` — a legacy transaction.
- `versioned_lut` — a versioned transaction using an address lookup table.
- `versioned_trunc` — a truncated versioned transaction.
- `alt_account` — a real address-lookup-table account.
- `no_signers_no_accounts`, `no_signers_two_accounts` — regression pair: legacy
  headers declaring zero required signatures, which no valid message does. The
  fee-payer cross-checks flagged both on 2026-10-07, when `feePayer()` answered
  the blockhash and the included-account parse shifted every key down a slot;
  every parser that resolves a fee payer now refuses the header.
  `NoSignerHeaderTests` is the named regression test and asserts its inputs are
  these bytes.

## Adding a fuzz target

Give it a class with `public static void fuzzerTestOneInput(byte[])`
and no Jazzer imports (so it compiles with the regular test sources), and register it in
the `hardening { fuzz.register("<name>") { ... } }` block with `targetClass`, an optional
`maxLen`, and a `seedCorpus` directory of committed seed inputs
(`layout.projectDirectory.dir("src/test/resources/fuzz/<name>")`, one file per input).
Every target gets a corpus, whatever its input format. For a structured format it is the
*bootstrap* — leaving such a target seedless is the single most common reason a fuzzer
plateaus at low coverage — and for every format it is the *regression* corpus: where a
finding's committed seed lands, replayed inside `check` (and as a killer under PIT) by the
`<Harness>SeedReplayTest` the plugin generates for it. Where neither job applies, record
that with `declineSeedCorpus("<reason>")` instead. Say what each seed pins in the module's
`src/test/resources/fuzz/README.md`, next to the corpus directories and never inside one,
where it would be fed to the harness as a seed. The plugin passes `seedCorpus` to libFuzzer
as a trailing read-only corpus: replayed every run, but only newly interesting inputs are
written back to the writable `build/fuzz/<name>-corpus`. `fuzzAll` derives its task list
from the registrations, so the new target joins the release campaign by itself. Listing
it in `FUZZ_TARGETS` in `.github/workflows/fuzz.yml` is optional and only adds it to that
manual-dispatch exploration run; a listed target in a module the workflow's "Upload
findings" step does not already cover also needs that module's `crash-*`, `oom-*`,
`timeout-*` and `build/fuzz/` paths there.
