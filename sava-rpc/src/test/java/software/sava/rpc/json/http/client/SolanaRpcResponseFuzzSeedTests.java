package software.sava.rpc.json.http.client;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.token.TokenAccount;
import software.sava.rpc.json.http.response.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

/// All but one of the `responses` seeds named here start the fuzzer inside a parser family's
/// accepting path. [SolanaRpcResponseFuzz] tolerates every `RuntimeException`, so its replay
/// stays green when a parser begins to refuse such a seed or the seed is routed to another
/// family; the first test is what fails then. A seed that is not named here, such as the
/// reproducer of a finding, is held to nothing.
final class SolanaRpcResponseFuzzSeedTests {

  private static byte[] committedSeed(final String name) throws IOException {
    try (final var in = SolanaRpcResponseFuzzSeedTests.class.getResourceAsStream("/fuzz/responses/" + name)) {
      assertNotNull(in, "seed " + name + " is committed");
      return in.readAllBytes();
    }
  }

  private static Object parse(final String seed) throws IOException {
    final byte[] data = committedSeed(seed);
    return assertDoesNotThrow(() -> SolanaRpcResponseFuzz.parse(data), seed);
  }

  private static Object first(final Object list) {
    return assertInstanceOf(List.class, list).getFirst();
  }

  @Test
  void eachSeedIsAcceptedByTheFamilyItIsFor() throws IOException {
    assertInstanceOf(AccountInfo.class, parse("account_info"));
    final var tokenAccount = assertInstanceOf(AccountInfo.class, first(parse("token_accounts")));
    assertInstanceOf(TokenAccount.class, tokenAccount.data());
    assertInstanceOf(Tx.class, parse("transaction"));
    assertInstanceOf(Block.class, parse("block_accounts"));
    assertInstanceOf(TxSimulation.class, parse("tx_simulation"));
    assertInstanceOf(VoteAccounts.class, parse("vote_accounts"));
    assertInstanceOf(VoteAccounts.class, parse("vote_accounts_alpenglow_marker"));
    assertInstanceOf(TxStatus.class, first(parse("sig_statuses")));
    assertInstanceOf(LatestBlockHash.class, parse("latest_blockhash"));
    assertInstanceOf(ClusterNode.class, first(parse("cluster_nodes")));
    assertFalse(assertInstanceOf(Map.class, parse("leader_schedule")).isEmpty());
    assertInstanceOf(Supply.class, parse("supply"));
    assertInstanceOf(EpochInfo.class, parse("epoch_info"));
    assertInstanceOf(NodeHealth.class, parse("node_health_behind"));
  }

  /// The one seed that is an error envelope, under a non-2xx status: the caller gets the
  /// JSON-RPC error it carries. Every family behind the JSON-RPC gate throws it alike, so this
  /// does not say which of them the seed selects.
  @Test
  void theErrorEnvelopeSeedIsThrownAsItsJsonRpcError() throws IOException {
    final byte[] data = committedSeed("error_503");
    final var error = assertThrowsExactly(JsonRpcException.class, () -> SolanaRpcResponseFuzz.parse(data));
    assertEquals(-32602, error.code());
    assertEquals(OptionalInt.of(503), error.httpStatus());
  }
}
