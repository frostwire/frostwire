/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.bittorrent.DefaultTrackers;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.search.relay.event.IceBridgeEvent;
import com.frostwire.search.relay.event.IceBridgeEvents;
import com.frostwire.search.relay.icebridge.IceBridgeTopology;
import com.frostwire.search.relay.icebridge.MeshProtocolId;
import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.Signature;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Search performer that merges local {@link LocalIndex} results with results returned from
 * authenticated peers via a {@link DistributedSearchTransport}.
 *
 * <p>Unlike the previous direct-TCP implementation, this performer sends signed requests through an
 * asynchronous transport (IceBridge) and collects responses via a temporary listener registered for
 * the duration of the search. The transport's internal poller thread delivers inbound payloads to
 * all registered listeners; the performer filters by nonce and verifies every response against the
 * expected responder's Ed25519 public key.
 *
 * <p>Fail-closed: unreachable peers, invalid signatures, stale responses, wrong nonces, and
 * rate-limited peers simply contribute no results. The listener gets an {@code onResults} callback
 * for the local results and one for each answer that adds a torrent, as they come; none when
 * nothing was found.
 *
 * <p>Source label for all results: {@link #SOURCE_NAME}.
 */
public final class DistributedSearchPerformer implements ISearchPerformer {

  /**
   * Source label ({@code "Distributed"}) put on every result this performer produces, local and
   * remote alike.
   */
  public static final String SOURCE_NAME = "Distributed";

  private static final Logger LOG = Logger.getLogger(DistributedSearchPerformer.class);

  /** M — default search peer fanout from {@link IceBridgeTopology}. */
  private static final int DEFAULT_MAX_PEERS = IceBridgeTopology.DEFAULT_SEARCH_PEER_FANOUT;

  /** Live fanout, clamped to the constructor's hard cap of 64. */
  private static int livePeerBudget() {
    int budget = IceBridgeTopology.get().searchPeerFanout();
    if (budget <= 0 || budget > 64) {
      return DEFAULT_MAX_PEERS;
    }
    return budget;
  }

  private static final int DEFAULT_LOCAL_LIMIT = 50;
  private static final int DEFAULT_PEER_LIMIT = 25;
  private static final int DEFAULT_PEER_TIMEOUT_SEC = 10;
  private static final int MAX_HOLDERS = 32;
  private static final int MAX_SEARCH_BYTES = 2 * 1024 * 1024;
  private static final ThreadPoolExecutor SENDERS =
      new ThreadPoolExecutor(
          4,
          4,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(128),
          r -> {
            Thread thread = new Thread(r, "distributed-search-send");
            thread.setDaemon(true);
            return thread;
          });

  private final long token;
  private final String keywords;
  private final LocalIndex localIndex;
  private final PeerDirectory peerDirectory;
  private final IdentityKeys identity;
  private final DistributedSearchTransport transport;
  private final int maxPeers;
  private final int localLimit;
  private final int peerLimit;
  private final int peerTimeoutSec;

  /**
   * Dynamic querying parameters, or {@code null} for the legacy single-shot search (full fanout x
   * full TTL in one round).
   */
  private final DynamicQueryConfig dynamicQuery;

  private volatile boolean stopped;
  private volatile SearchListener listener;
  private volatile Answers activeAnswers;
  private volatile long deadlineNanos;
  private final AtomicInteger peersContacted = new AtomicInteger();
  private final List<DistributedSearchTransport.SendOperation> activeSends =
      new CopyOnWriteArrayList<>();

  /**
   * Creates a legacy single-shot performer with the default limits: the live search peer fanout
   * from the topology (see {@link IceBridgeTopology#searchPeerFanout()}), 50 local rows, 25 rows
   * per peer and a 10 second wait for peers.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param localIndex local catalog searched alongside the peers; must not be null
   * @param peerDirectory directory the target peers are picked from; must not be null
   * @param identity local identity that signs the requests; must not be null
   * @param transport mesh transport used to reach the peers; must not be null
   * @throws IllegalArgumentException if a required argument is null or the token is negative
   */
  public DistributedSearchPerformer(
      long token,
      String keywords,
      LocalIndex localIndex,
      PeerDirectory peerDirectory,
      IdentityKeys identity,
      DistributedSearchTransport transport) {
    this(
        token,
        keywords,
        localIndex,
        peerDirectory,
        identity,
        transport,
        livePeerBudget(),
        DEFAULT_LOCAL_LIMIT,
        DEFAULT_PEER_LIMIT,
        DEFAULT_PEER_TIMEOUT_SEC);
  }

  /**
   * Creates a legacy single-shot performer with explicit limits.
   *
   * @param token search token echoed to the listener; must be non-negative
   * @param keywords query text; must not be null
   * @param localIndex local catalog searched alongside the peers; must not be null
   * @param peerDirectory directory the target peers are picked from; must not be null
   * @param identity local identity that signs the requests; must not be null
   * @param transport mesh transport used to reach the peers; must not be null
   * @param maxPeers maximum number of peers to query, 1 to 64
   * @param localLimit maximum rows taken from the local index; must be positive
   * @param peerLimit maximum rows requested from each peer, 1 to {@link
   *     RemoteSearchRequest#MAX_LIMIT}
   * @param peerTimeoutSec seconds to wait for peer responses; must be positive
   * @throws IllegalArgumentException if an argument is null or out of range
   */
  public DistributedSearchPerformer(
      long token,
      String keywords,
      LocalIndex localIndex,
      PeerDirectory peerDirectory,
      IdentityKeys identity,
      DistributedSearchTransport transport,
      int maxPeers,
      int localLimit,
      int peerLimit,
      int peerTimeoutSec) {
    this(
        token,
        keywords,
        localIndex,
        peerDirectory,
        identity,
        transport,
        maxPeers,
        localLimit,
        peerLimit,
        peerTimeoutSec,
        null);
  }

  /**
   * Dynamic querying overload: phased originator search that starts narrow/shallow and expands only
   * while results are thin. A {@code null} config keeps the legacy single-shot behavior.
   */
  public DistributedSearchPerformer(
      long token,
      String keywords,
      LocalIndex localIndex,
      PeerDirectory peerDirectory,
      IdentityKeys identity,
      DistributedSearchTransport transport,
      DynamicQueryConfig dynamicQuery) {
    this(
        token,
        keywords,
        localIndex,
        peerDirectory,
        identity,
        transport,
        livePeerBudget(),
        DEFAULT_LOCAL_LIMIT,
        DEFAULT_PEER_LIMIT,
        DEFAULT_PEER_TIMEOUT_SEC,
        dynamicQuery);
  }

  /**
   * Dynamic querying overload with full limits. A {@code null} config keeps the legacy single-shot
   * behavior.
   */
  public DistributedSearchPerformer(
      long token,
      String keywords,
      LocalIndex localIndex,
      PeerDirectory peerDirectory,
      IdentityKeys identity,
      DistributedSearchTransport transport,
      int maxPeers,
      int localLimit,
      int peerLimit,
      int peerTimeoutSec,
      DynamicQueryConfig dynamicQuery) {
    if (token < 0) {
      throw new IllegalArgumentException("token must be >= 0");
    }
    if (keywords == null) {
      throw new IllegalArgumentException("keywords is null");
    }
    if (localIndex == null) {
      throw new IllegalArgumentException("localIndex is null");
    }
    if (peerDirectory == null) {
      throw new IllegalArgumentException("peerDirectory is null");
    }
    if (identity == null) {
      throw new IllegalArgumentException("identity is null");
    }
    if (transport == null) {
      throw new IllegalArgumentException("transport is null");
    }
    if (maxPeers <= 0 || maxPeers > 64) {
      throw new IllegalArgumentException("maxPeers must be in (0, 64]");
    }
    if (localLimit <= 0) {
      throw new IllegalArgumentException("localLimit must be > 0");
    }
    if (peerLimit <= 0 || peerLimit > RemoteSearchRequest.MAX_LIMIT) {
      throw new IllegalArgumentException(
          "peerLimit must be in (0, " + RemoteSearchRequest.MAX_LIMIT + "]");
    }
    if (peerTimeoutSec <= 0) {
      throw new IllegalArgumentException("peerTimeoutSec must be > 0");
    }
    this.token = token;
    this.keywords = keywords;
    this.localIndex = localIndex;
    this.peerDirectory = peerDirectory;
    this.identity = identity;
    this.transport = transport;
    this.maxPeers = maxPeers;
    this.localLimit = localLimit;
    this.peerLimit = peerLimit;
    this.peerTimeoutSec = peerTimeoutSec;
    this.dynamicQuery = dynamicQuery;
  }

  /**
   * Returns the dynamic querying configuration this performer expands its search with.
   *
   * @return the dynamic querying config, or {@code null} when this performer uses the legacy
   *     single-shot search.
   */
  public DynamicQueryConfig dynamicQueryConfig() {
    return dynamicQuery;
  }

  @Override
  public long getToken() {
    return token;
  }

  /** Returns the query text this performer was created with. */
  public String getKeywords() {
    return keywords;
  }

  /**
   * Returns how many peers a request was sent to so far; grows while the search runs and stays at
   * its final value afterwards.
   */
  public int getPeersContacted() {
    return peersContacted.get();
  }

  @Override
  public void perform() {
    SearchListener l = listener;
    if (stopped || l == null) {
      return;
    }
    try {
      deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(peerTimeoutSec);
      Delivery delivery = new Delivery(l);
      delivery.deliver(queryLocal());

      List<PeerDirectory.PeerInfo> peers = selectPeers();
      IceBridgeEvents.search("", "query \"" + keywords + "\" peers=" + peers.size());
      if (!peers.isEmpty()) {
        if (dynamicQuery != null) {
          queryPeersPhased(peers, delivery);
        } else {
          queryPeers(peers, delivery);
        }
      }
    } catch (Throwable t) {
      LOG.warn("DistributedSearchPerformer failed for token " + token, t);
      if (listener != null && !stopped) {
        listener.onError(token, new SearchError(-1, t.getMessage()));
      }
    }
  }

  @Override
  public void crawl(com.frostwire.search.CrawlableSearchResult sr) {
    // Distributed results are complete; nothing to crawl.
  }

  @Override
  public void stop() {
    stopped = true;
    for (DistributedSearchTransport.SendOperation send : activeSends) {
      send.cancel();
    }
    Answers answers = activeAnswers;
    if (answers != null) {
      answers.close();
    }
    try {
      if (listener != null) {
        listener.onStopped(token);
      }
    } catch (Throwable t) {
      LOG.warn("Error stopping distributed search: " + t.getMessage());
    }
  }

  @Override
  public boolean isStopped() {
    return stopped;
  }

  @Override
  public SearchListener getListener() {
    return listener;
  }

  @Override
  public void setListener(SearchListener listener) {
    this.listener = listener;
  }

  @Override
  public boolean isDDOSProtectionActive() {
    return false;
  }

  @Override
  public boolean isCrawler() {
    return false;
  }

  /**
   * Query the local index and wrap each row as a {@link CompositeFileSearchResult} tagged with
   * {@link #SOURCE_NAME}.
   */
  private List<FileSearchResult> queryLocal() {
    List<LocalSharedTorrent> rows = localIndex.search(keywords, localLimit);
    List<FileSearchResult> out = new ArrayList<>(rows.size());
    for (LocalSharedTorrent t : rows) {
      out.add(LocalSharedTorrentSearchPerformer.toResult(t, SOURCE_NAME));
    }
    return out;
  }

  /**
   * Rank queryable peers once: prefer SEARCH-capable peers, then keyspace XOR order, capped to
   * {@code maxPeers} first-hop contacts (the total budget shared by every dynamic query phase).
   */
  private List<PeerDirectory.PeerInfo> selectPeers() {
    // Prefer peers that advertise SEARCH/INDEX, then rank by keyspace
    // XOR distance so eventual responsibility routing has a foundation.
    // A leaf addresses its ultrapeer uplinks (RELAY). An ultrapeer, or a
    // process that has not declared a role, still prefers SEARCH-capable peers.
    long preferred =
        IceBridgeTopology.get().leafUplinkMode() ? NodeCapabilities.RELAY : NodeCapabilities.SEARCH;
    List<PeerDirectory.PeerInfo> peers = peerDirectory.topByTrustVerified(maxPeers * 3, preferred);
    if (peers.isEmpty()) {
      peers = peerDirectory.topByTrustVerified(maxPeers);
    }
    // Pure forwarders do not advertise SEARCH, but can reach holders beyond
    // the originator's directory. Keep an uplink in the first-hop budget even
    // when plenty of searchable peers are already known.
    List<PeerDirectory.PeerInfo> relays =
        preferred == NodeCapabilities.RELAY
            ? List.of()
            : peerDirectory.topByTrustVerified(maxPeers * 3, NodeCapabilities.RELAY);
    for (PeerDirectory.PeerInfo relay : relays) {
      boolean present = peers.stream().anyMatch(p -> Arrays.equals(p.peerPub(), relay.peerPub()));
      if (!present) {
        peers.add(relay);
      }
    }
    peers = KeyspaceRouter.rankByKeyspace(keywords, peers);
    // Content-aware: peers whose announced index digest may hold the query come first,
    // the keyspace-ranked remainder follows for coverage.
    peers = peerDirectory.rankByHoldership(keywords, peers);
    if (peers.size() > maxPeers) {
      peers = new ArrayList<>(peers.subList(0, maxPeers));
      if (!relays.isEmpty()
          && peers.stream()
              .noneMatch(p -> NodeCapabilities.has(p.capabilities(), NodeCapabilities.RELAY))) {
        peers.set(maxPeers - 1, relays.get(0));
      }
    }
    return peers;
  }

  /**
   * Tell the transport where a selected peer lives before sending. Right after startup a peer can
   * be verified in the directory before the registry sync has routed it into the mesh daemon;
   * without this the search is dropped as target-unknown.
   */
  private void ensureRoute(PeerDirectory.PeerInfo peer) {
    try {
      transport.ensureRoute(peer.peerPub(), peer.hostname(), peer.rudpPort(), peer.capabilities());
    } catch (Throwable t) {
      LOG.debug("ensureRoute failed for " + peer.hostname() + " token=" + token, t);
    }
  }

  /**
   * Gnutella-style dynamic querying over a pre-ranked peer list.
   *
   * <p>Phase 1 probes a small subset with TTL=1 and a short timeout; later phases contact disjoint
   * follow-up slices with larger TTLs only while the deduped hit count is below the target. The
   * final phase covers every remaining peer with the full topology TTL, so worst-case coverage
   * equals the legacy single-shot search.
   *
   * @param ranked pre-ranked peers, already capped to {@code maxPeers}
   * @param delivery what the search found so far, starting with the local results
   */
  private void queryPeersPhased(List<PeerDirectory.PeerInfo> ranked, Delivery delivery) {
    int searchTtl = IceBridgeTopology.get().searchTtl();
    int phases = Math.min(dynamicQuery.maxPhases(), DynamicQueryConfig.MAX_PHASES);
    int offset = 0;
    for (int phase = 0; phase < phases && !stopped && System.nanoTime() < deadlineNanos; phase++) {
      if (delivery.count() >= dynamicQuery.desiredResults()) {
        break;
      }
      int cap = dynamicQuery.cumulativePeerCap(phase, maxPeers);
      int end = Math.min(cap, ranked.size());
      if (end <= offset) {
        break;
      }
      int ttl =
          IceBridgeTopology.get().clampRemainingTtl(0, dynamicQuery.phaseTtl(phase, searchTtl));
      int timeoutSec = dynamicQuery.phaseTimeoutSec(phase, peerTimeoutSec);
      List<PeerDirectory.PeerInfo> slice = ranked.subList(offset, end);
      offset = end;
      LOG.info(
          "DistributedSearchPerformer: dynamic query phase "
              + (phase + 1)
              + "/"
              + phases
              + " peers="
              + slice.size()
              + " ttl="
              + ttl);
      queryPeers(slice, ttl, timeoutSec, delivery);
    }
  }

  /**
   * Send signed requests to all peers in parallel, then deliver the answer of each holder as soon
   * as all of it arrived on the transport, within the timeout window.
   *
   * <p>A temporary {@link DistributedSearchTransport.PayloadListener} is registered for the
   * duration of the search. It decodes each inbound payload as a {@link RemoteSearchResponse},
   * matches the nonce to a pending request, verifies the signature against the expected peer's
   * public key, and collects verified rows.
   */
  private void queryPeers(List<PeerDirectory.PeerInfo> peers, Delivery delivery) {
    int searchTtl =
        IceBridgeTopology.get().clampRemainingTtl(0, IceBridgeTopology.get().searchTtl());
    queryPeers(peers, searchTtl, peerTimeoutSec, delivery);
  }

  /**
   * Phased/single-shot worker: same fan-out as {@link #queryPeers(List, Delivery)} but with an
   * explicit hop TTL and wait budget per dynamic query phase.
   */
  private void queryPeers(
      List<PeerDirectory.PeerInfo> peers, int ttl, int timeoutSec, Delivery delivery) {
    long phaseDeadline =
        Math.min(deadlineNanos, System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec));
    Map<String, PendingRequest> pending = new ConcurrentHashMap<>();
    Object lock = new Object();
    int[] totals = new int[3]; // holder count, retained bytes, answered rows
    int rowBudget = Math.min(1000, maxPeers * peerLimit);
    Answers answers = new Answers(peers.size(), rowBudget);
    activeAnswers = answers;
    List<Future<?>> sends = new ArrayList<>();
    boolean[] accepting = {true};

    DistributedSearchTransport.PayloadListener responseListener =
        new DistributedSearchTransport.PayloadListener() {
          @Override
          public void onPayload(byte[] sourcePub, byte[] payload, long receivedMs, int protocolId) {
            if (MeshProtocolId.effective(protocolId) != MeshProtocolId.SEARCH) {
              return;
            }
            onPayload(sourcePub, payload, receivedMs);
          }

          @Override
          public void onPayload(byte[] sourcePub, byte[] payload, long receivedMs) {
            if (stopped
                || System.nanoTime() >= phaseDeadline
                || payload == null
                || payload.length > RemoteSearchResponse.MAX_STREAM_BYTES) {
              return;
            }
            RemoteSearchResponse response = SearchPayloadCodec.decodeResponse(payload);
            if (response == null) {
              return;
            }
            String nonceKey = Hex.encode(response.nonce());
            PendingRequest req = pending.get(nonceKey);
            if (req == null) {
              return; // not our response / already completed
            }
            byte[] holderPub = req.peer.peerPub();
            long now = System.currentTimeMillis() / 1000L;
            if (response.timestamp() < now - RemoteSearchRequest.MAX_TIMESTAMP_SKEW_SEC
                || response.timestamp() > now + RemoteSearchRequest.MAX_TIMESTAMP_SKEW_SEC) {
              return;
            }
            boolean verified = SearchResponseVerifier.verify(response, req.request, holderPub);
            if (!verified) {
              holderPub = holderPubFromRows(response);
              verified =
                  holderPub != null
                      && SearchResponseVerifier.verify(response, req.request, holderPub);
            }
            if (!verified) {
              LOG.warn(
                  "DistributedSearchPerformer: response verify failed from "
                      + req.peer.hostname()
                      + " rows="
                      + response.rows().size()
                      + " final="
                      + response.isFinalChunk());
              IceBridgeEvents.warn(
                  IceBridgeEvent.Category.SEARCH,
                  "",
                  "response verify failed from "
                      + req.peer.hostname()
                      + " rows="
                      + response.rows().size());
              // Bad frame: drop but keep waiting — do NOT complete on a
              // failed final (poison empty finals were a separate bug on
              // pure forwarders; keep latch open for the real answer).
              return;
            }
            // A verified response is proof the holder is reachable, and that it announced the
            // torrents it lists as its own: endorsements of it count for those (#1416).
            peerDirectory.markContact(holderPub);
            for (RemoteSearchResponse.Row row : response.rows()) {
              if (Arrays.equals(row.publisherEd25519Pub, holderPub)) {
                peerDirectory.recordAnnouncement(holderPub, row.infoHash);
              }
            }
            IceBridgeEvents.search(
                Hex.encode(holderPub),
                "verified result rows="
                    + response.rows().size()
                    + " final="
                    + response.isFinalChunk());
            synchronized (lock) {
              if (!accepting[0] || stopped || System.nanoTime() >= phaseDeadline) {
                return;
              }
              String holder = Hex.encode(holderPub);
              RemoteSearchResponse.Collector collector = req.holders.get(holder);
              if (collector == null) {
                if (totals[0] >= MAX_HOLDERS || totals[1] >= MAX_SEARCH_BYTES) {
                  return;
                }
                collector =
                    new RemoteSearchResponse.Collector(
                        peerLimit,
                        Math.min(
                            RemoteSearchResponse.MAX_STREAM_BYTES, MAX_SEARCH_BYTES - totals[1]));
                req.holders.put(holder, collector);
                totals[0]++;
              }
              if (payload.length > MAX_SEARCH_BYTES - totals[1]) {
                return;
              }
              int oldBytes = collector.byteCount();
              int oldRows = collector.rowCount();
              boolean wasComplete = collector.isComplete();
              collector.add(response, payload.length);
              totals[1] += collector.byteCount() - oldBytes;
              if (!wasComplete && collector.isComplete()) {
                totals[2] += collector.rowCount();
                answers.add(collector);
              } else if (wasComplete && !collector.isComplete()) {
                totals[2] -= oldRows;
              }
              // TTL=1 has no downstream branch. A forwarded request has
              // no branch-completion signal, so one holder cannot close it.
              if (ttl <= 1
                  && Arrays.equals(holderPub, req.peer.peerPub())
                  && collector.isComplete()) {
                req.complete(answers);
              }
              if (totals[2] >= rowBudget) {
                answers.close();
              }
            }
          }
        };

    transport.addListener(responseListener);
    try {
      for (PeerDirectory.PeerInfo peer : peers) {
        if (stopped || System.nanoTime() >= phaseDeadline) {
          answers.requestEnded();
          continue;
        }
        try {
          RemoteSearchRequest request = buildSignedRequest(keywords, peerLimit, ttl);
          byte[] payload = SearchPayloadCodec.encodeRequest(request);
          String nonce = Hex.encode(request.nonce());
          PendingRequest pendingRequest = new PendingRequest(peer, request);
          pending.put(nonce, pendingRequest);
          DistributedSearchTransport.SendOperation operation =
              transport.createSend(
                  peer.peerPub(),
                  com.frostwire.search.relay.icebridge.MeshProtocolId.SEARCH,
                  payload,
                  phaseDeadline);
          activeSends.add(operation);
          if (stopped) {
            operation.cancel();
            pendingRequest.complete(answers);
            continue;
          }
          peersContacted.incrementAndGet();
          sends.add(
              SENDERS.submit(
                  () -> {
                    try {
                      ensureRoute(peer);
                      if (!operation.execute()) {
                        pending.remove(nonce);
                        pendingRequest.complete(answers);
                        peerDirectory.markFailure(peer.peerPub());
                      }
                    } catch (Exception e) {
                      pending.remove(nonce);
                      pendingRequest.complete(answers);
                      peerDirectory.markFailure(peer.peerPub());
                    } finally {
                      operation.cancel();
                      activeSends.remove(operation);
                    }
                  }));
        } catch (Throwable t) {
          LOG.debug(
              "Failed to send search request to peer "
                  + peer.hostname()
                  + ":"
                  + peer.utpPort()
                  + " token="
                  + token,
              t);
          answers.requestEnded();
        }
      }
      deliver(answers, phaseDeadline, delivery);
    } finally {
      synchronized (lock) {
        accepting[0] = false;
      }
      answers.close();
      transport.removeListener(responseListener);
      for (DistributedSearchTransport.SendOperation send : activeSends) {
        send.cancel();
      }
      activeSends.clear();
      for (Future<?> send : sends) {
        send.cancel(true);
      }
      SENDERS.purge();
      activeAnswers = null;
      pending.clear();
    }
    // An answer can be accepted in the last moment, after the loop above looked for the last time.
    deliver(answers, phaseDeadline, delivery);
  }

  private void deliver(Answers answers, long deadline, Delivery delivery) {
    try {
      RemoteSearchResponse.Collector answer;
      while ((answer = answers.next(deadline)) != null) {
        List<FileSearchResult> rows = new ArrayList<>();
        answer.responses().forEach(response -> rows.addAll(toResults(response)));
        int fitting = Math.min(answers.room, rows.size());
        answers.room -= fitting;
        delivery.deliver(rows.subList(0, fitting));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private RemoteSearchRequest buildSignedRequest(String keywords, int limit)
      throws GeneralSecurityException {
    int searchTtl =
        IceBridgeTopology.get().clampRemainingTtl(0, IceBridgeTopology.get().searchTtl());
    return buildSignedRequest(keywords, limit, searchTtl);
  }

  private RemoteSearchRequest buildSignedRequest(String keywords, int limit, int ttl)
      throws GeneralSecurityException {
    byte[] nonce = new byte[32];
    SecureRandom.getInstanceStrong().nextBytes(nonce);
    long timestamp = System.currentTimeMillis() / 1000L;
    byte[] ownPub = identity.ed25519PubRaw();
    // Sign the immutable v3 query envelope including the maximum hop budget.
    // Soft-max clamp at origin (LimeWire SOFT_MAX).
    int searchTtl =
        Math.min(
            RemoteSearchRequest.MAX_PATH_LENGTH - 1,
            IceBridgeTopology.get().clampRemainingTtl(0, ttl));
    RemoteSearchRequest unsigned =
        RemoteSearchRequest.builder()
            .keywords(keywords)
            .limit(limit)
            .nonce(nonce)
            .ttl(searchTtl)
            .maxTtl(searchTtl + 1)
            .requesterPub(ownPub)
            .path(new byte[][] {ownPub})
            .timestamp(timestamp)
            .signature(new byte[64])
            .build();
    Signature signer = IdentityKeys.softwareSignature("Ed25519");
    signer.initSign(identity.ed25519().getPrivate());
    signer.update(unsigned.queryCanonicalBytes());
    byte[] sig = signer.sign();
    return RemoteSearchRequest.builder()
        .keywords(keywords)
        .limit(limit)
        .nonce(nonce)
        .ttl(searchTtl)
        .maxTtl(searchTtl + 1)
        .requesterPub(ownPub)
        .path(new byte[][] {ownPub})
        .timestamp(timestamp)
        .signature(sig)
        .build();
  }

  /**
   * When a response is dual-envelope-forwarded, it is signed by the index holder (not the first hop
   * we dialed). All rows share that holder's {@code publisherEd25519Pub}; use it as the
   * verification key.
   */
  private static byte[] holderPubFromRows(RemoteSearchResponse response) {
    if (response == null || response.rows().isEmpty()) {
      return null;
    }
    byte[] pub = response.rows().get(0).publisherEd25519Pub;
    if (pub == null || pub.length != 32) {
      return null;
    }
    for (RemoteSearchResponse.Row row : response.rows()) {
      if (row.publisherEd25519Pub == null
          || !java.util.Arrays.equals(pub, row.publisherEd25519Pub)) {
        return null;
      }
    }
    return pub;
  }

  private static List<FileSearchResult> toResults(RemoteSearchResponse response) {
    List<FileSearchResult> out = new ArrayList<>(response.rows().size());
    for (RemoteSearchResponse.Row row : response.rows()) {
      try {
        FileSearchResult result = toResult(row);
        if (result != null) {
          out.add(result);
        }
      } catch (Throwable t) {
        LOG.debug("Skipping malformed search result row", t);
      }
    }
    return out;
  }

  private static CompositeFileSearchResult toResult(RemoteSearchResponse.Row row) {
    if (row.name.isEmpty()) {
      return null;
    }
    if (row.infoHash == null || row.infoHash.length != 20) {
      return null;
    }
    String name = row.name;
    String infoHashHex = Hex.encode(row.infoHash);
    String magnet =
        UrlUtils.buildMagnetUrl(
            infoHashHex, name, DefaultTrackers.MAGNET_URL_PARAMETERS, row.seederEndpoints);
    if (row.publisherEd25519Pub != null && row.publisherEd25519Pub.length == 32) {
      // x.hp = holder pub: mesh return address for TORRENT_FETCH metadata
      // when the seeder's x.pe endpoints are unreachable (cellular/NAT).
      magnet +=
          "&x.hp="
              + java.util.Base64.getUrlEncoder()
                  .withoutPadding()
                  .encodeToString(row.publisherEd25519Pub);
    }
    if (row.publicCatalog) {
      // x.hc = the holder shares its catalog: the "crawl peer" action is offered.
      magnet += "&x.hc=1";
    }
    // Validate matchedFile: reject null, empty, or pathologically long values.
    String matchedFile = row.matchedFile;
    if (matchedFile != null) {
      if (matchedFile.isEmpty() || matchedFile.length() > 4096) {
        matchedFile = null;
      }
    }
    String filename = matchedFile != null ? matchedFile : name + ".torrent";
    return CompositeFileSearchResult.builder()
        .displayName(name)
        .filename(filename)
        .size(row.sizeBytes)
        .detailsUrl(magnet)
        .source(SOURCE_NAME)
        .creationTime(System.currentTimeMillis())
        .preliminary(false)
        .torrent(magnet, infoHashHex, 0, magnet)
        .distributedSourcePeerPub(row.publisherEd25519Pub)
        .build();
  }

  /** Tells the listener about each torrent once, as soon as it is found. The first one wins. */
  private final class Delivery {
    private final SearchListener listener;
    private final Set<String> delivered = new HashSet<>();

    Delivery(SearchListener listener) {
      this.listener = listener;
    }

    void deliver(List<FileSearchResult> found) {
      List<SearchResult> news = new ArrayList<>();
      for (FileSearchResult result : found) {
        if (result instanceof CompositeFileSearchResult
            && ((CompositeFileSearchResult) result)
                .getTorrentHash()
                .filter(delivered::add)
                .isPresent()) {
          news.add(result);
        }
      }
      if (!news.isEmpty() && !stopped) {
        listener.onResults(token, news);
      }
    }

    /** How many different torrents were found so far. */
    int count() {
      return delivered.size();
    }
  }

  /** Carries complete answers from the transport's threads to the thread of the search. */
  private static final class Answers {
    private final Queue<RemoteSearchResponse.Collector> ready = new ArrayDeque<>();
    private int openRequests;

    /** How many more rows the search takes; only its own thread uses this. */
    private int room;

    Answers(int requests, int rowBudget) {
      this.openRequests = requests;
      this.room = rowBudget;
    }

    synchronized void add(RemoteSearchResponse.Collector answer) {
      ready.add(answer);
      notifyAll();
    }

    synchronized void requestEnded() {
      openRequests--;
      notifyAll();
    }

    /** Nothing more is awaited; what arrived already can still be taken. */
    synchronized void close() {
      openRequests = 0;
      notifyAll();
    }

    /** Waits for the next answer; null when every request ended or the deadline passed. */
    synchronized RemoteSearchResponse.Collector next(long deadlineNanos)
        throws InterruptedException {
      long left = deadlineNanos - System.nanoTime();
      while (ready.isEmpty() && openRequests > 0 && left > 0) {
        TimeUnit.NANOSECONDS.timedWait(this, left);
        left = deadlineNanos - System.nanoTime();
      }
      return ready.poll();
    }
  }

  /** Associates a sent request with the peer it was sent to. */
  private static final class PendingRequest {
    final PeerDirectory.PeerInfo peer;
    final RemoteSearchRequest request;
    final Map<String, RemoteSearchResponse.Collector> holders = new LinkedHashMap<>();
    final AtomicBoolean complete = new AtomicBoolean();

    PendingRequest(PeerDirectory.PeerInfo peer, RemoteSearchRequest request) {
      this.peer = peer;
      this.request = request;
    }

    void complete(Answers answers) {
      if (complete.compareAndSet(false, true)) {
        answers.requestEnded();
      }
    }
  }
}
