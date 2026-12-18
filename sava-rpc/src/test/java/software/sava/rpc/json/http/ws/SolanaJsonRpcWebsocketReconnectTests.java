package software.sava.rpc.json.http.ws;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import software.sava.core.accounts.PublicKey;
import software.sava.core.accounts.SolanaAccounts;
import software.sava.rpc.json.http.request.Commitment;
import systems.comodal.jsoniter.JsonIterator;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/// Reconnect and resubscribe. `onOpen` is the whole recovery path: every live
/// subscription is re-queued and re-sent on the new connection, and the
/// subscription-id bookkeeping from the dead one is discarded. The existing
/// websocket tests drive notifications on a single connection; these drive the
/// connection lifecycle.
///
/// Every websocket here is built with a [RecordingExecutor], which captures the check
/// loop's task without running it — no thread exists, and every send is driven
/// synchronously by the test through `onOpen`, an inbound frame, or `checkCycle`.
/// Subscribing happens *before* the `onOpen` being asserted on: `queueSubscription`
/// only queues and signals, and `onOpen` is what flushes the queue. The resend
/// throttle (`Timings.subscriptionResendDelay`, which follows `reConnectDelay` here)
/// skips anything re-sent inside its window, so a test that wants a resend steps the
/// clock over it.
@ExtendWith(QuietWsLogging.class)
final class SolanaJsonRpcWebsocketReconnectTests {

  private static final URI ENDPOINT = URI.create("wss://api.mainnet-beta.solana.com");
  /// Large delays keep the background subscription/ping thread out of the way.
  private static final Timings TIMINGS = new Timings(60_000, 60_000, 60_000);

  private static final PublicKey ACCOUNT_A =
      PublicKey.fromBase58Encoded("So11111111111111111111111111111111111111112");
  private static final PublicKey ACCOUNT_B =
      PublicKey.fromBase58Encoded("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA");

  /// Stops exactly one monotonic read after announcing that it was reached. A peer callback
  /// resolves its Connection before that read, so a test can retire or replace it and then let
  /// the callback enter maintenance with the now-stale predecessor — no sleep or scheduler race.
  private static final class OneReadGateClock implements NanoClock {

    private final TestClock delegate = new TestClock();
    private final AtomicBoolean gateNext = new AtomicBoolean();
    private final CompletableFuture<Void> entered = new CompletableFuture<>();
    private final CompletableFuture<Void> release = new CompletableFuture<>();

    private void gateNextRead() {
      gateNext.set(true);
    }

    private void advanceMillis(final long millis) {
      delegate.advanceMillis(millis);
    }

    @Override
    public long nanoTime() {
      if (gateNext.compareAndSet(true, false)) {
        entered.complete(null);
        release.join();
      }
      return delegate.nanoTime();
    }

    @Override
    public void sleep(final long millis) {
      delegate.sleep(millis);
    }
  }

  private static SolanaJsonRpcWebsocket websocket(final Timings timings) {
    return websocket(timings, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, new TestClock(), null, null);
  }

  private static SolanaJsonRpcWebsocket websocket(final Timings timings,
                                                  final Consumer<SolanaRpcWebsocket> onOpen,
                                                  final BiConsumer<SolanaRpcWebsocket, Throwable> onError) {
    return websocket(timings, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, new TestClock(), onOpen, onError);
  }

  private static SolanaJsonRpcWebsocket websocket(final Timings timings,
                                                  final int maxMessageLength,
                                                  final NanoClock clock,
                                                  final Consumer<SolanaRpcWebsocket> onOpen,
                                                  final BiConsumer<SolanaRpcWebsocket, Throwable> onError) {
    return websocket(timings, maxMessageLength, clock, onOpen, onError, null);
  }

  private static SolanaJsonRpcWebsocket websocket(final Timings timings,
                                                  final int maxMessageLength,
                                                  final NanoClock clock,
                                                  final Consumer<SolanaRpcWebsocket> onOpen,
                                                  final BiConsumer<SolanaRpcWebsocket, Throwable> onError,
                                                  final BiConsumer<SolanaRpcWebsocket, Throwable> onPingError) {
    return new SolanaJsonRpcWebsocket(
        ENDPOINT,
        SolanaAccounts.MAIN_NET,
        Commitment.CONFIRMED,
        null,
        timings,
        maxMessageLength,
        clock,
        new RecordingExecutor(),
        null,
        onOpen,
        (_, _, _) -> {
        },
        onError,
        null,
        onPingError
    );
  }

  /// Presence rather than an exact count, so a test stays valid if a later write
  /// cycle legally repeats a frame; sends here are deterministic (see the class doc).
  private static void assertSent(final RecordingWebSocket socket, final String method, final String key) {
    assertTrue(
        socket.sentText.stream().anyMatch(m -> m.contains("\"method\":\"" + method + '"') && m.contains(key)),
        method + " for " + key + " not sent: " + socket.sentText
    );
  }

  private static void assertNotSent(final RecordingWebSocket socket, final String method) {
    assertTrue(socket.sentText.stream().noneMatch(m -> m.contains("\"method\":\"" + method + '"')),
        method + " should not have been sent: " + socket.sentText
    );
  }

  private static void assertLifecycleLockReleased(final SolanaJsonRpcWebsocket ws,
                                                  final String path) {
    final int retainedHolds = ws.lock.getHoldCount();
    // A removed unlock leaves a re-entrant hold on this test thread. Release it before the
    // assertion so the intentionally failing mutant cannot strand close() or later cleanup.
    while (ws.lock.isHeldByCurrentThread()) {
      ws.lock.unlock();
    }
    assertEquals(0, retainedHolds,
        path + " must return without retaining the lifecycle lock"
    );
  }

  /// A subscription re-sent inside the reconnect window is skipped on that pass —
  /// the throttle exists so a flapping connection does not spam the node. The
  /// background thread retries it later.
  @Test
  void resendIsThrottledByReconnectDelay() {
    try (final var ws = websocket(TIMINGS)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));

      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      assertSent(first, "slotSubscribe", "");

      // immediately reconnecting is well inside the 60s window
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertNotSent(second, "slotSubscribe");
    }
  }

  /// The other side of the throttle: once the reconnect window has elapsed, an
  /// unconfirmed subscription is re-sent on the next check. An incoming ping drives
  /// that check synchronously; the clock steps over the window instead of waiting.
  @Test
  void unconfirmedSubscriptionIsResentOnceTheReconnectDelayElapses() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));

      final var socket = new RecordingWebSocket();
      // Failed on first attempt: a successfully sent request stays gated until the server
      // answers, so only a failed send exercises the same-connection retry this test paces.
      socket.failText = new java.io.IOException("the frame never left");
      ws.onOpen(socket);
      assertSent(socket, "slotSubscribe", "");
      socket.failText = null;
      final int sentOnOpen = socket.sentText.size();

      // still inside the window: the check must skip it
      ws.onPing(socket, ByteBuffer.allocate(0));
      assertEquals(sentOnOpen, socket.sentText.size(), "resend inside the window: " + socket.sentText);

      clock.advanceMillis(TIMINGS.reConnectDelay() + 1);
      ws.onPing(socket, ByteBuffer.allocate(0));
      assertEquals(sentOnOpen + 1, socket.sentText.size(),
          "the failed subscription send should retry after the window: " + socket.sentText
      );
      assertSent(socket, "slotSubscribe", "");
      // The ping is a question for the peer, and this end re-sending a subscription is not an
      // answer to it. Suppressing the ping on a cycle that wrote — which is what this used to
      // assert — made the ping unreachable on precisely the connections it exists to find:
      // nothing is ever confirmed on a half open socket, so its pending subscriptions re-send
      // every reConnectDelay forever and the ping was never due.
      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "a silent peer must be pinged even while a re-send is pending");
    }
  }

  /// A connection can be busy inbound and silent outbound indefinitely — a high traffic
  /// subscription with nothing left to subscribe. The peer is plainly there, so the liveness
  /// ping never falls due, but an intermediary ageing the connection on what it receives from
  /// *us* would drop one we are happily reading. The keepalive covers that, and deliberately
  /// runs slower than the liveness ping because nothing is actually wrong.
  @Test
  void aConnectionSilentOutboundIsKeptAliveEvenWhileThePeerTalks() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // Step just inside the liveness window each time, with a message arriving before each
      // check, so the peer is never silent long enough for liveness to fire.
      final long step = TIMINGS.pingDelay() - 1;

      clock.advanceMillis(step);
      ws.onText(socket, java.nio.CharBuffer.wrap("{\"jsonrpc\":\"2.0\",\"result\":1,\"id\":2}"), true);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(0, socket.pings, "the peer is talking, so no liveness ping is due");

      clock.advanceMillis(step);
      ws.onText(socket, java.nio.CharBuffer.wrap("{\"jsonrpc\":\"2.0\",\"result\":2,\"id\":3}"), true);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      // Nearly two liveness windows of our own silence and still nothing: the keepalive is
      // deliberately slower, because a talking peer means nothing is actually wrong.
      assertEquals(0, socket.pings, "the keepalive must not run at the liveness rate");

      clock.advanceMillis(step);
      ws.onText(socket, java.nio.CharBuffer.wrap("{\"jsonrpc\":\"2.0\",\"result\":3,\"id\":4}"), true);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings,
          "a connection silent outbound must still poke the peer, however chatty the peer is"
      );
    }
  }

  /// The keep-alive is a network-path property, not a detection deadline, so it is settable
  /// rather than derived. Given explicitly it is honoured as given; left alone it tracks the
  /// ping delay, so tuning only the detection deadline still moves it proportionately.
  @Test
  void theKeepAliveDelayIsSettableAndOtherwiseTracksThePingDelay() {
    assertEquals(
        30_000L * Timings.DEFAULT_KEEP_ALIVE_FACTOR,
        new Timings(3_000L, 30_000L, 2_000L).keepAliveDelay(),
        "an unset keep-alive must follow the ping delay it was not told about"
    );
    assertEquals(
        7_500L,
        new Timings(3_000L, 30_000L, 2_000L, 7_500L).keepAliveDelay(),
        "an explicit keep-alive must be honoured, including one shorter than the ping delay"
    );

    // and it is what the gate actually reads
    final var timings = new Timings(60_000L, 60_000L, 60_000L, 1_000L);
    final var clock = new TestClock();
    try (final var ws = websocket(timings, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // The keep-alive uses the same exclusive elapsed-time rule as liveness: its exact
      // boundary is still admissible, and one millisecond beyond it sends the frame.
      clock.advanceMillis(1_000L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(0, socket.pings, "the exact keep-alive boundary is admissible");
      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "the configured keep-alive is what the gate reads");
    }
  }

  /// A Ping whose send future never settles cannot be allowed to suppress liveness forever. The
  /// send operation gets one full ping window: its exact boundary is admissible; one millisecond
  /// beyond it aborts and reports the transport without piling on a second control-frame send.
  @Test
  void aPendingPingHasAFiniteSendDeadline() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    final var pingErrors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error),
        (_, error) -> pingErrors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      socket.deferPings = true;
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "the first ask");

      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "one outstanding ping at a time");
      assertFalse(socket.aborted, "the send deadline is exclusive at its exact boundary");
      assertTrue(errors.isEmpty());

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertTrue(socket.aborted);
      assertEquals(1, socket.pings, "a pending control send must not be duplicated");
      assertEquals(1, errors.size());
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
      assertEquals(
          "Ping send to api.mainnet-beta.solana.com has not completed in 60001ms; replacing the connection.",
          errors.getFirst().getMessage()
      );
      assertTrue(pingErrors.isEmpty(),
          "a send deadline is not an exceptionally completed send and has no onPingError event"
      );
    }
  }

  /// The silence boundary of the ping gate. Every other ping test steps `pingDelay + 1`, so none
  /// of them can tell `>` from `>=` at the first ask.
  @Test
  void thePingGateIsExclusiveAtItsSilenceBoundary() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // exactly pingDelay of silence is not yet longer than pingDelay
      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(0, socket.pings, "the silence window is exclusive at its boundary");

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "one millisecond past it, the peer is asked");
    }
  }

  /// Completing sendPing proves only that the Ping frame was sent. If the peer supplies no Pong
  /// or other frame for a further ping window, RFC 6455's responsiveness probe has failed and the
  /// current transport must be replaced through the existing error seam. The deadline shares the
  /// ping gate's exclusive boundary: exactly one window is still admissible, one millisecond past
  /// it is not.
  @Test
  void aSuccessfullySentButUnansweredPingAbortsTheConnection() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    final var pingErrors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (webSocket, error) -> {
          assertFalse(((SolanaJsonRpcWebsocket) webSocket).lock.isHeldByCurrentThread());
          errors.add(error);
        },
        (_, error) -> pingErrors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings);
      assertFalse(socket.aborted);

      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertFalse(socket.aborted, "the response deadline is exclusive at its exact boundary");
      assertTrue(errors.isEmpty());

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertTrue(socket.aborted);
      assertEquals(1, errors.size(), "an unanswered probe must be reported exactly once");
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
      assertEquals(
          "Ping to api.mainnet-beta.solana.com has gone unanswered for 60001ms; replacing the connection.",
          errors.getFirst().getMessage()
      );
      assertTrue(pingErrors.isEmpty(),
          "a successfully sent frame has no failed-send observation even when its answer times out"
      );

      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "an escalated connection must not receive another ping");
      assertEquals(1, errors.size());
    }
  }

  /// Escalation is computed under the lifecycle lock but delivered after it. A real terminal
  /// callback can retire that transport and let policy install a successor in between; the
  /// stale delivery then owns neither transport and must do nothing, especially not abort the
  /// successor or report the predecessor's already-lost maintenance finding.
  @Test
  void terminalRetirementWinningBeforeEscalationDeliveryLeavesItsSuccessorAlone()
      throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    final var successor = new RecordingWebSocket();
    final var terminal = new IOException("peer failed while maintenance was delivering");
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (webSocket, error) -> {
          errors.add(error);
          if (error == terminal) {
            ((SolanaJsonRpcWebsocket) webSocket).onOpen(successor);
          }
        }
    )) {
      final var first = new RecordingWebSocket();
      ws.onOpen(first);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      ws.checkCycle(0L);
      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      final var staleDelivery = ws.prepareCheckCycleDelivery(0L);
      assertNotNull(staleDelivery, "the unanswered Ping has claimed a terminal finding");
      assertFalse(first.aborted, "preparing off-lock delivery does not retire the transport yet");

      ws.onError(first, terminal);
      assertAll(
          () -> assertTrue(first.aborted),
          () -> assertFalse(successor.aborted),
          () -> assertEquals(java.util.List.of(terminal), errors)
      );

      assertDoesNotThrow(staleDelivery::run);
      assertAll(
          () -> assertFalse(successor.aborted,
              "the predecessor's stale delivery has no authority over its successor"
          ),
          () -> assertEquals(java.util.List.of(terminal), errors,
              "the losing maintenance finding is not reported as a second terminal event"
          )
      );
    }
  }

  /// A Pong can arrive before the JDK completes the corresponding send future. Peer contact owns
  /// that race: completing the send later must not re-arm a question which the peer already
  /// answered. A later silence window may send a fresh probe, but it must not abort the connection
  /// for the answered one.
  @Test
  void peerContactBeforePingSendCompletionDoesNotResurrectTheProbe() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      socket.deferPings = true;
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings);

      ws.onPong(socket, ByteBuffer.allocate(0));
      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "peer contact does not permit a second still-pending send");
      assertFalse(socket.aborted, "the pending send still owns its exact deadline boundary");

      socket.deferredPings.getFirst().complete(socket);

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertFalse(socket.aborted);
      assertTrue(errors.isEmpty());
      assertEquals(2, socket.pings, "the next probe is fresh, not a timeout of the answered one");
    }
  }

  /// The maintenance pass may observe an overdue response immediately before a Pong arrives.
  /// The probe-reference CAS, not the earlier clock observation, is the retirement authority:
  /// contact which removes that exact probe wins and leaves the transport live.
  @Test
  void peerContactWinningThePreparedDeadlineClaimKeepsTheTransportLive() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings);
      clock.advanceMillis(TIMINGS.pingDelay() + 1);

      final var deadline = ws.preparePingDeadlineTransition();
      assertNotNull(deadline);
      assertFalse(ws.lock.isHeldByCurrentThread(),
          "the test-only snapshot must release its temporary lifecycle hold before interposing peer contact"
      );
      ws.answerPingDeadlineTransition(deadline);
      assertNull(ws.claimPingDeadlineTransition(deadline),
          "peer contact won the probe CAS after the deadline observation"
      );
      assertFalse(socket.aborted);
      assertTrue(errors.isEmpty());

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.pings, "later silence starts a fresh probe on the live transport");
      assertFalse(socket.aborted);
      assertTrue(errors.isEmpty());
    }
  }

  /// Admission time bounds only the send operation. Once a delayed send succeeds it receives a
  /// fresh, full response window; time spent waiting for the JDK send future is not charged to
  /// the peer's answer budget.
  @Test
  void aDelayedPingSendGetsItsFullResponseWindowAfterCompletion() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      socket.deferPings = true;
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      socket.deferredPings.getFirst().complete(socket);

      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertFalse(socket.aborted, "completion starts a fresh exclusive response window");
      assertTrue(errors.isEmpty());

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertTrue(socket.aborted);
      assertEquals(1, errors.size());
    }
  }

  /// The pending-send deadline and the JDK send completion can both observe the same probe.
  /// Completion which changes sentAt first wins the inner CAS and starts a full response window;
  /// the stale admission-time observation cannot charge that send latency to the peer.
  @Test
  void sendCompletionWinningThePreparedDeadlineClaimStartsAFreshResponseWindow() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      socket.deferPings = true;
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      final var deadline = ws.preparePingDeadlineTransition();
      assertNotNull(deadline, "the pending send is past its admission-time deadline");
      assertFalse(ws.lock.isHeldByCurrentThread(),
          "the test-only snapshot must release its temporary lifecycle hold before interposing send completion"
      );

      socket.deferredPings.getFirst().complete(socket);
      assertNull(ws.claimPingDeadlineTransition(deadline),
          "send completion won sentAt and invalidated the admission-time claim"
      );

      clock.advanceMillis(TIMINGS.pingDelay());
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertFalse(socket.aborted, "completion receives a fresh exclusive response window");
      assertTrue(errors.isEmpty());

      ws.onPong(socket, ByteBuffer.allocate(0));
      assertFalse(socket.aborted);
      assertTrue(errors.isEmpty());
    }
  }

  /// A short keep-alive cadence must not send repeated probes while the longer response window
  /// is outstanding. The one admitted Ping owns the connection until peer contact or timeout.
  @Test
  void anUnansweredKeepAliveIsNotRepeatedBeforeItsResponseDeadline() {
    final var timings = new Timings(60_000L, 60_000L, 60_000L, 1_000L);
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        timings,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      clock.advanceMillis(timings.keepAliveDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings);

      clock.advanceMillis(timings.keepAliveDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "an outstanding keep-alive is not repeated at its send cadence");
      assertFalse(socket.aborted);

      clock.advanceMillis(timings.pingDelay() - timings.keepAliveDelay() - 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertFalse(socket.aborted, "the response window is exclusive at its exact boundary");

      clock.advanceMillis(1L);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertTrue(socket.aborted);
      assertEquals(1, errors.size());
    }
  }

  /// Every current-socket peer frame proves transport responsiveness, whether it is the expected
  /// Pong, the peer's own Ping, or a text fragment. Each must discharge the outstanding probe;
  /// after another silence window the engine sends a new one rather than retiring a live socket.
  @Test
  void everyPeerFrameAnswersTheOutstandingPing() {
    final var clock = new TestClock();
    final var errors = new ArrayList<Throwable>();
    try (final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> errors.add(error)
    )) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings);
      ws.onPong(socket, ByteBuffer.allocate(0));

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.pings);
      ws.onPing(socket, ByteBuffer.allocate(0));

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(3, socket.pings);
      ws.onText(socket, CharBuffer.allocate(0), false);

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(4, socket.pings);
      assertFalse(socket.aborted);
      assertTrue(errors.isEmpty());
    }
  }

  /// The defect this pins, at the cadence it actually occurs at. A subscription which is never
  /// confirmed re-sends every reConnectDelay, and each re-send used to refresh the write stamp
  /// the ping gate read, so the gate never opened however long the peer stayed silent.
  @Test
  void aPermanentlyPendingSubscriptionDoesNotSuppressPinging() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // Never confirm it, and run the check at its real cadence for well past the ping delay.
      final long checkDelay = TIMINGS.subscriptionAndPingCheckDelay();
      for (long elapsed = 0; elapsed < TIMINGS.pingDelay() * 4L; elapsed += checkDelay) {
        clock.advanceMillis(checkDelay);
        assertDoesNotThrow(() -> ws.checkCycle(0L));
      }

      assertTrue(socket.pings > 0, "a silent peer was never pinged while a subscription stayed pending");
      // and the successfully sent request was never duplicated: it stays gated until the
      // server answers, however many windows elapse
      assertEquals(1, socket.sentText.size(), "a sent-but-unanswered request must not be re-sent");
    }
  }

  /// Ping pacing: a quiet connection is pinged only once `pingDelay` has elapsed
  /// since the last write, and a sent ping counts as that write — a second check
  /// inside the window must not ping again. The connection upgrade counts as the
  /// first write, so a brand-new connection is not pinged immediately (it used
  /// to be: `lastWrite`'s 0 origin read as infinitely stale).
  @Test
  void quietConnectionIsPingedOnlyAfterPingDelay() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      // no subscriptions: every check is a pure ping decision
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertEquals(0, socket.pings, "the handshake is the peer's first word; no immediate ping");

      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(0, socket.pings, "still inside the window");

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "a quiet connection should be pinged after pingDelay");

      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.pings, "the ask was made; the window restarts from it");

      ws.onPong(socket, ByteBuffer.allocate(0));

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.pings, "an answered connection may be probed again after more silence");

      // Anything from the peer answers the question the ping asks, so it restarts the window —
      // an inbound frame cannot be used to drive a check into pinging.
      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      ws.onPing(socket, ByteBuffer.allocate(0));
      assertEquals(2, socket.pings, "a frame from the peer is the answer; no ping is due");
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.pings, "and the window it restarted has not elapsed");
    }
  }

  /// Subscription ids belong to the connection that issued them. After a reconnect
  /// the mapping is gone, so a notification quoting a stale id is unknown — it must
  /// not reach a consumer, and the client unsubscribes it.
  @Test
  void staleSubscriptionIdsAreNotHonouredAfterReconnect() {
    try (final var ws = websocket(TIMINGS)) {
      final var notifications = new AtomicInteger();
      ws.accountSubscribe(ACCOUNT_A, _ -> notifications.incrementAndGet());

      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      // confirm it, so subId 4242 maps to the subscription on this connection
      final long msgId = subscribeMsgId(first);
      ws.onText(first, CharBuffer.wrap("{\"jsonrpc\":\"2.0\",\"result\":4242,\"id\":" + msgId + '}'), true);

      final var second = new RecordingWebSocket();
      ws.onOpen(second);

      ws.onText(second, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"subscription":4242,\
          "result":{"context":{"slot":1},"value":{"data":["dGVzdA==","base64"],"executable":false,\
          "lamports":1,"owner":"11111111111111111111111111111111","rentEpoch":0,"space":4}}}}"""), true
      );

      assertEquals(0, notifications.get(), "a stale subscription id must not dispatch");
      assertTrue(second.sentText.stream().anyMatch(m -> m.contains("accountUnsubscribe")),
          "an unknown subscription id should be unsubscribed: " + second.sentText
      );
    }
  }

  private static long subscribeMsgId(final RecordingWebSocket socket) {
    final var msg = socket.sentText.stream()
        .filter(m -> m.contains("\"method\":\"accountSubscribe\""))
        .findFirst()
        .orElseThrow();
    final int idStart = msg.indexOf("\"id\":") + 5;
    final int idEnd = msg.indexOf(',', idStart);
    return Long.parseLong(msg.substring(idStart, idEnd));
  }

  @Test
  void onOpenCallbackFiresOnEveryConnection() {
    final var opened = new AtomicReference<SolanaRpcWebsocket>();
    try (final var ws = websocket(TIMINGS, opened::set, null)) {
      ws.onOpen(new RecordingWebSocket());
      assertSame(ws, opened.get());

      // and again on reconnect, so a caller can re-prime state
      opened.set(null);
      ws.onOpen(new RecordingWebSocket());
      assertSame(ws, opened.get());
    }
  }

  @Test
  void onOpenWithoutACallbackStillFlushesSubscriptions() {
    try (final var ws = websocket(TIMINGS)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      assertDoesNotThrow(() -> ws.onOpen(socket));
      assertSent(socket, "slotSubscribe", "");
    }
  }

  /// Without an onError handler the client closes itself, which is what drives a
  /// reconnect. With one, the caller owns the decision.
  @Test
  void onErrorWithoutAHandlerClosesTheConnection() {
    final var ws = websocket(TIMINGS);
    final var socket = new RecordingWebSocket();
    ws.onOpen(socket);
    ws.onError(socket, new IllegalStateException("boom"));
    assertTrue(ws.closed(), "an unhandled error should close the websocket");
  }

  @Test
  void onErrorWithAHandlerRetiresTheTransportButKeepsTheWrapperReusable() {
    final var seen = new AtomicReference<Throwable>();
    final var clock = new TestClock();
    try (final var ws = websocket(
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, error) -> seen.set(error)
    )) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertSent(socket, "slotSubscribe", "");
      final var boom = new IllegalStateException("boom");
      ws.onError(socket, boom);

      assertSame(boom, seen.get());
      assertFalse(ws.closed(), "the handler owns the decision to close");
      assertTrue(socket.aborted, "an errored transport is not maintained during policy backoff");

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var successor = new RecordingWebSocket();
      ws.onOpen(successor);
      assertSent(successor, "slotSubscribe", "");
    }
  }

  /// close() drops every subscription, so a later connection has nothing to resend.
  /// The clock steps past the resend throttle first — inside the window nothing
  /// would be re-sent even from an uncleared map.
  @Test
  void closeClearsSubscriptionsSoNothingIsResent() {
    final var clock = new TestClock();
    final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null);
    ws.accountSubscribe(ACCOUNT_A, _ -> {
        }
    );
    ws.slotSubscribe(_ -> {
    });
    final var socket = new RecordingWebSocket();
    ws.onOpen(socket);
    assertSent(socket, "accountSubscribe", ACCOUNT_A.toBase58());

    // Non-zero first: a probe only ever read at zero cannot tell addition from subtraction,
    // so the count is pinned while there is something to count — one account registration, the
    // slot singleton, and both pending entries.
    assertEquals(4, ws.retainedRegistrations());

    ws.close();
    assertTrue(ws.closed());
    assertFalse(socket.closeReasons.isEmpty(), "a close frame should be sent");

    // Asserted directly rather than through a reopen: onOpen now refuses to run on a closed
    // instance, so "nothing was re-sent afterwards" would hold whether or not close() cleared
    // anything — the assertion had gone vacuous, and ten teardown mutants outlived it.
    assertEquals(0, ws.retainedRegistrations(), "close() must forget every registration");

    clock.advanceMillis(TIMINGS.reConnectDelay() + 1);
    final var afterClose = new RecordingWebSocket();
    ws.onOpen(afterClose);
    assertTrue(afterClose.aborted, "a handshake completing after close is aborted");
  }

  /// An already-closed output must not be written to again.
  @Test
  void closeDoesNotWriteToAnAlreadyClosedOutput() {
    final var ws = websocket(TIMINGS);
    final var socket = new RecordingWebSocket();
    socket.outputClosed = true;
    ws.onOpen(socket);

    ws.close();
    assertTrue(socket.closeReasons.isEmpty(), "no close frame on an already closed output");
    assertTrue(ws.closed());
  }

  /// Nothing can be written before a connection exists, so a subscription made
  /// first has to survive until open.
  @Test
  void subscriptionsMadeBeforeConnectAreFlushedOnOpen() {
    try (final var ws = websocket(TIMINGS)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertSent(socket, "accountSubscribe", ACCOUNT_A.toBase58());
    }
  }

  /// Agave cancels a signature subscription server-side once a processed notification has been
  /// sent; the local registry has to follow. Left registered, the completed signature was
  /// re-subscribed on every reconnect — replaying a terminal notification into a consumer that
  /// already acted on it, once per reconnect, forever.
  @Test
  void aTerminalSignatureNotificationRetiresTheSubscription() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var sig = "2nBhEBYYvfaAe16UMNqRHre4YNSskvuYgx3M6E4JP1oDYvZEJHvoPzyUidNgNX5r9sTyN1J9UxtbCXy2rqYcuyuv";
      assertTrue(ws.signatureSubscribe(sig, true, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      assertSent(first, "signatureSubscribe", sig);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":24006,"id":2}"""), true
      );
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"signatureNotification","params":{"result":{"context":{"slot":2},"value":{"err":null}},"subscription":24006}}"""), true
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertNotSent(second, "signatureSubscribe");

      // and the slot is genuinely free, not merely skipped
      assertTrue(ws.signatureSubscribe(sig, true, _ -> {
              }
          ), "a completed signature's key must be subscribable again"
      );
    }
  }

  /// A rejection is the request's terminal state. Without one, the entry re-sent every resend
  /// window for the life of the connection, and its channel slot stayed occupied — so the key
  /// could never be re-subscribed with corrected parameters.
  @Test
  void aRejectedSubscriptionStopsResendingAndFreesItsKey() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertSent(socket, "accountSubscribe", ACCOUNT_A.toBase58());

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid params: unsupported encoding"},"id":2}"""), true
      );
      assertEquals(1, errors.size(), "the rejection still reaches the exception subscribers");
      final var rejection = assertInstanceOf(
          software.sava.rpc.json.http.response.JsonRpcException.class, errors.getFirst());
      assertTrue(rejection.retryAfterSeconds().isEmpty(),
          "the request id must not masquerade as a retry-after"
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      final long frames = socket.sentText.stream().filter(m -> m.contains("accountSubscribe")).count();
      assertEquals(1, frames, "a rejected subscription must not be re-sent");

      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
              }
          ), "the rejected key must be free for a corrected subscribe"
      );
    }
  }

  /// A subId names a subscription on the connection that issued it. Re-queuing for a new
  /// connection clears it, so an unsubscribe inside the resubscribe window does not put the old
  /// connection's subId on the wire — a frame the server reads as cancelling someone else's
  /// subscription.
  @Test
  void anUnsubscribeDuringResubscribeCarriesNoStaleSubId() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertSent(second, "accountSubscribe", ACCOUNT_A.toBase58());

      // unconfirmed on this connection: the unsubscribe has no subId to send, and must not
      // borrow the previous connection's
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.onPong(second, ByteBuffer.wrap(new byte[0]));
      assertNotSent(second, "accountUnsubscribe");
    }
  }

  /// A peer callback resolves its socket before taking the maintenance lock. A connection
  /// takeover in that interval must make the captured predecessor stale; otherwise its queued
  /// cancellation is flushed onto an already-aborted transport after the successor is current.
  @Test
  void takeoverBetweenPeerContactAndMaintenanceDoesNotFlushTheStaleConnection()
      throws InterruptedException {
    final var clock = new OneReadGateClock();
    final var ws = websocket(
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null
    );
    final var first = new RecordingWebSocket();
    final var callbackFailure = new AtomicReference<Throwable>();
    final var callbackRetainedLock = new AtomicBoolean();
    final var callbackDone = new CompletableFuture<Void>();
    final var callback = new Thread(() -> {
      try {
        ws.onPong(first, ByteBuffer.allocate(0));
      } catch (final Throwable ex) {
        callbackFailure.set(ex);
      } finally {
        callbackRetainedLock.set(ws.lock.isHeldByCurrentThread());
        while (ws.lock.isHeldByCurrentThread()) {
          ws.lock.unlock();
        }
        callbackDone.complete(null);
      }
    }, "stale-pong-maintenance-test"
    );
    callback.setDaemon(true);
    try {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onOpen(first);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      // The confirmation's correlation block runs on this thread. If it retained the lifecycle
      // lock, starting the callback below would park that second thread before its clock
      // checkpoint, and the harness would wait for an event which cannot occur. Observe the
      // ownership defect at its finite return boundary and release the leaked hold before
      // asserting, so this test reports the contract failure instead of delegating it to PIT's
      // watchdog.
      final int confirmationHolds = ws.lock.getHoldCount();
      while (ws.lock.isHeldByCurrentThread()) {
        ws.lock.unlock();
      }
      assertEquals(0, confirmationHolds,
          "subscription confirmation must return with the lifecycle lock released"
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertNotSent(first, "accountUnsubscribe");

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1L);
      clock.gateNextRead();
      callback.start();
      // A mutation which returns before pacingMillis completes callbackDone instead of entering
      // the clock gate. Arbitrate those two finite outcomes so the assertion reports that defect
      // instead of waiting forever for a checkpoint the callback can no longer reach.
      CompletableFuture.anyOf(clock.entered, callbackDone).join();
      final boolean enteredClock = clock.entered.isDone();
      assertTrue(enteredClock, "the callback must reach the gated clock read");
      if (enteredClock) {
        final var successor = new RecordingWebSocket();
        ws.onOpen(successor);
        clock.release.complete(null);
        callback.join(1_000L);

        assertAll(
            () -> assertFalse(callback.isAlive(), "the released callback must terminate"),
            () -> assertTrue(callbackDone.isDone()),
            () -> assertNull(callbackFailure.get()),
            () -> assertFalse(callbackRetainedLock.get(),
                "onPong maintenance must release the lifecycle lock"
            ),
            () -> assertNotSent(first, "accountUnsubscribe"),
            () -> assertTrue(first.aborted),
            () -> assertFalse(successor.aborted)
        );
      }
    } finally {
      clock.release.complete(null);
      if (callback.isAlive()) {
        callback.interrupt();
        callback.join(1_000L);
      }
      ws.close();
    }
  }

  /// A peer callback resolves its socket before reading the pacing clock. If that transport is
  /// retired while the callback is paused and no successor takes its place, the callback's
  /// maintenance pass has no Connection to handle. This is distinct from takeover: the null
  /// state must be a quiet no-op rather than being passed into connection maintenance.
  @Test
  void retirementBetweenPeerContactAndMaintenanceLeavesNoConnectionToMaintain()
      throws Exception {
    final var clock = new OneReadGateClock();
    final var observedError = new AtomicReference<Throwable>();
    final var ws = websocket(
        TIMINGS,
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock,
        null,
        (_, error) -> observedError.set(error)
    );
    final var socket = new RecordingWebSocket();
    final var callbackFailure = new AtomicReference<Throwable>();
    final var callbackRetainedLock = new AtomicBoolean();
    final var callbackDone = new CompletableFuture<Void>();
    final var callback = new Thread(() -> {
      try {
        ws.onPong(socket, ByteBuffer.allocate(0));
      } catch (final Throwable ex) {
        callbackFailure.set(ex);
      } finally {
        callbackRetainedLock.set(ws.lock.isHeldByCurrentThread());
        while (ws.lock.isHeldByCurrentThread()) {
          ws.lock.unlock();
        }
        callbackDone.complete(null);
      }
    }, "retired-pong-maintenance-test"
    );
    callback.setDaemon(true);
    final var failure = new IOException("deterministic transport retirement");
    try {
      ws.onOpen(socket);
      assertLifecycleLockReleased(ws, "onOpen setup");
      clock.gateNextRead();
      callback.start();
      CompletableFuture.anyOf(clock.entered, callbackDone).get(1L, TimeUnit.SECONDS);
      assertTrue(clock.entered.isDone(),
          "the callback must resolve the transport before retirement"
      );

      ws.onError(socket, failure);
      assertLifecycleLockReleased(ws, "onError retirement");
      assertAll(
          () -> assertTrue(socket.aborted),
          () -> assertSame(failure, observedError.get()),
          () -> assertFalse(ws.closed(), "the custom error policy keeps the wrapper reusable")
      );

      clock.release.complete(null);
      callbackDone.get(1L, TimeUnit.SECONDS);
      callback.join(1_000L);
      assertAll(
          () -> assertFalse(callback.isAlive(), "the released callback must terminate"),
          () -> assertNull(callbackFailure.get()),
          () -> assertFalse(callbackRetainedLock.get(),
              "onPong maintenance must release the lifecycle lock"
          )
      );
    } finally {
      clock.release.complete(null);
      if (callback.isAlive()) {
        callback.interrupt();
        callback.join(1_000L);
      }
      ws.close();
    }
  }

  /// The superseded-socket guard on peer-contact and error callbacks. Stale text, Ping, or Pong
  /// must not answer the live connection's outstanding probe, and a stale error must not close
  /// it directly. This fixture installs no onError handler, so either defect is terminal and
  /// observable.
  @Test
  void aSupersededSocketsControlFramesAndErrorsAreIgnored() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      clock.advanceMillis(1_000L);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertTrue(first.aborted, "the displaced socket is aborted at takeover");

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, second.pings, "the live connection has an outstanding liveness probe");

      ws.onPing(first, ByteBuffer.wrap(new byte[0]));
      ws.onPong(first, ByteBuffer.wrap(new byte[0]));
      ws.onText(first, CharBuffer.allocate(0), false);
      ws.onError(first, new IllegalStateException("the abandoned socket finally noticed"));
      assertFalse(ws.closed(), "a superseded socket's error must not close the live connection");

      clock.advanceMillis(TIMINGS.pingDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertTrue(second.aborted,
          "a superseded socket's control frames must not answer the live connection's probe"
      );
      assertTrue(ws.closed(), "the default error policy closes after the live probe times out");
    }
  }

  /// The terminal-rejection path per registry shape: the slot/root singletons and the generic
  /// method-keyed map release differently than the commitment-keyed channels, and each freed
  /// slot is proven by the re-subscribe returning true.
  @Test
  void aRejectionFreesEveryRegistryShape() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      assertTrue(ws.rootSubscribe(_ -> {
      }));
      assertTrue(ws.subscribe("voteSubscribe", "voteUnsubscribe", "voteNotification",
          "vote", "", JsonIterator::readString, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // msgIds 2, 3, 4 in subscription order — one request-defect code each, so every clause
      // of the classification is pinned: a clause silently dropping -32600 or -32601 would
      // leave that subscription registered and fail its re-subscribe below
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32600,"message":"Invalid request"},"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32601,"message":"Method not found"},"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid params"},"id":4}"""), true
      );

      assertTrue(ws.slotSubscribe(_ -> {
          }), "a rejected slot subscription must free the singleton"
      );
      assertTrue(ws.rootSubscribe(_ -> {
          }), "a rejected root subscription must free the singleton"
      );
      assertTrue(ws.subscribe("voteSubscribe", "voteUnsubscribe", "voteNotification",
              "vote", "", JsonIterator::readString, null, _ -> {
              }
          ), "a rejected generic subscription must free its method key"
      );
    }
  }

  /// The remaining commitment-keyed shapes of the rejection path: logs, signature and program
  /// each release through their own switch arm.
  @Test
  void aRejectionFreesTheRemainingChannelShapes() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var sig = "2EBVM6cB8vAAD93Ktr6Vd8p67XPbQzCJX47MpReuiCXJAtcjaxpvWpcg9Ege1Nr5Tk3a2GFrByT7WPBjdsTycY9b";
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.signatureSubscribe(sig, _ -> {
          }
      ));
      assertTrue(ws.programSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      for (int id = 2; id <= 4; ++id) {
        ws.onText(socket, CharBuffer.wrap("""
            {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid params"},"id":""" + id + "}"), true
        );
      }

      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
              }
          ), "a rejected logs subscription must free its key"
      );
      assertTrue(ws.signatureSubscribe(sig, _ -> {
              }
          ), "a rejected signature subscription must free its key"
      );
      assertTrue(ws.programSubscribe(ACCOUNT_B, _ -> {
              }
          ), "a rejected program subscription must free its key"
      );
    }
  }

  /// The singleton and generic registries clear their subIds on re-queue too — the
  /// commitment-keyed half of this contract is pinned by
  /// [#anUnsubscribeDuringResubscribeCarriesNoStaleSubId].
  @Test
  void singletonAndGenericSubIdsAreClearedOnReconnect() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      assertTrue(ws.rootSubscribe(_ -> {
      }));
      assertTrue(ws.subscribe("voteSubscribe", "voteUnsubscribe", "voteNotification",
          "vote", "", JsonIterator::readString, null, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      // msgIds 2, 3, 4 confirm as subIds 10, 11, 12
      for (int id = 2; id <= 4; ++id) {
        ws.onText(first, CharBuffer.wrap("""
            {"jsonrpc":"2.0","result":""" + (8 + id) + ",\"id\":" + id + "}"), true
        );
      }

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);

      assertTrue(ws.slotUnsubscribe());
      assertTrue(ws.rootUnsubscribe());
      assertTrue(ws.unsubscribe("voteNotification", "vote"));
      ws.onPong(second, ByteBuffer.wrap(new byte[0]));
      assertNotSent(second, "slotUnsubscribe");
      assertNotSent(second, "rootUnsubscribe");
      assertNotSent(second, "voteUnsubscribe");
    }
  }

  /// A queued un-subscription names a subId on the connection that issued it, so it must not
  /// survive a reconnect: flushed onto the new connection it would cancel whatever subscription
  /// happens to hold that number there.
  @Test
  void aQueuedUnsubscriptionDoesNotSurviveReconnect() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":555,"id":2}"""), true
      );
      assertTrue(ws.logsUnsubscribe(ACCOUNT_A));
      // deliberately not flushed: the connection is about to be replaced

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      ws.onPong(second, ByteBuffer.wrap(new byte[0]));
      assertNotSent(second, "logsUnsubscribe");
    }
  }

  /// Not every rejection is terminal. A request defect — invalid params, unknown method — can
  /// only collect the same answer again, so it retires the request. A refusal that describes
  /// the server's condition must not: Agave answers -32603 "Subscription refused" when its
  /// node-wide subscription limit is full, and before classification that transient refusal
  /// permanently retired the subscription with no way back short of re-subscribing by hand.
  @Test
  void aTransientRefusalKeepsTheSubscriptionPending() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Subscription refused. Node subscription limit reached"},"id":2}"""), true
      );
      assertEquals(1, errors.size(), "the refusal still reaches the exception subscribers");

      assertFalse(ws.accountSubscribe(ACCOUNT_A, _ -> {
              }
          ), "the subscription is still registered, so a duplicate is still a duplicate"
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      final long frames = socket.sentText.stream().filter(m -> m.contains("accountSubscribe")).count();
      assertEquals(2, frames, "a transient refusal is retried at the resend cadence");
    }
  }

  /// A transient refusal keeps the registration pending, but its completed attempt is no longer
  /// in flight. If the caller cancels before the retry window, removing that registration is the
  /// terminal transition for its attempt ordinal too; no later answer or retry exists to reap it.
  @Test
  void cancellingATransientlyRejectedSubscribeReleasesItsAttemptOrdinal() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Subscription refused. Node subscription limit reached"},"id":2}"""), true
      );
      assertEquals(0, ws.retainedOrdinalEntries(),
          "the transient answer concludes the attempt: its ordinal dies with it, and the retry takes a fresh one"
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));

      assertEquals(0, ws.retainedOrdinalEntries(),
          "cancelling before retry must release the removed registration's attempt ordinal"
      );
    }
  }

  /// JSON-RPC 2.0 mandates "id":null when the server could not read the request at all — the
  /// parse-error class. Reading that as a number would throw, and the throw would abandon the
  /// whole error branch: no dispatch of the server's actual error, and for a correlatable
  /// rejection no release either. The frame below is the live answer, verbatim, to a
  /// quote-spliced signatureSubscribe (api.mainnet-beta.solana.com, 2026-08-09) — the exchange
  /// that keeps the frame-splice guard while the correlated -32602 retired the decode check.
  @Test
  void aNullIdErrorStillReachesTheExceptionSubscribers() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      assertDoesNotThrow(() -> ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32700,"message":"Parse error"},"id":null}"""), true
      ));

      assertEquals(1, errors.size(), "the server's error, not a number-parse failure, is dispatched");
      final var ex = assertInstanceOf(software.sava.rpc.json.http.response.JsonRpcException.class, errors.getFirst());
      assertEquals(-32_700L, ex.code());
      assertTrue(ex.retryAfterSeconds().isEmpty(),
          "nothing on this path knows a retry-after, and the request id must not masquerade as one"
      );

      assertFalse(ws.accountSubscribe(ACCOUNT_A, _ -> {
              }
          ), "an uncorrelatable error must not release anything"
      );
      // batching is off here, so no batch message exists for a whole-message error to answer
      assertEquals(0, ws.retainedOutstandingBatches());
      assertFalse(ws.batchingRefused());
    }
  }

  /// The JDK permits one outstanding text send per connection; the rest fail with "Send
  /// pending". A reconnect's bulk re-subscribe is exactly a burst of text sends, so each waits
  /// for its predecessor to settle — and a failed predecessor must not dam the frames behind it.
  @Test
  void outboundTextSendsAreChainedOneAtATime() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      socket.deferTexts = true;
      ws.onOpen(socket);

      assertEquals(1, socket.sentText.size(), "one frame on the wire until its send settles");
      socket.deferredTexts.getFirst().complete(socket);
      assertEquals(2, socket.sentText.size(), "settling the first releases the second");
      socket.deferredTexts.get(1).completeExceptionally(new IOException("send failed"));
      assertEquals(3, socket.sentText.size(), "a failed predecessor must not dam the chain");
    }
  }

  /// A failed send re-arms the retry — a successful one stays gated until the server answers —
  /// and the retry is paced by the resend window: re-arming it immediately would hot-loop a
  /// growing chain of doomed frames on a broken socket, once per cycle and inbound frame.
  @Test
  void aFailedSendRetriesAfterTheResendWindow() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      socket.failText = new IOException("the frame never left");
      ws.onOpen(socket);
      assertEquals(1, socket.sentText.size());

      socket.failText = null;
      clock.advanceMillis(1L); // inside the window: the failure does not retry hot
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.sentText.size(),
          "a failed attempt retries at the resend cadence, not per cycle"
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.sentText.size(), "the window elapsing re-arms the retry");

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.sentText.size(),
          "the successful retry stays gated until the server answers"
      );
    }
  }

  /// An un-subscription whose send fails is still owed: the entry returns to the queue and the
  /// next flush retries it, exactly once more.
  @Test
  void aFailedFlushRequeuesTheUnsubscription() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));

      socket.failText = new IOException("the frame never left");
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      final long attempted = socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe")).count();
      assertEquals(1, attempted, "the flush attempted the frame");

      socket.failText = null;
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      final long delivered = socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe")).count();
      assertEquals(2, delivered, "retried exactly once more, then drained");
    }
  }

  /// Single-flight: while an attempt is unsettled, every connect() returns it. Stacked attempts
  /// meant the older handshake completing last displaced the newer live connection, and the
  /// JDK's WebSocket.Builder is not specified safe for concurrent buildAsync calls.
  @Test
  void connectIsSingleFlightWhileAnAttemptIsUnsettled() {
    final var clock = new TestClock();
    final var scheduler = new RecordingScheduler();
    final var socket = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socket);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), scheduler, null, (_, _, _) -> {
    }, null, null, null
    )) {
      ws.onOpen(socket);
      // inside the window, so the attempt defers — and stays unsettled until its task runs
      final var first = ws.connect();
      assertNotNull(first);
      assertEquals(1, scheduler.deferred.size());

      // every caller gets a defensive copy of the ONE attempt: distinct futures, one handshake
      final var second = ws.connect();
      assertNotNull(second);
      assertNotSame(first, second, "callers receive copies; the attempt itself is never exposed");
      assertEquals(1, scheduler.deferred.size(), "no second handshake is scheduled");

      scheduler.deferred.getFirst().task().run();
      // Everything on this path is synchronous under the recording seams, so the attempt must
      // be settled the moment its task returns. Asserting that BEFORE joining is what makes a
      // dropped completion bridge fail outright instead of parking until PIT's watchdog calls
      // the wedge a timeout.
      assertTrue(first.toCompletableFuture().isDone(),
          "the scheduled build's completion bridge must settle the attempt"
      );
      assertSame(socket, first.toCompletableFuture().join(), "both views settle with the one attempt");
      assertSame(socket, second.toCompletableFuture().join());
      assertEquals(1, webSocketBuilder.builds);
    }
  }

  /// A deferred attempt that outlives the instance must not initiate a handshake: the loop is
  /// gone, and nothing would ever run the connection it built.
  @Test
  void aDeferredConnectAfterCloseDoesNotBuild() {
    final var clock = new TestClock();
    final var scheduler = new RecordingScheduler();
    final var socket = new RecordingWebSocket();
    final var builtUri = new java.util.concurrent.atomic.AtomicReference<java.net.URI>();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socket);
    final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), scheduler, null, (_, _, _) -> {
    }, null, null, null
    );
    ws.onOpen(socket);
    final var deferred = ws.connect();
    assertNotNull(deferred);
    assertEquals(1, scheduler.deferred.size());

    ws.close();
    assertTrue(scheduler.deferred.getFirst().handle().isCancelled(),
        "close must cancel the scheduler-owned handle, not only the caller bridge"
    );
    final int builtBefore = webSocketBuilder.builds;
    scheduler.deferred.getFirst().task().run();
    assertEquals(builtBefore, webSocketBuilder.builds, "a closed instance must not build a handshake");
    assertTrue(deferred.toCompletableFuture().isCompletedExceptionally(),
        "the caller holding the deferred attempt learns it was abandoned"
    );
  }

  /// The resend gate's second clause: a send pending past the resend delay is queued behind a
  /// slow chain, not lost. Re-queuing it drained as a duplicate subscribe with the same message
  /// id — the server answered with a second subscription whose confirmation was then ignored,
  /// leaving an orphan feeding unknown-id traffic.
  @Test
  void aQueuedSendIsNotResentWhileItIsStillInFlight() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      socket.deferTexts = true;
      ws.onOpen(socket);
      assertEquals(1, socket.sentText.size());

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.sentText.size(), "in flight is not lost: no duplicate request");

      // once it settles as a failure, the retry is owed and immediate
      socket.deferredTexts.getFirst().completeExceptionally(new java.io.IOException("never left"));
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(2, socket.sentText.size(), "a settled failure re-arms the resend");
    }
  }

  /// A failed un-subscription is re-queued only onto the connection that owes it: the subId
  /// names a subscription on the connection that issued it, and re-queuing it after a takeover
  /// would send the dead connection's number down the replacement.
  @Test
  void aFailedFlushOnADisplacedSocketDoesNotRequeue() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":555,"id":2}"""), true
      );
      assertTrue(ws.logsUnsubscribe(ACCOUNT_A));

      first.deferTexts = true;
      ws.onPong(first, ByteBuffer.wrap(new byte[0])); // flush queues the frame, held open

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);

      // the old connection's send now fails; its subId must not be re-queued for the new one
      first.deferredTexts.getFirst().completeExceptionally(new java.io.IOException("aborted"));
      ws.onPong(second, ByteBuffer.wrap(new byte[0]));
      assertNotSent(second, "logsUnsubscribe");
    }
  }

  /// Channel correlation: a malformed signatureNotification naming another channel's subId must
  /// not remove that channel's registration — before the check it terminally deleted the
  /// mapping, silencing a healthy subscription forever on the strength of one bad frame.
  @Test
  void aCrossChannelNotificationCannotRemoveAnotherChannelsSubscription() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      // a signatureNotification carrying the ACCOUNT subscription's id
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"signatureNotification","params":{"result":{"context":{"slot":2},"value":{"err":null}},"subscription":700}}"""), true
      );

      // the account subscription must still be registered and receiving
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      assertEquals(1, received.size(), "the cross-channel frame must not have removed the mapping");
    }
  }

  /// A slot notification carrying a stale subscription id — a predecessor's, after an
  /// unsubscribe/resubscribe — must not reach the successor consumer.
  @Test
  void aStaleSlotNotificationDoesNotReachTheSuccessorConsumer() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var slots = new java.util.ArrayList<software.sava.rpc.json.http.response.ProcessedSlot>();
      assertTrue(ws.slotSubscribe(slots::add));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":10,"id":2}"""), true
      );

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":1,"slot":2},"subscription":99}}"""), true
      );
      assertTrue(slots.isEmpty(), "a stale id must not reach the current consumer");
      assertTrue(socket.sentText.stream().anyMatch(m -> m.contains("slotUnsubscribe") && m.contains("[99]")),
          "the stale server-side subscription is cancelled instead: " + socket.sentText
      );

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":1,"slot":3},"subscription":10}}"""), true
      );
      assertEquals(1, slots.size(), "the matching id still dispatches");
    }
  }

  /// The cancellation tombstone: an unsubscribe before confirmation cannot recall the request —
  /// queued or on the wire, it will be answered — so the confirmation must convert into an
  /// immediate server unsubscribe. Discarding it as unknown orphaned a server subscription with
  /// nothing left to cancel it, invisibly for channels that rarely notify.
  @Test
  void unsubscribeBeforeConfirmationConvertsTheConfirmationIntoAnUnsubscribe() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertSent(socket, "logsSubscribe", ACCOUNT_A.toBase58());

      assertTrue(ws.logsUnsubscribe(ACCOUNT_A), "the local record is removable before confirmation");

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":808,"id":2}"""), true
      );
      assertTrue(socket.sentText.stream().anyMatch(m -> m.contains("logsUnsubscribe") && m.contains("[808]")),
          "the confirmation of a cancelled request must cancel the server side: " + socket.sentText
      );
      assertEquals(0, ws.retainedRegistrations(), "nothing may linger locally");
    }
  }

  /// Pre-confirmation correlation: after unsubscribe/resubscribe, the successor has no
  /// confirmed id to compare against — the retired-id set is what keeps the predecessor's late
  /// notifications away from the successor's consumer in that window.
  @Test
  void aRetiredIdIsDroppedWhileTheSuccessorIsUnconfirmed() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":10,"id":2}"""), true
      );
      assertTrue(ws.slotUnsubscribe());

      final var successorSlots = new java.util.ArrayList<software.sava.rpc.json.http.response.ProcessedSlot>();
      assertTrue(ws.slotSubscribe(successorSlots::add));
      // successor is still unconfirmed: a late notification for the retired id arrives
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":1,"slot":2},"subscription":10}}"""), true
      );
      assertTrue(successorSlots.isEmpty(),
          "the predecessor's stream must not reach the successor's consumer"
      );
      // Dropped is not the whole contract: a retired id is KNOWN dead, so the frame is
      // answered with the cancellation its queued obligation already owes. Treating it as
      // merely unconfirmed would warn-and-drop instead, leaving the server subscription live.
      assertTrue(socket.sentText.stream().anyMatch(m -> m.contains("slotUnsubscribe") && m.contains("[10]")),
          () -> "the retired id must draw its cancellation: " + socket.sentText
      );
    }
  }

  /// The NEVER sentinel branches explicitly at both gates, so maximal delays mean "no retry
  /// between attempts", never "no first attempt".
  @Test
  void maximalDelaysDoNotSuppressTheFirstAttempt() {
    final var clock = new TestClock();
    final var scheduler = new RecordingScheduler();
    final var socket = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socket);
    final var maximal = new Timings(Long.MAX_VALUE, 15_000L, 2_000L, 30_000L, Long.MAX_VALUE);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        maximal, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), scheduler, null, (_, _, _) -> {
    }, null, null, null
    )) {
      assertNotNull(ws.connect());
      assertEquals(1, webSocketBuilder.builds, "the FIRST attempt is immediate under a maximal throttle");

      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onOpen(socket);
      assertEquals(1, socket.sentText.size(), "the INITIAL send is immediate under a maximal resend delay");
    }
  }

  /// End to end through the attempt listener: connect() hands the JDK builder an
  /// epoch-carrying listener, and adoption must flow through it — every other adoption test
  /// drives the engine's callbacks directly and so bypasses the routing this pins.
  @Test
  void connectAdoptsThroughItsAttemptListener() {
    final var clock = new TestClock();
    final var socket = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socket);
    webSocketBuilder.invokeOnOpen = true;
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), new RecordingScheduler(), null, (_, _, _) -> {
    }, null, null, null
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));

      assertNotNull(ws.connect());
      assertEquals(1, webSocketBuilder.builds);
      assertEquals(1, webSocketBuilder.listeners.size(), "the attempt carries its own listener");

      // adoption happened through the attempt listener: the socket is current and serving
      assertSent(socket, "accountSubscribe", ACCOUNT_A.toBase58());
      final long delivered;
      clock.advanceMillis(1_000L);
      delivered = clock.currentTimeMillis();
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertEquals(delivered, ws.lastMessageReceivedTimestamp(), "the adopted socket stamps as current");
    }
  }

  /// A stale attempt's late onOpen must not displace the connection that outraced it: the
  /// attempt's epoch, not its completion order, authorizes adoption.
  @Test
  void aStaleAttemptsLateAdoptionIsRejected() {
    final var clock = new TestClock();
    final var socketA = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socketA);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), new RecordingScheduler(), null, (_, _, _) -> {
    }, null, null, null
    )) {
      // attempt 1: build completes but its onOpen is withheld, like a slow handshake thread
      assertNotNull(ws.connect());
      assertEquals(1, webSocketBuilder.listeners.size());

      // attempt 2 is admitted — attempt 1's future settled — and its adoption wins
      clock.advanceMillis(TIMINGS.reConnectDelay() + 1);
      assertNotNull(ws.connect());
      assertEquals(2, webSocketBuilder.listeners.size());
      final var socketB = new RecordingWebSocket();
      webSocketBuilder.listeners.get(1).onOpen(socketB);

      // attempt 1's handshake finally lands, stale
      webSocketBuilder.listeners.get(0).onOpen(socketA);
      assertTrue(socketA.aborted, "a stale attempt's socket is aborted, not adopted");

      clock.advanceMillis(1_000L);
      final long delivered = clock.currentTimeMillis();
      ws.onText(socketB, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertEquals(delivered, ws.lastMessageReceivedTimestamp(), "the winner is still current");
      ws.onText(socketA, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":701,"id":3}"""), true
      );
      assertEquals(delivered, ws.lastMessageReceivedTimestamp(), "the stale socket cannot stamp");
    }
  }

  /// Retirement invalidates the adopted attempt before lifecycle policy can reconnect. The
  /// reconnect's own generation step must not circle back to the retired listener's token: a
  /// second, late onOpen from that listener remains stale even after its immediate successor.
  @Test
  void reconnectAfterRetirementCannotReauthorizeTheRetiredAttemptListener() {
    final var clock = new TestClock();
    final var first = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(
        new java.util.concurrent.atomic.AtomicReference<>(), first);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        new Timings(0, 60_000, 60_000),
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), new RecordingScheduler(), null, null, (_, _) -> {
    }, null, null
    )) {
      assertNotNull(ws.connect());
      final var retiredListener = webSocketBuilder.listeners.getFirst();
      retiredListener.onOpen(first);
      ws.onError(first, new IOException("retire attempt one"));
      assertTrue(first.aborted);

      assertNotNull(ws.connect());
      final var successor = new RecordingWebSocket();
      webSocketBuilder.listeners.get(1).onOpen(successor);

      final var late = new RecordingWebSocket();
      retiredListener.onOpen(late);
      assertTrue(late.aborted, "retirement must permanently invalidate its attempt listener");

      clock.advanceMillis(1_000L);
      final long delivered = clock.currentTimeMillis();
      ws.onText(successor, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertEquals(delivered, ws.lastMessageReceivedTimestamp(), "the successor remains current");
    }
  }

  /// Generation retirement must move forward, not merely away from the listener being retired.
  /// Moving backward can collide with an even older listener: attempt 2 retiring by subtraction
  /// and attempt 3 incrementing would make attempt 1 current again.
  @Test
  void reconnectAfterRetirementCannotReauthorizeAnEarlierAttemptListener() {
    final var clock = new TestClock();
    final var first = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(
        new java.util.concurrent.atomic.AtomicReference<>(), first);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        new Timings(0, 60_000, 60_000),
        SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), new RecordingScheduler(), null, null, (_, _) -> {
    }, null, null
    )) {
      assertNotNull(ws.connect());
      final var earlierListener = webSocketBuilder.listeners.getFirst();
      earlierListener.onOpen(first);

      assertNotNull(ws.connect());
      final var retiredListener = webSocketBuilder.listeners.get(1);
      final var retired = new RecordingWebSocket();
      retiredListener.onOpen(retired);
      ws.onError(retired, new IOException("retire attempt two"));
      assertTrue(retired.aborted);

      assertNotNull(ws.connect());
      final var successor = new RecordingWebSocket();
      webSocketBuilder.listeners.get(2).onOpen(successor);

      final var late = new RecordingWebSocket();
      earlierListener.onOpen(late);

      assertTrue(late.aborted,
          "retirement must never circle back to any prior attempt listener's generation"
      );
      assertFalse(successor.aborted, "the live successor must retain ownership");
    }
  }

  /// A subscription made while no connection exists — between connect() and its adoption — is
  /// sent once a connection is adopted. The registry, not the connection, owns intent.
  @Test
  void aSubscriptionMadeDuringTheGapIsSentOnAdoption() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      // the gap: connect() aborts and displaces; nothing is current
      assertNotNull(ws.connect());
      assertTrue(first.aborted);

      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
              }
          ), "intent is registrable while no connection exists"
      );

      clock.advanceMillis(TIMINGS.reConnectDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertSent(second, "accountSubscribe", ACCOUNT_A.toBase58());
    }
  }

  /// The mirror: unsubscribing during the gap removes the intent, and nothing about the dead
  /// connection's confirmed subId survives to the replacement — its number died with it.
  @Test
  void anUnsubscribeDuringTheGapLeavesNothingToReplay() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      ws.onText(first, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":555,"id":2}"""), true
      );

      assertNotNull(ws.connect());
      assertTrue(ws.logsUnsubscribe(ACCOUNT_A), "the registration is removable during the gap");

      clock.advanceMillis(TIMINGS.reConnectDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      ws.onPong(second, ByteBuffer.wrap(new byte[0]));
      assertNotSent(second, "logsSubscribe");
      assertNotSent(second, "logsUnsubscribe");
    }
  }

  /// Reconnect is what clears the send-once gate: a successfully sent but unanswered subscribe
  /// is never re-sent on its own connection, and MUST be re-sent on the replacement — the old
  /// request died with the old connection, whatever the server did with it.
  @Test
  void reconnectResendsASentButUnansweredSubscription() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      assertEquals(1, first.sentText.size());

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, first.sentText.size(), "sent and unanswered: gated on this connection");

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertSent(second, "accountSubscribe", ACCOUNT_A.toBase58());
    }
  }

  /// One reconnect, every registry shape: each channel's registration must survive the takeover
  /// and re-send on the replacement connection.
  @Test
  void everyRegistryShapeReplaysOnReconnect() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var sig = "2EBVM6cB8vAAD93Ktr6Vd8p67XPbQzCJX47MpReuiCXJAtcjaxpvWpcg9Ege1Nr5Tk3a2GFrByT7WPBjdsTycY9b";
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.logsSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      assertTrue(ws.programSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      assertTrue(ws.signatureSubscribe(sig, _ -> {
          }
      ));
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      assertTrue(ws.rootSubscribe(_ -> {
      }));
      assertTrue(ws.subscribe("voteSubscribe", "voteUnsubscribe", "voteNotification",
          "vote", "", JsonIterator::readString, null, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      ws.onOpen(first);
      assertEquals(7, first.sentText.size());

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      for (final var method : new String[]{"accountSubscribe", "logsSubscribe", "programSubscribe",
          "signatureSubscribe", "slotSubscribe", "rootSubscribe", "voteSubscribe"}) {
        assertSent(second, method, "");
      }
      assertEquals(7, second.sentText.size(), "each shape replays exactly once: " + second.sentText);
    }
  }

  /// A caller's cancel abandons only the caller's view. When connect() exposed the internal
  /// future, cancel() satisfied the single-flight isDone() check and admitted a second
  /// handshake against the JDK's not-thread-safe builder while the first still ran — the
  /// attempt is the instance's to own, and only close() or completion ends it.
  @Test
  void cancellingTheExposedFutureDoesNotAbandonTheAttempt() {
    final var clock = new TestClock();
    final var scheduler = new RecordingScheduler();
    final var socket = new RecordingWebSocket();
    final var webSocketBuilder = new RecordingWebSocketBuilder(new java.util.concurrent.atomic.AtomicReference<>(), socket);
    try (final var ws = new SolanaJsonRpcWebsocket(
        ENDPOINT, SolanaAccounts.MAIN_NET, Commitment.CONFIRMED,
        webSocketBuilder.connectTimeout(java.time.Duration.ofMillis(1_000)),
        TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock,
        new RecordingExecutor(), scheduler, null, (_, _, _) -> {
    }, null, null, null
    )) {
      ws.onOpen(socket);
      final var first = ws.connect(); // inside the window: deferred
      assertNotNull(first);
      assertEquals(1, scheduler.deferred.size());

      first.toCompletableFuture().cancel(true);
      final var second = ws.connect();
      assertNotNull(second);
      assertFalse(second.toCompletableFuture().isDone(),
          "a fresh view of the still-running attempt, not the cancelled one"
      );
      assertEquals(1, scheduler.deferred.size(), "the cancel admitted no second handshake");

      scheduler.deferred.getFirst().task().run();
      assertEquals(1, webSocketBuilder.builds, "the one attempt builds once");
      assertTrue(second.toCompletableFuture().isDone(), "the attempt must be settled before it is joined");
      assertSame(socket, second.toCompletableFuture().join());
      assertTrue(first.toCompletableFuture().isCancelled(), "the abandoned view stays abandoned");
    }
  }

  /// The send-once gate is the connection's own: a displaced connection's late send failure
  /// releases the gate in its own dead state, never the successor's. When the gate was a shared
  /// instance set — cleared and repopulated with the SAME msgIds at adoption — a stale
  /// completion's removal reopened the successor's gate, and after the resend window the
  /// successor queued exactly the duplicate subscribe the gate exists to prevent.
  @Test
  void aDisplacedConnectionsLateFailureCannotReopenTheSuccessorsSendGate() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var first = new RecordingWebSocket();
      first.deferTexts = true;
      ws.onOpen(first);
      assertEquals(1, first.sentText.size(), "held open on the first connection");

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      final var second = new RecordingWebSocket();
      ws.onOpen(second);
      assertEquals(1, second.sentText.size(), "replayed on the successor, gated awaiting its answer");

      // the displaced connection's send finally fails — same msgId as the successor's replay
      first.deferredTexts.getFirst().completeExceptionally(new java.io.IOException("aborted late"));

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, second.sentText.size(),
          "the stale failure released its own dead gate, not the successor's: " + second.sentText
      );
    }
  }

  /// The full invalid-signature story, with the server's answers verbatim. Probed against
  /// api.mainnet-beta.solana.com (2026-08-09):
  ///
  ///   >> signatureSubscribe "sig"
  ///   << {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid Request: Invalid signature provided"},"id":1}
  ///
  /// This is the measured evidence that removed client-side base58/length validation: the
  /// rejection arrives WITH the request id, so the client can do everything a local check
  /// could — retire the request, free its key, report the cause — with the server as the
  /// single authority on what a valid signature is. This test replays that exchange end to
  /// end; if the terminal-rejection path ever stops correlating it, the local validation
  /// question reopens.
  @Test
  void anInvalidSignatureIsRetiredByTheServersOwnRejection() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);

      // frame-safe but semantically invalid: accepted client side, the server's to judge
      assertTrue(ws.signatureSubscribe("sig", _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertSent(socket, "signatureSubscribe", "sig");

      // the server's verbatim rejection, id-corrected to this exchange's request id
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid Request: Invalid signature provided"},"id":2}"""), true
      );

      final var rejection = assertInstanceOf(
          software.sava.rpc.json.http.response.JsonRpcException.class, errors.getFirst());
      assertEquals(-32_602L, rejection.code());
      assertEquals("Invalid Request: Invalid signature provided", rejection.getMessage());

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("signatureSubscribe")).count(),
          "the rejected request must not re-send: " + socket.sentText
      );

      assertTrue(ws.signatureSubscribe("sig", _ -> {
              }
          ), "the key is free for a corrected subscribe"
      );
      assertEquals(0, errors.size() - 1, "one rejection, one report");
    }
  }

  /// F3: the tombstone's granted id is retired the moment it is known — a successor for the
  /// same key may already be unconfirmed, and the cancelled subscription's stream must not
  /// reach it in that window.
  @Test
  void aCancelledSubscriptionsLateGrantCannotFeedItsSuccessor() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.slotSubscribe(_ -> {
      }));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertTrue(ws.slotUnsubscribe(), "cancelled before confirmation: tombstoned");

      final var successorSlots = new java.util.ArrayList<software.sava.rpc.json.http.response.ProcessedSlot>();
      assertTrue(ws.slotSubscribe(successorSlots::add));

      // the predecessor's grant finally arrives: converted to an unsubscribe, id retired
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":10,"id":2}"""), true
      );
      assertTrue(socket.sentText.stream().anyMatch(m -> m.contains("slotUnsubscribe") && m.contains("[10]")),
          "the tombstone converts the grant into a cancellation: " + socket.sentText
      );

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":1,"slot":2},"subscription":10}}"""), true
      );
      assertTrue(successorSlots.isEmpty(), "the cancelled subscription's stream is not the successor's");
    }
  }

  /// F3: the compensating un-subscription is durable — one failed send used to orphan the
  /// server subscription permanently, because nothing re-queued it.
  @Test
  void aFailedCompensatingUnsubscriptionIsRequeued() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertTrue(ws.logsUnsubscribe(ACCOUNT_A), "tombstoned before confirmation");

      socket.failText = new java.io.IOException("compensation frame never left");
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":808,"id":2}"""), true
      );
      final long attempted = socket.sentText.stream().filter(m -> m.contains("logsUnsubscribe")).count();
      assertEquals(1, attempted, "the compensation was attempted");

      socket.failText = null;
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      final long delivered = socket.sentText.stream().filter(m -> m.contains("logsUnsubscribe")).count();
      assertEquals(2, delivered, "the failed compensation is owed and re-sent: " + socket.sentText);
    }
  }

  /// F4, measured live (api.mainnet-beta.solana.com, 2026-08-09): an identical subscribe
  /// returned the SAME subscription id for both requests, and one unsubscribe cancelled it for
  /// both — no reference counting. Against such a server the frames' WIRE order decides who
  /// dies, so the check pass flushes cancellations before subscribes: unsubscribe-then-
  /// resubscribe of one key reaches the server in intent order, the predecessor is cancelled
  /// first, and the successor's grant has no cancellation in flight. Reversed — the order this
  /// pass used to produce — the server granted the successor the predecessor's id and then
  /// killed it with the reordered un-subscription, permanently and silently.
  @Test
  void theQueuedCancellationPrecedesTheResubscribeOnTheWire() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));

      // one pass transmits both; the cancellation must lead
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      final int unsubIndex = indexOfSent(socket, m -> m.contains("accountUnsubscribe") && m.contains("[700]"));
      final int resubIndex = indexOfSent(socket, m -> m.contains("accountSubscribe") && m.contains("\"id\":3,"));
      assertTrue(unsubIndex >= 0 && resubIndex > unsubIndex,
          "the cancellation must precede the resubscribe on the wire: " + socket.sentText
      );

      // the server answers in wire order: predecessor cancelled, successor granted fresh
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":701,"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":701}}"""), true
      );
      assertEquals(1, received.size(), "the successor lives under its fresh grant");
    }
  }

  private static int indexOfSent(final RecordingWebSocket socket, final java.util.function.Predicate<String> match) {
    for (int i = 0; i < socket.sentText.size(); ++i) {
      if (match.test(socket.sentText.get(i))) {
        return i;
      }
    }
    return -1;
  }

  /// The order-independent half of the same-id-reuse defense. A subscription cancelled before
  /// its confirmation converts through its tombstone into a COMPENSATING un-subscription — but
  /// that compensation is minted a full round trip after the successor's subscribe went out, so
  /// no wire ordering can save the successor when an id-reusing server grants both the same id:
  /// the compensation kills it. The acknowledgement is where the client finds out — a `true`
  /// ack whose id still maps to a live subscription means the server just cancelled something
  /// the client holds — and the casualty is re-queued, re-sent, and re-confirmed.
  @Test
  void aCompensatingCancellationsAcknowledgementRevivesTheSuccessorItKilled() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      // cancelled before confirmation: tombstoned, not queued
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // transmits the successor's subscribe, id 3

      // the tombstoned request's late grant converts into a compensating un-subscription
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertSent(socket, "accountUnsubscribe", "[700]");
      // the id-reusing server grants the successor the SAME id...
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      );
      // ...and then acknowledges the compensation that killed it
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );

      // the ack revived the successor: it re-sends and re-confirms under a fresh grant
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      assertEquals(2, socket.sentText.stream().filter(m -> m.contains("accountSubscribe") && m.contains("\"id\":3,")).count(),
          "the revived successor re-sends its subscribe: " + socket.sentText
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":701,"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":701}}"""), true
      );
      assertEquals(1, received.size(), "the revived successor is served under the fresh grant");
      // the killed id stays retired: its late notifications feed nobody
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":4},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      assertEquals(1, received.size(), "the cancelled id must not feed the successor");
    }
  }

  /// JSON-RPC does not promise response order across separate requests. The wire facts do not
  /// change when the acknowledgement wins that race: the successor subscribe was already sent,
  /// the compensating un-subscription followed it, and Agave's measured same-id/no-reference-
  /// counting behaviour means a true acknowledgement cancelled the successor's shared grant.
  /// Its confirmation arriving afterward must therefore trigger the same replay as the opposite
  /// response order; mapping it as live would leave a permanently silent registration.
  @Test
  void aTrueCompensationAckBeforeSameIdConfirmationStillReplaysTheSuccessor() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // transmits the successor, id 3

      // S1's late grant mints U700 after S2's request is already on the wire.
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertSent(socket, "accountUnsubscribe", "[700]");
      // Responses may arrive out of order: the true U acknowledgement lands before S2's grant.
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      );

      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      final long successorSends = socket.sentText.stream()
          .filter(m -> m.contains("accountSubscribe") && m.contains("\"id\":3,"))
          .count();
      assertTrue(socket.aborted || successorSends == 2,
          "the ambiguous true acknowledgement must replay or replace the connection, never leave the "
              + "same-id successor silently mapped: " + socket.sentText
      );
    }
  }

  /// Helius' measured `result:false` says the stale un-subscription did not cancel anything.
  /// If a successor using that id is live by the time the response arrives, removing and replaying
  /// it invents a cancellation the server expressly denied; on a distinct-id server the replay can
  /// create a second subscription and orphan the first. False therefore settles only the request
  /// and must leave the live mapping and its wire request untouched.
  @Test
  void aFalseCompensationAckLeavesTheLiveSameIdSuccessorAlone() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // transmits the successor, id 3

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      ); // mints U700, id 4
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      ); // successor is live
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":false,"id":4}"""), true
      ); // U700 changed nothing
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));

      final long successorSends = socket.sentText.stream()
          .filter(m -> m.contains("accountSubscribe") && m.contains("\"id\":3,"))
          .count();
      assertTrue(socket.aborted || successorSends == 1,
          "a false acknowledgement must leave the live mapping alone or replace the connection, not "
              + "duplicate a subscription the server left live: " + socket.sentText
      );
      if (!socket.aborted) {
        ws.onText(socket, CharBuffer.wrap("""
            {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
        );
        assertEquals(1, received.size(), "the false acknowledgement must leave the live mapping attached");
      }
    }
  }

  /// Agave was measured coalescing byte-identical subscribe params onto one id, with one
  /// un-subscription cancelling that shared server subscription. K1 is therefore the owner when
  /// its confirmation arrives first; canceling unconfirmed K2 may discard K2's eventual grant,
  /// but K2's tombstone must not emit a wire cancellation when that grant resolves to K1's id.
  @Test
  void aTombstonedCoalescedLoserDoesNotCancelTheOwner() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var first = new java.util.ArrayList<Long>();
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K1", "\"p\"", JsonIterator::readLong, null, first::add
      ));
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K2", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // both requests have reached the wire
      assertTrue(ws.unsubscribe("fooNotification", "K2"), "K2 is tombstoned before confirmation");

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      ); // K1 owns 55
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":3}"""), true
      ); // canceled K2 resolves to K1's id

      final boolean cancelledOwner = socket.sentText.stream()
          .anyMatch(m -> m.contains("fooUnsubscribe") && m.contains("[55]"));
      assertTrue(socket.aborted || !cancelledOwner,
          "the tombstoned loser must not cancel the owner's shared server subscription; replacing "
              + "the ambiguous connection is also safe: " + socket.sentText
      );
      if (!socket.aborted) {
        ws.onText(socket, CharBuffer.wrap("""
            {"jsonrpc":"2.0","method":"fooNotification","params":{"result":7,"subscription":55}}"""), true
        );
        assertEquals(java.util.List.of(7L), first, "the owner remains served by the shared id");
        assertEquals(1, ws.retainedOrdinalEntries(),
            "the cancelled coalesced loser's ordinal dies with its consumed tombstone"
        );
      }
    }
  }

  /// The confirmation-time guard, pinned on its one genuinely reachable order: the compensating
  /// un-subscription's SEND fails, so the frame never left and its method is re-queued — and
  /// the confirmation that then grants the same id must cancel that re-queued cancellation
  /// rather than let a frame that never left kill the grant. (The order this test used to pin —
  /// confirmation arriving before any flush had transmitted anything — cannot occur against a
  /// real server: every transmission path flushes the queued un-subscription in the same lock
  /// hold that sends the subscribe.)
  @Test
  void aReusedSubscriptionIdCancelsItsReQueuedCancellation() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      socket.deferTexts = true;
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // dispatches the un-subscription, id 4; chains the subscribe
      // the un-subscription's send FAILS: the frame never left, and the method is re-queued
      socket.deferredTexts.get(0).completeExceptionally(new IOException("send failed"));
      // the chained subscribe goes out
      socket.deferredTexts.get(1).complete(socket);

      // the grant reuses the id the re-queued cancellation names; the guard must consume it
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      );
      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]")).count(),
          "the re-queued cancellation would kill the reused grant: " + socket.sentText
      );

      // and the id is live again, out of retirement
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      assertEquals(1, received.size(), "the reused id feeds the successor consumer");
    }
  }

  /// F7: send-once needs an answer deadline. A request the server never answers — on a
  /// connection other traffic keeps healthy — would otherwise stay gated forever, its
  /// subscription silently nonexistent. Past four resend windows the CONNECTION is replaced:
  /// aborted, with the error seam told why.
  @Test
  void anUnansweredRequestEscalatesByReplacingTheConnection() {
    final var clock = new TestClock();
    final var errors = new java.util.concurrent.atomic.AtomicReference<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, error) -> errors.set(error)
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertEquals(1, socket.sentText.size(), "sent once, never answered");

      // peer stays chatty, so no liveness gate ever fires — the deadline is the only watcher
      for (int i = 0; i < 3; ++i) {
        clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
        ws.onText(socket, CharBuffer.wrap("""
            {"jsonrpc":"2.0","result":555,"id":99}"""), true
        );
        assertDoesNotThrow(() -> ws.checkCycle(0L));
        assertNull(errors.get(), "inside the deadline nothing escalates");
      }

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      assertDoesNotThrow(() -> ws.checkCycle(0L));
      assertNotNull(errors.get(), "past the deadline the error seam is told");
      assertTrue(socket.aborted, "and the connection is what gets replaced");
      assertEquals(1, socket.sentText.size(), "never a duplicate request");
    }
  }

  /// F8: un-subscription outcomes are correlated by request id now. True and false both settle
  /// the request quietly, and a correlated rejection is a settled double-cancel, not consumer
  /// news — the message-text heuristic survives only for uncorrelated stale-id errors.
  @Test
  void unsubscriptionAcknowledgementsAreCorrelatedAndQuiet() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":555,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":556,"id":3}"""), true
      );

      assertTrue(ws.logsUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountUnsubscribe(ACCOUNT_B));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // flush mints ids 4 and 5, in subId order

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":false,"id":5}"""), true
      );
      assertTrue(errors.isEmpty(), "acknowledgements, true or false, are not consumer news");

      // a correlated rejection of an un-subscription is equally settled — no heuristic needed
      assertTrue(ws.logsSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":557,"id":6}"""), true
      );
      assertTrue(ws.logsUnsubscribe(ACCOUNT_A));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // mints id 7
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32602,"message":"some novel wording"},"id":7}"""), true
      );
      assertTrue(errors.isEmpty(), "a correlated un-subscription rejection is a settled double-cancel");
    }
  }

  /// F3: an id-reusing server coalesces two generic registrations with byte-identical params
  /// onto ONE server id. Displacing the first owner starved it silently, and either key's
  /// unsubscribe then killed the shared server subscription for both. The owner keeps the
  /// mapping; the loser is released and reported; and no wire cancellation is sent for a
  /// subscription that is the owner's.
  @Test
  void aCoalescedGrantRejectsTheSecondRegistrationLoudly() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      final var first = new java.util.ArrayList<Long>();
      final var second = new java.util.ArrayList<Long>();
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K1", "\"p\"", JsonIterator::readLong, null, first::add
      ));
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K2", "\"p\"", JsonIterator::readLong, null, second::add
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":3}"""), true
      );

      assertLifecycleLockReleased(ws, "coalesced subscription confirmation");

      assertEquals(1, errors.size(), "the coalesced grant is consumer news");
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
      assertTrue(socket.sentText.stream().noneMatch(m -> m.contains("fooUnsubscribe")),
          "no cancellation may be sent for the owner's subscription: " + socket.sentText
      );

      // the owner keeps flowing; the loser was released, so its unsubscribe is a no-op
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"fooNotification","params":{"result":7,"subscription":55}}"""), true
      );
      assertEquals(java.util.List.of(7L), first);
      assertTrue(second.isEmpty(), "the loser must not receive the owner's stream");
      assertFalse(ws.unsubscribe("fooNotification", "K2"), "the loser's registration was released");
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"fooNotification","params":{"result":8,"subscription":55}}"""), true
      );
      assertEquals(java.util.List.of(7L, 8L), first, "the owner survives the loser's teardown");
      // and the loser's key is free for a corrected registration
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K2", "\"q\"", JsonIterator::readLong, null, second::add
      ));
    }
  }

  /// F4: the unanswered deadline restarts at transmission. A frame that waited out a slow
  /// chain gets its full four windows from the moment it was actually sent, while a frame the
  /// chain never delivers still escalates on its admission stamp — the jam watchdog.
  @Test
  void theAnswerDeadlineStartsAtTransmissionNotAdmission() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, ex) -> errors.add(ex)
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      socket.deferTexts = true;
      ws.onOpen(socket); // admits the subscribe; the chain holds it un-transmitted

      clock.advanceMillis(239_000); // just inside the 240s admission deadline
      ws.checkCycle(0L);
      assertTrue(errors.isEmpty());
      socket.deferredTexts.getFirst().complete(socket); // transmission: the clock restarts here
      ws.onPong(socket, ByteBuffer.allocate(0)); // transport alive; the JSON-RPC answer is still owed

      clock.advanceMillis(120_000); // past the admission deadline, inside the transmission one
      ws.checkCycle(0L);
      assertTrue(errors.isEmpty(), "the deadline must judge the server's silence, not the chain's: " + errors);
      assertFalse(socket.aborted);
      ws.onPong(socket, ByteBuffer.allocate(0));

      clock.advanceMillis(200_000); // past the transmission deadline
      ws.checkCycle(0L);
      assertEquals(1, errors.size(), "a transmitted request the server never answers escalates");
      assertTrue(socket.aborted);
    }
  }

  /// F4: an escalated connection is aborted and owed nothing further — flushing and pinging it
  /// was one more frame per cycle down a socket nobody reads.
  @Test
  void anEscalatedConnectionIsOwedNothingFurther() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, ex) -> errors.add(ex)
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":800,"id":3}"""), true
      ); // B confirmed; A never answered

      clock.advanceMillis(241_000);
      ws.checkCycle(0L);
      assertEquals(1, errors.size());
      assertTrue(socket.aborted);

      assertTrue(ws.accountUnsubscribe(ACCOUNT_B)); // queues a cancellation nobody should transmit
      final int frames = socket.sentText.size();
      final int pings = socket.pings;
      clock.advanceMillis(61_000);
      ws.checkCycle(0L);
      assertEquals(frames, socket.sentText.size(), "no flush after escalation: " + socket.sentText);
      assertEquals(pings, socket.pings, "no ping after escalation");
    }
  }

  /// F5: one wire cancellation per unknown id at a time. Every repeated unknown-id
  /// notification used to mint another un-subscription frame and acknowledgement entry —
  /// unbounded growth a peer could drive one frame at a time.
  @Test
  void repeatedUnknownIdNotificationsMintOneCancellation() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      final var unknown = """
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":999}}""";
      ws.onText(socket, CharBuffer.wrap(unknown), true);
      ws.onText(socket, CharBuffer.wrap(unknown), true);
      ws.onText(socket, CharBuffer.wrap(unknown), true);
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[999]")).count(),
          "one in-flight cancellation per id: " + socket.sentText
      );

      // the acknowledgement re-arms the gate
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap(unknown), true);
      assertEquals(2, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[999]")).count());
    }
  }

  /// F5: a server-condition rejection (-32603 and kin) means the cancellation did NOT run and
  /// is still owed — reported, and re-queued on the retry cadence: an immediately-refusing
  /// peer must not be retried at wire speed.
  @Test
  void aTransientUnsubRejectionKeepsTheCancellationOwed() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // transmits the cancellation, id 3
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":3}"""), true
      );
      assertEquals(1, errors.size(), "a cancellation the server failed to run is consumer news");

      ws.checkCycle(0L);
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]")).count(),
          "an immediate refusal is retried on the cadence, not at wire speed: " + socket.sentText
      );
      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      ws.checkCycle(0L);
      assertEquals(2, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]")).count(),
          "the failed cancellation is still owed once its window elapses: " + socket.sentText
      );
    }
  }

  /// F5: -32601 means the minted method named no cancellation the server recognizes — settled,
  /// because retrying the same wrong method can only collect the same answer, but reported,
  /// because the orphan it compensated is uncancellable by it.
  @Test
  void anUnrecognizedCancellationMethodIsReportedNotRetried() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var errors = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(errors::add);
      assertTrue(ws.subscribe("barSubscribe", "barUnsubscribe", "barNotification",
          "K", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":77,"id":2}"""), true
      );
      assertTrue(ws.unsubscribe("barNotification", "K"));
      ws.checkCycle(0L); // transmits barUnsubscribe, id 3
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32601,"message":"Method not found"},"id":3}"""), true
      );
      assertEquals(1, errors.size(), "an uncancellable orphan is consumer news");

      ws.checkCycle(0L);
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("barUnsubscribe")).count(),
          "retrying the same unrecognized method is pointless: " + socket.sentText
      );
    }
  }

  /// F8: a subscription cancelled before its frame was ever admitted to a send retains
  /// nothing — no frame, no answer, so a tombstone could never be consumed and used to sit in
  /// the map for the connection's life. One cancelled after admission is owed its tombstone.
  @Test
  void aCancellationBeforeAnySendRetainsNothing() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertEquals(0, ws.retainedCancellationTombstones(), "no frame, no answer, no tombstone");
      ws.checkCycle(0L);
      assertTrue(socket.sentText.isEmpty(), "nothing was owed the wire: " + socket.sentText);

      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // admitted and transmitted
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertEquals(1, ws.retainedCancellationTombstones(), "an admitted request converts through its tombstone");
    }
  }

  /// F8: a cancelled subscribe still waiting in the chain is recalled at dispatch — the frame
  /// never reaches the wire, its onSub never fires, and the tombstone is consumed by the skip
  /// instead of by a wasted subscribe/unsubscribe round trip.
  @Test
  void aCancelledQueuedFrameIsRecalledAtDispatch() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      socket.deferTexts = true;
      ws.onOpen(socket); // A's subscribe dispatched, held open by the fixture
      final var onSubCalls = new java.util.ArrayList<Subscription<software.sava.rpc.json.http.response.AccountInfo<byte[]>>>();
      assertTrue(ws.accountSubscribe(Commitment.CONFIRMED, ACCOUNT_B, onSubCalls::add, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // B admitted, queued behind A's open send
      assertTrue(ws.accountUnsubscribe(ACCOUNT_B));
      assertEquals(1, ws.retainedCancellationTombstones());

      socket.deferredTexts.getFirst().complete(socket); // A drains; B's dispatch must recall
      assertTrue(socket.sentText.stream().noneMatch(m -> m.contains(ACCOUNT_B.toBase58())),
          "the recalled frame must never reach the wire: " + socket.sentText
      );
      assertTrue(onSubCalls.isEmpty(), "onSub must not fire for a request that was never sent");
      assertEquals(0, ws.retainedCancellationTombstones(), "the recall consumes the tombstone");
    }
  }

  /// F9: ordered frames put a confirmation before its first notification, so an unconfirmed
  /// singleton legitimately sees nothing — an early frame from a reordering or hostile peer is
  /// dropped, not delivered, and NOT answered with an unsubscribe that could cancel the very
  /// grant in flight.
  @Test
  void aPreConfirmationSingletonNotificationIsDroppedNotUnsubscribed() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var slots = new java.util.ArrayList<software.sava.rpc.json.http.response.ProcessedSlot>();
      final var roots = new java.util.ArrayList<Long>();
      assertTrue(ws.slotSubscribe(slots::add));
      assertTrue(ws.rootSubscribe(roots::add));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":2,"slot":3},"subscription":999}}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"rootNotification","params":{"result":42,"subscription":888}}"""), true
      );
      assertTrue(slots.isEmpty(), "an unconfirmed singleton correlates with nothing");
      assertTrue(roots.isEmpty());
      assertTrue(socket.sentText.stream().noneMatch(m -> m.contains("slotUnsubscribe") || m.contains("rootUnsubscribe")),
          "the grant in flight must not be cancelled: " + socket.sentText
      );

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":129,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":130,"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"slotNotification","params":{"result":{"parent":1,"root":2,"slot":3},"subscription":129}}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"rootNotification","params":{"result":42,"subscription":130}}"""), true
      );
      assertEquals(1, slots.size(), "the confirmed id is served");
      assertEquals(java.util.List.of(42L), roots);
    }
  }

  /// F10: the built-in guard runs in both directions — a generic registration under a built-in
  /// REQUEST method confirms into an id the built-in router then refuses to serve.
  @Test
  void genericRegistrationRejectsBuiltInRequestMethods() {
    try (final var ws = websocket(TIMINGS)) {
      assertThrows(IllegalArgumentException.class, () -> ws.subscribe(
              "accountSubscribe", "fooUnsubscribe", "fooNotification", "k", "\"p\"",
              JsonIterator::readLong, null, _ -> {
              }
          )
      );
      assertThrows(IllegalArgumentException.class, () -> ws.subscribe(
              "fooSubscribe", "accountUnsubscribe", "fooNotification", "k", "\"p\"",
              JsonIterator::readLong, null, _ -> {
              }
          )
      );
      // the notification direction: built-in routing owns the name, so a generic registration
      // under it would confirm and then never receive anything
      assertThrows(IllegalArgumentException.class, () -> ws.subscribe(
              "fooSubscribe", "fooUnsubscribe", "accountNotification", "k", "\"p\"",
              JsonIterator::readLong, null, _ -> {
              }
          )
      );
    }
  }

  /// F10: one cancellation method per notification method, fixed by the first registration, so
  /// unknown-id recovery never has to pick among divergent methods.
  @Test
  void theCancellationMethodIsBoundPerNotificationMethod() {
    try (final var ws = websocket(TIMINGS)) {
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "k1", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      assertThrows(IllegalArgumentException.class, () -> ws.subscribe(
              "fooSubscribe", "fooUnsubscribeV2", "fooNotification", "k2", "\"p\"",
              JsonIterator::readLong, null, _ -> {
              }
          )
      );
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
              "k2", "\"p\"", JsonIterator::readLong, null, _ -> {
              }
          ), "the bound method still admits new keys"
      );
    }
  }

  /// F11: exception subscribers are each contained. One subscriber's throw must not starve the
  /// rest — and must never escape into the JDK, which treats a listener throw as terminal and
  /// would kill the whole connection over one buggy callback.
  @Test
  void aThrowingExceptionSubscriberDoesNotStarveTheRestOrKillTheConnection() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var buggyCalls = new AtomicInteger();
      final var seen = new java.util.ArrayList<RuntimeException>();
      ws.exceptionSubscribe(_ -> {
        buggyCalls.incrementAndGet();
        throw new IllegalStateException("subscriber bug");
      });
      ws.exceptionSubscribe(seen::add);
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid Request: Invalid pubkey provided"},"id":2}"""), true
      );
      assertEquals(1, buggyCalls.get(), "the buggy subscriber runs once, not again via the outer catch");
      assertEquals(1, seen.size(), "the throw must not starve later subscribers");
      assertEquals("Invalid Request: Invalid pubkey provided", seen.getFirst().getMessage());

      // nothing escaped: the connection still parses and serves
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      ws.checkCycle(0L);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      assertEquals(1, received.size(), "the connection survives a subscriber bug");
    }
  }

  /// One id answering two DIFFERENT requests is a server defect no local bookkeeping can
  /// adjudicate — whose stream is it? The connection is the unit that can be made honest
  /// again: aborted, through the same error seam every other irrecoverable transport state
  /// uses, and owed nothing further. A wrapping socket may synchronously report its local abort;
  /// retirement must already have made that callback stale so the intended collision error wins
  /// off the lifecycle lock.
  @Test
  void aNonEquivalentIdCollisionReplacesTheConnection() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    final var handlerSawLifecycleLock = new AtomicBoolean();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (websocket, ex) -> {
          errors.add(ex);
          handlerSawLifecycleLock.set(
              ((SolanaJsonRpcWebsocket) websocket).lock.isHeldByCurrentThread());
        }
    )) {
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K1", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "K2", "\"q\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      final var abortReported = new AtomicBoolean();
      final var abortNotice = new IOException("wrapping socket reported local abort");
      socket.abortAction = () -> {
        if (abortReported.compareAndSet(false, true)) {
          ws.onError(socket, abortNotice);
        }
      };
      ws.onOpen(socket);

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":3}"""), true
      ); // different params, same id

      assertLifecycleLockReleased(ws, "non-equivalent subscription-id collision");
      assertTrue(socket.aborted, "one id for two different requests is connection-fatal");
      assertEquals(1, errors.size());
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
      assertNotSame(abortNotice, errors.getFirst(), "the local abort callback must not displace the collision cause");
      assertTrue(errors.getFirst().getMessage().contains("non-equivalent requests"), errors.getFirst().getMessage());
      assertFalse(handlerSawLifecycleLock.get(), "the collision handler must run off the lifecycle lock");
      final int frames = socket.sentText.size();
      ws.checkCycle(0L);
      assertEquals(frames, socket.sentText.size(), "the replaced connection is owed nothing further");
    }
  }

  /// The leave-alone direction of wire-order adjudication: a mapped grant whose request
  /// FOLLOWED the cancellation on the wire postdates the kill — the server re-granted a freed
  /// id — and a late-arriving true acknowledgement must not mistake that healthy successor for
  /// its casualty; replaying it would drop its stream and orphan the live server subscription.
  @Test
  void aFreshGrantPostdatingItsCancellationIsLeftAlone() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var received = new java.util.ArrayList<software.sava.rpc.json.http.response.AccountInfo<byte[]>>();
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // cancellation id 3 transmits, nothing ahead of it
      assertTrue(ws.accountSubscribe(ACCOUNT_A, received::add));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // successor id 4 transmits AFTER the cancellation

      // the server killed 700 and re-granted the freed id to the successor...
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      );
      // ...and only then does the cancellation's acknowledgement arrive
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":3}"""), true
      );

      ws.onPong(socket, ByteBuffer.wrap(new byte[0]));
      assertEquals(1, socket.sentText.stream().filter(m -> m.contains("accountSubscribe") && m.contains("\"id\":4,")).count(),
          "a grant that postdates the kill is healthy: no replay: " + socket.sentText
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      assertEquals(1, received.size(), "the healthy successor keeps its stream");
    }
  }

  /// A NUMERIC result answering an un-subscription request is a server defect, but it is an
  /// answer: the single-flight gate and the deadline release, so the id's cancellation is not
  /// wedged for the connection's life.
  @Test
  void aNumericAnswerToACancellationSettlesItsGates() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      final var unknown = """
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":999}}""";
      ws.onText(socket, CharBuffer.wrap(unknown), true); // mints the cancellation, id 2
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":42,"id":2}"""), true
      ); // numeric answer: defective, but an answer

      ws.onText(socket, CharBuffer.wrap(unknown), true);
      assertEquals(2, socket.sentText.stream().filter(m -> m.contains("accountUnsubscribe") && m.contains("[999]")).count(),
          "the numeric answer must settle the gate, not wedge the id's cancellation: " + socket.sentText
      );
    }
  }

  /// A cancelled request's transient rejection is still an answer: nothing will re-send the
  /// cancelled request, so no confirmation can ever consume its tombstone — it releases with
  /// the gate rather than sitting in the map for the connection's life.
  @Test
  void aRejectedCancelledSubscribeReleasesItsTombstone() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // transmitted, id 2
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertEquals(1, ws.retainedCancellationTombstones());

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":2}"""), true
      );
      assertEquals(0, ws.retainedCancellationTombstones(),
          "a transient rejection of a cancelled request leaves nothing to compensate"
      );
      assertEquals(0, ws.retainedOrdinalEntries(),
          "the rejected cancelled registration's attempt ordinal dies with its tombstone"
      );
    }
  }

  /// A transient rejection says U1 removed nothing. If its postdating successor has already
  /// confirmed onto the same id, measured Agave no-reference-counting means that live mapping
  /// now owns the one shared server subscription; retrying the old cancellation would kill it.
  /// Response order cannot change that ownership, so a late U1 error must not re-arm U700 after
  /// the same-id confirmation has made the old cancellation obsolete.
  @Test
  void aTransientCancellationErrorDoesNotRequeuePastItsSameIdSuccessor() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // U700 id 3
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // successor id 4 follows U700
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      ); // successor now owns the shared id
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":3}"""), true
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      ws.checkCycle(0L);
      assertEquals(1, socket.sentText.stream()
              .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
              .count(),
          "the rejected cancellation is obsolete once its postdating same-id successor is live: "
              + socket.sentText
      );
    }
  }

  /// `Long.MAX_VALUE` is the documented disabled retry window. Computing an absolute
  /// `notBefore` must saturate rather than wrap negative: one immediate -32603 response must not
  /// turn the maximal delay into an immediate second cancellation.
  @Test
  void aMaximalUnsubscribeRetryDelayDoesNotWrapToImmediate() {
    final var clock = new TestClock();
    final var maximal = new Timings(60_000L, 60_000L, 60_000L, 120_000L, Long.MAX_VALUE);
    try (final var ws = websocket(maximal, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertDoesNotThrow(() -> ws.checkCycle(0L)); // U700 id 3

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":3}"""), true
      );
      assertDoesNotThrow(() -> ws.checkCycle(0L)); // the overflowed retry must still remain disabled
      assertEquals(1, socket.sentText.stream()
              .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
              .count(),
          "the maximal retry window must not overflow into an immediate retry: " + socket.sentText
      );
    }
  }

  /// One true cancellation applies to every coalesced grant that preceded it on the wire, not
  /// merely the first confirmation that happens to arrive afterward. Agave gives byte-identical
  /// subscriptions one shared id with no reference count, so the predecessor's compensation
  /// below cancels both successors; response reordering must not let the second confirmation
  /// consume that dead id as a live mapping.
  @Test
  void aTrueCompensationAckRetiresEveryCoalescedGrantAheadOfIt() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "predecessor", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor request id 2 is on the wire
      assertTrue(ws.unsubscribe("fooNotification", "predecessor"));

      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "first", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var secondHandle = new AtomicReference<Subscription<Long>>();
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "second", "\"p\"", JsonIterator::readLong, secondHandle::set, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // successor requests 3 and 4 precede the compensation

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      ); // mints U55, id 5
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":5}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":4}"""), true
      );

      assertNotNull(secondHandle.get(), "the second successor request was transmitted");
      assertTrue(socket.aborted || secondHandle.get().subId() == null,
          "U55 cancelled every coalesced grant ahead of it; the second must not install dead id 55"
      );
    }
  }

  /// A tombstone is benign only when its late grant is wire-equivalent to the live owner. If a
  /// server assigns one id to different requests, cancelling the pending loser does not make the
  /// ambiguity disappear: notifications under that id can no longer be attributed safely, so
  /// this must take the same connection-fatal path as a non-cancelled collision.
  @Test
  void aTombstonedNonEquivalentIdCollisionReplacesTheConnection() {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, ex) -> errors.add(ex)
    )) {
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "owner", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "loser", "\"q\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      );
      assertTrue(ws.unsubscribe("fooNotification", "loser"));

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":3}"""), true
      );

      assertLifecycleLockReleased(ws, "tombstoned non-equivalent subscription-id collision");
      assertTrue(socket.aborted, "one id for non-equivalent requests remains fatal after the loser is cancelled");
      assertEquals(1, errors.size());
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
    }
  }

  /// `msgId` is stable across retries, but wire order is not. Here the first successor attempt
  /// precedes U700 and receives a transient rejection, proving it created no grant; its retry is
  /// sent after U700. The earlier attempt's `subscribesAhead` evidence must not mark that later
  /// grant dead merely because both attempts share the same request id.
  @Test
  void aRetriedSubscribeDoesNotInheritAnEarlierAttemptsWireOrder() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor id 2
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // successor id 3

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      ); // U700 id 4 follows successor attempt 1
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Subscription refused"},"id":3}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );

      clock.advanceMillis(TIMINGS.subscriptionResendDelay() + 1);
      ws.checkCycle(0L); // successor attempt 2 is after U700
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      );
      ws.checkCycle(0L); // a live confirmation must not arm attempt 3

      final long successorSends = socket.sentText.stream()
          .filter(m -> m.contains("accountSubscribe") && m.contains("\"id\":3,"))
          .count();
      assertTrue(socket.aborted || successorSends == 2,
          "the post-cancellation retry grant must remain live or replace the connection; stale wire-order "
              + "evidence must not replay it: " + socket.sentText
      );
    }
  }

  /// U1 precedes the successor on the wire and therefore cannot cancel that later grant. If the
  /// user cancels the successor before U1's delayed acknowledgement, U2 is a distinct obligation:
  /// the per-id single-flight gate may defer it, but must not discard it while removing the queue
  /// entry. Otherwise U1 settles and the successor remains orphaned server-side forever.
  @Test
  void aPostdatingGrantKeepsItsCancellationBehindAnEarlierInFlightUnsubscribe() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U1 id 3
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor id 4 follows U1
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U2 is owed but gated behind unanswered U1

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":3}"""), true
      );
      ws.checkCycle(0L);
      final long cancellations = socket.sentText.stream()
          .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
          .count();
      assertTrue(socket.aborted || cancellations == 2,
          "U1 preceded the successor, so its acknowledgement cannot discharge the successor's U2: "
              + socket.sentText
      );
    }
  }

  /// A transient rejection re-queues an unknown-id cancellation on the retry cadence. The
  /// orphan may keep notifying while that window runs; those frames are not authority to erase
  /// `notBefore` and retry immediately, or a refusing peer can still drive the wire-speed loop
  /// that the paced queue exists to prevent.
  @Test
  void anUnknownNotificationCannotBypassItsCancellationRetryCadence() {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      final var unknown = """
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":999}}""";
      ws.onText(socket, CharBuffer.wrap(unknown), true); // U999 id 2
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":2}"""), true
      );

      ws.onText(socket, CharBuffer.wrap(unknown), true); // same pacing instant
      final long cancellations = socket.sentText.stream()
          .filter(m -> m.contains("accountUnsubscribe") && m.contains("[999]"))
          .count();
      assertTrue(socket.aborted || cancellations == 1,
          "continued notifications must not bypass the cancellation retry window: " + socket.sentText
      );
    }
  }

  /// A failed compensation remains owed, but retrying it mints a new frame later on the wire.
  /// Here S3 preceded the failed U4 and confirms before U4's asynchronous failure is observed;
  /// U5 therefore still cancels S3 even though S3 is no longer in the pending-send map from
  /// which `subscribesAhead` is reconstructed. A true U5 acknowledgement must replay that live
  /// registration (or replace the connection), not leave its locally mapped id dead server-side.
  @Test
  void anAsynchronouslyFailedCompensationRetainsTheGrantItWillCancel() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor id 2
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A), "the predecessor is tombstoned");
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.onPong(socket, ByteBuffer.wrap(new byte[0])); // successor id 3 precedes compensation U4

      socket.deferTexts = true;
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      ); // U4 is now pending
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      ); // S3 owns 700 before U4 fails
      socket.deferTexts = false;
      socket.deferredTexts.getFirst().completeExceptionally(new java.io.IOException("U4 never left"));

      ws.checkCycle(0L); // retry U5 follows S3 and therefore cancels it
      assertEquals(2, socket.sentText.stream()
              .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
              .count(),
          "the failed compensation remains owed: " + socket.sentText
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":5}"""), true
      );
      ws.checkCycle(0L);

      final long subscribes = socket.sentText.stream()
          .filter(m -> m.contains("accountSubscribe"))
          .count();
      assertTrue(socket.aborted || subscribes == 3,
          "U5 followed and cancelled S3, so its acknowledgement must replay S3: " + socket.sentText
      );
    }
  }

  /// Every outcome that releases the per-id cancellation gate must wake a later cancellation
  /// already queued behind it. The pre-interrupted cycle is a deterministic condition-memory
  /// oracle: a remembered signal skips the await and flushes U2; a missing signal enters the
  /// await, throws immediately, and proves that a real loop could park for its whole check delay.
  @Test
  void everyGateReleaseWakesTheQueuedLaterCancellation() {
    assertAll(
        () -> assertQueuedCancellationWakes("true acknowledgement", """
            {"jsonrpc":"2.0","result":true,"id":3}"""
        ),
        () -> assertQueuedCancellationWakes("false acknowledgement", """
            {"jsonrpc":"2.0","result":false,"id":3}"""
        ),
        () -> assertQueuedCancellationWakes("request-defect rejection", """
            {"jsonrpc":"2.0","error":{"code":-32602,"message":"Invalid subscription id."},"id":3}"""
        ),
        () -> assertQueuedCancellationWakes("transient rejection", """
            {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":3}"""
        ),
        () -> assertQueuedCancellationWakes("numeric malformed acknowledgement", """
            {"jsonrpc":"2.0","result":999,"id":3}"""
        ),
        SolanaJsonRpcWebsocketReconnectTests::assertFailedCancellationWakesItsRetry
    );
  }

  private static void assertQueuedCancellationWakes(final String outcome,
                                                    final String response) throws InterruptedException {
    final var clock = new TestClock();
    final var maximalCheck = new Timings(60_000L, 60_000L, Long.MAX_VALUE, 120_000L, 60_000L);
    try (final var ws = websocket(maximalCheck, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock, null, null
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U1 id 3
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor id 4 follows U1
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U2 stays queued behind U1; its enqueue signal is now consumed

      ws.onText(socket, CharBuffer.wrap(response), true);
      boolean woke;
      Thread.currentThread().interrupt();
      try {
        ws.checkCycle(Long.MAX_VALUE);
        woke = true;
      } catch (final InterruptedException _) {
        woke = false;
      } finally {
        // A signalled cycle deliberately never entered the interruptible await.
        Thread.interrupted();
      }

      assertTrue(socket.aborted || woke,
          outcome + " released the gate without waking its queued successor or replacing the connection"
      );
      if (!socket.aborted) {
        assertEquals(2, socket.sentText.stream()
                .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
                .count(),
            outcome + " must flush U2 as soon as it releases U1: " + socket.sentText
        );
      }
    }
  }

  private static void assertFailedCancellationWakesItsRetry() throws InterruptedException {
    final var clock = new TestClock();
    final var maximalCheck = new Timings(60_000L, 60_000L, Long.MAX_VALUE, 120_000L, 60_000L);
    try (final var ws = websocket(maximalCheck, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock, null, null
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      socket.deferTexts = true;
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U1 id 3 is pending; its enqueue signal is consumed
      socket.deferTexts = false;
      socket.deferredTexts.getFirst().completeExceptionally(new IOException("U1 never left"));

      boolean woke;
      Thread.currentThread().interrupt();
      try {
        ws.checkCycle(Long.MAX_VALUE);
        woke = true;
      } catch (final InterruptedException _) {
        woke = false;
      } finally {
        Thread.interrupted();
      }

      assertTrue(socket.aborted || woke,
          "send failure released the gate and requeued U1 without waking its retry or replacing the connection"
      );
      if (!socket.aborted) {
        assertEquals(2, socket.sentText.stream()
                .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
                .count(),
            "the failed cancellation must retry as soon as its failed send releases the gate: " + socket.sentText
        );
      }
    }
  }

  /// The maintenance flush checks the per-id gate before consuming U2. The direct path used by
  /// an unknown notification must preserve the same ordering: that peer frame is not authority
  /// to remove U2 while U1 is still unanswered, because U1 preceded the successor and cannot
  /// cancel the successor's postdating server subscription.
  @Test
  void anUnknownNotificationCannotConsumeACancellationQueuedBehindTheIdGate() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U1 id 3
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor id 4 follows U1
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      );
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // U2 is queued behind the gate

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"accountNotification","params":{"result":{"context":{"slot":3},"value":{"lamports":1,"data":["","base64"],"owner":"11111111111111111111111111111111","executable":false,"rentEpoch":0,"space":0}},"subscription":700}}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":3}"""), true
      );
      ws.checkCycle(0L);

      final long cancellations = socket.sentText.stream()
          .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
          .count();
      assertTrue(socket.aborted || cancellations == 2,
          "the unknown notification must not spend U2 against U1's occupied gate: " + socket.sentText
      );
    }
  }

  /// A tombstoned successor's late confirmation discovers U2 only after its server id is known.
  /// If U1 for the predecessor still owns the id gate, that discovery must queue U2 behind it:
  /// returning from the direct-send helper without recording the obligation loses the only frame
  /// that can cancel the successor, because U1 preceded S4 on the wire.
  @Test
  void aTombstonedPostdatingGrantQueuesItsCancellationBehindTheIdGate() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":2}"""), true
      );

      assertTrue(ws.accountUnsubscribe(ACCOUNT_A));
      ws.checkCycle(0L); // predecessor U1 id 3
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor S4 follows U1
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A), "the unanswered successor is tombstoned");
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":4}"""), true
      ); // discovers U2 while U1 owns the gate

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":3}"""), true
      );
      ws.checkCycle(0L);

      final long cancellations = socket.sentText.stream()
          .filter(m -> m.contains("accountUnsubscribe") && m.contains("[700]"))
          .count();
      assertTrue(socket.aborted || cancellations == 2,
          "U1 preceded S4, so the tombstone confirmation must preserve a later U2: " + socket.sentText
      );
    }
  }

  /// A transient U1 failure says the predecessor still exists server-side. A postdating live
  /// owner makes U1 obsolete only when it asked for the same subscription; if the two requests
  /// are non-equivalent, one id now names two streams and notifications cannot be attributed.
  /// This is the same connection-fatal ambiguity as a simultaneous non-equivalent collision.
  @Test
  void aFailedCancellationCannotTrustANonEquivalentSameIdSuccessor() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH,
        clock, null, (_, ex) -> errors.add(ex)
    )) {
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "predecessor", "\"p\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":2}"""), true
      );

      assertTrue(ws.unsubscribe("fooNotification", "predecessor"));
      ws.checkCycle(0L); // U1 id 3
      assertTrue(ws.subscribe("fooSubscribe", "fooUnsubscribe", "fooNotification",
          "successor", "\"q\"", JsonIterator::readLong, null, _ -> {
          }
      ));
      ws.checkCycle(0L); // non-equivalent S4 follows U1
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":55,"id":4}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Internal error"},"id":3}"""), true
      );

      assertTrue(socket.aborted,
          "failed U1 leaves the non-equivalent predecessor and successor sharing id 55"
      );
      assertEquals(1, errors.size());
      assertInstanceOf(IllegalStateException.class, errors.getFirst());
    }
  }

  /// A kill ordinal is evidence only against requests transmitted before it. Once the last such
  /// request resolves to a different id, an unrelated request transmitted after the kill cannot
  /// keep that evidence alive merely by remaining pending; continuous subscription churn must
  /// not turn the sweep's temporal bookkeeping into connection-lifetime retention.
  @Test
  void aKilledIdIsSweptWhenOnlyPostdatingRequestsRemainPending() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor request 2
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A), "the predecessor is tombstoned");
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // pre-kill successor request 3

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":800,"id":2}"""), true
      ); // compensation request 4 follows request 3
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      ); // records kill 800 against request 3

      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      ws.checkCycle(0L); // unrelated request 5 postdates the kill and remains pending
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":801,"id":3}"""), true
      ); // the sole pre-kill request resolves elsewhere
      ws.checkCycle(0L);

      assertEquals(2, ws.retainedOrdinalEntries(),
          "only the live request 3 and pending post-kill request 5 retain ordinals; kill 800 is obsolete"
      );
    }
  }

  /// A transient rejection completes one subscription ATTEMPT even though the durable
  /// registration stays pending for a later retry. If that attempt predated a recorded kill,
  /// it can no longer resolve to the killed id after its error answer; a disabled retry must
  /// not turn the obsolete kill into connection-lifetime retention merely because the
  /// registration itself remains pending.
  @Test
  void aRejectedPredatingAttemptCannotRetainAKill() throws InterruptedException {
    final var clock = new TestClock();
    final var noRetry = new Timings(60_000L, 60_000L, 60_000L, 120_000L, Long.MAX_VALUE);
    try (final var ws = websocket(noRetry, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor request 2
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A), "the predecessor is tombstoned");
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor request 3 predates the compensation

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":800,"id":2}"""), true
      ); // compensation request 4
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      ); // records kill 800 against request 3
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","error":{"code":-32603,"message":"Subscription refused. Node subscription limit reached"},"id":3}"""), true
      );
      ws.checkCycle(0L);

      assertEquals(0, ws.retainedOrdinalEntries(),
          "the answered attempt and the kill it can no longer satisfy must both be released"
      );
    }
  }

  /// A failed send is the same completed-attempt boundary: by the transport contract used by
  /// the retry path, the frame never left and cannot produce a grant. Its stale ordinal must
  /// therefore not make a later true cancellation record evidence against that unsent attempt,
  /// especially when the documented disabled retry leaves the registration pending forever.
  @Test
  void aFailedPredatingAttemptCannotRetainAKill() throws InterruptedException {
    final var clock = new TestClock();
    final var noRetry = new Timings(60_000L, 60_000L, 60_000L, 120_000L, Long.MAX_VALUE);
    try (final var ws = websocket(noRetry, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // predecessor request 2 reaches the wire
      assertTrue(ws.accountUnsubscribe(ACCOUNT_A), "the predecessor is tombstoned");
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));

      socket.failText = new java.io.IOException("successor request 3 never left");
      ws.checkCycle(0L);
      socket.failText = null;

      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":800,"id":2}"""), true
      ); // compensation request 4
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":4}"""), true
      );
      ws.checkCycle(0L);

      assertEquals(0, ws.retainedOrdinalEntries(),
          "the unsent attempt cannot justify either its ordinal or a kill against id 800"
      );
    }
  }


  /// Same-id adjudication bookkeeping — attempt ordinals and recorded kills — dies with its
  /// registrations and adjudications, not with the connection: a long-lived signature client
  /// otherwise retained one ordinal per completed operation, and a kill whose "ahead" request
  /// drew a different id was retained until reconnect.
  @Test
  void adjudicationBookkeepingDiesWithItsRegistrations() throws InterruptedException {
    final var clock = new TestClock();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null, null)) {
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      // a completed signature releases its ordinal with its registration
      final var sig = "2EBVM6cB8vAAD93Ktr6Vd8p67XPbQzCJX47MpReuiCXJAtcjaxpvWpcg9Ege1Nr5Tk3a2GFrByT7WPBjdsTycY9b";
      assertTrue(ws.signatureSubscribe(sig, _ -> {
          }
      ));
      ws.checkCycle(0L); // request id 2
      assertEquals(1, ws.retainedOrdinalEntries());
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":900,"id":2}"""), true
      );
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","method":"signatureNotification","params":{"result":{"context":{"slot":3},"value":{"err":null}},"subscription":900}}"""), true
      );
      assertEquals(0, ws.retainedOrdinalEntries(), "the terminal signature releases its ordinal");

      // a recalled queued send releases its ordinal with its tombstone
      socket.deferTexts = true;
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      ws.checkCycle(0L); // id 3 dispatched, held open by the fixture
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      ws.checkCycle(0L); // id 4 queued behind the open send
      assertTrue(ws.accountUnsubscribe(ACCOUNT_B));
      socket.deferredTexts.getFirst().complete(socket);
      socket.deferTexts = false;
      assertEquals(1, ws.retainedOrdinalEntries(), "the recall releases its ordinal; the pending subscribe keeps its");
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":700,"id":3}"""), true
      ); // A live at 700: its ordinal is retained while mapped

      // a kill whose ahead request resolves to a DIFFERENT id is swept once nothing pends
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      ws.checkCycle(0L); // id 5 transmitted
      assertTrue(ws.accountUnsubscribe(ACCOUNT_B), "the unanswered request is tombstoned");
      assertTrue(ws.accountSubscribe(ACCOUNT_B, _ -> {
          }
      ));
      ws.checkCycle(0L); // successor id 6 transmitted
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":800,"id":5}"""), true
      ); // tombstone converts: compensation id 7 follows id 6
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":true,"id":7}"""), true
      ); // kill recorded: id 6 was ahead and pends
      assertEquals(3, ws.retainedOrdinalEntries(), "A's and the successor's ordinals plus the recorded kill");
      ws.onText(socket, CharBuffer.wrap("""
          {"jsonrpc":"2.0","result":801,"id":6}"""), true
      ); // the ahead request resolves to a DIFFERENT id
      ws.checkCycle(0L); // the sweep runs with nothing pending
      assertEquals(2, ws.retainedOrdinalEntries(), "only the two live ordinals remain: the kill is swept");
    }
  }

  /// The deadline is a strictly-greater-than bound, and the difference in the message is the
  /// age of the request. Both are one character wide and both matter: an age EQUAL to the
  /// deadline has not exceeded it, and a message that reports the wrong number sends whoever
  /// reads it hunting the wrong request.
  @Test
  void theEscalationDeadlineIsExclusiveAndReportsTheTrueAge() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, ex) -> errors.add(ex)
    )) {
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket); // transmission stamps the answer clock

      clock.advanceMillis(TIMINGS.subscriptionResendDelay()
          * SolanaJsonRpcWebsocket.UNANSWERED_ESCALATION_FACTOR); // exactly the deadline
      ws.checkCycle(0L);
      assertTrue(errors.isEmpty(), "an age equal to the deadline has not exceeded it");
      assertFalse(socket.aborted);

      clock.advanceMillis(1);
      ws.checkCycle(0L);
      assertEquals(1, errors.size(), "one millisecond past the deadline escalates");
    }
  }

  /// The reported age is `now - stamp`. A stamp near zero hides the difference between that
  /// and `now + stamp`, so the connection is opened after the clock has already moved: only
  /// then does the arithmetic have a wrong answer to give.
  @Test
  void theEscalationMessageReportsTheAgeNotTheSum() throws InterruptedException {
    final var clock = new TestClock();
    final var errors = new java.util.ArrayList<Throwable>();
    try (final var ws = websocket(TIMINGS, SolanaRpcWebsocketBuilder.DEFAULT_MAX_MESSAGE_LENGTH, clock, null,
        (_, ex) -> errors.add(ex)
    )) {
      clock.advanceMillis(5_000); // the transmission stamp is now far from zero
      assertTrue(ws.accountSubscribe(ACCOUNT_A, _ -> {
          }
      ));
      final var socket = new RecordingWebSocket();
      ws.onOpen(socket);

      final long overdue = TIMINGS.subscriptionResendDelay()
          * SolanaJsonRpcWebsocket.UNANSWERED_ESCALATION_FACTOR + 1;
      clock.advanceMillis(overdue);
      ws.checkCycle(0L);

      assertEquals(1, errors.size());
      assertTrue(errors.getFirst().getMessage().contains(overdue + "ms"),
          () -> "the message must report the request's age: " + errors.getFirst().getMessage()
      );
    }
  }
}
