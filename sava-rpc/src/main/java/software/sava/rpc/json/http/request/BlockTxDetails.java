package software.sava.rpc.json.http.request;

/// The `transactionDetails` of a `getBlock` request, agave's `TransactionDetails`, named on the
/// wire by each constant's own name.
public enum BlockTxDetails {

  /// Every transaction as serialized bytes with its full status metadata; see
  /// [software.sava.rpc.json.http.response.BlockTx#data()].
  full,
  /// Neither transactions nor signatures.
  none,
  /// Only the transaction signatures; see [software.sava.rpc.json.http.response.Block#signatures()].
  signatures,
  /// Each transaction's signatures and annotated account keys with reduced status metadata, and
  /// no instruction payloads; see [software.sava.rpc.json.http.response.BlockTx#accountKeys()].
  /// The request names the highest transaction version the client reads in this shape, which the
  /// node enforces for this mode as well. It is lower than `full`'s: a block that holds a v2
  /// transaction is served in `full` and refused here.
  accounts
}
