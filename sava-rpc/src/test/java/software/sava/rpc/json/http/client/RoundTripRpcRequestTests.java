package software.sava.rpc.json.http.client;

import org.junit.jupiter.api.Test;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.meta.AccountMeta;
import software.sava.core.accounts.token.TokenAccount;
import software.sava.core.encoding.Base58;
import software.sava.core.encoding.ByteUtil;
import software.sava.core.rpc.Filter;
import software.sava.core.tx.Instruction;
import software.sava.core.tx.Transaction;
import software.sava.core.tx.TransactionSkeleton;
import software.sava.rpc.json.http.request.BlockTxDetails;
import software.sava.rpc.json.http.request.Commitment;
import software.sava.rpc.json.http.request.LargestAccountsFilter;
import software.sava.rpc.json.http.response.AccountInfo;
import software.sava.rpc.json.http.response.Context;
import software.sava.rpc.json.http.response.IxError;
import software.sava.rpc.json.http.response.TransactionError;
import software.sava.rpc.json.http.response.Tx;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static software.sava.rpc.json.http.client.ParseRpcResponseTests.readFileString;
import static software.sava.rpc.json.http.client.ParseRpcResponseTests.readJsonFile;

final class RoundTripRpcRequestTests extends RpcRequestTests {

  /// A well-formed system transfer, signed deterministically from `seedFill`, for the tests that
  /// submit or simulate a transaction string. The literals first committed beside them were not
  /// valid serialized transactions: two failed agave's deserialization outright, one deserialized
  /// only because agave reads a prefix and ignored its trailing bytes, and one was not base64. The
  /// blockhash is derived from the seed and is never a recent one, so nothing built here can land.
  static String signedTransfer(final int seedFill, final long lamports) {
    final byte[] seed = new byte[32];
    Arrays.fill(seed, (byte) seedFill);
    final var signer = Signer.createFromPrivateKey(seed);
    final byte[] data = new byte[12];
    data[0] = 2; // the system program's transfer instruction
    ByteUtil.putInt64LE(data, 4, lamports);
    final var transaction = Transaction.createTx(
        AccountMeta.createFeePayer(signer.publicKey()),
        List.of(Instruction.createInstruction(
            PublicKey.fromBase58Encoded("11111111111111111111111111111111"),
            List.of(
                AccountMeta.createFeePayer(signer.publicKey()),
                AccountMeta.createWrite(PublicKey.fromBase58Encoded("83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri"))
            ),
            data
        ))
    );
    final byte[] blockHash = new byte[32];
    blockHash[0] = (byte) seedFill;
    return transaction.signAndBase64Encode(blockHash, signer);
  }

  @Test
  void getHealth() {
    registerRequest("""
        {"jsonrpc":"2.0","id":1,"method":"getHealth"}""", """
        {"jsonrpc":"2.0","error":{"code":-32005,"message":"Node is unhealthy","data":{"numSlotsBehind":null}},"id":1698251465713}"""
    );

    final var nodeHealth = rpcClient.getHealth().join();
    assertEquals(-32005, nodeHealth.code());
    assertEquals(0, nodeHealth.numSlotsBehind());
    assertEquals("Node is unhealthy", nodeHealth.message());

    registerRequest("""
        {"jsonrpc":"2.0","id":1,"method":"getHealth"}""", """
        {"jsonrpc":"2.0","error":{"code":-32005,"message":"Node is behind by 42 slots","data":{"numSlotsBehind":42}},"id":1}"""
    );
    final var behind = rpcClient.getHealth().join();
    assertEquals(-32005, behind.code());
    assertEquals(42, behind.numSlotsBehind());
    assertEquals("Node is behind by 42 slots", behind.message());

    // Skip response handling.
    registerRequest("""
        {"jsonrpc":"2.0","id":1,"method":"getHealth"}""");
    assertNull(rpcClient.getHealth().join());
  }

  @Test
  @SuppressWarnings("removal")
  void getAccountInfo() {
    registerRequest("""
        {"jsonrpc":"2.0","id":101,"method":"getAccountInfo","params":["7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r",{"encoding":"base64","commitment":"confirmed","minContextSlot":1000,"dataSlice":{"offset":88,"length":32}}]}""", """
        {"jsonrpc":"2.0","id":1742866771486,"result":{"context":{"slot":328984397,"apiVersion":"2.1.9"},"value":{"lamports":7182720,"data":["CR5z0XpVJtRI5Ymupa/nwizWHFtmqGpCerJiMJUU5Vw=","base64"],"owner":"LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo","executable":false,"rentEpoch":18446744073709551615,"space":904}}}"""
    );

    registerRequest("""
        {"jsonrpc":"2.0","id":102,"method":"getAccountInfo","params":["7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r",{"encoding":"base64","commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","id":1742867256946,"result":{"context":{"slot":328985609,"apiVersion":"2.1.9"},"value":{"lamports":7182720,"data":["IQsxYrVlsQ0QJx4AWAKIE8DUAQDgkwQAeFX+/4iqAQD0AQAAAAAAALoEAAC6BAAAIEIAAAAAAACZCuJnAAAAAAAAAAAAAAAA/QQAACBCAAAEAAABECcAAAkec9F6VSbUSOWJrqWv58Is1hxbZqhqQnqyYjCVFOVcxvp6877brTo9ZfNqq8l0MbG75MLS9uDkfKYCA0UvXWFoEybzQegBQQUKNAmPyVJWyzXz5ImKF+3P+3n3XueHs4Ivcaabwzb5Xwz716AtZNyfeliY7G4hkFwJfcvp+vHCiFs8AAAAAADRw+TPAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIN67mXD/3ERICDqyDFckHxEM9KyOJy5hDgOnlZKbrLsAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAPD//w8AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAhqamcAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAC4v0fKdeC+80liZjCG34Ji0oU0a0dkfbAIYIU61nxeLgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==","base64"],"owner":"LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo","executable":false,"rentEpoch":18446744073709551615,"space":904}}}"""
    );

    var accountInfo = rpcClient.getAccountInfo(
        BigInteger.valueOf(1000),
        32, 88,
        PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r")
    ).join();

    assertEquals(new Context(328984397, "2.1.9"), accountInfo.context());
    assertEquals("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r", accountInfo.pubKey().toBase58());
    assertEquals("LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo", accountInfo.owner().toBase58());
    byte[] data = accountInfo.data();
    assertEquals(32, data.length);
    assertEquals("cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", PublicKey.readPubKey(data).toString());

    accountInfo = rpcClient.getAccountInfo(
        PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r")
    ).join();

    assertEquals(new Context(328985609, "2.1.9"), accountInfo.context());
    assertEquals("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r", accountInfo.pubKey().toBase58());
    assertEquals("LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo", accountInfo.owner().toBase58());
    data = accountInfo.data();
    assertEquals(904, data.length);
    assertEquals("cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", PublicKey.readPubKey(data, 88).toString());
  }

  private static void validateMultipleAccounts(final List<AccountInfo<byte[]>> accounts) {
    final var rentEpoch = new BigInteger("18446744073709551615");
    var accountInfo = accounts.getFirst();
    assertEquals("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r", accountInfo.pubKey().toBase58());
    assertEquals("LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo", accountInfo.owner().toBase58());
    assertEquals(rentEpoch, accountInfo.rentEpoch());
    assertEquals(7182720, accountInfo.lamports());

    final var context = accountInfo.context();
    assertEquals("2.1.9", context.apiVersion());
    accounts.stream().skip(1)
        .filter(Objects::nonNull)
        .map(AccountInfo::context)
        .forEach(_context -> assertEquals(context, _context));

    accountInfo = accounts.getLast();
    assertEquals("5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6", accountInfo.pubKey().toBase58());
    assertEquals("LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo", accountInfo.owner().toBase58());
    assertEquals(rentEpoch, accountInfo.rentEpoch());
    assertEquals(161492326, accountInfo.lamports());

    for (final var account : accounts) {
      if (account != null) {
        assertFalse(account.executable());
      }
    }
  }

  private void validateCompleteMultipleAccounts(final List<AccountInfo<byte[]>> accounts) {
    validateMultipleAccounts(accounts);

    var accountInfo = accounts.getFirst();
    byte[] data = accountInfo.data();
    assertEquals(904, data.length);
    assertEquals(accountInfo.space(), data.length);
    assertEquals("cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", PublicKey.readPubKey(data, 88).toString());

    accountInfo = accounts.getLast();
    data = accountInfo.data();
    assertEquals(904, data.length);
    assertEquals(accountInfo.space(), data.length);
    assertEquals("So11111111111111111111111111111111111111112", PublicKey.readPubKey(data, 88).toBase58());
  }

  @Test
  @SuppressWarnings("removal")
  void getMultipleAccounts() {
    registerRequest("""
        {"jsonrpc":"2.0","id":201,"method":"getMultipleAccounts","params":[["7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r","5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6"],{"encoding":"base64","commitment":"confirmed","minContextSlot":1000,"dataSlice":{"offset":88,"length":32}}]}""", """
        {"jsonrpc":"2.0","id":1742865650193,"result":{"context":{"slot":328981577,"apiVersion":"2.1.9"},"value":[{"lamports":7182720,"data":["CR5z0XpVJtRI5Ymupa/nwizWHFtmqGpCerJiMJUU5Vw=","base64"],"owner":"LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo","executable":false,"rentEpoch":18446744073709551615,"space":904},{"lamports":161492326,"data":["BpuIV/6rgYT7aH9jRhjANdrEOdwa6ztVmKDwAAAAAAE=","base64"],"owner":"LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo","executable":false,"rentEpoch":18446744073709551615,"space":904}]}}"""
    );

    var accounts = rpcClient.getAccounts(
        Commitment.CONFIRMED,
        BigInteger.valueOf(1000),
        32, 88,
        List.of(
            PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r"),
            PublicKey.fromBase58Encoded("5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6")
        )
    ).join();

    assertEquals(2, accounts.size());
    validateMultipleAccounts(accounts);
    var accountInfo = accounts.getFirst();
    byte[] data = accountInfo.data();
    assertEquals(32, data.length);
    assertEquals("cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", PublicKey.readPubKey(data).toString());

    accountInfo = accounts.getLast();
    data = accountInfo.data();
    assertEquals(32, data.length);
    assertEquals("So11111111111111111111111111111111111111112", PublicKey.readPubKey(data).toBase58());
    assertEquals(328981577, accountInfo.context().slot());

    registerRequest("""
            {"jsonrpc":"2.0","id":202,"method":"getMultipleAccounts","params":[["7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r","5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6"],{"encoding":"base64","commitment":"confirmed"}]}""",
        readFileString("getMultipleAccounts_1.json")
    );

    accounts = rpcClient.getAccounts(
        List.of(
            PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r"),
            PublicKey.fromBase58Encoded("5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6")
        )
    ).join();

    assertEquals(2, accounts.size());
    validateCompleteMultipleAccounts(accounts);
    assertEquals(328983133, accounts.getFirst().context().slot());

    registerRequest("""
            {"jsonrpc":"2.0","id":203,"method":"getMultipleAccounts","params":[["7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r","11111111111111111111111111111111","5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6"],{"encoding":"base64","commitment":"finalized"}]}""",
        readFileString("getMultipleAccounts_2.json"),
        2
    );

    accounts = rpcClient.getMultipleAccounts(
        Commitment.FINALIZED,
        List.of(
            PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r"),
            PublicKey.NONE,
            PublicKey.fromBase58Encoded("5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6")
        )
    ).join();

    assertEquals(2, accounts.size());
    validateCompleteMultipleAccounts(accounts);
    assertEquals(328983133, accounts.getFirst().context().slot());

    accounts = rpcClient.getAccounts(
        Commitment.FINALIZED,
        List.of(
            PublicKey.fromBase58Encoded("7ubS3GccjhQY99AYNKXjNJqnXjaokEdfdV915xnCb96r"),
            PublicKey.NONE,
            PublicKey.fromBase58Encoded("5rCf1DM8LjKTw4YqhnoLcngyZYeNnQqztScTogYHAS6")
        )
    ).join();

    assertEquals(3, accounts.size());
    assertNull(accounts.get(1));
    validateCompleteMultipleAccounts(accounts);
    assertEquals(328983133, accounts.getFirst().context().slot());
  }

  @Test
  void getInflationReward() {
    registerRequest("""
        {"jsonrpc":"2.0","id":301,"method":"getInflationReward","params":[["BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g"],{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":[{"amount":1854511658,"commission":5,"commissionBps":500,"effectiveSlot":338256000,"epoch":782,"postBalance":2178854057}],"id":1746563243745}"""
    );

    var inflationRewards = rpcClient.getInflationReward(List.of(
            PublicKey.fromBase58Encoded("BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g")
        )
    ).join();
    assertEquals(1, inflationRewards.size());
    var inflationReward = inflationRewards.getFirst();
    assertEquals(1854511658, inflationReward.amount());
    // Basis points supersede the percentage.
    assertEquals(500, inflationReward.commission());
    assertTrue(inflationReward.commissionBps());
    assertEquals(338256000, inflationReward.effectiveSlot());
    assertEquals(782, inflationReward.epoch());
    assertEquals(2178854057L, inflationReward.postBalance());

    registerRequest("""
        {"jsonrpc":"2.0","id":302,"method":"getInflationReward","params":[["BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g"],{"commitment":"confirmed","epoch":781}]}""", """
        {"jsonrpc":"2.0","result":[{"amount":1940761929,"commission":5,"effectiveSlot":337824000,"epoch":781,"postBalance":1967836329}],"id":1746563243746}"""
    );

    inflationRewards = rpcClient.getInflationReward(List.of(
            PublicKey.fromBase58Encoded("BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g")
        ), inflationRewards.getFirst().epoch() - 1
    ).join();
    assertEquals(1, inflationRewards.size());
    inflationReward = inflationRewards.getFirst();
    assertEquals(1940761929, inflationReward.amount());
    assertEquals(5, inflationReward.commission());
    assertFalse(inflationReward.commissionBps());
    assertEquals(337824000, inflationReward.effectiveSlot());
    assertEquals(781, inflationReward.epoch());
    assertEquals(1967836329L, inflationReward.postBalance());

    registerRequest("""
        {"jsonrpc":"2.0","id":303,"method":"getInflationReward","params":[["BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g"],{"commitment":"confirmed","minContextSlot":338256000}]}""", """
        {"jsonrpc":"2.0","result":[{"amount":1854511658,"commission":5,"effectiveSlot":338256000,"epoch":782,"postBalance":2178854057}],"id":1746563243747}"""
    );

    inflationRewards = rpcClient.getInflationReward(Commitment.CONFIRMED, List.of(
            PublicKey.fromBase58Encoded("BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g")
        ), BigInteger.valueOf(338256000)
    ).join();
    assertEquals(1, inflationRewards.size());
    assertEquals(782, inflationRewards.getFirst().epoch());
  }

  /// Recorded against devnet on 2026-07-13, where SIMD-0291 is active: the commission is served
  /// only in basis points.
  @Test
  void getInflationRewardWithCommissionBasisPoints() {
    registerRequest("""
        {"jsonrpc":"2.0","id":305,"method":"getInflationReward","params":[["vgcDar2pryHvMgPkKaZfh8pQy4BJxv7SpwUG7zinWjG"],{"commitment":"finalized","epoch":1100}]}""", """
        {"jsonrpc":"2.0","result":[{"amount":51726733407728,"commission":null,"commissionBps":9500,"effectiveSlot":475632000,"epoch":1100,"postBalance":23722174330619752}],"id":1}"""
    );

    final var inflationRewards = rpcClient.getInflationReward(Commitment.FINALIZED, List.of(
            PublicKey.fromBase58Encoded("vgcDar2pryHvMgPkKaZfh8pQy4BJxv7SpwUG7zinWjG")
        ), 1_100
    ).join();

    assertEquals(1, inflationRewards.size());
    final var inflationReward = inflationRewards.getFirst();
    assertEquals(1_100, inflationReward.epoch());
    assertEquals(475_632_000L, inflationReward.effectiveSlot());
    assertEquals(51_726_733_407_728L, inflationReward.amount());
    assertEquals(23_722_174_330_619_752L, inflationReward.postBalance());
    // The percentage is served as null by nodes which serve basis points.
    assertEquals(9_500, inflationReward.commission());
    assertTrue(inflationReward.commissionBps());
  }

  /// JSON object members are unordered: the basis points take precedence over the percentage
  /// whichever is served first.
  @Test
  void getInflationRewardPrefersCommissionBasisPoints() {
    final var request = """
        {"jsonrpc":"2.0","id":306,"method":"getInflationReward","params":[["CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1"],{"commitment":"confirmed"}]}""";
    final var votePubKey = PublicKey.fromBase58Encoded("CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1");

    registerRequest(request, """
        {"jsonrpc":"2.0","result":[{"amount":1854511658,"commission":5,"commissionBps":500,"effectiveSlot":338256000,"epoch":782,"postBalance":2178854057}],"id":1}"""
    );
    var inflationReward = rpcClient.getInflationReward(List.of(votePubKey)).join().getFirst();
    assertEquals(500, inflationReward.commission());
    assertTrue(inflationReward.commissionBps());

    registerRequest(request, """
        {"jsonrpc":"2.0","result":[{"amount":1854511658,"commissionBps":500,"commission":5,"effectiveSlot":338256000,"epoch":782,"postBalance":2178854057}],"id":1}"""
    );
    inflationReward = rpcClient.getInflationReward(List.of(votePubKey)).join().getFirst();
    assertEquals(500, inflationReward.commission());
    assertTrue(inflationReward.commissionBps());
  }

  /// Recorded against mainnet on 2026-07-13 for the largest staked validator.
  @Test
  void getInflationRewardWithEpochAndMinContextSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":304,"method":"getInflationReward","params":[["CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1"],{"commitment":"finalized","epoch":1000,"minContextSlot":1}]}""", """
        {"jsonrpc":"2.0","id":1783954356076,"result":[{"epoch":1000,"effectiveSlot":432432000,"amount":342915536456,"postBalance":5851653580287,"commission":7}]}"""
    );

    final var inflationRewards = rpcClient.getInflationReward(Commitment.FINALIZED, List.of(
            PublicKey.fromBase58Encoded("CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1")
        ), 1_000, BigInteger.ONE
    ).join();

    assertEquals(1, inflationRewards.size());
    final var inflationReward = inflationRewards.getFirst();
    assertEquals(1_000, inflationReward.epoch());
    assertEquals(432_432_000L, inflationReward.effectiveSlot());
    assertEquals(342_915_536_456L, inflationReward.amount());
    assertEquals(5_851_653_580_287L, inflationReward.postBalance());
    assertEquals(7, inflationReward.commission());
    assertFalse(inflationReward.commissionBps());
  }

  @Test
  void unorderedContextAndValue() {
    final var account = PublicKey.fromBase58Encoded("BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g");
    final var request = """
        {"jsonrpc":"2.0","id":701,"method":"getBalance","params":["BDn3HiXMTym7ZQofWFxDb7ZGQX6GomQzJYKfytTAqd5g",{"commitment":"confirmed"}]}""";

    // Solana RPC nodes serve the context first.
    registerRequest(request, """
        {"jsonrpc":"2.0","result":{"context":{"slot":432480512,"apiVersion":"2.1.9"},"value":123456},"id":1}"""
    );
    var lamports = rpcClient.getBalance(account).join();
    assertEquals(432480512L, lamports.context().slot());
    assertEquals("2.1.9", lamports.context().apiVersion());
    assertEquals(123456, lamports.lamports());

    // JSON object members are unordered, e.g. the compression indexer's getValidityProof.
    registerRequest(request, """
        {"jsonrpc":"2.0","result":{"value":123456,"context":{"slot":432480512,"apiVersion":"2.1.9"}},"id":1}"""
    );
    lamports = rpcClient.getBalance(account).join();
    assertEquals(432480512L, lamports.context().slot());
    assertEquals("2.1.9", lamports.context().apiVersion());
    assertEquals(123456, lamports.lamports());

    // Unknown fields are skipped regardless of their position.
    registerRequest(request, """
        {"jsonrpc":"2.0","result":{"unknown":{"value":1},"value":123456,"context":{"slot":432480512}},"id":1}"""
    );
    lamports = rpcClient.getBalance(account).join();
    assertEquals(432480512L, lamports.context().slot());
    assertEquals(123456, lamports.lamports());
  }

  @Test
  void getLargestAccountsWithFilter() {
    registerRequest("""
        {"jsonrpc":"2.0","id":401,"method":"getLargestAccounts","params":[{"commitment":"confirmed","filter":"circulating"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":54},"value":[{"lamports":999974,"address":"99P8ZgtJYe1buSK8JXkvpLh8xPsCFuLYhz9hQFNw93WJ"}]},"id":1}"""
    );

    final var accounts = rpcClient.getLargestAccounts(LargestAccountsFilter.CIRCULATING).join();
    assertEquals(1, accounts.size());
    final var account = accounts.getFirst();
    assertEquals("99P8ZgtJYe1buSK8JXkvpLh8xPsCFuLYhz9hQFNw93WJ", account.addressKey().toBase58());
    assertEquals(999974, account.lamports());
  }

  /// Recorded against mainnet on 2026-07-13 for the largest staked validator.
  @Test
  void getVoteAccountsWithDelinquentParams() {
    registerRequest("""
        {"jsonrpc":"2.0","id":501,"method":"getVoteAccounts","params":[{"commitment":"confirmed","votePubkey":"CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1","keepUnstakedDelinquents":true,"delinquentSlotDistance":128}]}""", """
        {"jsonrpc":"2.0","result":{"current":[{"activatedStake":16395628327252359,"commission":7,"epochCredits":[[997,2287361651,2280478188],[998,2294237959,2287361651],[999,2301133228,2294237959],[1000,2308040079,2301133228],[1001,2311757453,2308040079]],"epochVoteAccount":true,"inflationRewardsCommissionBps":700,"lastVote":432664432,"nodePubkey":"Fd7btgySsrjuo25CJCj7oE7VPMyezDhnx7pZkj2v69Nk","rootSlot":432664401,"votePubkey":"CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1"}],"delinquent":[]},"id":1783954356074}"""
    );

    final var voteAccounts = rpcClient.getVoteAccounts(
        Commitment.CONFIRMED,
        PublicKey.fromBase58Encoded("CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1"),
        true,
        BigInteger.valueOf(128)
    ).join();

    assertTrue(voteAccounts.delinquent().isEmpty());
    assertEquals(1, voteAccounts.current().size());
    final var voteAccount = voteAccounts.current().getFirst();
    assertEquals("CcaHc2L43ZWjwCHART3oZoJvHLAe9hzT2DJNUpBzoTN1", voteAccount.voteKey().toBase58());
    assertEquals("Fd7btgySsrjuo25CJCj7oE7VPMyezDhnx7pZkj2v69Nk", voteAccount.nodeKey().toBase58());
    assertEquals(16_395_628_327_252_359L, voteAccount.activatedStake());
    assertTrue(voteAccount.epochVoteAccount());
    assertEquals(7, voteAccount.commission());
    assertEquals(OptionalInt.of(700), voteAccount.inflationRewardsCommissionBps());
    assertEquals(432_664_432L, voteAccount.lastVote());
    assertEquals(432_664_401L, voteAccount.rootSlot());
    assertEquals(5, voteAccount.epochCredits().size());
    final var epochCredits = voteAccount.epochCredits().getLast();
    assertEquals(1_001, epochCredits.epoch());
    assertEquals(2_311_757_453L, epochCredits.credits());
    assertEquals(2_308_040_079L, epochCredits.previousCredits());
  }

  @Test
  void getSignaturesForAddressWithMinContextSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":601,"method":"getSignaturesForAddress","params":["Vote111111111111111111111111111111111111111",{"commitment":"confirmed","limit":10,"before":"5nLi8m72bU6PBcz4Xrk23P6KTGy9ufF92kZiQXjTv9ELgkUxrNaiCGhMF4vh6RAcisw9DEQWJt9ogM3G2uCuwwV7","until":"323Ag4J69gagBt3neUvajNauMydiXZTmXYSfdK5swWcK1iwCUypcXv45UFcy5PTt136G9gtQ45oyPJRs1f2zFZ3v","minContextSlot":1000}]}""", """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );

    final var signatures = rpcClient.getSignaturesForAddress(
        Commitment.CONFIRMED,
        PublicKey.fromBase58Encoded("Vote111111111111111111111111111111111111111"),
        10,
        "5nLi8m72bU6PBcz4Xrk23P6KTGy9ufF92kZiQXjTv9ELgkUxrNaiCGhMF4vh6RAcisw9DEQWJt9ogM3G2uCuwwV7",
        "323Ag4J69gagBt3neUvajNauMydiXZTmXYSfdK5swWcK1iwCUypcXv45UFcy5PTt136G9gtQ45oyPJRs1f2zFZ3v",
        BigInteger.valueOf(1000)
    ).join();
    assertTrue(signatures.isEmpty());
  }

  /// Recorded against mainnet on 2026-07-13. Optional parameters are omitted from the request,
  /// and the transactions of the response failed.
  @Test
  void getSignaturesForAddressWithoutOptionalParams() {
    registerRequest("""
        {"jsonrpc":"2.0","id":602,"method":"getSignaturesForAddress","params":["JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4",{"commitment":"confirmed","limit":2}]}""", """
        {"jsonrpc":"2.0","id":1783954356075,"result":[{"signature":"37WCFMoxTUHGp7TtRYLcZFKiv984i6gKzEWUMh7mMJM5CWTHvjmgZHycJBxQkEF8ULfnNouHy4M24XYx3beBCQXE","slot":432664433,"err":{"InstructionError":[3,{"Custom":1}]},"memo":null,"blockTime":1783954355,"confirmationStatus":"confirmed"},{"signature":"3gXKAM4fjZn9uWr2kyKtFwNYwXateenhqrPo6LczbL3iZETEiYxKaMqEKhSz4mXFT4SvTYC8FpEAmnCxNNprF8Mi","slot":432664433,"err":{"InstructionError":[3,{"Custom":1}]},"memo":null,"blockTime":1783954355,"confirmationStatus":"confirmed"}]}"""
    );

    final var signatures = rpcClient.getSignaturesForAddress(
        Commitment.CONFIRMED,
        PublicKey.fromBase58Encoded("JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"),
        2,
        null,
        null,
        null
    ).join();

    assertEquals(2, signatures.size());
    final var signature = signatures.getFirst();
    assertEquals("37WCFMoxTUHGp7TtRYLcZFKiv984i6gKzEWUMh7mMJM5CWTHvjmgZHycJBxQkEF8ULfnNouHy4M24XYx3beBCQXE", signature.signature());
    assertEquals(432_664_433L, signature.slot());
    assertEquals(1_783_954_355L, signature.blockTime().orElseThrow());
    assertEquals(Commitment.CONFIRMED, signature.confirmationStatus());
    assertNull(signature.memo());

    final var instructionError = assertInstanceOf(TransactionError.InstructionError.class, signature.transactionError());
    assertEquals(3, instructionError.ixIndex());
    final var customError = assertInstanceOf(IxError.Custom.class, instructionError.ixError());
    assertEquals(1, customError.error());

    // Not served by every node, e.g. providers which index signatures themselves.
    assertTrue(signature.transactionIndex().isEmpty());
  }

  /// Recorded against the public mainnet node on 2026-07-13, which serves the transaction index.
  @Test
  void getSignaturesForAddressWithTransactionIndex() {
    registerRequest("""
        {"jsonrpc":"2.0","id":603,"method":"getSignaturesForAddress","params":["Vote111111111111111111111111111111111111111",{"commitment":"confirmed","limit":2}]}""", """
        {"jsonrpc":"2.0","result":[{"blockTime":1783956442,"confirmationStatus":"confirmed","err":null,"memo":null,"signature":"syquLMPbA3Td2BCBxTkRgjUtwEJhpxUyBXcS6Pczf4zW1AXKWMARUDoRdGvVXGvH2rsFYqFBWgd6cjre8L4uFH5","slot":432669498,"transactionIndex":1236},{"blockTime":1783956442,"confirmationStatus":"confirmed","err":null,"memo":null,"signature":"2wGjjWacyNDcDTJoD6wvMcnEmq9Fvwx22RvnCf1AA8Uc71GTEc3FdYpndEA3BW49xa3D6zh4NtAMVZSpLJyFZxjg","slot":432669498,"transactionIndex":1235}],"id":1}"""
    );

    final var signatures = rpcClient.getSignaturesForAddress(
        Commitment.CONFIRMED,
        PublicKey.fromBase58Encoded("Vote111111111111111111111111111111111111111"),
        2
    ).join();

    assertEquals(2, signatures.size());
    final var signature = signatures.getFirst();
    assertEquals(432_669_498L, signature.slot());
    assertEquals(OptionalInt.of(1_236), signature.transactionIndex());
    assertNull(signature.transactionError());
    assertEquals(OptionalInt.of(1_235), signatures.getLast().transactionIndex());
  }

  @Test
  void getBalance() {
    registerRequest("""
        {"jsonrpc":"2.0","id":701,"method":"getBalance","params":["83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri",{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":1},"value":88849814690250},"id":1}"""
    );

    final var balance = rpcClient.getBalance(
        PublicKey.fromBase58Encoded("83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri")
    ).join();
    assertEquals(88849814690250L, balance.lamports());
    assertEquals(1L, balance.context().slot());
  }

  @Test
  void getBlockHeight() {
    registerRequest("""
        {"jsonrpc":"2.0","id":711,"method":"getBlockHeight","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":1233,"id":1}"""
    );

    assertEquals(1233L, rpcClient.getBlockHeight().join().height());
  }

  @Test
  void getBlocks() {
    registerRequest("""
        {"jsonrpc":"2.0","id":721,"method":"getBlocks","params":[5,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":[5,6,7,8,9,10],"id":1}"""
    );
    assertArrayEquals(new long[]{5, 6, 7, 8, 9, 10}, rpcClient.getBlocks(5).join());

    registerRequest("""
        {"jsonrpc":"2.0","id":722,"method":"getBlocks","params":[5,10,{"commitment":"finalized"}]}""", """
        {"jsonrpc":"2.0","result":[5,6,7,8,9,10],"id":1}"""
    );
    assertArrayEquals(new long[]{5, 6, 7, 8, 9, 10}, rpcClient.getBlocks(Commitment.FINALIZED, 5, 10).join());

    // The end slot is clamped to a range of 500,000 slots.
    registerRequest("""
        {"jsonrpc":"2.0","id":723,"method":"getBlocks","params":[5,500005,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertEquals(0, rpcClient.getBlocks(5, 600_000).join().length);
  }

  @Test
  void getBlocksWithLimit() {
    registerRequest("""
        {"jsonrpc":"2.0","id":731,"method":"getBlocksWithLimit","params":[5,3,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":[5,6,7],"id":1}"""
    );
    assertArrayEquals(new long[]{5, 6, 7}, rpcClient.getBlocksWithLimit(5, 3).join());

    // The limit is clamped to 500,000 slots.
    registerRequest("""
        {"jsonrpc":"2.0","id":732,"method":"getBlocksWithLimit","params":[5,500000,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertEquals(0, rpcClient.getBlocksWithLimit(5, 600_000).join().length);
  }

  @Test
  void getBlockTime() {
    registerRequest("""
        {"jsonrpc":"2.0","id":741,"method":"getBlockTime","params":[5]}""", """
        {"jsonrpc":"2.0","result":1574721591,"id":1}"""
    );

    assertEquals(Instant.ofEpochSecond(1574721591L), rpcClient.getBlockTime(5).join());
  }

  @Test
  void getBlock() {
    registerRequest("""
        {"jsonrpc":"2.0","id":751,"method":"getBlock","params":[16384,{"encoding":"base64","commitment":"confirmed","transactionDetails":"none","rewards":true}]}""", """
        {"jsonrpc":"2.0","result":{"blockHeight":null,"blockTime":null,"blockhash":"4w2QK5udZJKwXhNcssAEc8mATt8o1ZnFQrzGJg9NGZpz","parentSlot":16383,"previousBlockhash":"PNRrabCwVfJmYdrxtKV4euA5daxsbFtYZEvcZWWxf2e","rewards":[]},"id":1}"""
    );

    var block = rpcClient.getBlock(16384).join();
    assertEquals("4w2QK5udZJKwXhNcssAEc8mATt8o1ZnFQrzGJg9NGZpz", block.blockHash());
    assertEquals(16383L, block.parentSlot());
    assertTrue(block.rewards().isEmpty());

    registerRequest("""
        {"jsonrpc":"2.0","id":752,"method":"getBlock","params":[328284371,{"encoding":"base64","commitment":"finalized","transactionDetails":"signatures","rewards":false}]}""", """
        {"jsonrpc":"2.0","result":{"blockHeight":306538416,"blockTime":1742587108,"blockhash":"4gmejZCH4Hokk3YWmZfKyV1Y1Yj2rkChnejHmEeLSJ3e","parentSlot":328284370,"previousBlockhash":"7q6NkbrNTXnYBA9iS7kHcSDPARbwN5tbG48ZrjWk1czR","signatures":["5rxL9uYfPTYf74JQvLxKTNr2iAzz99Cbdo4tAmWj8m3N85JBMsF6hnA1nWi2f3KsjYJVqGVTx45rgZHFgwjz2mg9"]},"id":1}"""
    );

    block = rpcClient.getBlock(Commitment.FINALIZED, 328284371, BlockTxDetails.signatures, false).join();
    assertEquals(306538416L, block.blockHeight());
    assertEquals(1, block.signatures().size());
    assertEquals("5rxL9uYfPTYf74JQvLxKTNr2iAzz99Cbdo4tAmWj8m3N85JBMsF6hnA1nWi2f3KsjYJVqGVTx45rgZHFgwjz2mg9", block.signatures().getFirst());
  }

  @Test
  void getBlockProductionForIdentity() {
    registerRequest("""
        {"jsonrpc":"2.0","id":761,"method":"getBlockProduction","params":[{"commitment":"confirmed","identity":"5gBsaKoU2AD2E19SQ6HhzpyNhHZUxRadX1BLEnFXY22c","range":{"firstSlot":361584000}}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"apiVersion":"2.3.7","slot":361663684},"value":{"byIdentity":{"5gBsaKoU2AD2E19SQ6HhzpyNhHZUxRadX1BLEnFXY22c":[8,7]},"range":{"firstSlot":361584000,"lastSlot":361663684}}},"id":1}"""
    );

    final var identity = PublicKey.fromBase58Encoded("5gBsaKoU2AD2E19SQ6HhzpyNhHZUxRadX1BLEnFXY22c");
    var production = rpcClient.getBlockProduction(identity, 361584000L).join();
    assertEquals(361584000L, production.firstSlot());
    assertEquals(361663684L, production.lastSlot());
    final var info = production.leaderInfoMap().get(identity);
    assertEquals(8, info.numSlots());
    assertEquals(7, info.blocksProduced());

    registerRequest("""
        {"jsonrpc":"2.0","id":762,"method":"getBlockProduction","params":[{"commitment":"confirmed","range":{"firstSlot":361584000}}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"apiVersion":"2.3.7","slot":361663684},"value":{"byIdentity":{"5gBsaKoU2AD2E19SQ6HhzpyNhHZUxRadX1BLEnFXY22c":[8,7]},"range":{"firstSlot":361584000,"lastSlot":361663684}}},"id":1}"""
    );

    production = rpcClient.getBlockProduction(361584000L).join();
    assertEquals(361584000L, production.firstSlot());
    assertEquals(1, production.leaderInfoMap().size());
  }

  @Test
  void getFeeForMessage() {
    final var base64Msg = "AQABAgIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEBAQAA";
    registerRequest("""
        {"jsonrpc":"2.0","id":771,"method":"getFeeForMessage","params":["%s",{"commitment":"confirmed"}]}""".formatted(base64Msg), """
        {"jsonrpc":"2.0","result":{"context":{"slot":5068},"value":5000},"id":1}"""
    );

    final var feeForMessage = rpcClient.getFeeForMessage(base64Msg).join();
    assertEquals(5000L, feeForMessage.fee());
    assertEquals(5068L, feeForMessage.context().slot());

    // A null value indicates the blockhash from the message has expired or is invalid.
    registerRequest("""
        {"jsonrpc":"2.0","id":772,"method":"getFeeForMessage","params":["%s",{"commitment":"finalized"}]}""".formatted(base64Msg), """
        {"jsonrpc":"2.0","result":{"context":{"slot":5068},"value":null},"id":1}"""
    );
    assertNull(rpcClient.getFeeForMessage(Commitment.FINALIZED, base64Msg).join());
  }

  @Test
  void getFirstAvailableBlock() {
    registerRequest("""
        {"jsonrpc":"2.0","id":781,"method":"getFirstAvailableBlock"}""", """
        {"jsonrpc":"2.0","result":250000,"id":1}"""
    );

    assertEquals(250000L, rpcClient.getFirstAvailableBlock().join());
  }

  @Test
  void getGenesisHash() {
    registerRequest("""
        {"jsonrpc":"2.0","id":791,"method":"getGenesisHash"}""", """
        {"jsonrpc":"2.0","result":"GH7ome3EiwEr7tu9JuTh2dpYWBJK3z69Xm1ZE3MEE6JC","id":1}"""
    );

    assertEquals("GH7ome3EiwEr7tu9JuTh2dpYWBJK3z69Xm1ZE3MEE6JC", rpcClient.getGenesisHash().join());
  }

  @Test
  void getLeaderSchedule() {
    final var identity = PublicKey.fromBase58Encoded("4Qkev8aNZcqFNSRhQzwyLMFSsi94jHqE8WNVTJzTP99F");

    registerRequest("""
        {"jsonrpc":"2.0","id":801,"method":"getLeaderSchedule","params":[null,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":{"4Qkev8aNZcqFNSRhQzwyLMFSsi94jHqE8WNVTJzTP99F":[0,1,2,3]},"id":1}"""
    );

    var schedule = rpcClient.getLeaderSchedule().join();
    assertEquals(1, schedule.size());
    assertArrayEquals(new long[]{0, 1, 2, 3}, schedule.get(identity));

    registerRequest("""
        {"jsonrpc":"2.0","id":802,"method":"getLeaderSchedule","params":[400,{"commitment":"confirmed","identity":"4Qkev8aNZcqFNSRhQzwyLMFSsi94jHqE8WNVTJzTP99F"}]}""", """
        {"jsonrpc":"2.0","result":{"4Qkev8aNZcqFNSRhQzwyLMFSsi94jHqE8WNVTJzTP99F":[0,1,2,3]},"id":1}"""
    );

    schedule = rpcClient.getLeaderSchedule(400, identity).join();
    assertEquals(1, schedule.size());
    assertArrayEquals(new long[]{0, 1, 2, 3}, schedule.get(identity));

    // A null result for an epoch corresponding to a slot which is not present.
    registerRequest("""
        {"jsonrpc":"2.0","id":803,"method":"getLeaderSchedule","params":[999999999,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":null,"id":1}"""
    );
    final var absentSchedule = rpcClient.getLeaderSchedule(999999999L).join();
    assertTrue(absentSchedule.isEmpty());
    assertThrows(UnsupportedOperationException.class,
        () -> absentSchedule.put(identity, new long[]{1}),
        "the null-result sentinel must be immutable just like Map.of()"
    );
  }

  @Test
  void getMaxRetransmitSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":811,"method":"getMaxRetransmitSlot"}""", """
        {"jsonrpc":"2.0","result":1234,"id":1}"""
    );
    assertEquals(1234L, rpcClient.getMaxRetransmitSlot().join());
  }

  @Test
  void getMaxShredInsertSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":812,"method":"getMaxShredInsertSlot"}""", """
        {"jsonrpc":"2.0","result":1234,"id":1}"""
    );
    assertEquals(1234L, rpcClient.getMaxShredInsertSlot().join());
  }

  @Test
  void getMinimumBalanceForRentExemption() {
    registerRequest("""
        {"jsonrpc":"2.0","id":821,"method":"getMinimumBalanceForRentExemption","params":[50]}""", """
        {"jsonrpc":"2.0","result":1238880,"id":1}"""
    );
    assertEquals(1238880L, rpcClient.getMinimumBalanceForRentExemption(50).join());
  }

  @Test
  void getRecentPerformanceSamples() {
    // The limit is clamped to 720 samples.
    registerRequest("""
        {"jsonrpc":"2.0","id":831,"method":"getRecentPerformanceSamples","params":[720]}""", """
        {"jsonrpc":"2.0","result":[{"numNonVoteTransactions":65191,"numSlots":153,"numTransactions":225012,"samplePeriodSecs":60,"slot":361652365}],"id":1}"""
    );

    final var samples = rpcClient.getRecentPerformanceSamples(1_000).join();
    assertEquals(1, samples.size());
    final var sample = samples.getFirst();
    assertEquals(361652365L, sample.slot());
    assertEquals(153L, sample.numSlots());
    assertEquals(225012L, sample.numTransactions());
    assertEquals(65191L, sample.numNonVoteTransaction());
    assertEquals(60, sample.samplePeriodSecs());
  }

  @Test
  void getRecentPrioritizationFeesForAccounts() {
    registerRequest("""
        {"jsonrpc":"2.0","id":841,"method":"getRecentPrioritizationFees","params":[["CxELquR1gPP8wHe33gZ4QxqGB3sZ9RSwsJ2KshVewkFY"]]}""", """
        {"jsonrpc":"2.0","result":[{"slot":348125,"prioritizationFee":1000}],"id":1}"""
    );

    final var fees = rpcClient.getRecentPrioritizationFees(List.of(
        PublicKey.fromBase58Encoded("CxELquR1gPP8wHe33gZ4QxqGB3sZ9RSwsJ2KshVewkFY")
    )).join();
    assertEquals(1, fees.size());
    assertEquals(348125L, fees.getFirst().slot());
    assertEquals(1000L, fees.getFirst().prioritizationFee());
  }

  @Test
  void getSignaturesForAddressBeforeAndUntil() {
    final var address = PublicKey.fromBase58Encoded("Vote111111111111111111111111111111111111111");
    final var sig = "5nLi8m72bU6PBcz4Xrk23P6KTGy9ufF92kZiQXjTv9ELgkUxrNaiCGhMF4vh6RAcisw9DEQWJt9ogM3G2uCuwwV7";

    registerRequest("""
        {"jsonrpc":"2.0","id":851,"method":"getSignaturesForAddress","params":["Vote111111111111111111111111111111111111111",{"commitment":"confirmed","limit":25,"before":"%s"}]}""".formatted(sig), """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertTrue(rpcClient.getSignaturesForAddressBefore(address, 25, sig).join().isEmpty());

    registerRequest("""
        {"jsonrpc":"2.0","id":852,"method":"getSignaturesForAddress","params":["Vote111111111111111111111111111111111111111",{"commitment":"confirmed","limit":25,"until":"%s"}]}""".formatted(sig), """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertTrue(rpcClient.getSignaturesForAddressUntil(address, 25, sig).join().isEmpty());

    // The limit is clamped to 1,000 signatures.
    registerRequest("""
        {"jsonrpc":"2.0","id":853,"method":"getSignaturesForAddress","params":["Vote111111111111111111111111111111111111111",{"commitment":"confirmed","limit":1000}]}""", """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertTrue(rpcClient.getSignaturesForAddress(address, 5_000).join().isEmpty());
  }

  @Test
  void getSignatureStatusesRoundTrip() {
    final var sig1 = "5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW";
    final var sig2 = "5j7s6NiJS3JAkvgkoc18WVAsiSaci2pxB2A6ueCJP4tprA2TFg9wSyTLeYouxPBJEMzJinENTkpA52YStRW5Dia7";

    registerRequest("""
        {"jsonrpc":"2.0","id":861,"method":"getSignatureStatuses","params":[["%s","%s"],{"searchTransactionHistory":true}]}""".formatted(sig1, sig2), """
        {"jsonrpc":"2.0","result":{"context":{"slot":82},"value":[{"slot":48,"confirmations":null,"err":null,"status":{"Ok":null},"confirmationStatus":"finalized"},null]},"id":1}"""
    );

    final var statusMap = rpcClient.getSignatureStatuses(List.of(sig1, sig2), true).join();
    assertEquals(2, statusMap.size());

    final var status = statusMap.get(sig1);
    assertEquals(48L, status.slot());
    assertTrue(status.confirmations().isEmpty());
    assertNull(status.error());
    assertEquals(Commitment.FINALIZED, status.confirmationStatus());

    assertTrue(statusMap.get(sig2).nil());
  }

  @Test
  void getSigStatusList() {
    final var sig1 = "5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW";
    final var sig2 = "5j7s6NiJS3JAkvgkoc18WVAsiSaci2pxB2A6ueCJP4tprA2TFg9wSyTLeYouxPBJEMzJinENTkpA52YStRW5Dia7";

    registerRequest("""
        {"jsonrpc":"2.0","id":862,"method":"getSignatureStatuses","params":[["%s","%s"],{"searchTransactionHistory":false}]}""".formatted(sig1, sig2), """
        {"jsonrpc":"2.0","result":{"context":{"slot":82},"value":[{"slot":48,"confirmations":null,"err":null,"status":{"Ok":null},"confirmationStatus":"finalized"},{"slot":72,"confirmations":10,"err":null,"status":{"Ok":null},"confirmationStatus":"confirmed"}]},"id":1}"""
    );

    final var statuses = rpcClient.getSigStatusList(List.of(sig1, sig2)).join();
    assertEquals(2, statuses.size());

    var status = statuses.getFirst();
    assertEquals(48L, status.slot());
    assertTrue(status.confirmations().isEmpty());
    assertEquals(Commitment.FINALIZED, status.confirmationStatus());

    status = statuses.getLast();
    assertEquals(72L, status.slot());
    assertEquals(OptionalInt.of(10), status.confirmations());
    assertEquals(Commitment.CONFIRMED, status.confirmationStatus());
  }

  @Test
  void getSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":871,"method":"getSlot","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":1234,"id":1}"""
    );
    assertEquals(1234L, rpcClient.getSlot().join());
  }

  @Test
  void getSlotLeader() {
    registerRequest("""
        {"jsonrpc":"2.0","id":872,"method":"getSlotLeader","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":"ENvAW7JScgYq6o4zKZwewtkzzJgDzuJAFxYasvmEQdpS","id":1}"""
    );
    assertEquals(
        PublicKey.fromBase58Encoded("ENvAW7JScgYq6o4zKZwewtkzzJgDzuJAFxYasvmEQdpS"),
        rpcClient.getSlotLeader().join()
    );
  }

  @Test
  void getSlotLeaders() {
    registerRequest("""
        {"jsonrpc":"2.0","id":873,"method":"getSlotLeaders","params":[100,10]}""", """
        {"jsonrpc":"2.0","result":["ChorusmmK7i1AxXeiTtQgQZhQNiXYU84ULeaYF1EH15n","ChorusmmK7i1AxXeiTtQgQZhQNiXYU84ULeaYF1EH15n","Awes4Tr6TX8JDzEhCZY2QVNimT6iD1zWHzf1vNyGvpLM"],"id":1}"""
    );

    final var leaders = rpcClient.getSlotLeaders(100, 10).join();
    assertEquals(3, leaders.size());
    assertEquals(PublicKey.fromBase58Encoded("ChorusmmK7i1AxXeiTtQgQZhQNiXYU84ULeaYF1EH15n"), leaders.getFirst());
    assertEquals(PublicKey.fromBase58Encoded("Awes4Tr6TX8JDzEhCZY2QVNimT6iD1zWHzf1vNyGvpLM"), leaders.getLast());

    // The limit is clamped to 5,000 leaders.
    registerRequest("""
        {"jsonrpc":"2.0","id":874,"method":"getSlotLeaders","params":[100,5000]}""", """
        {"jsonrpc":"2.0","result":[],"id":1}"""
    );
    assertTrue(rpcClient.getSlotLeaders(100, 6_000).join().isEmpty());
  }

  @Test
  void getStakeMinimumDelegation() {
    registerRequest("""
        {"jsonrpc":"2.0","id":881,"method":"getStakeMinimumDelegation","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":501},"value":1000000000},"id":1}"""
    );

    final var minimumDelegation = rpcClient.getStakeMinimumDelegation().join();
    assertEquals(1000000000L, minimumDelegation.lamports());
    assertEquals(501L, minimumDelegation.context().slot());
  }

  @Test
  void getSupplyExcludingNonCirculatingAccountsList() {
    registerRequest("""
        {"jsonrpc":"2.0","id":891,"method":"getSupply","params":[{"commitment":"finalized","excludeNonCirculatingAccountsList":true}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":1114},"value":{"circulating":16000,"nonCirculating":1000000,"nonCirculatingAccounts":[],"total":1016000}},"id":1}"""
    );

    final var supply = rpcClient.getSupply(Commitment.FINALIZED, true).join();
    assertEquals(16000L, supply.circulating());
    assertEquals(1000000L, supply.nonCirculating());
    assertEquals(1016000L, supply.total());
    assertTrue(supply.nonCirculatingAccountKeys().isEmpty());
  }

  @Test
  void getTokenAccountBalance() {
    registerRequest("""
        {"jsonrpc":"2.0","id":901,"method":"getTokenAccountBalance","params":["7fUAJdStEuGbc3sM84cKRL6yYaaSstyLSU4ve5oovLS7",{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":1114},"value":{"amount":"9864","decimals":2,"uiAmount":98.64,"uiAmountString":"98.64"}},"id":1}"""
    );

    final var balance = rpcClient.getTokenAccountBalance(
        PublicKey.fromBase58Encoded("7fUAJdStEuGbc3sM84cKRL6yYaaSstyLSU4ve5oovLS7")
    ).join();
    assertEquals(new BigInteger("9864"), balance.amount());
    assertEquals(2, balance.decimals());
    assertEquals(new BigDecimal("98.64"), balance.toDecimal());
    assertEquals(1114L, balance.context().slot());
  }

  private void validateTokenAccounts(final List<AccountInfo<TokenAccount>> accounts) {
    assertEquals(32, accounts.size());
    final var first = accounts.getFirst();
    assertEquals(PublicKey.fromBase58Encoded("GN7rkD3UU3HfPDGMBizKoyGfc8m2bCiehsA4G35aYta"), first.pubKey());
    final var tokenAccount = first.data();
    assertEquals(first.pubKey(), tokenAccount.address());
    assertEquals(PublicKey.fromBase58Encoded("5q4WfFbcUggHhsvga263fvqwYhsBpAHkkfkdbY82S5J1"), tokenAccount.owner());
  }

  @Test
  void getTokenAccountsForTokenMintByDelegate() {
    registerRequest("""
            {"jsonrpc":"2.0","id":911,"method":"getTokenAccountsByDelegate","params":["4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T",{"mint":"3wyAj7Rt1TWVPZVteFJPLa26JmLvdb1CAKEFZm3NY75E"},{"commitment":"confirmed","encoding":"base64"}]}""",
        readFileString("getTokenAccountsForProgramByOwner.json")
    );

    final var accounts = rpcClient.getTokenAccountsForTokenMintByDelegate(
        PublicKey.fromBase58Encoded("4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"),
        PublicKey.fromBase58Encoded("3wyAj7Rt1TWVPZVteFJPLa26JmLvdb1CAKEFZm3NY75E")
    ).join();
    validateTokenAccounts(accounts);
  }

  @Test
  void getTokenAccountsForProgramByDelegate() {
    registerRequest("""
            {"jsonrpc":"2.0","id":912,"method":"getTokenAccountsByDelegate","params":["4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T",{"programId":"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"},{"commitment":"confirmed","encoding":"base64"}]}""",
        readFileString("getTokenAccountsForProgramByOwner.json")
    );

    final var accounts = rpcClient.getTokenAccountsForProgramByDelegate(
        PublicKey.fromBase58Encoded("4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"),
        PublicKey.fromBase58Encoded("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    ).join();
    validateTokenAccounts(accounts);
  }

  @Test
  void getTokenAccountsForTokenMintByOwner() {
    registerRequest("""
            {"jsonrpc":"2.0","id":913,"method":"getTokenAccountsByOwner","params":["5q4WfFbcUggHhsvga263fvqwYhsBpAHkkfkdbY82S5J1",{"mint":"2cHr7QS3xfuSV8wdxo3ztuF4xbiarF6Nrgx3qpx3HzXR"},{"commitment":"confirmed","encoding":"base64"}]}""",
        readFileString("getTokenAccountsForProgramByOwner.json")
    );

    final var accounts = rpcClient.getTokenAccountsForTokenMintByOwner(
        PublicKey.fromBase58Encoded("5q4WfFbcUggHhsvga263fvqwYhsBpAHkkfkdbY82S5J1"),
        PublicKey.fromBase58Encoded("2cHr7QS3xfuSV8wdxo3ztuF4xbiarF6Nrgx3qpx3HzXR")
    ).join();
    validateTokenAccounts(accounts);
  }

  @Test
  void getTokenAccountsForProgramByOwner() {
    registerRequest("""
            {"jsonrpc":"2.0","id":914,"method":"getTokenAccountsByOwner","params":["5q4WfFbcUggHhsvga263fvqwYhsBpAHkkfkdbY82S5J1",{"programId":"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"},{"commitment":"confirmed","encoding":"base64"}]}""",
        readFileString("getTokenAccountsForProgramByOwner.json")
    );

    final var accounts = rpcClient.getTokenAccountsForProgramByOwner(
        PublicKey.fromBase58Encoded("5q4WfFbcUggHhsvga263fvqwYhsBpAHkkfkdbY82S5J1"),
        PublicKey.fromBase58Encoded("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    ).join();
    validateTokenAccounts(accounts);
  }

  /// Recorded against the public mainnet node on 2026-07-13, which serves the transaction index.
  @Test
  void getTransactionWithTransactionIndex() {
    final var txSignature = "49aroTSh9ehQ4q5WXXwLWorGcJXmpUkf8ty5nWfjXc6HoB1Grq45nRNxi5ngtRhN7zb9fGnVKM8FvKF9gg5hy8ca";

    registerRequest("""
        {"jsonrpc":"2.0","id":911,"method":"getTransaction","params":["%s",{"commitment":"confirmed","maxSupportedTransactionVersion":2,"encoding":"base64"}]}""".formatted(txSignature), """
        {"jsonrpc":"2.0","result":{"blockTime":1783958450,"meta":{"computeUnitsConsumed":2100,"costUnits":3465,"err":null,"fee":5000,"innerInstructions":[],"loadedAddresses":{"readonly":[],"writable":[]},"logMessages":["Program Vote111111111111111111111111111111111111111 invoke [1]","Program Vote111111111111111111111111111111111111111 success"],"postBalances":[35696986359,370164402,1],"postTokenBalances":[],"preBalances":[35696991359,370164402,1],"preTokenBalances":[],"rewards":[],"status":{"Ok":null}},"slot":432674372,"transaction":["AZ10DEU4Cx/7Wz0hfgSBv611o/M0IbBBiHEz1+u8Def5X5olVQBPCJwAU7vAe3cHAWgJCBFZlkT5F3y6lqKfjwsBAAEDG/DgbsI0C9boBnk4XisMmoQA7OtSuLN0M3UeIQzH3GTsrOfsoxxvoBrDjsS+XKKxY6f1+u+wvdkfXobqS0TzIwdhSB01dHS7fE12JOvTvbPYNV5z0RBD/A2jU4AAAAAAuBYPDxl6rC7XQsWlhL08FOLnN+4cFCZIP9ZUVS7jJUwBAgIBAJQBDgAAACQWyhkAAAAAHwEfAR4BHQEcARsBGgEZARgBFwEWARUBFAETARIBEQEQAQ8BDgENAQwBCwEKAQkBCAEHAQYBBQEEAQMBAgEBhDS9Ak3W+EXJYB7nN8pC8/9LHbmVTRk2Zw58n7nYC78BswtVagAAAACE2G8ZeCyZEzWLLSFSoYHv4I8HDiH47L/BH7C9cJJg3g==","base64"],"transactionIndex":1981,"version":"legacy"},"id":1}"""
    );

    final var tx = rpcClient.getTransaction(txSignature).join();

    assertEquals(432_674_372L, tx.slot());
    assertEquals(1_783_958_450L, tx.blockTime().orElseThrow());
    assertEquals(OptionalInt.of(1_981), tx.transactionIndex());
    assertTrue(tx.isLegacy());
    assertEquals(5_000L, tx.meta().fee());
    assertEquals(2_100, tx.meta().computeUnitsConsumed());

    final var skeleton = tx.skeleton();
    assertEquals(txSignature, Objects.requireNonNull(skeleton).id());
    assertEquals(txSignature, Transaction.getBase58Id(tx.data()));
    assertEquals(1, skeleton.numSignatures());
  }

  /// A signature the node does not know answers `"result":null`, which parses to a hollow `Tx`
  /// rather than to `null`: published behaviour, pinned here.
  @Test
  void getTransactionUnknownSignatureYieldsAHollowTx() {
    final var txSignature = "49aroTSh9ehQ4q5WXXwLWorGcJXmpUkf8ty5nWfjXc6HoB1Grq45nRNxi5ngtRhN7zb9fGnVKM8FvKF9gg5hy8ca";
    registerRequest("""
        {"jsonrpc":"2.0","id":913,"method":"getTransaction","params":["%s",{"commitment":"confirmed","maxSupportedTransactionVersion":2,"encoding":"base64"}]}""".formatted(txSignature), """
        {"jsonrpc":"2.0","result":null,"id":1}"""
    );

    final var tx = rpcClient.getTransaction(txSignature).join();

    assertNotNull(tx, "a missing transaction is a hollow record, not null");
    assertNull(tx.data());
    assertNull(tx.meta());
    assertEquals(0L, tx.slot());
    assertTrue(tx.blockTime().isEmpty());
    assertTrue(tx.transactionIndex().isEmpty());
  }

  /// Recorded on 2026-08-24 against a local Agave 4.2.1 test validator with the `enable_tx_v1`
  /// feature gate active: the first SIMD-0385 transaction sava landed. The node reports
  /// `"version":1` as a number and serves the message-first wire bytes (`0x81` prefix, signatures
  /// trailing) under the same base64 array shape as legacy, so the only thing that distinguishes a
  /// v1 [software.sava.rpc.json.http.response.Tx] is the version and what its skeleton reads out
  /// of the config section. The request must carry `maxSupportedTransactionVersion` of at least 1
  /// or the node answers -32015 instead (see `ParseCustomRpcErrorTests`).
  @Test
  void getTransactionV1() {
    final var txSignature = "2ToHAkydxvLtd4WufbyK7hVtCtQbXXPVkrByh1jjUGYupddy1ApA3tf22K9jCu915acGvW84rJmnLf2wvJDztNL5";

    registerRequest("""
        {"jsonrpc":"2.0","id":912,"method":"getTransaction","params":["%s",{"commitment":"confirmed","maxSupportedTransactionVersion":2,"encoding":"base64"}]}""".formatted(txSignature), """
        {"jsonrpc":"2.0","result":{"blockTime":1787585794,"meta":{"computeUnitsConsumed":150,"costUnits":1481,"err":null,"fee":10000,"innerInstructions":[],"loadedAddresses":{"readonly":[],"writable":[]},"logMessages":["Program 11111111111111111111111111111111 invoke [1]","Program 11111111111111111111111111111111 success"],"postBalances":[998990000,1000000,1],"postTokenBalances":[],"preBalances":[1000000000,0,1],"preTokenBalances":[],"rewards":[],"status":{"Ok":null}},"slot":943,"transaction":["gQEAAR8AAAAcJpmE5WQDuTTNlRpHkFmZc/U8i2jMDeJFzW9yxlkcVgEDDd/kWT3I9NuNLkTkoEr6wX0XQtIXymFIK98TH6bY346bcy9z9H+e6Q2yk3MFuWR4Vigj7dUr+1dDje0/75uDWwAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAiBMAAAAAAAAgTgAAAAABAAAAAQACAgwAAAECAAAAQEIPAAAAAABJIGI0jDFLk4JUIF8oJLfQT5R7Fk7dRHWUFN/nSLd3OLSM5cQ3Zgdt8wMEgOQOsFCnoZuC9u4En4JPd94NoaEO","base64"],"transactionIndex":1,"version":1},"id":3}"""
    );

    final var tx = rpcClient.getTransaction(txSignature).join();

    assertEquals(1, tx.version());
    assertFalse(tx.isLegacy());
    assertEquals(943L, tx.slot());
    assertEquals(1_787_585_794L, tx.blockTime().orElseThrow());
    assertEquals(OptionalInt.of(1), tx.transactionIndex());
    assertNull(tx.meta().error());
    assertEquals(10_000L, tx.meta().fee());
    assertEquals(150, tx.meta().computeUnitsConsumed());
    assertEquals(List.of(1_000_000_000L, 0L, 1L), tx.meta().preBalances());
    assertEquals(List.of(998_990_000L, 1_000_000L, 1L), tx.meta().postBalances());

    // 0x81 is the v1 discriminator; a legacy transaction starts with its compact-u16 signature
    // count and a v0 one with 0x80.
    final byte[] data = tx.data();
    assertEquals((byte) 0x81, data[0]);
    assertEquals(txSignature, Transaction.getBase58Id(data));

    final var skeleton = Objects.requireNonNull(tx.skeleton());
    assertEquals(1, skeleton.version());
    assertTrue(skeleton.isVersioned());
    assertFalse(skeleton.isLegacy());
    assertEquals(txSignature, skeleton.id());
    assertEquals(1, skeleton.numSignatures());
    // The capture's one signature must verify over the message it trails, with the fee payer's key:
    // a corrupted message byte would otherwise stay green as long as the trailing 64 bytes still
    // base58-encode to the signature the request asked for.
    final byte[] wire = tx.data();
    final int messageLength = wire.length - Transaction.SIGNATURE_LENGTH;
    assertTrue(PublicKey.verifySignature(
            skeleton.feePayer().toByteArray(), 0,
            wire, 0, messageLength,
            Arrays.copyOfRange(wire, messageLength, wire.length)
        ), "fee payer signature verifies over the v1 message"
    );
    assertEquals(1, skeleton.numInstructions());
    assertEquals(3, skeleton.numAccounts());
    // The four config slots were all set on this transaction; each reads back the value sent.
    assertEquals(5_000L, skeleton.priorityFeeLamports());
    assertEquals(20_000, skeleton.computeUnitLimit());
    assertEquals(65_536, skeleton.accountDataSizeLimit());
    assertEquals(65_536, skeleton.heapSize());
    // 1_000_000 lamports moved, per the balance deltas above and the transfer's u64 payload.
    final var instructions = skeleton.parseInstructions(skeleton.parseAccounts());
    assertEquals(1, instructions.length);
    assertEquals(V1AgaveTestFixtures.SYSTEM_PROGRAM, instructions[0].programId().publicKey());
    assertEquals(12, instructions[0].len(), "u32 discriminator + u64 lamports");
  }

  /// The block that holds the seeded gate-on v1 transaction of [V1AgaveTestFixtures]: a vote, the v1
  /// transfer, and a legacy control transfer from the same payer, in that order. `getBlock` sends
  /// `maxSupportedTransactionVersion` for `transactionDetails` `full` and `accounts` — without it the node
  /// refuses this block outright with -32015 — and the node labels each entry with its own
  /// version, so a block mixes legacy and v1 [software.sava.rpc.json.http.response.BlockTx]
  /// entries and each must be read by its own rules.
  @Test
  void getBlockWithV1Transaction() {
    registerRequest("""
            {"jsonrpc":"2.0","id":753,"method":"getBlock","params":[6,{"encoding":"base64","commitment":"confirmed","transactionDetails":"full","rewards":false,"maxSupportedTransactionVersion":2}]}""",
        readFileString("getBlock-v1-agave-4.2.1.json")
    );

    final var block = rpcClient.getBlock(6, BlockTxDetails.full, false).join();
    assertEquals(6L, block.blockHeight());
    assertEquals(1_787_587_902L, block.blockTime());
    assertEquals("CiaMdATaDdkz6tQwbvCMrWp2Z6HPi7SdW8uaPhnJzifT", block.blockHash());
    assertEquals("F6zAJmFANkBykAHcJJUbBiC6GsjhA6jNKoytYRQe5mZK", block.previousBlockHash());
    assertEquals(5L, block.parentSlot());
    assertTrue(block.rewards().isEmpty());
    assertTrue(block.signatures().isEmpty(), "full details carry transactions, not a signature list");

    final var transactions = block.transactions();
    assertEquals(3, transactions.size());

    final var vote = transactions.getFirst();
    assertEquals(2_100, vote.meta().computeUnitsConsumed());
    assertEquals(10_000L, vote.meta().fee());
    assertNull(vote.meta().error());
    final var voteSkeleton = Objects.requireNonNull(vote.skeleton());
    assertTrue(voteSkeleton.isLegacy());
    assertEquals(2, voteSkeleton.numSignatures());
    assertEquals("Vote111111111111111111111111111111111111111",
        voteSkeleton.parseInstructions(voteSkeleton.parseAccounts())[0].programId().publicKey().toBase58()
    );

    final var v1 = transactions.get(1);
    assertEquals(150, v1.meta().computeUnitsConsumed());
    assertEquals(10_000L, v1.meta().fee());
    assertEquals(List.of(1_000_000_000L, 0L, 1L), v1.meta().preBalances());
    assertEquals(List.of(989_990_000L, 10_000_000L, 1L), v1.meta().postBalances());
    assertEquals((byte) 0x81, v1.data()[0]);
    assertEquals(V1AgaveTestFixtures.GATE_ON_V1_SIGNATURE, Transaction.getBase58Id(v1.data()));
    final var v1Skeleton = Objects.requireNonNull(v1.skeleton());
    assertEquals(1, v1Skeleton.version());
    assertEquals(1, v1Skeleton.numSignatures());
    assertEquals(5_000L, v1Skeleton.priorityFeeLamports());
    assertEquals(20_000, v1Skeleton.computeUnitLimit());
    assertEquals(65_536, v1Skeleton.accountDataSizeLimit());
    assertEquals(65_536, v1Skeleton.heapSize());
    assertArrayEquals(V1AgaveTestFixtures.GATE_ON_BLOCKHASH, v1Skeleton.blockHash());

    // The served bytes are exactly what sava builds from the seeds: the whole
    // build -> set blockhash -> sign path is pinned by the validator's own copy.
    final var payer = V1AgaveTestFixtures.seeded(V1AgaveTestFixtures.PAYER_SEED);
    final var recipient = V1AgaveTestFixtures.seeded(V1AgaveTestFixtures.RECIPIENT_SEED).publicKey();
    final var rebuilt = V1AgaveTestFixtures.v1Transfer(payer, recipient, 10_000_000L, 5_000L, 20_000, 65_536, 65_536);
    rebuilt.setRecentBlockHash(V1AgaveTestFixtures.GATE_ON_BLOCKHASH);
    rebuilt.sign(payer);
    assertArrayEquals(rebuilt.serialized(), v1.data());
    assertEquals(V1AgaveTestFixtures.GATE_ON_V1_SIGNATURE, rebuilt.getBase58Id());
    // ...and the skeleton's own rebuild is byte-identical too.
    assertArrayEquals(v1.data(), v1Skeleton.createTransaction().serialized());

    final var legacyControl = transactions.get(2);
    assertEquals(5_000L, legacyControl.meta().fee(), "no priority fee on the legacy control");
    assertEquals(V1AgaveTestFixtures.GATE_ON_LEGACY_CONTROL_SIGNATURE, Transaction.getBase58Id(legacyControl.data()));
    assertTrue(Objects.requireNonNull(legacyControl.skeleton()).isLegacy());
    assertEquals(0L, legacyControl.skeleton().priorityFeeLamports());
  }

  /// A live public-devnet `getBlock`, trimmed to three transactions: one legacy, one transaction v1
  /// and one v0.
  ///
  /// Captured 2026-09-09 from `https://api.devnet.solana.com` (Agave 4.3.0-beta.3) for finalized
  /// devnet slot 495,643,187, by the request this test registers — the one
  /// [SolanaRpcClient#getBlock(long, BlockTxDetails, boolean)] emits. The block held 20
  /// transactions; `rpc_response_data/getBlock-v1-devnet-4.3.0-beta.3.json` keeps three of them
  /// byte-verbatim: the v1 entry (original index 12), the legacy vote immediately before it (11),
  /// and the block's only v0 entry, seven transactions later (19). They are a subset, not a
  /// contiguous slice. Only the `transactions` array was cut — every other member of the body,
  /// the `id` included, is as the node sent it. A devnet reset reuses slot numbers, so what
  /// identifies this block for a re-capture is its blockhash, not its slot.
  ///
  /// Its value over the local-validator capture in [#getBlockWithV1Transaction()] is that **sava did
  /// not build the v1 transaction**: a third party's encoder produced 3,723 bytes — three times the
  /// legacy 1,232-byte packet limit — carrying a 3,541-byte memo in a single instruction that takes
  /// no accounts, and a TransactionConfigMask that sets only the compute-unit and account-data-size
  /// bits, so the priority fee and heap ConfigValues are absent rather than zero. The local capture
  /// pins bytes sava wrote; this one pins bytes sava must read — which is why nothing here rebuilds
  /// the transaction from a seed the way [#getBlockWithV1Transaction()] does. There is no seed to
  /// rebuild it from, and that is the point.
  @Test
  void getBlockWithDevnetV1Transaction() {
    registerRequest("""
            {"jsonrpc":"2.0","id":754,"method":"getBlock","params":[495643187,{"encoding":"base64","commitment":"confirmed","transactionDetails":"full","rewards":false,"maxSupportedTransactionVersion":2}]}""",
        readFileString("getBlock-v1-devnet-4.3.0-beta.3.json")
    );

    final var block = rpcClient.getBlock(495_643_187L, BlockTxDetails.full, false).join();
    assertEquals(483_416_010L, block.blockHeight());
    assertEquals(1_788_959_810L, block.blockTime());
    assertEquals("D62XQpRbzMUxQMknTRonhir9nsn2PL1pmBbVod4sUbS7", block.blockHash());
    assertEquals("14gTqYBN8ygnnu9NHyV83XEwjz1whmm3AvJR9K1iudaP", block.previousBlockHash());
    assertEquals(495_643_186L, block.parentSlot());
    assertTrue(block.rewards().isEmpty(), "rewards were not requested");
    assertTrue(block.signatures().isEmpty(), "full details carry transactions, not a signature list");

    final var transactions = block.transactions();
    assertEquals(3, transactions.size());

    // One entry of each version the ceiling admits, read by its own rules from the same array.
    final var vote = Objects.requireNonNull(transactions.getFirst().skeleton());
    final var v1 = Objects.requireNonNull(transactions.get(1).skeleton());
    final var v0 = Objects.requireNonNull(transactions.getLast().skeleton());
    assertTrue(vote.isLegacy());
    assertFalse(vote.isVersioned());
    assertEquals(1, v1.version());
    assertTrue(v1.isVersioned());
    assertFalse(v1.isLegacy());
    assertEquals(0, v0.version());
    assertTrue(v0.isVersioned());
    assertFalse(v0.isLegacy());

    // Every entry's balance list is exactly as long as its own message's address list. Trimming
    // removed whole entries; it did not disturb a byte inside the ones that stayed.
    for (int i = 0; i < 3; ++i) {
      final var entry = transactions.get(i);
      final int numAccounts = Objects.requireNonNull(entry.skeleton()).numAccounts();
      assertEquals(numAccounts, entry.meta().preBalances().size());
      assertEquals(numAccounts, entry.meta().postBalances().size());
      assertTrue(entry.meta().rewards().isEmpty(), "an explicit \"rewards\":null reads as an empty list");
    }

    // Legacy: a vote, the transaction that fills a real block. No compute budget instructions, so
    // the derived values are all zero and the fee is one signature at the base rate.
    final var voteEntry = transactions.getFirst();
    assertEquals(5_000L, voteEntry.meta().fee());
    assertEquals(2_100, voteEntry.meta().computeUnitsConsumed());
    assertEquals(1, vote.numSignatures());
    assertEquals(3, vote.numAccounts());
    assertEquals("8PiCqdtRaPePYMzZjt4SMaipjcZNKrHCXc77qZmP1B15j6yXmhujxrR1j7Z9gZg86FZqUu94Yh1aQeo75ovFdHP", vote.id());
    final var voteInstructions = vote.parseInstructions(vote.parseAccounts());
    assertEquals(1, voteInstructions.length);
    assertEquals("Vote111111111111111111111111111111111111111",
        voteInstructions[0].programId().publicKey().toBase58()
    );
    // 148 bytes of vote state is why this entry is here rather than a second small transfer: a
    // length past 127 is the only two-byte compact-u16 instruction length in any RPC fixture.
    assertEquals(148, voteInstructions[0].len());
    assertEquals(0L, vote.priorityFeeLamports());
    assertEquals(0, vote.computeUnitLimit());
    assertEquals(3_465L, voteEntry.meta().costUnits());
    // The vote account holds 25.4 million SOL. That balance is above 2^53, so it survives the round
    // trip only if the lamport lists are read as longs and never pass through a double.
    assertEquals(25_430_483_800_683_079L, voteEntry.meta().preBalances().get(1));
    assertEquals(25_430_483_800_683_079L, voteEntry.meta().postBalances().get(1));

    // v1: 3,723 bytes of someone else's encoding.
    final var v1Entry = transactions.get(1);
    final byte[] wire = v1Entry.data();
    assertEquals(3_723, wire.length);
    assertTrue(wire.length > 1_232, "the legacy packet limit is what v1 exists to exceed");
    assertEquals((byte) 0x81, wire[0]);
    assertEquals("2c16thYfAuyHBXKN4CMAmcv9mbUd1UsbgMibSvuyYNAJazHbK9zo6NFYYY7ZNGSsW8kHnG4dupgkSMeizDJeE36X",
        Transaction.getBase58Id(wire)
    );
    assertEquals(Transaction.getBase58Id(wire), v1.id());
    assertEquals(1, v1.numSignatures());
    assertEquals(2, v1.numAccounts());
    assertEquals(1, v1.numInstructions());
    assertEquals("D7XRuYGY7TmAUT92qACDMNMGfSfjnE1UrrTGPZdjogqP", Base58.encode(v1.blockHash()));
    assertEquals("6ZZecuC9M7khPZzZZSN8o4vpa2bds6cFJiCSziVVf7e9", v1.feePayer().toBase58());

    // TransactionConfigMask 0x0000000c: compute unit limit and account data size only. The two
    // unset bits read as 0 — the value SIMD-0385 gives an absent ConfigValue, not a default.
    assertEquals(1_400_000, v1.computeUnitLimit());
    assertEquals(1_048_576, v1.accountDataSizeLimit());
    // The validator printed the same limit it metered against, so the ConfigValue read out of the
    // wire is corroborated by the node itself and not only by this test's expectation.
    assertEquals(
        "Program MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr consumed 1242354 of 1400000 compute units",
        v1Entry.meta().logMessages().get(2)
    );
    assertEquals(0L, v1.priorityFeeLamports(), "no priority fee ConfigValue");
    assertEquals(0, v1.heapSize(), "no heap ConfigValue; the runtime gives it the 32KiB minimum");
    // ...and the node charged one signature at the base rate, with nothing added for priority.
    assertEquals(5_000L, v1Entry.meta().fee());
    assertEquals(1_242_354, v1Entry.meta().computeUnitsConsumed());
    assertEquals(1_244_283L, v1Entry.meta().costUnits());
    // A memo moves nothing: the fee payer is out exactly the fee, and the program account is level.
    assertEquals(List.of(284_109_121_923L, 41_499_609_334L), v1Entry.meta().preBalances());
    assertEquals(List.of(284_109_116_923L, 41_499_609_334L), v1Entry.meta().postBalances());
    assertTrue(v1Entry.meta().computeUnitsConsumed() <= v1.computeUnitLimit(),
        "the runtime metered against the limit the ConfigValue declared"
    );

    // A single memo instruction that takes no accounts at all.
    final var v1Instructions = v1.parseInstructions(v1.parseAccounts());
    assertEquals(1, v1Instructions.length);
    final var memo = v1Instructions[0];
    assertEquals("MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr", memo.programId().publicKey().toBase58());
    assertEquals(0, memo.accounts().size(), "the memo is signed by the fee payer, not by an account it names");
    assertEquals(3_541, memo.len());
    // The payload is one publisher's opaque digest record. Its length and its program are the
    // protocol facts worth pinning; its content means nothing here and is not decoded.
    assertTrue(new String(memo.data(), memo.offset(), memo.len(), UTF_8).startsWith("ZMLS1:"));

    // The one signature must verify over the message it trails, with the fee payer's key: this is
    // what proves the entry survived the capture and the trim byte-for-byte, and that sava puts the
    // message/signature boundary of a foreign v1 message exactly where its author did.
    final int messageLength = wire.length - Transaction.SIGNATURE_LENGTH;
    assertTrue(PublicKey.verifySignature(
            v1.feePayer().toByteArray(), 0,
            wire, 0, messageLength,
            Arrays.copyOfRange(wire, messageLength, wire.length)
        ), "fee payer signature verifies over the v1 message"
    );

    // Rebuilding the parsed skeleton reproduces the third party's bytes exactly — instruction
    // headers, ConfigValues block and signature placement included. sava's v1 serializer and this
    // encoder agree on every byte of a message neither wrote for the other.
    assertArrayEquals(wire, v1.createTransaction().serialized());

    // v0: the priority fee sava derives from the compute budget instructions is what devnet
    // actually charged above the base fee — 10,000 micro-lamports over a 4,000 unit limit.
    final var v0Entry = transactions.getLast();
    assertEquals(1, v0.numSignatures());
    assertEquals(7, v0.numAccounts());
    assertEquals(0, v0.numIndexedAccounts(), "no address table lookups");
    assertEquals(3, v0.numInstructions());
    assertEquals(4_000, v0.computeUnitLimit());
    assertEquals(40L, v0.priorityFeeLamports());
    assertEquals(5_040L, v0Entry.meta().fee());
    assertEquals(5_000L + v0.priorityFeeLamports(), v0Entry.meta().fee(),
        "base fee plus the derived priority fee is the fee the cluster charged"
    );
    assertEquals(6_889L, v0Entry.meta().costUnits());
    assertTrue(v0Entry.meta().loadedAddresses().writable().isEmpty());
    assertTrue(v0Entry.meta().loadedAddresses().readonly().isEmpty());
  }

  /// A `getBlock` whose only transaction is SIMD-0759 v2: a System transfer signed by one Ed25519
  /// typed signer.
  ///
  /// Captured 2026-12-18 from `https://edgenet.solana.com` (a development build reporting
  /// 5.0.0-alpha.2, genesis `wnK3YuJPu95kQmNkCsSNZVphQBANPDxqXVrwBQndFWk`) for slot 3,426, by the
  /// request this test registers; `rpc_response_data/getBlock-v2-edgenet-5.0.0-alpha.2.json` is the
  /// body as the node sent it. Asked with `maxSupportedTransactionVersion` 1, the same node refused
  /// the block with -32015.
  @Test
  void getBlockWithV2Transaction() {
    registerRequest("""
            {"jsonrpc":"2.0","id":755,"method":"getBlock","params":[3426,{"encoding":"base64","commitment":"confirmed","transactionDetails":"full","rewards":false,"maxSupportedTransactionVersion":2}]}""",
        readFileString("getBlock-v2-edgenet-5.0.0-alpha.2.json")
    );

    final var block = rpcClient.getBlock(3_426L, BlockTxDetails.full, false).join();
    assertEquals(3_422L, block.blockHeight());
    assertEquals("5ooV2PHQCZruC5LxVXUakifQbmFe9YJz9ACHPqdyjzs3", block.blockHash());

    final var transactions = block.transactions();
    assertEquals(1, transactions.size());
    final var entry = transactions.getFirst();
    assertEquals(2, entry.version());
    assertFalse(entry.isLegacy());
    assertEquals(5_000L, entry.meta().fee());
    assertEquals(List.of(1_000_000_000L, 0L, 1L), entry.meta().preBalances());
    assertEquals(List.of(998_995_000L, 1_000_000L, 1L), entry.meta().postBalances());

    final var skeleton = Objects.requireNonNull(entry.skeleton());
    assertEquals(2, skeleton.version());
    assertEquals(1, skeleton.numSignatures());
    assertEquals(3, skeleton.numAccounts());
    assertEquals("3ZCvZrN4eRaxqcwsde3iuSwU7i5n9zYvNuUih3vyxVpF", skeleton.feePayer().toBase58());
  }

  private static String getTransactionRequest(final String id) {
    return """
        {"jsonrpc":"2.0","id":1,"method":"getTransaction","params":["%s",{"commitment":"confirmed","maxSupportedTransactionVersion":2,"encoding":"base64"}]}""".formatted(id);
  }

  /// The `rpc_response_data/*-v2-edgenet-5.0.0-alpha.2-*.json` files are the answers
  /// `https://edgenet.solana.com` (5.0.0-alpha.2) gave on 2026-12-19, asked by the hex id
  /// `sendTransaction` had returned. t1 has one Ed25519 signer.
  @Test
  void getTransactionV2WithAnEd25519Signer() {
    // The id the node returned from sendTransaction for t1.
    final var id = "3b6f2a5736d75d23bf77aed83648019200d4dbebe17a07738d0c8d97953a46b7";
    registerRequest(getTransactionRequest(id), readFileString("getTransaction-v2-edgenet-5.0.0-alpha.2-t1_ed25519.json"));

    final var tx = rpcClient.getTransaction(id).join();
    assertEquals(932_947L, tx.slot());
    assertEquals(1_797_714_808L, tx.blockTime().orElseThrow());
    assertEquals(OptionalInt.of(0), tx.transactionIndex());
    assertEquals(2, tx.version());
    assertFalse(tx.isLegacy());
    assertNull(tx.meta().error());
    assertEquals(5_000L, tx.meta().fee());
    assertEquals(150, tx.meta().computeUnitsConsumed());
    assertEquals(1_481L, tx.meta().costUnits());
    assertEquals(List.of(2_000_000_000L, 0L, 1L), tx.meta().preBalances());
    assertEquals(List.of(1_899_995_000L, 100_000_000L, 1L), tx.meta().postBalances());

    // A 164-byte message, then one Ed25519 entry: scheme 0x00 and a 64-byte signature.
    final byte[] data = tx.data();
    assertEquals(164 + 65, data.length);
    assertEquals(0, data[164]);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(2, skeleton.version());
    assertEquals(1, skeleton.numSignatures());
    assertEquals(id, skeleton.id());
    assertTrue(skeleton.feePayer().verifySignature(data, 0, 164, Arrays.copyOfRange(data, 165, 229)));
  }

  /// t4 has an ML-DSA-44 fee payer and an Ed25519 signer.
  @Test
  void getTransactionV2WithAnMlDsa44AndAnEd25519Signer() {
    final var id = readJsonFile("sendTransaction-v2-edgenet-5.0.0-alpha.2-t4_mldsa_then_ed25519.json").readString();
    registerRequest(getTransactionRequest(id), readFileString("getTransaction-v2-edgenet-5.0.0-alpha.2-t4_mldsa_then_ed25519.json"));

    final var tx = rpcClient.getTransaction(id).join();
    assertEquals(932_976L, tx.slot());
    assertEquals(1_797_714_814L, tx.blockTime().orElseThrow());
    assertEquals(OptionalInt.of(0), tx.transactionIndex());
    assertEquals(2, tx.version());
    assertNull(tx.meta().error());
    assertEquals(10_000L, tx.meta().fee());
    assertEquals(150, tx.meta().computeUnitsConsumed());
    assertEquals(2_201L, tx.meta().costUnits());
    assertEquals(List.of(1_999_990_000L, 100_000_000L, 1L), tx.meta().preBalances());
    assertEquals(List.of(1_999_980_000L, 100_000_000L, 1L), tx.meta().postBalances());

    // A 164-byte message, an ML-DSA-44 entry (scheme 0x01, bump, 1,312-byte public key, 2,420-byte
    // signature), then an Ed25519 entry.
    final byte[] data = tx.data();
    final int ed25519Entry = 164 + 3_734;
    assertEquals(ed25519Entry + 65, data.length);
    assertEquals(1, data[164]);
    assertEquals(0, data[ed25519Entry]);
    final var skeleton = TransactionSkeleton.deserializeSkeleton(data);
    assertEquals(2, skeleton.version());
    assertEquals(2, skeleton.numSignatures());
    assertEquals(id, skeleton.id());
    assertTrue(skeleton.parseSignerPublicKeys()[1].verifySignature(
        data, 0, 164, Arrays.copyOfRange(data, ed25519Entry + 1, data.length)
    ));
  }

  @Test
  void sendTransactionReturnsTheV2IdTheNodeGave() {
    final byte[] t4 = Tx.parse(readJsonFile("getTransaction-v2-edgenet-5.0.0-alpha.2-t4_mldsa_then_ed25519.json")).data();
    final var base64 = Base64.getEncoder().encodeToString(t4);
    registerRequest("""
            {"jsonrpc":"2.0","id":1,"method":"sendTransaction","params":["%s",{"encoding":"base64","preflightCommitment":"confirmed","maxRetries":1}]}""".formatted(base64),
        readFileString("sendTransaction-v2-edgenet-5.0.0-alpha.2-t4_mldsa_then_ed25519.json")
    );
    assertEquals("bbf920bba80b22cfdb3c98fe93efa51a40312b5605d28cad8dcf90034d57a710", rpcClient.sendTransaction(base64).join());
  }

  @Test
  void getTransactionCount() {
    registerRequest("""
        {"jsonrpc":"2.0","id":921,"method":"getTransactionCount","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":268,"id":1}"""
    );
    assertEquals(268L, rpcClient.getTransactionCount().join());
  }

  @Test
  void getVersion() {
    registerRequest("""
        {"jsonrpc":"2.0","id":931,"method":"getVersion"}""", """
        {"jsonrpc":"2.0","result":{"feature-set":2891131721,"solana-core":"1.16.7"},"id":1}"""
    );

    final var version = rpcClient.getVersion().join();
    assertEquals("1.16.7", version.version());
    assertEquals(2891131721L, version.featureSet());
  }

  @Test
  void getLargestAccounts() {
    registerRequest("""
        {"jsonrpc":"2.0","id":941,"method":"getLargestAccounts","params":[{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":54},"value":[{"lamports":999974,"address":"99P8ZgtJYe1buSK8JXkvpLh8xPsCFuLYhz9hQFNw93WJ"},{"lamports":42,"address":"uPwTLbNit5uHbjFdmC6Q2BW5YParQzhx76GRPjiiqHq"}]},"id":1}"""
    );

    final var accounts = rpcClient.getLargestAccounts().join();
    assertEquals(2, accounts.size());
    assertEquals(PublicKey.fromBase58Encoded("99P8ZgtJYe1buSK8JXkvpLh8xPsCFuLYhz9hQFNw93WJ"), accounts.getFirst().addressKey());
    assertEquals(999974L, accounts.getFirst().lamports());
    assertEquals(42L, accounts.getLast().lamports());
  }

  @Test
  void isBlockHashValid() {
    registerRequest("""
        {"jsonrpc":"2.0","id":951,"method":"isBlockhashValid","params":["J7rBdM6AecPDEZp8aPq5iPGNfBdrPzHUSMt4NnZtqTHc",{"commitment":"processed"}]}""", """
        {"jsonrpc":"2.0","result":{"context":{"slot":2483},"value":false},"id":45}"""
    );

    final var valid = rpcClient.isBlockHashValid(Commitment.PROCESSED, "J7rBdM6AecPDEZp8aPq5iPGNfBdrPzHUSMt4NnZtqTHc").join();
    assertFalse(valid.bool());
    assertEquals(2483L, valid.context().slot());
  }

  @Test
  void minimumLedgerSlot() {
    registerRequest("""
        {"jsonrpc":"2.0","id":961,"method":"minimumLedgerSlot"}""", """
        {"jsonrpc":"2.0","result":1234,"id":1}"""
    );
    assertEquals(1234L, rpcClient.minimumLedgerSlot().join());
  }

  @Test
  void requestAirdrop() {
    registerRequest("""
        {"jsonrpc":"2.0","id":971,"method":"requestAirdrop","params":["83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri",1000000000,{"commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","result":"5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW","id":1}"""
    );

    final var signature = rpcClient.requestAirdrop(
        PublicKey.fromBase58Encoded("83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri"),
        1_000_000_000L
    ).join();
    assertEquals("5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW", signature);
  }

  @Test
  void sendTransaction() {
    final var base64SignedTx = signedTransfer(3, 1_000_000_000L);

    registerRequest("""
        {"jsonrpc":"2.0","id":981,"method":"sendTransaction","params":["%s",{"encoding":"base64","preflightCommitment":"confirmed","maxRetries":1}]}""".formatted(base64SignedTx), """
        {"jsonrpc":"2.0","result":"2id3YC2jK9G5Wo2phDx4gJVAew8DcY5NAojnVuao8rkxwPYPe8cSwE5GzhEgJA2y8fVjDEo6iR6ykBvDxrTQrtpb","id":1}"""
    );

    final var signature = rpcClient.sendTransaction(base64SignedTx).join();
    assertEquals("2id3YC2jK9G5Wo2phDx4gJVAew8DcY5NAojnVuao8rkxwPYPe8cSwE5GzhEgJA2y8fVjDEo6iR6ykBvDxrTQrtpb", signature);

    registerRequest("""
        {"jsonrpc":"2.0","id":982,"method":"sendTransaction","params":["%s",{"encoding":"base64","skipPreflight":true,"preflightCommitment":"processed","maxRetries":0}]}""".formatted(base64SignedTx), """
        {"jsonrpc":"2.0","result":"2id3YC2jK9G5Wo2phDx4gJVAew8DcY5NAojnVuao8rkxwPYPe8cSwE5GzhEgJA2y8fVjDEo6iR6ykBvDxrTQrtpb","id":1}"""
    );

    final var skipPreflightSignature = rpcClient.sendTransactionSkipPreflight(base64SignedTx).join();
    assertEquals("2id3YC2jK9G5Wo2phDx4gJVAew8DcY5NAojnVuao8rkxwPYPe8cSwE5GzhEgJA2y8fVjDEo6iR6ykBvDxrTQrtpb", skipPreflightSignature);
  }

  @Test
  void simulateTransaction() {
    final var base64EncodedTx = signedTransfer(4, 100_000_000L);

    registerRequest("""
        {"jsonrpc":"2.0","id":991,"method":"simulateTransaction","params":["%s",{"encoding":"base64","sigVerify":false,"replaceRecentBlockhash":true,"innerInstructions":false,"commitment":"confirmed"}]}""".formatted(base64EncodedTx), """
        {"jsonrpc":"2.0","result":{"context":{"slot":218},"value":{"err":null,"accounts":null,"logs":["Program 83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri invoke [1]","Program 83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri consumed 2366 of 1400000 compute units","Program return: 83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri KgAAAAAAAAA=","Program 83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri success"],"returnData":{"data":["Kg==","base64"],"programId":"83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri"},"unitsConsumed":2366}},"id":1}"""
    );

    final var simulation = rpcClient.simulateTransaction(base64EncodedTx).join();
    assertNull(simulation.error());
    assertEquals(218L, simulation.context().slot());
    assertEquals(4, simulation.logs().size());
    assertEquals("Program 83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri invoke [1]", simulation.logs().getFirst());
    assertEquals(OptionalInt.of(2366), simulation.unitsConsumed());
    assertEquals(PublicKey.fromBase58Encoded("83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri"), simulation.programId());
    assertArrayEquals(new byte[]{42}, simulation.data());
    assertTrue(simulation.accounts().isEmpty());
    assertTrue(simulation.fee().isEmpty());
  }

  @Test
  void simulateTransactionWithInnerInstructions() {
    final var base64EncodedTx = signedTransfer(4, 100_000_000L);

    registerRequest("""
        {"jsonrpc":"2.0","id":992,"method":"simulateTransaction","params":["%s",{"encoding":"base64","sigVerify":false,"replaceRecentBlockhash":true,"innerInstructions":true,"commitment":"confirmed"}]}""".formatted(base64EncodedTx), """
        {"jsonrpc":"2.0","result":{"context":{"slot":218},"value":{"err":null,"accounts":null,"logs":[],"innerInstructions":[],"loadedAddresses":{"readonly":["So11111111111111111111111111111111111111112"],"writable":["bHHnvxhkzBebvqxpnzVaXSdQ1GdFeZFg8yi9YKgL7zE"]},"replacementBlockhash":{"blockhash":"GH7ome3EiwEr7tu9JuTh2dpYWBJK3z69Xm1ZE3MEE6JC","lastValidBlockHeight":3090},"unitsConsumed":150,"fee":5000}},"id":1}"""
    );

    // The response's loadedAddresses is intentionally not modeled; v1 transactions do not support lookup tables.
    final var simulation = rpcClient.simulateTransactionWithInnerInstructions(base64EncodedTx).join();
    assertNull(simulation.error());
    assertTrue(simulation.innerInstructions().isEmpty());
    assertEquals(OptionalInt.of(150), simulation.unitsConsumed());
    assertEquals(OptionalLong.of(5000), simulation.fee());
    final var replacementBlockHash = simulation.replacementBlockHash();
    assertEquals("GH7ome3EiwEr7tu9JuTh2dpYWBJK3z69Xm1ZE3MEE6JC", replacementBlockHash.blockhash());
    assertEquals(3090L, replacementBlockHash.lastValidBlockHeight());
  }

  @Test
  void simulateTransactionWithAccounts() {
    final var base64EncodedTx = signedTransfer(4, 100_000_000L);
    final var account = PublicKey.fromBase58Encoded("83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri");

    registerRequest("""
        {"jsonrpc":"2.0","id":993,"method":"simulateTransaction","params":["%s",{"encoding":"base64","sigVerify":false,"replaceRecentBlockhash":false,"innerInstructions":true,"commitment":"confirmed","accounts":{"addresses":["83astBRguLMdt2h5U1Tpdq5tjFoJ6noeGwaY3mDLVcri"],"encoding":"base64"}}]}""".formatted(base64EncodedTx), """
        {"jsonrpc":"2.0","result":{"context":{"slot":218},"value":{"err":null,"accounts":[{"lamports":88849814690250,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":18446744073709551615,"space":0}],"logs":[],"unitsConsumed":150}},"id":1}"""
    );

    final var simulation = rpcClient.simulateTransaction(
        Commitment.CONFIRMED,
        base64EncodedTx,
        false,
        true,
        List.of(account)
    ).join();
    assertNull(simulation.error());

    final var accounts = simulation.accounts();
    assertEquals(1, accounts.size());
    final var accountInfo = accounts.getFirst();
    assertEquals(account, accountInfo.pubKey());
    assertEquals(88849814690250L, accountInfo.lamports());
    assertEquals(PublicKey.fromBase58Encoded("11111111111111111111111111111111"), accountInfo.owner());
    assertEquals(0, accountInfo.data().length);
  }

  /// The accounts member is longer than the rest of the request body.
  @Test
  void simulateTransactionWithManyAccounts() {
    final var base64EncodedTx = signedTransfer(4, 100_000_000L);
    final var requested = new ArrayList<PublicKey>();
    final var addresses = new StringBuilder();
    final var states = new StringBuilder();
    for (int i = 0; i < 16; ++i) {
      final byte[] key = new byte[32];
      Arrays.fill(key, (byte) (32 + i));
      final var account = PublicKey.createPubKey(key);
      requested.add(account);
      addresses.append(i == 0 ? "\"" : ",\"").append(account).append('"');
      states.append(i == 0 ? "" : ",").append("{\"lamports\":").append(100 + i)
          .append(",\"owner\":\"11111111111111111111111111111111\",\"data\":[\"\",\"base64\"],"
              + "\"executable\":false,\"rentEpoch\":0,\"space\":0}");
    }

    registerRequest("{\"jsonrpc\":\"2.0\",\"id\":995,\"method\":\"simulateTransaction\",\"params\":[\"" + base64EncodedTx
            + "\",{\"encoding\":\"base64\",\"sigVerify\":false,\"replaceRecentBlockhash\":false,\"innerInstructions\":false,"
            + "\"commitment\":\"finalized\",\"minContextSlot\":18446744073709551615,"
            + "\"accounts\":{\"addresses\":[" + addresses + "],\"encoding\":\"base64\"}}]}",
        "{\"jsonrpc\":\"2.0\",\"id\":995,\"result\":{\"context\":{\"slot\":42},\"value\":{\"accounts\":[" + states + "]}}}"
    );

    final var accounts = rpcClient.simulateTransaction(
        Commitment.FINALIZED,
        base64EncodedTx,
        false,
        false,
        requested,
        new BigInteger("18446744073709551615")
    ).join().accounts();
    assertEquals(16, accounts.size());
    for (int i = 0; i < 16; ++i) {
      assertEquals(requested.get(i), accounts.get(i).pubKey());
      assertEquals(100 + i, accounts.get(i).lamports());
    }
  }

  /// The response was recorded against mainnet on 2026-07-13: a funded payer's transfer that named
  /// too few accounts, so the fee was charged and the instruction failed with `MissingAccount`. The
  /// transaction that produced it was lost, because the literal first committed with the response
  /// was not a valid serialized transaction, so the request now carries a well-formed transfer from
  /// [#signedTransfer(int,long)] and the response is replayed as recorded, not reproduced.
  @Test
  void simulateTransactionFee() {
    final var base64EncodedTx = signedTransfer(5, 0L);

    registerRequest("""
        {"jsonrpc":"2.0","id":994,"method":"simulateTransaction","params":["%s",{"encoding":"base64","sigVerify":false,"replaceRecentBlockhash":true,"innerInstructions":false,"commitment":"confirmed"}]}""".formatted(base64EncodedTx), """
        {"jsonrpc":"2.0","result":{"context":{"apiVersion":"4.1.0","slot":432669465},"value":{"accounts":null,"err":{"InstructionError":[0,"MissingAccount"]},"fee":5000,"innerInstructions":null,"loadedAccountsDataSize":149,"loadedAddresses":{"readonly":[],"writable":[]},"logs":["Program 11111111111111111111111111111111 invoke [1]","Program 11111111111111111111111111111111 failed: An account required by the instruction is missing"],"postBalances":[670405298219,1],"postTokenBalances":[],"preBalances":[670405303219,1],"preTokenBalances":[],"replacementBlockhash":{"blockhash":"37QF9uWpdH6H7PnqC5UxELtbHov7TNyaywgWjni7iKqH","lastValidBlockHeight":410737748},"returnData":null,"unitsConsumed":150}},"id":1}"""
    );

    final var simulation = rpcClient.simulateTransaction(Commitment.CONFIRMED, base64EncodedTx, true, false).join();

    // The fee is calculated even though the simulation failed.
    assertEquals(OptionalLong.of(5_000), simulation.fee());
    assertEquals(OptionalInt.of(150), simulation.unitsConsumed());
    assertEquals(149, simulation.loadedAccountsDataSize());
    assertEquals(432_669_465L, simulation.context().slot());
    assertEquals("4.1.0", simulation.context().apiVersion());

    final var instructionError = assertInstanceOf(TransactionError.InstructionError.class, simulation.error());
    assertEquals(0, instructionError.ixIndex());
    assertInstanceOf(IxError.MissingAccount.class, instructionError.ixError());

    assertEquals(List.of(670_405_303_219L, 1L), simulation.preBalances());
    assertEquals(List.of(670_405_298_219L, 1L), simulation.postBalances());
    assertTrue(simulation.preTokenBalances().isEmpty());
    assertTrue(simulation.postTokenBalances().isEmpty());
    assertEquals(2, simulation.logs().size());

    final var replacementBlockHash = simulation.replacementBlockHash();
    assertEquals("37QF9uWpdH6H7PnqC5UxELtbHov7TNyaywgWjni7iKqH", replacementBlockHash.blockhash());
    assertEquals(410_737_748L, replacementBlockHash.lastValidBlockHeight());
  }

  @Test
  @SuppressWarnings("removal")
  void getProgramAccounts() {
    final var programId = PublicKey.fromBase58Encoded("GLAMbTqav9N9witRjswJ8enwp9vv5G8bsSJ2kPJ4rcyc");
    final var filters = List.of(
        Filter.createMemCompFilter(8, PublicKey.fromBase58Encoded("So11111111111111111111111111111111111111112")),
        Filter.createDataSizeFilter(8200)
    );

    registerRequest("""
        {"jsonrpc":"2.0","id":1001,"method":"getProgramAccounts","params":["GLAMbTqav9N9witRjswJ8enwp9vv5G8bsSJ2kPJ4rcyc",{"withContext":true,"encoding":"base64","commitment":"finalized","minContextSlot":1000,"dataSlice":{"offset":88,"length":32},"filters":[{"memcmp":{"offset":8,"bytes":"So11111111111111111111111111111111111111112"}},{"dataSize":8200}]}]}""", """
        {"jsonrpc":"2.0","id":1755900035918,"result":{"context":{"slot":361843021,"apiVersion":"2.2.7"},"value":[{"pubkey":"5EhqyiKivRyyhK4wHALghpXUEPSAbV6DRFuNzfpTHbv","account":{"lamports":57962880,"data":["CR5z0XpVJtRI5Ymupa/nwizWHFtmqGpCerJiMJUU5Vw=","base64"],"owner":"GLAMbTqav9N9witRjswJ8enwp9vv5G8bsSJ2kPJ4rcyc","executable":false,"rentEpoch":18446744073709551615,"space":8200}}]}}"""
    );

    var accounts = rpcClient.getProgramAccounts(
        programId,
        Commitment.FINALIZED,
        1000,
        filters,
        32, 88
    ).join();

    assertEquals(1, accounts.size());
    var account = accounts.getFirst();
    assertEquals(new Context(361843021L, "2.2.7"), account.context());
    assertEquals("5EhqyiKivRyyhK4wHALghpXUEPSAbV6DRFuNzfpTHbv", account.pubKey().toBase58());
    assertEquals(programId, account.owner());
    final byte[] data = account.data();
    assertEquals(32, data.length);
    assertEquals("cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij", PublicKey.readPubKey(data).toBase58());

    registerRequest("""
            {"jsonrpc":"2.0","id":1002,"method":"getProgramAccounts","params":["GLAMbTqav9N9witRjswJ8enwp9vv5G8bsSJ2kPJ4rcyc",{"withContext":true,"encoding":"base64","commitment":"confirmed","filters":[{"memcmp":{"offset":8,"bytes":"So11111111111111111111111111111111111111112"}},{"dataSize":8200}]}]}""",
        readFileString("getProgramAccounts.json")
    );

    accounts = rpcClient.getProgramAccounts(programId, filters).join();

    assertEquals(35, accounts.size());
    account = accounts.getFirst();
    assertEquals("5EhqyiKivRyyhK4wHALghpXUEPSAbV6DRFuNzfpTHbv", account.pubKey().toBase58());
    assertEquals(8200, account.space());
    assertEquals(account.space(), account.data().length);
    assertEquals("GpTDuQvx5XjEELJvJi3sdgz9XEQoWpF3tQpwYBGjmUDx", accounts.getLast().pubKey().toBase58());

    // No filters, no minContextSlot and no data slice.
    registerRequest("""
        {"jsonrpc":"2.0","id":1003,"method":"getProgramAccounts","params":["GLAMbTqav9N9witRjswJ8enwp9vv5G8bsSJ2kPJ4rcyc",{"withContext":true,"encoding":"base64","commitment":"confirmed"}]}""", """
        {"jsonrpc":"2.0","id":1755900035919,"result":{"context":{"slot":361843021,"apiVersion":"2.2.7"},"value":[]}}"""
    );

    accounts = rpcClient.getProgramAccounts(programId).join();
    assertTrue(accounts.isEmpty());
  }
}
