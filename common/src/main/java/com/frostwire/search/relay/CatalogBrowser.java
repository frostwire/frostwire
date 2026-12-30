/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.search.relay.icebridge.MeshProtocolId;
import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fetches a peer's full shared-torrent catalog over the IceBridge mesh.
 *
 * <p>Counterpart to the DHT-backed {@link RemoteIndexFetcher.DhtIndexSource}: instead of resolving
 * a BEP 46 mutable item, this client sends a signed {@link RemoteCatalogBrowseRequest} directly to
 * the target peer on {@link MeshProtocolId#CATALOG} and waits for the peer-signed JSON manifest
 * that {@code com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler} builds.
 *
 * <p><b>Flow (fail-closed):</b>
 *
 * <ol>
 *   <li>register a {@link DistributedSearchTransport.PayloadListener} <em>before</em> sending, so
 *       no response can be missed;
 *   <li>build, sign, and encode a {@link RemoteCatalogBrowseRequest} ({@code targetPub == peerPub},
 *       fresh 32-byte nonce, current epoch seconds);
 *   <li>{@code createSend(peerPub, SEARCH, bytes, deadline)} and execute the send off-thread;
 *   <li>block on a latch up to a single monotonic {@link System#nanoTime()} deadline while the
 *       listener decodes, bounds, and verifies the manifest;
 *   <li>if no new page arrives for {@link MeshTorrentMetadataFetcher#RE_REQUEST_AFTER_MS}
 *       (doubling, at most {@link MeshTorrentMetadataFetcher#MAX_RE_REQUESTS} times), send a
 *       freshly signed request and accept pages bound to any nonce this fetch issued, so a request
 *       or page lost above rUDP does not cost the whole budget (frostwire/frostwire#1504);
 *   <li>always remove the listener and cancel the send in {@code finally}.
 * </ol>
 *
 * <p><b>Correlation:</b> the shipped manifest ({@link RemoteIndexFetcher#buildManifestJson(int,
 * String, long, List, byte[])}) carries no nonce field, so when an inbound manifest has no {@code
 * nonce} the first manifest that verifies against {@code peerPub} within the timeout window is
 * accepted. If a future manifest version includes a {@code nonce} field, it must equal the request
 * nonce or the payload is ignored. The Ed25519 signature over {@link
 * RemoteIndexFetcher#manifestCanonicalBytes(int, String, long, List)} is always the authoritative
 * check; the transport {@code sourcePub} is not trusted (relayed manifests still authenticate via
 * the signature).
 *
 * <p><b>Bounds:</b> inbound payloads larger than {@link RemoteSearchResponse#MAX_STREAM_BYTES} are
 * dropped, and manifests with more than {@link RemoteSearchRequest#MAX_LIMIT} rows are rejected.
 *
 * <p><b>Threading / units:</b> a {@code CatalogBrowser} is <b>not thread-safe</b> — callers must
 * serialize {@link #fetchCatalog(byte[], int)} calls. Only one fetch is expected per call. All
 * timeouts are milliseconds; the internal deadline is monotonic nanoseconds. Never throws out: any
 * validation, transport, decode, verification, or timeout failure yields an empty list.
 */
public final class CatalogBrowser {

  private static final Logger LOG = Logger.getLogger(CatalogBrowser.class);

  /**
   * Maximum accepted encoded manifest size. Mirrors the search-response stream bound so no single
   * catalog frame can exceed the mesh payload budget.
   */
  private static final int MAX_MANIFEST_BYTES = RemoteSearchResponse.MAX_STREAM_BYTES;

  /** Maximum accepted manifest rows. Mirrors the search request result limit. */
  private static final int MAX_MANIFEST_ENTRIES = RemoteSearchRequest.MAX_LIMIT;

  private static final int PUBLIC_KEY_LENGTH = 32;
  private static final int ED25519_SIGNATURE_LENGTH = 64;
  private static final int NONCE_LENGTH = 32;

  private static final ThreadPoolExecutor SENDERS =
      new ThreadPoolExecutor(
          2,
          2,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(16),
          r -> {
            Thread thread = new Thread(r, "catalog-browser-send");
            thread.setDaemon(true);
            return thread;
          });

  private final IdentityKeys identity;
  private final DistributedSearchTransport transport;

  /**
   * Creates a browser that signs catalog requests with the local identity and sends them over the
   * mesh transport.
   *
   * @param identity local node identity used to sign requests; must not be null
   * @param transport mesh transport used to reach the peer and receive its pages; must not be null
   * @throws IllegalArgumentException if either argument is null
   */
  public CatalogBrowser(IdentityKeys identity, DistributedSearchTransport transport) {
    if (identity == null) {
      throw new IllegalArgumentException("identity is null");
    }
    if (transport == null) {
      throw new IllegalArgumentException("transport is null");
    }
    this.identity = identity;
    this.transport = transport;
  }

  /**
   * What a peer answered.
   *
   * @param entries the verified torrents
   * @param complete true when these are all the torrents the peer shares; false when pages were
   *     lost or came from different answers, when the peer stopped at the {@link
   *     RemoteSearchRequest#MAX_LIMIT} torrents or {@link CatalogManifestPages#MAX_PAGES} pages it
   *     may send, or when it did not answer
   */
  public record Catalog(List<RemoteIndexFetcher.RemoteTorrentEntry> entries, boolean complete) {
    private static final Catalog NO_ANSWER = new Catalog(Collections.emptyList(), false);
  }

  /** As {@link #browse}, with only the rows: an empty list also when the peer did not answer. */
  public List<RemoteIndexFetcher.RemoteTorrentEntry> fetchCatalog(byte[] peerPub, int timeoutMs) {
    return browse(peerPub, timeoutMs).entries();
  }

  /**
   * Fetch {@code peerPub}'s shared-torrent catalog.
   *
   * @param peerPub raw 32-byte Ed25519 public key of the peer to browse
   * @param timeoutMs total wall-clock budget in milliseconds ({@code > 0})
   * @return what the peer answered; without rows and not complete on any failure. Never throws.
   */
  public Catalog browse(byte[] peerPub, int timeoutMs) {
    if (peerPub == null || peerPub.length != PUBLIC_KEY_LENGTH || timeoutMs <= 0) {
      return Catalog.NO_ANSWER;
    }
    final byte[] target = peerPub.clone();
    final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
    final byte[] nonce = new byte[NONCE_LENGTH];
    try {
      new SecureRandom().nextBytes(nonce);
    } catch (Throwable t) {
      LOG.warn("CatalogBrowser: no SecureRandom available for nonce", t);
      return Catalog.NO_ANSWER;
    }
    RemoteCatalogBrowseRequest request = buildSignedRequest(target, nonce);
    if (request == null) {
      return Catalog.NO_ANSWER;
    }
    final byte[] encoded;
    try {
      encoded = SearchPayloadCodec.encodeCatalogBrowseRequest(request);
    } catch (Throwable t) {
      LOG.debug("CatalogBrowser: could not encode catalog browse request", t);
      return Catalog.NO_ANSWER;
    }
    // Nonces of every request this fetch sent: a re-request's pages are as good as the first's.
    final List<byte[]> nonces = new CopyOnWriteArrayList<>();
    nonces.add(request.nonce());
    final CountDownLatch done = new CountDownLatch(1);
    final AtomicReference<Catalog> result = new AtomicReference<>();
    final Map<Integer, List<RemoteIndexFetcher.RemoteTorrentEntry>> pages = new HashMap<>();
    // Nonces of the requests that the kept pages answer. Guarded by pages.
    final Set<String> answered = new HashSet<>();
    final int[] expectedPages = {-1};
    // Last time a request went out or a new page arrived. Guarded by pages.
    final long[] lastActivityNanos = {System.nanoTime()};

    DistributedSearchTransport.PayloadListener listener =
        new DistributedSearchTransport.PayloadListener() {
          @Override
          public void onPayload(byte[] sourcePub, byte[] payload, long receivedMs) {
            accept(payload);
          }

          @Override
          public void onPayload(byte[] sourcePub, byte[] payload, long receivedMs, int protocolId) {
            if (MeshProtocolId.effective(protocolId) == MeshProtocolId.CATALOG) {
              accept(payload);
            }
          }

          private void accept(byte[] payload) {
            if (done.getCount() == 0 || System.nanoTime() >= deadlineNanos) {
              return;
            }
            Page page = decodeAndVerifyManifest(payload, nonces, target);
            if (page == null) {
              return;
            }
            synchronized (pages) {
              if (page.pages <= 1) {
                // v1 single manifest, or a one-page v2 catalog.
                result.compareAndSet(null, catalogOf(page.entries, 1, true));
                done.countDown();
                return;
              }
              if (expectedPages[0] < 0) {
                expectedPages[0] = page.pages;
              } else if (expectedPages[0] != page.pages) {
                return; // pages of a different catalog snapshot
              }
              if (pages.putIfAbsent(page.page, page.entries) == null) {
                lastActivityNanos[0] = System.nanoTime();
                answered.add(page.nonceHex);
              }
              if (pages.size() == expectedPages[0]) {
                result.compareAndSet(
                    null, catalogOf(mergeDistinct(pages), pages.size(), answered.size() == 1));
                done.countDown();
              }
            }
          }
        };

    transport.addListener(listener);
    List<DistributedSearchTransport.SendOperation> operations = new ArrayList<>();
    List<Future<?>> sendFutures = new ArrayList<>();
    try {
      DistributedSearchTransport.SendOperation operation =
          transport.createSend(target, MeshProtocolId.CATALOG, encoded, deadlineNanos);
      if (operation == null) {
        return Catalog.NO_ANSWER;
      }
      operations.add(operation);
      sendFutures.add(SENDERS.submit(operation::execute));
      synchronized (pages) {
        lastActivityNanos[0] = System.nanoTime();
      }
      int reRequests = 0;
      while (true) {
        long now = System.nanoTime();
        long remaining = deadlineNanos - now;
        if (remaining <= 0) {
          break;
        }
        long wait = remaining;
        if (reRequests < MeshTorrentMetadataFetcher.MAX_RE_REQUESTS) {
          long dueIn;
          synchronized (pages) {
            dueIn =
                lastActivityNanos[0]
                    + TimeUnit.MILLISECONDS.toNanos(
                        MeshTorrentMetadataFetcher.RE_REQUEST_AFTER_MS << reRequests)
                    - now;
          }
          if (dueIn <= 0) {
            // Pages or the request were lost above rUDP: ask again rather than wait out the
            // whole budget (frostwire/frostwire#1504).
            reRequests++;
            reRequest(target, deadlineNanos, nonces, operations, sendFutures);
            synchronized (pages) {
              lastActivityNanos[0] = System.nanoTime();
            }
            continue;
          }
          wait = Math.min(wait, dueIn);
        }
        if (done.await(wait, TimeUnit.NANOSECONDS)) {
          break;
        }
      }
      Catalog catalog = result.get();
      if (catalog == null) {
        synchronized (pages) {
          if (!pages.isEmpty()) {
            // Some pages were lost in transit: show what verified rather than nothing.
            LOG.info(
                "CatalogBrowser: partial catalog "
                    + pages.size()
                    + "/"
                    + expectedPages[0]
                    + " pages from "
                    + Hex.encode(target));
            return new Catalog(mergeDistinct(pages), false);
          }
        }
      }
      return catalog == null ? Catalog.NO_ANSWER : catalog;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Catalog.NO_ANSWER;
    } catch (Throwable t) {
      LOG.debug("CatalogBrowser.fetchCatalog failed for peer " + Hex.encode(target), t);
      return Catalog.NO_ANSWER;
    } finally {
      for (Future<?> sendFuture : sendFutures) {
        sendFuture.cancel(true);
      }
      for (DistributedSearchTransport.SendOperation operation : operations) {
        operation.cancel();
      }
      SENDERS.purge();
      transport.removeListener(listener);
    }
  }

  /**
   * Send a freshly signed browse request; its nonce joins {@code nonces} first so its pages are
   * accepted. Best effort: a saturated sender pool or a failed send just leaves the fetch waiting.
   */
  private void reRequest(
      byte[] target,
      long deadlineNanos,
      List<byte[]> nonces,
      List<DistributedSearchTransport.SendOperation> operations,
      List<Future<?>> sendFutures) {
    byte[] retryNonce = new byte[NONCE_LENGTH];
    new SecureRandom().nextBytes(retryNonce);
    RemoteCatalogBrowseRequest retry = buildSignedRequest(target, retryNonce);
    if (retry == null) {
      return;
    }
    nonces.add(retry.nonce());
    LOG.info(
        "CatalogBrowser: no progress, re-request "
            + (nonces.size() - 1)
            + "/"
            + MeshTorrentMetadataFetcher.MAX_RE_REQUESTS
            + " to "
            + Hex.encode(target));
    try {
      DistributedSearchTransport.SendOperation operation =
          transport.createSend(
              target,
              MeshProtocolId.CATALOG,
              SearchPayloadCodec.encodeCatalogBrowseRequest(retry),
              deadlineNanos);
      if (operation != null) {
        operations.add(operation);
        sendFutures.add(SENDERS.submit(operation::execute));
      }
    } catch (RejectedExecutionException e) {
      LOG.debug("CatalogBrowser: sender pool saturated, skipping re-request");
    }
  }

  /**
   * A catalog whose pages all arrived. It is complete unless the peer reached one of its limits, or
   * the pages come from different answers: the peer may have changed what it shares in between.
   */
  private static Catalog catalogOf(
      List<RemoteIndexFetcher.RemoteTorrentEntry> entries, int pages, boolean oneAnswer) {
    return new Catalog(
        entries,
        oneAnswer
            && entries.size() < RemoteSearchRequest.MAX_LIMIT
            && pages < CatalogManifestPages.MAX_PAGES);
  }

  /**
   * Concatenate pages in order, keeping the first row per info hash: after a re-request, pages may
   * come from two snapshots of the catalog taken seconds apart, so a row can appear on both.
   */
  private static List<RemoteIndexFetcher.RemoteTorrentEntry> mergeDistinct(
      Map<Integer, List<RemoteIndexFetcher.RemoteTorrentEntry>> pages) {
    Map<String, RemoteIndexFetcher.RemoteTorrentEntry> distinct = new LinkedHashMap<>();
    for (RemoteIndexFetcher.RemoteTorrentEntry entry : CatalogManifestPages.merge(pages)) {
      distinct.putIfAbsent(entry.infoHashHex(), entry);
    }
    return new ArrayList<>(distinct.values());
  }

  private RemoteCatalogBrowseRequest buildSignedRequest(byte[] targetPub, byte[] nonce) {
    try {
      long timestamp = System.currentTimeMillis() / 1000L;
      RemoteCatalogBrowseRequest.Builder builder =
          RemoteCatalogBrowseRequest.builder()
              .requesterPub(identity.ed25519PubRaw())
              .targetPub(targetPub)
              .nonce(nonce)
              .timestamp(timestamp);
      RemoteCatalogBrowseRequest unsigned =
          builder.signature(new byte[ED25519_SIGNATURE_LENGTH]).build();
      Signature signer = IdentityKeys.softwareSignature("Ed25519");
      signer.initSign(identity.ed25519().getPrivate());
      signer.update(unsigned.canonicalBytes());
      return builder.signature(signer.sign()).build();
    } catch (Throwable t) {
      LOG.warn("CatalogBrowser: could not sign catalog browse request", t);
      return null;
    }
  }

  /** One verified manifest frame. v1 manifests are a single page ({@code pages == 1}). */
  static final class Page {
    final int page;
    final int pages;
    final String nonceHex;
    final List<RemoteIndexFetcher.RemoteTorrentEntry> entries;

    Page(
        int page, int pages, String nonceHex, List<RemoteIndexFetcher.RemoteTorrentEntry> entries) {
      this.page = page;
      this.pages = pages;
      this.nonceHex = nonceHex;
      this.entries = entries;
    }
  }

  /**
   * Decode, bound, and verify an inbound manifest. Returns {@code null} when the payload is not a
   * valid, peer-signed manifest for this fetch.
   */
  static Page decodeAndVerifyManifest(byte[] payload, byte[] expectedNonce, byte[] peerPub) {
    return decodeAndVerifyManifest(payload, List.of(expectedNonce), peerPub);
  }

  /** As above, accepting a manifest bound to any of the {@code expectedNonces} this fetch sent. */
  static Page decodeAndVerifyManifest(byte[] payload, List<byte[]> expectedNonces, byte[] peerPub) {
    if (payload == null || payload.length == 0 || payload.length > MAX_MANIFEST_BYTES) {
      return null;
    }
    try {
      JsonObject root =
          JsonParser.parseString(new String(payload, StandardCharsets.UTF_8)).getAsJsonObject();
      if (root == null) {
        return null;
      }
      byte[] manifestNonce = null;
      JsonElement nonceElement = root.get("nonce");
      if (nonceElement != null && nonceElement.isJsonPrimitive()) {
        manifestNonce = Base64.getDecoder().decode(nonceElement.getAsString());
        boolean ours = false;
        for (byte[] expectedNonce : expectedNonces) {
          ours |= Arrays.equals(manifestNonce, expectedNonce);
        }
        if (!ours) {
          return null;
        }
      }
      JsonElement versionElement = root.get("v");
      JsonElement pubElement = root.get("pub");
      JsonElement tsElement = root.get("ts");
      JsonElement sigElement = root.get("sig");
      if (versionElement == null || pubElement == null || tsElement == null || sigElement == null) {
        return null;
      }
      int version = versionElement.getAsInt();
      String pubB64 = pubElement.getAsString();
      long timestamp = tsElement.getAsLong();
      byte[] signature = Base64.getDecoder().decode(sigElement.getAsString());
      if (signature.length != ED25519_SIGNATURE_LENGTH) {
        return null;
      }
      List<RemoteIndexFetcher.RemoteTorrentEntry> entries =
          RemoteIndexFetcher.parseManifest(payload);
      if (entries == null || entries.size() > MAX_MANIFEST_ENTRIES) {
        return null;
      }
      byte[] manifestPub = Base64.getDecoder().decode(pubB64);
      if (manifestPub.length != PUBLIC_KEY_LENGTH || !Arrays.equals(manifestPub, peerPub)) {
        return null;
      }
      int page = 0;
      int pages = 1;
      byte[] canonical;
      if (version == CatalogManifestPages.VERSION) {
        JsonElement pageElement = root.get("page");
        JsonElement pagesElement = root.get("pages");
        if (manifestNonce == null || pageElement == null || pagesElement == null) {
          return null; // paged manifests must bind the request nonce and position
        }
        page = pageElement.getAsInt();
        pages = pagesElement.getAsInt();
        if (pages < 1 || pages > CatalogManifestPages.MAX_PAGES || page < 0 || page >= pages) {
          return null;
        }
        canonical =
            CatalogManifestPages.canonicalBytes(
                pubB64, timestamp, entries, manifestNonce, page, pages);
      } else {
        canonical = RemoteIndexFetcher.manifestCanonicalBytes(version, pubB64, timestamp, entries);
      }
      if (!verifyManifestSignature(peerPub, canonical, signature)) {
        LOG.debug("CatalogBrowser: manifest signature verification failed");
        return null;
      }
      return new Page(page, pages, manifestNonce == null ? "" : Hex.encode(manifestNonce), entries);
    } catch (Throwable t) {
      LOG.debug("CatalogBrowser: rejected malformed catalog manifest", t);
      return null;
    }
  }

  private static boolean verifyManifestSignature(
      byte[] peerPub, byte[] canonical, byte[] signature) {
    try {
      PublicKey publicKey = SearchResponseVerifier.rawEd25519ToPublicKey(peerPub);
      Signature verifier = IdentityKeys.softwareSignature("Ed25519");
      verifier.initVerify(publicKey);
      verifier.update(canonical);
      return verifier.verify(signature);
    } catch (GeneralSecurityException e) {
      LOG.debug("CatalogBrowser: manifest signature verification threw", e);
      return false;
    }
  }
}
