package software.sava.rpc.json.http.client;

import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.Signer;
import software.sava.core.accounts.token.TokenAccount;
import software.sava.core.rpc.DataSlice;
import software.sava.core.rpc.Filter;
import software.sava.core.tx.Transaction;
import software.sava.rpc.json.PublicKeyEncoding;
import software.sava.rpc.json.http.request.*;
import software.sava.rpc.json.http.response.*;
import systems.comodal.jsoniter.JsonIterator;
import systems.comodal.jsoniter.ValueType;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static java.util.Objects.requireNonNullElse;
import static software.sava.rpc.json.PublicKeyEncoding.parseBase58Encoded;
import static software.sava.rpc.json.http.response.AccountInfo.BYTES_IDENTITY;

final class SolanaJsonRpcClient extends BaseSolanaJsonRpcClient implements SolanaRpcClient {

  static final int MAX_SUPPORTED_TRANSACTION_VERSION = 2;
  // How a node writes a v2 transaction's signatures in the `accounts` shape is not settled: as
  // strings in one revision, as objects in a later one. Until it is, that shape is asked for
  // without v2, and a block that holds one is refused by the node, not by the parser.
  static final int MAX_SUPPORTED_ACCOUNTS_TRANSACTION_VERSION = 1;

  static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(8);
  static final Duration PROGRAM_ACCOUNTS_TIMEOUT = Duration.ofSeconds(120);

  private static final Function<HttpResponse<?>, LatestBlockHash> LATEST_BLOCK_HASH = applyGenericResponseValue(LatestBlockHash::parse);
  private static final Function<HttpResponse<?>, Lamports> CONTEXT_LONG_VAL = applyGenericResponseValue(Lamports::parse);
  private static final Function<HttpResponse<?>, Block> BLOCK = applyGenericResponseResult(Block::parse);
  private static final Function<HttpResponse<?>, BlockHeight> BLOCK_HEIGHT = applyGenericResponseResult(BlockHeight::parse);
  private static final Function<HttpResponse<?>, BlockProduction> BLOCK_PRODUCTION = applyGenericResponseValue(BlockProduction::parse);
  private static final Function<HttpResponse<?>, List<ClusterNode>> CLUSTER_NODES = applyGenericResponseResult(ClusterNode::parse);
  private static final Function<HttpResponse<?>, EpochInfo> EPOCH_INFO = applyGenericResponseResult(EpochInfo::parse);
  private static final Function<HttpResponse<?>, EpochSchedule> EPOCH_SCHEDULE = applyGenericResponseResult(EpochSchedule::parse);
  private static final Function<HttpResponse<?>, FeeForMessage> FEE_FOR_MESSAGE = applyGenericResponseValue(FeeForMessage::parse);
  private static final Function<HttpResponse<?>, HighestSnapshotSlot> HIGHEST_SNAPSHOT_SLOT = applyGenericResponseResult(HighestSnapshotSlot::parse);
  private static final Function<HttpResponse<?>, Identity> IDENTITY = applyGenericResponseResult(Identity::parse);
  private static final Function<HttpResponse<?>, NodeHealth> NODE_HEALTH = new JsonRestRpcResponseParser<>(NodeHealth::parse);
  private static final Function<HttpResponse<?>, InflationGovernor> INFLATION_GOVERNOR = applyGenericResponseResult(InflationGovernor::parse);
  private static final Function<HttpResponse<?>, InflationRate> INFLATION_RATE = applyGenericResponseResult(InflationRate::parse);
  private static final Function<JsonIterator, long[]> PARSE_LONG_ARRAY = JsonIterator::readLongArray;

  static final Function<JsonIterator, Map<PublicKey, long[]>> KEY_LONG_ARRAY_MAP_PARSER = ji -> {
    if (ji.whatIsNext() == ValueType.NULL) {
      return Map.of();
    } else {
      final var schedule = new HashMap<PublicKey, long[]>();
      for (PublicKey validator; (validator = PublicKeyEncoding.parseObjectFieldBase58Encoded(ji)) != null; ) {
        schedule.put(validator, PARSE_LONG_ARRAY.apply(ji));
      }
      return schedule;
    }
  };
  private static final Function<HttpResponse<?>, Map<PublicKey, long[]>> LEADER_SCHEDULE = applyGenericResponseResult(KEY_LONG_ARRAY_MAP_PARSER);
  private static final Function<HttpResponse<?>, List<AccountLamports>> TOP_LAMPORT_ACCOUNTS = applyGenericResponseValue(AccountLamports::parseAccounts);
  private static final Function<HttpResponse<?>, List<InflationReward>> INFLATION_REWARDS = applyGenericResponseResult(InflationReward::parse);
  private static final Function<HttpResponse<?>, VoteAccounts> VOTE_ACCOUNTS = applyGenericResponseResult(VoteAccounts::parse);
  private static final Function<HttpResponse<?>, Long> LONG_VAL = applyGenericResponseResult(JsonIterator::readLong);
  private static final Function<HttpResponse<?>, Instant> INSTANT = applyGenericResponseResult(ji -> Instant.ofEpochSecond(ji.readLong()));
  private static final Function<HttpResponse<?>, ContextBoolVal> CONTEXT_BOOL_VAL = applyGenericResponseValue(ContextBoolVal::parse);
  private static final Function<HttpResponse<?>, String> STRING = applyGenericResponseResult(JsonIterator::readString);
  private static final Function<HttpResponse<?>, PublicKey> PUBLIC_KEY = applyGenericResponseResult(PublicKeyEncoding::parseBase58Encoded);
  static final Function<JsonIterator, List<PublicKey>> PUBLIC_KEY_LIST_PARSER = ji -> {
    final var strings = new ArrayList<PublicKey>();
    while (ji.readArray()) {
      strings.add(parseBase58Encoded(ji));
    }
    return strings;
  };
  private static final Function<HttpResponse<?>, List<PublicKey>> PUBLIC_KEY_LIST = applyGenericResponseResult(PUBLIC_KEY_LIST_PARSER);
  private static final Function<HttpResponse<?>, long[]> LONG_ARRAY = applyGenericResponseResult(PARSE_LONG_ARRAY);
  private static final Function<HttpResponse<?>, List<PerfSample>> PERF_SAMPLE = applyGenericResponseResult(PerfSample::parse);
  private static final Function<HttpResponse<?>, List<PrioritizationFee>> PRIORITIZATION_FEE = applyGenericResponseResult(PrioritizationFee::parse);
  private static final Function<HttpResponse<?>, List<TxSig>> TX_SIGNATURES = applyGenericResponseResult(TxSig::parseSignatures);
  private static final Function<HttpResponse<?>, List<TxStatus>> SIG_STATUS_LIST = applyGenericResponseValue(TxStatus::parseList);
  private static final Function<HttpResponse<?>, Supply> SUPPLY = applyGenericResponseValue(Supply::parse);
  private static final Function<HttpResponse<?>, TokenAmount> TOKEN_AMOUNT = applyGenericResponseValue(TokenAmount::parse);
  private static final Function<HttpResponse<?>, String> SEND_TX_RESPONSE_PARSER = applyGenericResponseResult(JsonIterator::readString);
  private static final Function<HttpResponse<?>, List<AccountTokenAmount>> ACCOUNT_TOKEN_AMOUNT = applyGenericResponseValue(AccountTokenAmount::parse);
  private static final Function<HttpResponse<?>, Tx> TRANSACTION = applyGenericResponseResult(Tx::parse);
  private static final Function<HttpResponse<?>, Version> VERSION = applyGenericResponseResult(Version::parse);

  private final Function<HttpResponse<?>, String> sendTxResponseParser;
  private final Function<HttpResponse<?>, LatestBlockHash> latestBlockhashResponseParser;

  SolanaJsonRpcClient(final URI endpoint,
                      final HttpClient httpClient,
                      final Duration requestTimeout,
                      final UnaryOperator<HttpRequest.Builder> extendRequest,
                      final BiPredicate<HttpResponse<?>, byte[]> testResponse,
                      final Commitment defaultCommitment,
                      final ScheduledExecutorService deadlineScheduler) {
    super(endpoint, httpClient, requestTimeout, extendRequest, testResponse, defaultCommitment, deadlineScheduler);
    this.latestBlockhashResponseParser = wrapResponseParser(LATEST_BLOCK_HASH);
    this.sendTxResponseParser = wrapResponseParser(SEND_TX_RESPONSE_PARSER);
  }

  @Override
  public CompletableFuture<NodeHealth> getHealth() {
    return getHealth(this.requestTimeout);
  }

  @Override
  public CompletableFuture<NodeHealth> getHealth(final Duration requestTimeout) {
    return sendPostRequest(SolanaJsonRpcClient.NODE_HEALTH, requestTimeout, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getHealth"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(defaultCommitment, account, factory);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final Commitment commitment,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(commitment, null, null, account, factory);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final BigInteger minContextSlot,
                                                               final PublicKey account) {
    return getAccountInfo(defaultCommitment, minContextSlot, account, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final DataSlice dataSlice,
                                                               final PublicKey account) {
    return getAccountInfo(defaultCommitment, dataSlice, account, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final Commitment commitment,
                                                               final BigInteger minContextSlot,
                                                               final PublicKey account) {
    return getAccountInfo(commitment, minContextSlot, account, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final Commitment commitment,
                                                               final DataSlice dataSlice,
                                                               final PublicKey account) {
    return getAccountInfo(commitment, dataSlice, account, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final BigInteger minContextSlot,
                                                               final DataSlice dataSlice,
                                                               final PublicKey account) {
    return getAccountInfo(defaultCommitment, minContextSlot, dataSlice, account, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<AccountInfo<byte[]>> getAccountInfo(final Commitment commitment,
                                                               final BigInteger minContextSlot,
                                                               final DataSlice dataSlice,
                                                               final PublicKey account) {
    return getAccountInfo(commitment, minContextSlot, dataSlice, account, BYTES_IDENTITY);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final BigInteger minContextSlot,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(defaultCommitment, minContextSlot, account, factory);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final DataSlice dataSlice,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(defaultCommitment, dataSlice, account, factory);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final Commitment commitment,
                                                              final BigInteger minContextSlot,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(commitment, minContextSlot, null, account, factory);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final Commitment commitment,
                                                              final DataSlice dataSlice,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    return getAccountInfo(commitment, null, dataSlice, account, factory);
  }

  @Override
  public <T> CompletableFuture<AccountInfo<T>> getAccountInfo(final Commitment commitment,
                                                              final BigInteger minContextSlot,
                                                              final DataSlice dataSlice,
                                                              final PublicKey account,
                                                              final BiFunction<PublicKey, byte[], T> factory) {
    final var builder = new StringBuilder(256);
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"getAccountInfo","params":[""");
    builder.append('"');
    builder.append(account.toBase58());
    builder.append('"');

    builder.append("""
        ,{"encoding":"base64","commitment":\"""");
    builder.append(commitment.getValue());
    builder.append('"');

    appendMinContextSlot(builder, minContextSlot);

    appendDataSlice(builder, dataSlice);

    builder.append("}]}");

    return sendPostRequest(
        applyGenericResponseValue((ji, context) -> AccountInfo.parse(account, ji, context, factory)),
        builder.toString()
    );
  }

  @Override
  public CompletableFuture<Lamports> getBalance(final PublicKey account) {
    return getBalance(defaultCommitment, account);
  }

  @Override
  public CompletableFuture<Lamports> getBalance(final Commitment commitment, final PublicKey account) {
    return getBalance(commitment, account, null);
  }

  @Override
  public CompletableFuture<Lamports> getBalance(final Commitment commitment,
                                                final PublicKey account,
                                                final BigInteger minContextSlot) {
    final var builder = new StringBuilder(160);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBalance","params":["%s",{"commitment":"%s\"""",
        id.incrementAndGet(), account, commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(CONTEXT_LONG_VAL, builder.append("}]}").toString());
  }

  /// The body of a request whose only parameter is agave's `RpcContextConfig`: the commitment and an
  /// optional minimum context slot, which is omitted when null.
  private String contextConfigBody(final String method, final Commitment commitment, final BigInteger minContextSlot) {
    final var builder = new StringBuilder(128);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"%s","params":[{"commitment":"%s\"""",
        id.incrementAndGet(), method, commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return builder.append("}]}").toString();
  }

  @Override
  public CompletableFuture<Block> getBlock(final long slot) {
    return getBlock(this.defaultCommitment, slot);
  }

  @Override
  public CompletableFuture<Block> getBlock(final long slot, final BlockTxDetails blockTxDetails) {
    return getBlock(this.defaultCommitment, slot, blockTxDetails);
  }

  @Override
  public CompletableFuture<Block> getBlock(final long slot,
                                           final BlockTxDetails blockTxDetails,
                                           final boolean rewards) {
    return getBlock(this.defaultCommitment, slot, blockTxDetails, rewards);
  }

  @Override
  public CompletableFuture<Block> getBlock(final Commitment commitment,
                                           final long slot,
                                           final BlockTxDetails blockTxDetails,
                                           final boolean rewards) {
    final var maxSupportedTransactionVersion = blockTxDetails == BlockTxDetails.full
        ? ",\"maxSupportedTransactionVersion\":" + MAX_SUPPORTED_TRANSACTION_VERSION
        : blockTxDetails == BlockTxDetails.accounts
        ? ",\"maxSupportedTransactionVersion\":" + MAX_SUPPORTED_ACCOUNTS_TRANSACTION_VERSION
        : "";
    return sendPostRequest(BLOCK, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getBlock","params":[%d,{"encoding":"base64","commitment":"%s","transactionDetails":"%s","rewards":%b%s}]}""",
            id.incrementAndGet(), slot, commitment.getValue(), blockTxDetails, rewards,
            maxSupportedTransactionVersion
        )
    );
  }

  @Override
  public CompletableFuture<BlockHeight> getBlockHeight() {
    return getBlockHeight(defaultCommitment);
  }

  @Override
  public CompletableFuture<BlockHeight> getBlockHeight(final Commitment commitment) {
    return getBlockHeight(commitment, null);
  }

  @Override
  public CompletableFuture<BlockHeight> getBlockHeight(final Commitment commitment, final BigInteger minContextSlot) {
    return sendPostRequest(BLOCK_HEIGHT, contextConfigBody("getBlockHeight", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction() {
    return getBlockProduction(defaultCommitment);
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final Commitment commitment) {
    return sendPostRequest(BLOCK_PRODUCTION, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getBlockProduction","params":[{"commitment":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final PublicKey identity) {
    return getBlockProduction(defaultCommitment, identity);
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final Commitment commitment, final PublicKey identity) {
    return sendPostRequest(BLOCK_PRODUCTION, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getBlockProduction","params":[{"commitment":"%s","identity":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue(), identity
        )
    );
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final long firstSlot) {
    return getBlockProduction(defaultCommitment, firstSlot);
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final Commitment commitment, final long firstSlot) {
    return sendPostRequest(BLOCK_PRODUCTION, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getBlockProduction","params":[{"commitment":"%s","range":{"firstSlot":%d}}]}""",
            id.incrementAndGet(), commitment.getValue(), firstSlot
        )
    );
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final PublicKey identity, final long firstSlot) {
    return getBlockProduction(defaultCommitment, identity, firstSlot);
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final Commitment commitment,
                                                               final PublicKey identity,
                                                               final long firstSlot) {
    return sendPostRequest(BLOCK_PRODUCTION, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getBlockProduction","params":[{"commitment":"%s","identity":"%s","range":{"firstSlot":%d}}]}""",
            id.incrementAndGet(), commitment.getValue(), identity, firstSlot
        )
    );
  }

  @Override
  public CompletableFuture<BlockProduction> getBlockProduction(final Commitment commitment,
                                                               final PublicKey identity,
                                                               final long firstSlot,
                                                               final long lastSlot) {
    final var builder = new StringBuilder(192);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBlockProduction","params":[{"commitment":"%s\"""",
        id.incrementAndGet(), commitment.getValue()
    ));
    if (identity != null) {
      builder.append("""
          ,"identity":\"""");
      builder.append(identity.toBase58());
      builder.append('"');
    }
    builder.append("""
        ,"range":{"firstSlot":""");
    builder.append(Long.toUnsignedString(firstSlot));
    builder.append("""
        ,"lastSlot":""");
    builder.append(Long.toUnsignedString(lastSlot));
    builder.append("}}]}");
    return sendPostRequest(BLOCK_PRODUCTION, builder.toString());
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final long startSlot) {
    return getBlocks(defaultCommitment, startSlot);
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final Commitment commitment, final long startSlot) {
    return getBlocks(commitment, startSlot, null);
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final Commitment commitment,
                                             final long startSlot,
                                             final BigInteger minContextSlot) {
    final var builder = new StringBuilder(128);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBlocks","params":[%d,{"commitment":"%s\"""",
        id.incrementAndGet(), startSlot, commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(LONG_ARRAY, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final long startSlot, final long endSlot) {
    return getBlocks(defaultCommitment, startSlot, endSlot);
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final Commitment commitment, final long startSlot, final long endSlot) {
    return getBlocks(commitment, startSlot, endSlot, null);
  }

  @Override
  public CompletableFuture<long[]> getBlocks(final Commitment commitment,
                                             final long startSlot,
                                             final long endSlot,
                                             final BigInteger minContextSlot) {
    final var builder = new StringBuilder(128);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBlocks","params":[%d,%d,{"commitment":"%s\"""",
        id.incrementAndGet(), startSlot, Math.min(endSlot, startSlot + 500_000), commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(LONG_ARRAY, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<long[]> getBlocksWithLimit(final long startSlot, final long limit) {
    return getBlocksWithLimit(defaultCommitment, startSlot, limit);
  }

  @Override
  public CompletableFuture<long[]> getBlocksWithLimit(final Commitment commitment,
                                                      final long startSlot,
                                                      final long limit) {
    return getBlocksWithLimit(commitment, startSlot, limit, null);
  }

  @Override
  public CompletableFuture<long[]> getBlocksWithLimit(final Commitment commitment,
                                                      final long startSlot,
                                                      final long limit,
                                                      final BigInteger minContextSlot) {
    final var builder = new StringBuilder(128);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBlocksWithLimit","params":[%d,%d,{"commitment":"%s\"""",
        id.incrementAndGet(), startSlot, Math.min(limit, 500_000), commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(LONG_ARRAY, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<Instant> getBlockTime(final long slot) {
    return sendPostRequest(INSTANT, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getBlockTime","params":[%d]}""", id.incrementAndGet(), slot
        )
    );
  }

  @Override
  public CompletableFuture<List<ClusterNode>> getClusterNodes() {
    return sendPostRequest(CLUSTER_NODES, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getClusterNodes"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<EpochInfo> getEpochInfo() {
    return getEpochInfo(defaultCommitment);
  }

  @Override
  public CompletableFuture<EpochInfo> getEpochInfo(final Commitment commitment) {
    return getEpochInfo(commitment, null);
  }

  @Override
  public CompletableFuture<EpochInfo> getEpochInfo(final Commitment commitment, final BigInteger minContextSlot) {
    return sendPostRequest(EPOCH_INFO, contextConfigBody("getEpochInfo", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<EpochSchedule> getEpochSchedule() {
    return sendPostRequest(EPOCH_SCHEDULE, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getEpochSchedule"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<FeeForMessage> getFeeForMessage(final String base64Msg) {
    return getFeeForMessage(defaultCommitment, base64Msg);
  }

  @Override
  public CompletableFuture<FeeForMessage> getFeeForMessage(final Commitment commitment, final String base64Msg) {
    return getFeeForMessage(commitment, base64Msg, null);
  }

  @Override
  public CompletableFuture<FeeForMessage> getFeeForMessage(final Commitment commitment,
                                                           final String base64Msg,
                                                           final BigInteger minContextSlot) {
    final var builder = new StringBuilder(base64Msg.length() + 128);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getFeeForMessage","params":["%s",{"commitment":"%s\"""",
        id.incrementAndGet(), base64Msg, commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(FEE_FOR_MESSAGE, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<Long> getFirstAvailableBlock() {
    return sendPostRequest(LONG_VAL, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getFirstAvailableBlock"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<String> getGenesisHash() {
    return sendPostRequest(STRING, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getGenesisHash"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<HighestSnapshotSlot> getHighestSnapshotSlot() {
    return sendPostRequest(HIGHEST_SNAPSHOT_SLOT, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getHighestSnapshotSlot"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<Identity> getIdentity() {
    return sendPostRequest(IDENTITY, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getIdentity"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<InflationGovernor> getInflationGovernor() {
    return getInflationGovernor(defaultCommitment);
  }

  @Override
  public CompletableFuture<InflationGovernor> getInflationGovernor(final Commitment commitment) {
    return sendPostRequest(INFLATION_GOVERNOR, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getInflationGovernor","params":[{"commitment":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<InflationRate> getInflationRate() {
    return sendPostRequest(INFLATION_RATE, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getInflationRate"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final SequencedCollection<PublicKey> keys) {
    return getInflationReward(defaultCommitment, keys);
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final Commitment commitment,
                                                                     final SequencedCollection<PublicKey> keys) {
    return sendPostRequest(INFLATION_REWARDS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getInflationReward","params":[%s,{"commitment":"%s"}]}""",
            id.incrementAndGet(), joinKeys(keys), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final SequencedCollection<PublicKey> keys,
                                                                     final long epoch) {
    return getInflationReward(defaultCommitment, keys, epoch);
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final Commitment commitment,
                                                                     final SequencedCollection<PublicKey> keys,
                                                                     final long epoch) {
    return sendPostRequest(INFLATION_REWARDS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getInflationReward","params":[%s,{"commitment":"%s","epoch":%d}]}""",
            id.incrementAndGet(), joinKeys(keys), commitment.getValue(), epoch
        )
    );
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final Commitment commitment,
                                                                     final SequencedCollection<PublicKey> keys,
                                                                     final BigInteger minContextSlot) {
    return sendPostRequest(INFLATION_REWARDS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getInflationReward","params":[%s,{"commitment":"%s","minContextSlot":%s}]}""",
            id.incrementAndGet(), joinKeys(keys), commitment.getValue(), minContextSlot
        )
    );
  }

  @Override
  public CompletableFuture<List<InflationReward>> getInflationReward(final Commitment commitment,
                                                                     final SequencedCollection<PublicKey> keys,
                                                                     final long epoch,
                                                                     final BigInteger minContextSlot) {
    return sendPostRequest(INFLATION_REWARDS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getInflationReward","params":[%s,{"commitment":"%s","epoch":%d,"minContextSlot":%s}]}""",
            id.incrementAndGet(), joinKeys(keys), commitment.getValue(), epoch, minContextSlot
        )
    );
  }

  @Override
  public CompletableFuture<List<AccountLamports>> getLargestAccounts() {
    return getLargestAccounts(defaultCommitment);
  }

  @Override
  public CompletableFuture<List<AccountLamports>> getLargestAccounts(final Commitment commitment) {
    return sendPostRequest(TOP_LAMPORT_ACCOUNTS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLargestAccounts","params":[{"commitment":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<List<AccountLamports>> getLargestAccounts(final LargestAccountsFilter filter) {
    return getLargestAccounts(defaultCommitment, filter);
  }

  @Override
  public CompletableFuture<List<AccountLamports>> getLargestAccounts(final Commitment commitment,
                                                                     final LargestAccountsFilter filter) {
    return sendPostRequest(TOP_LAMPORT_ACCOUNTS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLargestAccounts","params":[{"commitment":"%s","filter":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue(), filter.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<LatestBlockHash> getLatestBlockHash() {
    return getLatestBlockHash(defaultCommitment);
  }

  @Override
  public CompletableFuture<LatestBlockHash> getLatestBlockHash(final Commitment commitment) {
    return getLatestBlockHash(commitment, null);
  }

  @Override
  public CompletableFuture<LatestBlockHash> getLatestBlockHash(final Commitment commitment,
                                                               final BigInteger minContextSlot) {
    return sendPostRequestNoWrap(
        latestBlockhashResponseParser,
        contextConfigBody("getLatestBlockhash", commitment, minContextSlot)
    );
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule() {
    return getLeaderSchedule(defaultCommitment);
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final Commitment commitment) {
    return sendPostRequest(LEADER_SCHEDULE, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLeaderSchedule","params":[null,{"commitment":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final long slot) {
    return getLeaderSchedule(defaultCommitment, slot);
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final Commitment commitment, final long slot) {
    return sendPostRequest(LEADER_SCHEDULE, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLeaderSchedule","params":[%d,{"commitment":"%s"}]}""",
            id.incrementAndGet(), slot, commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final long slot, final PublicKey identity) {
    return getLeaderSchedule(defaultCommitment, slot, identity);
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final Commitment commitment,
                                                                     final long slot,
                                                                     final PublicKey identity) {
    return sendPostRequest(LEADER_SCHEDULE, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLeaderSchedule","params":[%d,{"commitment":"%s","identity":"%s"}]}""",
            id.incrementAndGet(), slot, commitment.getValue(), identity
        )
    );
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final PublicKey identity) {
    return getLeaderSchedule(defaultCommitment, identity);
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final Commitment commitment,
                                                                     final PublicKey identity) {
    return sendPostRequest(LEADER_SCHEDULE, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getLeaderSchedule","params":[null,{"commitment":"%s","identity":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue(), identity
        )
    );
  }

  @Override
  public CompletableFuture<Map<PublicKey, long[]>> getLeaderSchedule(final Commitment commitment,
                                                                     final Long slot,
                                                                     final PublicKey identity,
                                                                     final boolean keyByVoteAccount) {
    final var builder = new StringBuilder(192);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getLeaderSchedule","params":[%s,{"commitment":"%s\"""",
        id.incrementAndGet(), slot == null ? "null" : Long.toUnsignedString(slot), commitment.getValue()
    ));
    if (identity != null) {
      builder.append(",\"identity\":\"").append(identity.toBase58()).append('"');
    }
    builder.append(",\"keyByVoteAccount\":").append(keyByVoteAccount).append("}]}");
    return sendPostRequest(LEADER_SCHEDULE, builder.toString());
  }

  @Override
  public CompletableFuture<Long> getMaxRetransmitSlot() {
    return sendPostRequest(LONG_VAL, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getMaxRetransmitSlot"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<Long> getMaxShredInsertSlot() {
    return sendPostRequest(LONG_VAL, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getMaxShredInsertSlot"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<Long> getMinimumBalanceForRentExemption(final long accountLength) {
    return sendPostRequest(LONG_VAL, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getMinimumBalanceForRentExemption","params":[%d]}""",
            id.incrementAndGet(), accountLength
        )
    );
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(defaultCommitment, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final Commitment commitment,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(commitment, null, null, keys, factory);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final DataSlice dataSlice,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(defaultCommitment, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final BigInteger minContextSlot,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(defaultCommitment, minContextSlot, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final BigInteger minContextSlot,
                                                                          final DataSlice dataSlice,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(defaultCommitment, minContextSlot, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final Commitment commitment,
                                                                          final BigInteger minContextSlot,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(commitment, minContextSlot, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final Commitment commitment,
                                                                          final DataSlice dataSlice,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(commitment, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getMultipleAccounts(final Commitment commitment,
                                                                          final BigInteger minContextSlot,
                                                                          final DataSlice dataSlice,
                                                                          final SequencedCollection<PublicKey> keys) {
    return getMultipleAccounts(commitment, minContextSlot, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final DataSlice dataSlice,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(defaultCommitment, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final BigInteger minContextSlot,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(defaultCommitment, minContextSlot, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final BigInteger minContextSlot,
                                                                         final DataSlice dataSlice,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(defaultCommitment, minContextSlot, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final Commitment commitment,
                                                                         final DataSlice dataSlice,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(commitment, null, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final Commitment commitment,
                                                                         final BigInteger minContextSlot,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getMultipleAccounts(commitment, minContextSlot, null, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getMultipleAccounts(final Commitment commitment,
                                                                         final BigInteger minContextSlot,
                                                                         final DataSlice dataSlice,
                                                                         final SequencedCollection<PublicKey> keys,
                                                                         final BiFunction<PublicKey, byte[], T> factory) {
    return getAppliedAccounts(
        commitment, minContextSlot, dataSlice, keys,
        (ji, context) -> AccountInfo.parseAccountsFromKeys(keys, ji, context, factory)
    );
  }

  private <R> CompletableFuture<R> getAppliedAccounts(final Commitment commitment,
                                                      final BigInteger minContextSlot,
                                                      final DataSlice dataSlice,
                                                      final SequencedCollection<PublicKey> keys,
                                                      final BiFunction<JsonIterator, Context, R> adapter) {
    if (keys.isEmpty()) {
      throw new IllegalArgumentException("keys must not be empty");
    }

    final var builder = new StringBuilder(512);
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"getMultipleAccounts","params":[[""");
    final var iterator = keys.iterator();
    for (PublicKey key; ; ) {
      key = iterator.next();
      builder.append('"');
      builder.append(key.toBase58());
      builder.append('"');
      if (iterator.hasNext()) {
        builder.append(',');
      } else {
        break;
      }
    }

    builder.append("""
        ],{"encoding":"base64","commitment":\"""");
    builder.append(commitment.getValue());
    builder.append('"');

    appendMinContextSlot(builder, minContextSlot);

    appendDataSlice(builder, dataSlice);

    builder.append("}]}");

    return sendPostRequest(applyGenericResponseValue(adapter), builder.toString());
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(defaultCommitment, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final Commitment commitment,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(commitment, null, null, keys, factory);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final DataSlice dataSlice,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(defaultCommitment, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final BigInteger minContextSlot,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(defaultCommitment, minContextSlot, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final BigInteger minContextSlot,
                                                                  final DataSlice dataSlice,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(defaultCommitment, minContextSlot, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final Commitment commitment,
                                                                  final BigInteger minContextSlot,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(commitment, minContextSlot, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final Commitment commitment,
                                                                  final DataSlice dataSlice,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(commitment, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getAccounts(final Commitment commitment,
                                                                  final BigInteger minContextSlot,
                                                                  final DataSlice dataSlice,
                                                                  final SequencedCollection<PublicKey> keys) {
    return getAccounts(commitment, minContextSlot, dataSlice, keys, BYTES_IDENTITY);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final DataSlice dataSlice,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(defaultCommitment, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final BigInteger minContextSlot,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(defaultCommitment, minContextSlot, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final BigInteger minContextSlot,
                                                                 final DataSlice dataSlice,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(defaultCommitment, minContextSlot, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final Commitment commitment,
                                                                 final DataSlice dataSlice,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(commitment, null, dataSlice, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final Commitment commitment,
                                                                 final BigInteger minContextSlot,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAccounts(commitment, minContextSlot, null, keys, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getAccounts(final Commitment commitment,
                                                                 final BigInteger minContextSlot,
                                                                 final DataSlice dataSlice,
                                                                 final SequencedCollection<PublicKey> keys,
                                                                 final BiFunction<PublicKey, byte[], T> factory) {
    return getAppliedAccounts(
        commitment, minContextSlot, dataSlice, keys,
        (ji, context) -> AccountInfo.parseAccountsFromKeysWithNulls(keys, ji, context, factory)
    );
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, null, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Collection<Filter> filters,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, defaultCommitment, filters, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final Collection<Filter> filters,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, commitment, 0, filters, null, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final long minContextSlot,
                                                                        final Collection<Filter> filters,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, commitment, minContextSlot, filters, null, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final Collection<Filter> filters,
                                                                        final DataSlice dataSlice,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, commitment, null, filters, dataSlice, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final long minContextSlot,
                                                                        final Collection<Filter> filters,
                                                                        final DataSlice dataSlice,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(
        requestTimeout,
        programId,
        commitment,
        minContextSlot == 0 ? null : new BigInteger(Long.toUnsignedString(minContextSlot)),
        filters,
        dataSlice,
        factory
    );
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final BigInteger minContextSlot,
                                                                        final Collection<Filter> filters,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    return getProgramAccounts(requestTimeout, programId, commitment, minContextSlot, filters, null, factory);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final Duration requestTimeout,
                                                                        final PublicKey programId,
                                                                        final Commitment commitment,
                                                                        final BigInteger minContextSlot,
                                                                        final Collection<Filter> filters,
                                                                        final DataSlice dataSlice,
                                                                        final BiFunction<PublicKey, byte[], T> factory) {
    final var request = new ProgramAccountsRequestRecord<>(
        requestTimeout,
        programId,
        commitment,
        minContextSlot,
        filters,
        dataSlice,
        RpcEncoding.base64,
        null,
        factory,
        null
    );
    return getProgramAccounts(request);
  }

  @Override
  public <T> CompletableFuture<List<AccountInfo<T>>> getProgramAccounts(final ProgramAccountsRequest<T> request) {
    final var zstdDecompressor = request.zstdDecompressor();
    if (request.encoding() == RpcEncoding.base64_zstd && zstdDecompressor == null) {
      throw ProgramAccountsRequest.Builder.missingZstdDecompressor();
    }
    final var body = request.toJson(id.incrementAndGet(), this.defaultCommitment);
    final var responseFactory = request.factory();
    return sendPostRequest(
        applyGenericResponseValue(
            (ji, context) -> AccountInfo.parseAccounts(ji, context, responseFactory, zstdDecompressor)
        ),
        requireNonNullElse(request.requestTimeout(), PROGRAM_ACCOUNTS_TIMEOUT),
        body
    );
  }

  @Override
  public CompletableFuture<List<PerfSample>> getRecentPerformanceSamples(final int limit) {
    return sendPostRequest(PERF_SAMPLE, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getRecentPerformanceSamples","params":[%d]}""", id.incrementAndGet(), Math.min(limit, 720)
        )
    );
  }

  private CompletableFuture<List<PrioritizationFee>> recentPrioritizationFees(final Collection<PublicKey> writablePublicKeys) {
    final var params = writablePublicKeys == null || writablePublicKeys.isEmpty() ? "" : writablePublicKeys.stream()
        .map(PublicKey::toBase58)
        .collect(Collectors.joining("\",\"", "[\"", "\"]"));
    final var body = format("""
        {"jsonrpc":"2.0","id":%d,"method":"getRecentPrioritizationFees","params":[%s]}""", id.incrementAndGet(), params
    );
    return sendPostRequest(PRIORITIZATION_FEE, body);
  }

  @Override
  public CompletableFuture<List<PrioritizationFee>> getRecentPrioritizationFees(final SequencedCollection<PublicKey> writablePublicKeys) {
    return recentPrioritizationFees(writablePublicKeys);
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddress(final PublicKey address, final int limit) {
    return getSignaturesForAddress(defaultCommitment, address, limit);
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddress(final Commitment commitment,
                                                                final PublicKey address,
                                                                final int limit) {
    return sendPostRequest(TX_SIGNATURES, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getSignaturesForAddress","params":["%s",{"commitment":"%s","limit":%d}]}""",
            id.incrementAndGet(), address, commitment.getValue(), Math.min(limit, 1_000)
        )
    );
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddressBefore(final PublicKey address,
                                                                      final int limit,
                                                                      final String beforeTxSig) {
    return getSignaturesForAddressBefore(defaultCommitment, address, limit, beforeTxSig);
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddressBefore(final Commitment commitment,
                                                                      final PublicKey address,
                                                                      final int limit,
                                                                      final String beforeTxSig) {
    return sendPostRequest(TX_SIGNATURES, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getSignaturesForAddress","params":["%s",{"commitment":"%s","limit":%d,"before":"%s"}]}""",
            id.incrementAndGet(), address.toBase58(), commitment.getValue(), Math.min(limit, 1_000), beforeTxSig
        )
    );
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddressUntil(final PublicKey address,
                                                                     final int limit,
                                                                     final String untilTxSig) {
    return getSignaturesForAddressUntil(defaultCommitment, address, limit, untilTxSig);
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddressUntil(final Commitment commitment,
                                                                     final PublicKey address,
                                                                     final int limit,
                                                                     final String untilTxSig) {
    return sendPostRequest(TX_SIGNATURES, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getSignaturesForAddress","params":["%s",{"commitment":"%s","limit":%d,"until":"%s"}]}""",
            id.incrementAndGet(), address.toBase58(), commitment.getValue(), Math.min(limit, 1_000), untilTxSig
        )
    );
  }

  @Override
  public CompletableFuture<List<TxSig>> getSignaturesForAddress(final Commitment commitment,
                                                                final PublicKey address,
                                                                final int limit,
                                                                final String beforeTxSig,
                                                                final String untilTxSig,
                                                                final BigInteger minContextSlot) {
    final var builder = new StringBuilder(256);
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"getSignaturesForAddress","params":[""");
    builder.append('"');
    builder.append(address.toBase58());
    builder.append('"');

    builder.append("""
        ,{"commitment":\"""");
    builder.append(commitment.getValue());
    builder.append('"');

    builder.append("""
        ,"limit":""");
    builder.append(Math.min(limit, 1_000));

    if (beforeTxSig != null) {
      builder.append("""
          ,"before":\"""");
      builder.append(beforeTxSig);
      builder.append('"');
    }

    if (untilTxSig != null) {
      builder.append("""
          ,"until":\"""");
      builder.append(untilTxSig);
      builder.append('"');
    }

    appendMinContextSlot(builder, minContextSlot);

    builder.append("}]}");

    return sendPostRequest(TX_SIGNATURES, builder.toString());
  }

  private String sigStatusBody(final SequencedCollection<String> signatures, final boolean searchTransactionHistory) {
    return sigStatusBody(null, signatures, searchTransactionHistory, null);
  }

  private String sigStatusBody(final Commitment commitment,
                               final SequencedCollection<String> signatures,
                               final boolean searchTransactionHistory,
                               final BigInteger minContextSlot) {
    final var joined = String.join("\",\"", signatures);
    final var builder = new StringBuilder(joined.length() + 192);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getSignatureStatuses","params":[["%s"],{"searchTransactionHistory":%b""",
        id.incrementAndGet(), joined, searchTransactionHistory
    ));
    if (commitment != null) {
      builder.append(",\"commitment\":\"").append(commitment.getValue()).append('"');
    }
    appendMinContextSlot(builder, minContextSlot);
    return builder.append("}]}").toString();
  }

  @Override
  public CompletableFuture<Map<String, TxStatus>> getSignatureStatuses(final SequencedCollection<String> signatures,
                                                                       final boolean searchTransactionHistory) {
    return sendPostRequest(
        applyGenericResponseValue((ji, context) -> TxStatus.parse(signatures, ji, context)),
        sigStatusBody(signatures, searchTransactionHistory)
    );
  }

  @Override
  public CompletableFuture<List<TxStatus>> getSigStatusList(final SequencedCollection<String> signatures,
                                                            final boolean searchTransactionHistory) {
    return sendPostRequest(SIG_STATUS_LIST, sigStatusBody(signatures, searchTransactionHistory));
  }

  @Override
  public CompletableFuture<Map<String, TxStatus>> getSignatureStatuses(final Commitment commitment,
                                                                       final SequencedCollection<String> signatures,
                                                                       final boolean searchTransactionHistory,
                                                                       final BigInteger minContextSlot) {
    return sendPostRequest(
        applyGenericResponseValue((ji, context) -> TxStatus.parse(signatures, ji, context)),
        sigStatusBody(commitment, signatures, searchTransactionHistory, minContextSlot)
    );
  }

  @Override
  public CompletableFuture<List<TxStatus>> getSigStatusList(final Commitment commitment,
                                                            final SequencedCollection<String> signatures,
                                                            final boolean searchTransactionHistory,
                                                            final BigInteger minContextSlot) {
    return sendPostRequest(SIG_STATUS_LIST, sigStatusBody(commitment, signatures, searchTransactionHistory, minContextSlot));
  }

  @Override
  public CompletableFuture<Long> getSlot() {
    return getSlot(defaultCommitment);
  }

  @Override
  public CompletableFuture<Long> getSlot(final Commitment commitment) {
    return getSlot(commitment, null);
  }

  @Override
  public CompletableFuture<Long> getSlot(final Commitment commitment, final BigInteger minContextSlot) {
    return sendPostRequest(LONG_VAL, contextConfigBody("getSlot", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<PublicKey> getSlotLeader() {
    return getSlotLeader(defaultCommitment);
  }

  @Override
  public CompletableFuture<PublicKey> getSlotLeader(final Commitment commitment) {
    return getSlotLeader(commitment, null);
  }

  @Override
  public CompletableFuture<PublicKey> getSlotLeader(final Commitment commitment, final BigInteger minContextSlot) {
    return sendPostRequest(PUBLIC_KEY, contextConfigBody("getSlotLeader", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<List<PublicKey>> getSlotLeaders(final long from, final int limit) {
    return sendPostRequest(PUBLIC_KEY_LIST, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getSlotLeaders","params":[%d,%d]}""",
            id.incrementAndGet(), from, Math.min(limit, 5_000)
        )
    );
  }

  @Override
  public CompletableFuture<Lamports> getStakeMinimumDelegation() {
    return getStakeMinimumDelegation(defaultCommitment);
  }

  @Override
  public CompletableFuture<Lamports> getStakeMinimumDelegation(final Commitment commitment) {
    return getStakeMinimumDelegation(commitment, null);
  }

  @Override
  public CompletableFuture<Lamports> getStakeMinimumDelegation(final Commitment commitment,
                                                               final BigInteger minContextSlot) {
    return sendPostRequest(CONTEXT_LONG_VAL, contextConfigBody("getStakeMinimumDelegation", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<Supply> getSupply() {
    return getSupply(defaultCommitment, false);
  }

  @Override
  public CompletableFuture<Supply> getSupply(final Commitment commitment,
                                             final boolean excludeNonCirculatingAccountsList) {
    return sendPostRequest(SUPPLY, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getSupply","params":[{"commitment":"%s","excludeNonCirculatingAccountsList":%b}]}""",
            id.incrementAndGet(), commitment.getValue(), excludeNonCirculatingAccountsList
        )
    );
  }

  @Override
  public CompletableFuture<TokenAmount> getTokenAccountBalance(final PublicKey tokenAccount) {
    return getTokenAccountBalance(defaultCommitment, tokenAccount);
  }

  @Override
  public CompletableFuture<TokenAmount> getTokenAccountBalance(final Commitment commitment,
                                                               final PublicKey tokenAccount) {
    return sendPostRequest(TOKEN_AMOUNT, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getTokenAccountBalance","params":["%s",{"commitment":"%s"}]}""",
            id.incrementAndGet(), tokenAccount.toBase58(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForTokenMintByDelegate(final PublicKey delegate,
                                                                                                   final PublicKey tokenMint) {
    return getTokenAccountsForTokenMintByDelegate(defaultCommitment, delegate, tokenMint);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForTokenMintByDelegate(final Commitment commitment,
                                                                                                   final PublicKey delegate,
                                                                                                   final PublicKey tokenMint) {
    return tokenAccounts("getTokenAccountsByDelegate", delegate, "mint", tokenMint, commitment, null, null, TokenAccount.FACTORY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getTokenAccountsForTokenMintByDelegate(final Commitment commitment,
                                                                                             final BigInteger minContextSlot,
                                                                                             final DataSlice dataSlice,
                                                                                             final PublicKey delegate,
                                                                                             final PublicKey tokenMint) {
    return tokenAccounts("getTokenAccountsByDelegate", delegate, "mint", tokenMint, commitment, minContextSlot, dataSlice, BYTES_IDENTITY);
  }

  /// `getTokenAccountsByOwner` and `getTokenAccountsByDelegate` share agave's `RpcAccountInfoConfig`,
  /// so one body serves both: the first parameter is the owner or delegate, the second the mint or
  /// token program filter, and the config carries the commitment, the optional minimum context slot
  /// and the optional data slice, each omitted when null. The released overloads decode with
  /// [TokenAccount#FACTORY]; every other one hands the caller the bytes through [AccountInfo#BYTES_IDENTITY].
  private <T> CompletableFuture<List<AccountInfo<T>>> tokenAccounts(final String method,
                                                                    final PublicKey key,
                                                                    final String filterName,
                                                                    final PublicKey filterKey,
                                                                    final Commitment commitment,
                                                                    final BigInteger minContextSlot,
                                                                    final DataSlice dataSlice,
                                                                    final BiFunction<PublicKey, byte[], T> factory) {
    final var builder = new StringBuilder(256);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"%s","params":["%s",{"%s":"%s"},{"commitment":"%s","encoding":"base64\"""",
        id.incrementAndGet(), method, key.toBase58(), filterName, filterKey.toBase58(), commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    appendDataSlice(builder, dataSlice);
    return sendPostRequest(
        applyGenericResponseValue((ji, context) -> AccountInfo.parseAccounts(ji, context, factory)),
        builder.append("}]}").toString()
    );
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForProgramByDelegate(final PublicKey delegate,
                                                                                                 final PublicKey programId) {
    return getTokenAccountsForProgramByDelegate(defaultCommitment, delegate, programId);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForProgramByDelegate(final Commitment commitment,
                                                                                                 final PublicKey delegate,
                                                                                                 final PublicKey programId) {
    return tokenAccounts("getTokenAccountsByDelegate", delegate, "programId", programId, commitment, null, null, TokenAccount.FACTORY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getTokenAccountsForProgramByDelegate(final Commitment commitment,
                                                                                           final BigInteger minContextSlot,
                                                                                           final DataSlice dataSlice,
                                                                                           final PublicKey delegate,
                                                                                           final PublicKey programId) {
    return tokenAccounts("getTokenAccountsByDelegate", delegate, "programId", programId, commitment, minContextSlot, dataSlice, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForTokenMintByOwner(final PublicKey owner,
                                                                                                final PublicKey tokenMint) {
    return getTokenAccountsForTokenMintByOwner(defaultCommitment, owner, tokenMint);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForTokenMintByOwner(final Commitment commitment,
                                                                                                final PublicKey owner,
                                                                                                final PublicKey tokenMint) {
    return tokenAccounts("getTokenAccountsByOwner", owner, "mint", tokenMint, commitment, null, null, TokenAccount.FACTORY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getTokenAccountsForTokenMintByOwner(final Commitment commitment,
                                                                                          final BigInteger minContextSlot,
                                                                                          final DataSlice dataSlice,
                                                                                          final PublicKey owner,
                                                                                          final PublicKey tokenMint) {
    return tokenAccounts("getTokenAccountsByOwner", owner, "mint", tokenMint, commitment, minContextSlot, dataSlice, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForProgramByOwner(final PublicKey owner,
                                                                                              final PublicKey programId) {
    return getTokenAccountsForProgramByOwner(defaultCommitment, owner, programId);
  }

  @Override
  public CompletableFuture<List<AccountInfo<TokenAccount>>> getTokenAccountsForProgramByOwner(final Commitment commitment,
                                                                                              final PublicKey owner,
                                                                                              final PublicKey programId) {
    return tokenAccounts("getTokenAccountsByOwner", owner, "programId", programId, commitment, null, null, TokenAccount.FACTORY);
  }

  @Override
  public CompletableFuture<List<AccountInfo<byte[]>>> getTokenAccountsForProgramByOwner(final Commitment commitment,
                                                                                        final BigInteger minContextSlot,
                                                                                        final DataSlice dataSlice,
                                                                                        final PublicKey owner,
                                                                                        final PublicKey programId) {
    return tokenAccounts("getTokenAccountsByOwner", owner, "programId", programId, commitment, minContextSlot, dataSlice, BYTES_IDENTITY);
  }

  @Override
  public CompletableFuture<List<AccountTokenAmount>> getTokenLargestAccounts(final PublicKey tokenMint) {
    return getTokenLargestAccounts(defaultCommitment, tokenMint);
  }

  @Override
  public CompletableFuture<List<AccountTokenAmount>> getTokenLargestAccounts(final Commitment commitment,
                                                                             final PublicKey tokenMint) {
    return sendPostRequest(ACCOUNT_TOKEN_AMOUNT, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getTokenLargestAccounts","params":["%s",{"commitment":"%s"}]}""",
            id.incrementAndGet(), tokenMint.toBase58(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<TokenAmount> getTokenSupply(final PublicKey tokenMintAccount) {
    return getTokenSupply(defaultCommitment, tokenMintAccount);
  }

  @Override
  public CompletableFuture<TokenAmount> getTokenSupply(final Commitment commitment, final PublicKey tokenMintAccount) {
    return sendPostRequest(TOKEN_AMOUNT, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getTokenSupply","params":["%s",{"commitment":"%s"}]}""",
            id.incrementAndGet(), tokenMintAccount.toBase58(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<Tx> getTransaction(final String txSignature) {
    return getTransaction(defaultCommitment, txSignature);
  }

  @Override
  public CompletableFuture<Tx> getTransaction(final Commitment commitment, final String txSignature) {
    return getTransaction(commitment, txSignature, null);
  }

  @Override
  public CompletableFuture<Tx> getTransaction(final Commitment commitment,
                                              final String txSignature,
                                              final BigInteger minContextSlot) {
    final var builder = new StringBuilder(256);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"getTransaction","params":["%s",{"commitment":"%s","maxSupportedTransactionVersion":%d,"encoding":"base64\"""",
        id.incrementAndGet(), txSignature, commitment.getValue(), MAX_SUPPORTED_TRANSACTION_VERSION
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(TRANSACTION, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<Long> getTransactionCount() {
    return getTransactionCount(defaultCommitment);
  }

  @Override
  public CompletableFuture<Long> getTransactionCount(final Commitment commitment) {
    return getTransactionCount(commitment, null);
  }

  @Override
  public CompletableFuture<Long> getTransactionCount(final Commitment commitment, final BigInteger minContextSlot) {
    return sendPostRequest(LONG_VAL, contextConfigBody("getTransactionCount", commitment, minContextSlot));
  }

  @Override
  public CompletableFuture<Version> getVersion() {
    return sendPostRequest(VERSION, format("""
            {"jsonrpc":"2.0","id":%d,"method":"getVersion"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<VoteAccounts> getVoteAccounts() {
    return getVoteAccounts(defaultCommitment);
  }

  @Override
  public CompletableFuture<VoteAccounts> getVoteAccounts(final Commitment commitment) {
    return sendPostRequest(VOTE_ACCOUNTS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getVoteAccounts","params":[{"commitment":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<VoteAccounts> getVoteAccounts(final PublicKey validatorVoteAddress) {
    return getVoteAccounts(defaultCommitment, validatorVoteAddress);
  }

  @Override
  public CompletableFuture<VoteAccounts> getVoteAccounts(final Commitment commitment,
                                                         final PublicKey validatorVoteAddress) {
    return sendPostRequest(VOTE_ACCOUNTS, format("""
                {"jsonrpc":"2.0","id":%d,"method":"getVoteAccounts","params":[{"commitment":"%s","votePubkey":"%s"}]}""",
            id.incrementAndGet(), commitment.getValue(), validatorVoteAddress.toBase58()
        )
    );
  }

  @Override
  public CompletableFuture<VoteAccounts> getVoteAccounts(final Commitment commitment,
                                                         final PublicKey validatorVoteAddress,
                                                         final boolean keepUnstakedDelinquents,
                                                         final BigInteger delinquentSlotDistance) {
    final var builder = new StringBuilder(256);
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"getVoteAccounts","params":[{"commitment":\"""");
    builder.append(commitment.getValue());
    builder.append('"');

    if (validatorVoteAddress != null) {
      builder.append("""
          ,"votePubkey":\"""");
      builder.append(validatorVoteAddress.toBase58());
      builder.append('"');
    }

    if (keepUnstakedDelinquents) {
      builder.append("""
          ,"keepUnstakedDelinquents":true""");
    }

    if (delinquentSlotDistance != null) {
      builder.append("""
          ,"delinquentSlotDistance":""");
      builder.append(delinquentSlotDistance);
    }

    builder.append("}]}");

    return sendPostRequest(VOTE_ACCOUNTS, builder.toString());
  }

  @Override
  public CompletableFuture<ContextBoolVal> isBlockHashValid(final String b58BlockHash) {
    return isBlockHashValid(defaultCommitment, b58BlockHash);
  }

  @Override
  public CompletableFuture<ContextBoolVal> isBlockHashValid(final Commitment commitment, final String b58BlockHash) {
    return isBlockHashValid(commitment, b58BlockHash, null);
  }

  @Override
  public CompletableFuture<ContextBoolVal> isBlockHashValid(final Commitment commitment,
                                                            final String b58BlockHash,
                                                            final BigInteger minContextSlot) {
    final var builder = new StringBuilder(160);
    builder.append(format("""
            {"jsonrpc":"2.0","id":%d,"method":"isBlockhashValid","params":["%s",{"commitment":"%s\"""",
        id.incrementAndGet(), b58BlockHash, commitment.getValue()
    ));
    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(CONTEXT_BOOL_VAL, builder.append("}]}").toString());
  }

  @Override
  public CompletableFuture<Long> minimumLedgerSlot() {
    return sendPostRequest(LONG_VAL, format("""
            {"jsonrpc":"2.0","id":%d,"method":"minimumLedgerSlot"}""", id.incrementAndGet()
        )
    );
  }

  @Override
  public CompletableFuture<String> requestAirdrop(final PublicKey key, final long lamports) {
    return requestAirdrop(defaultCommitment, key, lamports);
  }

  @Override
  public CompletableFuture<String> requestAirdrop(final Commitment commitment,
                                                  final PublicKey key,
                                                  final long lamports) {
    return sendPostRequest(STRING, format("""
                {"jsonrpc":"2.0","id":%d,"method":"requestAirdrop","params":["%s",%d,{"commitment":"%s"}]}""",
            id.incrementAndGet(), key.toBase58(), lamports, commitment.getValue()
        )
    );
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Transaction transaction,
                                                   final Signer signer,
                                                   final byte[] recentBlockHash) {
    return sendTransaction(defaultCommitment, transaction, signer, recentBlockHash);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Commitment preflightCommitment,
                                                   final Transaction transaction,
                                                   final Signer signer,
                                                   final byte[] recentBlockHash) {
    final var base64SignedTx = transaction.signAndBase64Encode(recentBlockHash, signer);
    return sendTransaction(preflightCommitment, base64SignedTx);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Transaction transaction,
                                                   final SequencedCollection<? extends Signer> signers,
                                                   final byte[] recentBlockHash) {
    return sendTransaction(defaultCommitment, transaction, signers, recentBlockHash);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Commitment preflightCommitment,
                                                   final Transaction transaction,
                                                   final SequencedCollection<? extends Signer> signers,
                                                   final byte[] recentBlockHash) {
    final var base64SignedTx = transaction.signInOrderAndBase64Encode(recentBlockHash, signers);
    return sendTransaction(preflightCommitment, base64SignedTx);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final String base64SignedTx, final int maxRetries) {
    return sendTransaction(this.defaultCommitment, base64SignedTx, maxRetries);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Commitment preflightCommitment,
                                                   final String base64SignedTx,
                                                   final int maxRetries) {
    return sendTransaction(preflightCommitment, base64SignedTx, maxRetries, null);
  }

  @Override
  public CompletableFuture<String> sendTransaction(final Commitment preflightCommitment,
                                                   final String base64SignedTx,
                                                   final int maxRetries,
                                                   final BigInteger minContextSlot) {
    return sendTransaction(false, preflightCommitment, base64SignedTx, maxRetries, minContextSlot);
  }

  @Override
  public CompletableFuture<String> sendTransactionSkipPreflight(final Commitment preflightCommitment,
                                                                final String base64SignedTx,
                                                                final int maxRetries) {
    return sendTransactionSkipPreflight(preflightCommitment, base64SignedTx, maxRetries, null);
  }

  @Override
  public CompletableFuture<String> sendTransactionSkipPreflight(final Commitment preflightCommitment,
                                                                final String base64SignedTx,
                                                                final int maxRetries,
                                                                final BigInteger minContextSlot) {
    return sendTransaction(true, preflightCommitment, base64SignedTx, maxRetries, minContextSlot);
  }

  private CompletableFuture<String> sendTransaction(final boolean skipPreflight,
                                                    final Commitment preflightCommitment,
                                                    final String base64SignedTx,
                                                    final int maxRetries,
                                                    final BigInteger minContextSlot) {
    final var builder = new StringBuilder(base64SignedTx.length() + 222);
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"sendTransaction","params":[\"""");
    builder.append(base64SignedTx);

    builder.append("""
        ",{"encoding":"base64\"""");
    if (skipPreflight) {
      builder.append("""
          ,"skipPreflight":true""");
    }
    builder.append("""
        ,"preflightCommitment":\"""");
    builder.append(preflightCommitment.getValue());

    builder.append("""
        ","maxRetries":""");
    builder.append(maxRetries);

    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequestNoWrap(sendTxResponseParser, builder.append("}]}").toString());
  }

  private static String joinSimulationAccounts(final SequencedCollection<PublicKey> accounts) {
    return accounts.stream()
        .map(PublicKey::toBase58)
        .collect(Collectors.joining("\",\"", ",\"accounts\":{\"addresses\":[\"", "\"],\"encoding\":\"base64\"}"));
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Transaction transaction) {
    return simulateTransaction(defaultCommitment, transaction, true);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Transaction transaction,
                                                             final boolean replaceRecentBlockhash) {
    return simulateTransaction(defaultCommitment, transaction, replaceRecentBlockhash);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final Transaction transaction,
                                                             final boolean replaceRecentBlockhash) {
    final var base64TxData = transaction.base64EncodeToString();
    return simulateTransaction(commitment, base64TxData, replaceRecentBlockhash);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final String base64EncodedTx) {
    return simulateTransaction(defaultCommitment, base64EncodedTx, true);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash) {
    return simulateTransaction(defaultCommitment, base64EncodedTx, replaceRecentBlockhash);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash) {
    return simulateTransaction(commitment, base64EncodedTx, replaceRecentBlockhash, false);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransactionWithInnerInstructions(final Commitment commitment,
                                                                                  final Transaction transaction) {
    return simulateTransaction(commitment, transaction, true, true);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransactionWithInnerInstructions(final Transaction transaction) {
    return simulateTransactionWithInnerInstructions(defaultCommitment, transaction);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransactionWithInnerInstructions(final Commitment commitment,
                                                                                  final String base64EncodedTx) {
    return simulateTransaction(commitment, base64EncodedTx, true, true);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransactionWithInnerInstructions(final String base64EncodedTx) {
    return simulateTransactionWithInnerInstructions(defaultCommitment, base64EncodedTx);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Transaction transaction,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions) {
    return simulateTransaction(defaultCommitment, transaction, replaceRecentBlockhash, innerInstructions);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final Transaction transaction,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions) {
    final var base64TxData = transaction.base64EncodeToString();
    return simulateTransaction(commitment, base64TxData, replaceRecentBlockhash, innerInstructions);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions) {
    return simulateTransaction(defaultCommitment, base64EncodedTx, replaceRecentBlockhash, innerInstructions);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions) {
    return simulateTransaction(commitment, base64EncodedTx, replaceRecentBlockhash, innerInstructions, List.of(), null);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions,
                                                             final SequencedCollection<PublicKey> accounts) {
    return simulateTransaction(commitment, base64EncodedTx, replaceRecentBlockhash, innerInstructions, accounts, null);
  }

  @Override
  public CompletableFuture<TxSimulation> simulateTransaction(final Commitment commitment,
                                                             final String base64EncodedTx,
                                                             final boolean replaceRecentBlockhash,
                                                             final boolean innerInstructions,
                                                             final SequencedCollection<PublicKey> accounts,
                                                             final BigInteger minContextSlot) {
    final SequencedCollection<PublicKey> requested;
    final String requestedAccounts;
    if (accounts == null || accounts.isEmpty()) {
      requested = List.of();
      requestedAccounts = "";
    } else {
      requested = accounts;
      requestedAccounts = joinSimulationAccounts(accounts);
    }
    final var builder = new StringBuilder(base64EncodedTx.length() + 247 + requestedAccounts.length());
    builder.append("""
        {"jsonrpc":"2.0","id":""");
    builder.append(id.incrementAndGet());

    builder.append("""
        ,"method":"simulateTransaction","params":[\"""");
    builder.append(base64EncodedTx);

    builder.append("""
        ",{"encoding":"base64","sigVerify":false,"replaceRecentBlockhash":""");
    builder.append(replaceRecentBlockhash);

    builder.append("""
        ,"innerInstructions":""");
    builder.append(innerInstructions);

    builder.append("""
        ,"commitment":\"""");
    builder.append(commitment.getValue());
    builder.append('"');

    appendMinContextSlot(builder, minContextSlot);
    return sendPostRequest(
        applyGenericResponseValue((ji, context) -> TxSimulation.parse(requested, ji, context)),
        builder.append(requestedAccounts).append("}]}").toString()
    );
  }

  /// Request bodies are JSON, whose numbers are ASCII digits, so they are formatted in the root
  /// locale rather than the JVM default, which may write another script's digits.
  private static String format(final String template, final Object... args) {
    return String.format(Locale.ROOT, template, args);
  }
}
