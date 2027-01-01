/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.search;

import android.content.Context;
import android.os.SystemClock;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.IceBridgePortPreferences;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.search.relay.BTEngineListenerChain;
import com.frostwire.search.relay.CatalogBrowser;
import com.frostwire.search.relay.CompositePeerDiscoverySource;
import com.frostwire.search.relay.ConnectivityDetector;
import com.frostwire.search.relay.DhtAdvertiser;
import com.frostwire.search.relay.DhtKarmaChainSource;
import com.frostwire.search.relay.DhtPeerDiscoverySource;
import com.frostwire.search.relay.HostCachePeerDiscoverySource;
import com.frostwire.search.relay.HostCacheTrackingProber;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.IdentityRecordEnrichingProber;
import com.frostwire.search.relay.IdentityRecordPublisher;
import com.frostwire.search.relay.IndexAnnouncementPublisher;
import com.frostwire.search.relay.KarmaChainCommitScheduler;
import com.frostwire.search.relay.KarmaChainPublisher;
import com.frostwire.search.relay.KarmaChainStore;
import com.frostwire.search.relay.KarmaChainWriter;
import com.frostwire.search.relay.KarmaEndorsementTrigger;
import com.frostwire.search.relay.LeafPromotionManager;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.PeerDiscovery;
import com.frostwire.search.relay.PeerDiscoveryScheduler;
import com.frostwire.search.relay.PeerDiscoverySource;
import com.frostwire.search.relay.PeerKarmaCache;
import com.frostwire.search.relay.PeerProber;
import com.frostwire.search.relay.RelayConstants;
import com.frostwire.search.relay.RelaySearchService;
import com.frostwire.search.relay.RemoteKarmaChainFetcher;
import com.frostwire.search.relay.RudpPeerProber;
import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import com.frostwire.search.relay.icebridge.IceBridgeHostCache;
import com.frostwire.search.relay.icebridge.IceBridgeServer;
import com.frostwire.search.relay.icebridge.client.IceBridgeClient;
import com.frostwire.search.relay.icebridge.client.IceBridgeSearchTransport;
import com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler;
import com.frostwire.search.relay.icebridge.client.PeerRegistrySync;
import com.frostwire.transfers.Transfer;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Wires up the IceBridge distributed search stack in-process on Android.
 *
 * <p>Phase 2: identity, optional local relay, IceBridgeClient (OkHttp), IceBridgeSearchTransport,
 * RelaySearchService, IncomingSearchRequestHandler.
 *
 * <p>Phase 3: SharedTorrentIndexer (indexes downloads into LocalIndex), PeerDirectory (tracks
 * discovered peers with trust scores), DhtPeerDiscoverySource (BEP 5 rendezvous),
 * PeerDiscoveryScheduler (periodic discovery), DhtAdvertiser (BEP 46 identity + BEP 5 index
 * announcement), PeerRegistrySync (syncs verified peers into IceBridge routing table).
 *
 * <p>Phase 4 (Karma): KarmaChainStore (Android SQLite), KarmaChainWriter (Bitcoin-anchored
 * endorsements), KarmaEndorsementTrigger (fires on download completion), KarmaChainCommitScheduler
 * (periodic commit + DHT publish), PeerKarmaCache via DhtKarmaChainSource.
 *
 * <p><b>Threading:</b> {@link #start} must be called off the main thread. BTEngine must already be
 * started before calling {@code start}.
 *
 * <p><b>Shutdown ordering:</b> revoke admission first, close endpoints and drain workers off main,
 * then close the borrowed karma store. A timed-out generation blocks replacement startup until one
 * shared cleanup worker observes its drain. The application-owned LocalIndex stays open.
 */
public final class AndroidRelayStack implements AutoCloseable {

  private static final Logger LOG = Logger.getLogger(AndroidRelayStack.class);

  private static final long PEER_DISCOVERY_INTERVAL_SEC = 5 * 60;
  private static final long DHT_ADVERTISE_INTERVAL_SEC =
      RelayConstants.IDENTITY_REPUBLISH_INTERVAL_SEC;

  private static final Object START_LOCK = new Object();

  /** Serializes catalog browses: a {@link CatalogBrowser} is not thread-safe. */
  private static final Object CATALOG_BROWSE_LOCK = new Object();

  private static volatile AndroidRelayStack live;
  private static final long PUBLICATION_DRAIN_SECONDS = 2;
  private static final ScheduledThreadPoolExecutor CLEANUP =
      new ScheduledThreadPoolExecutor(
          1,
          task -> {
            Thread thread = new Thread(task, "AndroidRelayCleanup");
            thread.setDaemon(true);
            return thread;
          });

  static {
    CLEANUP.setRemoveOnCancelPolicy(true);
  }

  // One outstanding generation, including partial startup, bounds retained stores and providers.
  private static PublicationOwners retiringPublications;
  private static ScheduledFuture<?> retirementTask;

  private final AndroidLocalIndex localIndex;
  private final IdentityKeys identity;
  private final LocalRelay server;
  private final IceBridgeClient client;
  private final IceBridgeSearchTransport transport;
  private final RelaySearchService searchService;
  private final IncomingSearchRequestHandler incomingHandler;
  private final PeerDirectory peerDirectory;
  private final PeerRegistrySync peerRegistrySync;
  private final PeerDiscoveryScheduler peerDiscoveryScheduler;
  private final AndroidLanBeacon lanBeacon;
  private final PublicationOwners publications;
  private final LeafPromotionManager leafPromotion;
  private final BTEngine btEngine;
  private final AndroidSharedTorrentIndexer indexer;
  private final KarmaEndorsementTrigger endorsementListener;
  private final KarmaChainWriter karmaWriter;
  private final PeerKarmaCache karmaCache;
  private final AtomicBoolean active;
  private final BooleanSupplier permitted;
  private final AtomicBoolean cleanupStarted = new AtomicBoolean();

  /**
   * Receives progress and failure notifications while {@link #start} runs, on the thread that
   * called it. Both methods are optional.
   */
  public interface StartupObserver {
    /**
     * Called when startup enters a new step.
     *
     * @param phase the step being started
     */
    default void phase(RelayStartupTracker.Phase phase) {}

    /**
     * Called when startup is refused because the previous generation is still draining, or when
     * starting fails with an exception.
     *
     * @param error the reason
     */
    default void failed(Throwable error) {}
  }

  /**
   * Start the relay stack. All heavy work is done on the calling thread. If startup fails partway
   * through, all resources started so far are cleaned up before returning {@code null}.
   *
   * @param context Android context (used for DB and file paths)
   * @param homeDir app-private directory for identity.dat and DB files
   * @param btEngine the running BTEngine (must already be started)
   * @return the started stack, or {@code null} on failure
   */
  public static AndroidRelayStack start(
      Context context, File homeDir, BTEngine btEngine, BooleanSupplier ownerActive) {
    return start(context, homeDir, btEngine, ownerActive, new StartupObserver() {});
  }

  /**
   * Starts the relay stack, reporting progress to an observer. Returns null without starting if the
   * previous generation is still draining (the observer is told), if {@code ownerActive} is false
   * or participation is disabled, or if another live stack still belongs to an active owner. A live
   * stack whose owner is no longer permitted is closed first; if that leaves a generation draining
   * the result is null. Serialized by a static lock and blocks the calling thread, so call it off
   * the main thread.
   *
   * @param context Android context, its application context is used
   * @param homeDir app-private directory for identity and database files
   * @param btEngine the running engine, must already be started
   * @param ownerActive tells whether the service that asked for the stack is still the active
   *     owner; the stack keeps it as its admission check
   * @param observer receives phase and failure callbacks
   * @return the started stack, or null if it was not started
   */
  public static AndroidRelayStack start(
      Context context,
      File homeDir,
      BTEngine btEngine,
      BooleanSupplier ownerActive,
      StartupObserver observer) {
    synchronized (START_LOCK) {
      if (retiringPublications != null) {
        observer.failed(new IllegalStateException("Previous startup is still draining"));
        return null;
      }
      if (!ownerActive.getAsBoolean() || !isParticipationEnabled()) {
        return null;
      }
      if (live != null) {
        if (live.permitted.getAsBoolean()) {
          return null; // Never lend another service's stack to this owner.
        }
        live.close();
        if (live != null || retiringPublications != null) return null;
      }
      AndroidRelayStack started =
          startNew(context.getApplicationContext(), homeDir, btEngine, ownerActive, observer);
      if (started != null) {
        live = started;
      }
      return started;
    }
  }

  /**
   * Returns whether this device should take part in distributed search: the IceBridge preference is
   * on and {@link #isNetworkAllowed()} is true. Returns false if the settings cannot be read.
   *
   * @return true if the stack may run now
   */
  public static boolean isParticipationEnabled() {
    try {
      return ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED)
          && isNetworkAllowed();
    } catch (Throwable unavailable) {
      return false;
    }
  }

  /**
   * Whether to advertise the shared-torrent catalog of actively seeded torrents to crawlers.
   * Defaults to true (opt-out): the owner can disable it in the first-run wizard or the Distributed
   * Search settings. An unreadable setting fails closed to false.
   */
  public static boolean isPublicCatalogEnabled() {
    try {
      return ConfigurationManager.instance()
          .getBoolean(Constants.PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG);
    } catch (Throwable unavailable) {
      return false;
    }
  }

  /**
   * Best-effort row cleanup; public authorization is already revoked by TransferManager removal.
   */
  public static void withdrawTorrent(String hash) {
    AndroidRelayStack stack = live;
    if (stack != null && hash != null) {
      stack.indexer.withdraw(
          hash, () -> TransferManager.instance().getBittorrentDownload(hash) == null);
    }
  }

  /**
   * Returns whether the current network satisfies the user's settings: Wi-Fi is up, or mobile data
   * is up and the Wi-Fi only preference is off; and, when the BitTorrent-on-VPN-only preference is
   * on, a VPN or tunnel is up.
   *
   * @return true if the network conditions allow participation
   */
  public static boolean isNetworkAllowed() {
    ConfigurationManager cm = ConfigurationManager.instance();
    NetworkManager network = NetworkManager.instance();
    return (network.isDataWIFIUp()
            || (!cm.getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY)
                && network.isDataMobileUp()))
        && (!cm.getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY)
            || network.isTunnelUp()
            || network.isVpnConnected());
  }

  /** Both resources transfer to the stack only after the selected relay is ready. */
  record LocalConnection(LocalRelay relay, IceBridgeClient client) {}

  static LocalConnection startLocal(
      IceBridgeConfig config, boolean useRust, BooleanSupplier permitted) throws Exception {
    for (boolean rust = useRust; ; rust = false) {
      requirePermitted(permitted);
      LocalRelay relay = null;
      IceBridgeClient client = null;
      try {
        if (rust) {
          relay = new RustRelay(config);
        } else {
          IceBridgeServer server = new IceBridgeServer(config);
          relay = new JavaRelay(server);
          requirePermitted(permitted);
          server.start();
        }
        requirePermitted(permitted);
        int udp = relay.rudpPort();
        if (udp <= 0 || udp > 65535) {
          throw new IOException("Invalid IceBridge UDP port " + udp);
        }
        int control = relay.controlPort();
        client = new IceBridgeClient(control);
        client.setAuthToken(relay.authToken());
        if (rust && !client.health()) {
          throw new IOException("Rust IceBridge health check failed");
        }
        requirePermitted(permitted);
        LOG.info(
            "AndroidRelayStack: "
                + (rust ? "Rust" : "Java")
                + " IceBridge started: rudpPort="
                + udp
                + " controlPort="
                + control
                + " role="
                + config.role());
        return new LocalConnection(relay, client);
      } catch (Throwable failure) {
        try {
          if (client != null) client.close();
        } finally {
          if (relay != null) relay.close();
        }
        if (!rust || !permitted.getAsBoolean()) {
          throw failure;
        }
        LOG.warn("Rust IceBridge failed to start, trying Java", failure);
      }
    }
  }

  private static AndroidRelayStack startNew(
      Context context,
      File homeDir,
      BTEngine btEngine,
      BooleanSupplier ownerActive,
      StartupObserver observer) {
    AndroidLocalIndex li = null;
    LocalRelay srv = null;
    IceBridgeClient cl = null;
    IceBridgeSearchTransport tr = null;
    IncomingSearchRequestHandler ih = null;
    PeerDirectory pd = null;
    PeerRegistrySync prs = null;
    PeerDiscoveryScheduler pds = null;
    AndroidLanBeacon lanBeacon = null;
    DhtAdvertiser da = null;
    AndroidKarmaChainStore ks = null;
    KarmaChainCommitScheduler kcs = null;
    AndroidSharedTorrentIndexer indexer = null;
    KarmaEndorsementTrigger endorsementListener = null;
    KarmaChainWriter karmaWriter = null;
    PeerKarmaCache karmaCache = null;
    LeafPromotionManager promotion = null;
    AtomicBoolean active = new AtomicBoolean(true);
    BooleanSupplier permitted =
        () -> active.get() && ownerActive.getAsBoolean() && isParticipationEnabled();
    AndroidShareVisibility visibility = new AndroidShareVisibility(permitted);
    long startupNs = System.nanoTime();
    long phaseNs = startupNs;
    try {
      // Identity first — LocalIndex.open can take seconds and must not delay
      // Settings showing Node ID after a cold start / force-stop.
      File identityFile = new File(homeDir, RelayConstants.IDENTITY_FILE);
      observer.phase(RelayStartupTracker.Phase.IDENTITY);
      IdentityKeys ident = IdentityKeys.loadOrCreate(identityFile);
      requirePermitted(permitted);
      LOG.info(
          "AndroidRelayStack: identity loaded: "
              + com.frostwire.util.Hex.encode(ident.ed25519PubRaw()));
      AndroidSearchEngines.distributed().identity(ident);
      LOG.info("AndroidRelayStack: identity ready in " + elapsedMs(phaseNs) + "ms");
      phaseNs = System.nanoTime();

      observer.phase(RelayStartupTracker.Phase.INDEX);
      LocalIndex existingIndex = AndroidSearchEngines.local().localIndex();
      if (existingIndex instanceof AndroidLocalIndex
          && ((AndroidLocalIndex) existingIndex).isOpen()) {
        li = (AndroidLocalIndex) existingIndex;
      } else {
        li = AndroidLocalIndex.open(context);
      }
      AndroidSearchEngines.local().localIndex(li);
      LOG.info("AndroidRelayStack: local index ready in " + elapsedMs(phaseNs) + "ms");
      phaseNs = System.nanoTime();

      indexer = new AndroidSharedTorrentIndexer(li, ident, permitted);
      BTEngineListenerChain.install(btEngine, indexer);
      // Torrents restored before this listener was chained never fired
      // downloadAdded; subsequent downloadUpdate callbacks retry incomplete metadata.
      reindexExistingTransfers(indexer, "immediate");
      indexer.startReconcile(AndroidRelayStack::liveTransferDownloads);

      observer.phase(RelayStartupTracker.Phase.KARMA);
      ks = new AndroidKarmaChainStore(context, AndroidLocalIndex.DEFAULT_DB_NAME, permitted);
      File bitcoinCacheDir = new File(homeDir, RelayConstants.BITCOIN_HEADER_CACHE_DIR);
      com.frostwire.search.relay.BlockHeaderSource blockSource =
          new com.frostwire.search.relay.HttpBlockHeaderFetcher(bitcoinCacheDir);
      karmaWriter = new KarmaChainWriter(ident, blockSource, ks, permitted);
      AndroidSearchEngines.distributed().karmaChainWriter(karmaWriter);
      endorsementListener =
          new KarmaEndorsementTrigger(
              com.frostwire.search.relay.IdentityLifecycle.ownEd25519Keys(ident, identityFile),
              karmaWriter,
              permitted);
      BTEngineListenerChain.install(btEngine, endorsementListener);
      KarmaChainPublisher karmaPublisher = new KarmaChainPublisher(karmaWriter, ident);
      kcs =
          new KarmaChainCommitScheduler(
              karmaWriter,
              karmaPublisher,
              RelayConstants.KARMA_COMMIT_INTERVAL_SEC,
              () -> btEngine,
              permitted);
      requirePermitted(permitted);
      kcs.start();
      LOG.info("AndroidRelayStack: Karma chain wired");

      // Persist IceBridge host cache under app-private libtorrent dir (not ~/.frostwire).
      File hostCacheFile = new File(homeDir, "icebridge_host_cache.txt");
      IceBridgeHostCache.configure(hostCacheFile);

      // Optional remote IceBridge (same mesh as desktop USE_REMOTE / EC2 forwarder).
      // Priority: system props → libtorrent/icebridge-remote.txt → prefs.
      String remoteUrl = System.getProperty("frostwire.icebridge.remoteUrl", "");
      String remoteToken = System.getProperty("frostwire.icebridge.remoteToken", "");
      boolean useRemote = false;
      boolean useRust = false;
      File remoteCfg = new File(homeDir, "icebridge-remote.txt");
      if ((remoteUrl == null || remoteUrl.isEmpty()) && remoteCfg.isFile()) {
        try {
          String[] lines = readRemoteConfigLines(remoteCfg);
          if (lines.length >= 1 && lines[0] != null && !lines[0].isEmpty()) {
            remoteUrl = lines[0].trim();
          }
          if (lines.length >= 2 && lines[1] != null) {
            remoteToken = lines[1].trim();
          }
          LOG.info(
              "AndroidRelayStack: loaded remote IceBridge config from "
                  + remoteCfg.getAbsolutePath());
        } catch (Throwable t) {
          LOG.warn("AndroidRelayStack: failed reading " + remoteCfg, t);
        }
      }
      try {
        ConfigurationManager cm = ConfigurationManager.instance();
        if (remoteUrl == null || remoteUrl.isEmpty()) {
          useRemote = cm.getBoolean(Constants.PREF_KEY_ICEBRIDGE_USE_REMOTE);
          remoteUrl = cm.getString(Constants.PREF_KEY_ICEBRIDGE_REMOTE_URL, "");
          remoteToken = cm.getString(Constants.PREF_KEY_ICEBRIDGE_REMOTE_TOKEN, "");
        } else {
          useRemote = true;
        }
        if (!useRemote) {
          useRust = cm.getBoolean(Constants.PREF_KEY_ICEBRIDGE_USE_RUST_RELAY);
        }
      } catch (Throwable t) {
        LOG.warn("AndroidRelayStack: config read for IceBridge failed", t);
      }

      IceBridgeConfig.Role role = readConfiguredRole();
      com.frostwire.search.relay.icebridge.IceBridgeTopology.get().applyForRole(role);
      int meshRudpPort = PeerRegistrySync.ICEBRIDGE_RUDP_PORT;
      karmaCache =
          new PeerKarmaCache(
              new RemoteKarmaChainFetcher(
                  new DhtKarmaChainSource(btEngine),
                  new com.frostwire.search.relay.TipCachingBlockHeaderSource(blockSource)));
      // Received karma (#1417): this node's own chain, clock, index and first sightings.
      karmaCache.trackLocalNode(ident.ed25519PubRaw(), karmaWriter, li, homeDir);
      pd = new PeerDirectory(karmaCache);

      observer.phase(RelayStartupTracker.Phase.SERVER);
      if (useRemote) {
        requirePermitted(permitted);
        LOG.info("AndroidRelayStack: using remote IceBridge at " + remoteUrl);
        cl = new IceBridgeClient(remoteUrl);
        if (remoteToken != null && !remoteToken.isEmpty()) {
          cl.setAuthToken(remoteToken);
        }
        // Demux /poll by own pub before first register completes.
        cl.setOwnPub(ident.ed25519PubRaw());
        if (!cl.health()) {
          LOG.warn("AndroidRelayStack: remote IceBridge health check failed: " + remoteUrl);
        }
        // No in-process IceBridgeServer when remote — the forwarder owns the mesh.
        srv = null;
      } else {
        int configuredRudp = readConfiguredRudpPort();
        // relayPort=0: peers are verified over rUDP, there is no identity TCP port.
        IceBridgeConfig config =
            IceBridgeConfig.newBuilder()
                .host("0.0.0.0")
                .rudpPort(configuredRudp)
                .relayPort(0)
                // 0: the server binds a free port itself; picking one first raced other
                // processes for it (GitHub #1424). srv.controlPort() reports it.
                .controlHttpPort(0)
                .role(role)
                .identityFile(identityFile)
                .maxPeers(500)
                .peerTtlSec(180)
                .maxQpsPerKey(5.0)
                .build();

        LocalConnection connection = startLocal(config, useRust, permitted);
        srv = connection.relay();
        cl = connection.client();
        meshRudpPort = srv.rudpPort();
        cl.setOwnPub(ident.ed25519PubRaw());
      }

      observer.phase(RelayStartupTracker.Phase.TRANSPORT);
      tr = new IceBridgeSearchTransport(cl);
      requirePermitted(permitted);
      // In-process server: surface this transport's pipeline saturation on the local /metrics.
      if (srv != null) {
        tr.setMetrics(srv.metrics());
      }
      tr.start();

      RelaySearchService ss = new RelaySearchService(li, ident, visibility);
      ss.setSeederEndpointProvider(
          new com.frostwire.search.relay.LibtorrentSeederEndpointProvider());

      ih = new IncomingSearchRequestHandler(tr, ss, pd, ident, li, visibility);
      com.frostwire.search.relay.ShareVisibilityPolicy catalogVisibility =
          AndroidShareVisibility.catalogPolicy(
              permitted, AndroidRelayStack::isPublicCatalogEnabled);
      ih.setCatalogVisibilityPolicy(catalogVisibility);
      // Gnutella leaf model: CLIENT answers locally but never forwards.
      // Applies to both in-process and USE_REMOTE paths.
      ih.setForwardingEnabled(role != IceBridgeConfig.Role.CLIENT);
      // On by default: others can browse what this device seeds unless the user turned it off.
      ih.setPublicCatalogEnabled(isPublicCatalogEnabled());
      // Symmetric holder: answer TORRENT_FETCH (Protocol #3 METADATA) for
      // torrents this device seeds (e.g. auto-seeded YouTube downloads).
      ih.setTorrentMetadataProvider(
          new com.frostwire.search.relay.LibtorrentTorrentMetadataProvider(visibility));
      ih.start();
      LOG.info(
          "AndroidRelayStack: transport and inbound handler ready in " + elapsedMs(phaseNs) + "ms");
      phaseNs = System.nanoTime();

      // USE_REMOTE clients register as local rUDP endpoint of the forwarder so
      // inbound mesh traffic is delivered to /poll (see RudpSessionManager).
      String localHost = "127.0.0.1";
      try {
        String adv = System.getProperty("frostwire.icebridge.advertiseHost");
        if (adv != null && !adv.isEmpty()) {
          localHost = adv;
        }
      } catch (Throwable ignored) {
      }
      prs = new PeerRegistrySync(cl, pd, localHost, meshRudpPort, ident, role, li);
      if (indexer != null) {
        indexer.setIndexChangedListener(prs::announceIndexDigestSoon);
      }
      prs.announceIndexDigestSoon();
      requirePermitted(permitted);
      prs.start();
      LOG.info(
          "AndroidRelayStack: PeerRegistrySync started advertiseHost="
              + localHost
              + " rudpPort="
              + meshRudpPort
              + " remote="
              + useRemote
              + " role="
              + role);

      observer.phase(RelayStartupTracker.Phase.DISCOVERY);
      DhtPeerDiscoverySource dhtDiscoverySource = new DhtPeerDiscoverySource(btEngine);
      byte[] ownPub = (ident != null) ? ident.ed25519PubRaw() : null;
      List<PeerDiscoverySource> discoverySources = new ArrayList<>();
      discoverySources.add(new HostCachePeerDiscoverySource());
      if (srv != null && meshRudpPort > 0) {
        // Phones on the same wifi cannot reach each other (or a desktop) through the public
        // address the DHT knows: routers refuse to loop back to their own public address. With our
        // own embedded node we announce its rUDP port to the LAN, like the desktop does; a remote
        // IceBridge owns the endpoint, so there is nothing of ours to announce.
        lanBeacon = AndroidLanBeacon.start(context, meshRudpPort);
        discoverySources.add(lanBeacon);
      }
      discoverySources.add(dhtDiscoverySource);
      PeerDiscoverySource discoverySource = new CompositePeerDiscoverySource(discoverySources);
      // Candidates ({@code ip:udpPort}) are verified with the rUDP identity handshake that the
      // IceBridge daemon performs: no inbound TCP port is needed, so a peer that can be reached
      // over UDP can be found. Host pings in Settings use the same handshake.
      IceBridgeHostCache hostCache = IceBridgeHostCache.getInstance();
      PeerProber prober = new RudpPeerProber(cl);
      hostCache.setPingProber(prober);
      final PeerDirectory discoveryDirectory = pd;
      // A new peer's signed identity record tells us whether it is a forwarder; failed handshakes
      // count against the host cache so dead entries are evicted instead of retried forever.
      PeerProber trackedProber =
          new HostCacheTrackingProber(
              new IdentityRecordEnrichingProber(
                  prober, dhtDiscoverySource, pub -> discoveryDirectory.get(pub).isEmpty()),
              hostCache);
      PeerDiscovery discovery = new PeerDiscovery(discoverySource, pd, trackedProber, ownPub);
      // Skip our own carrier-NAT hairpin: candidates at BTEngine's latest
      // external IP on our own rUDP port are us (or unreachable mates).
      final com.frostwire.bittorrent.BTEngine engineForIp = btEngine;
      discovery.setSelfEndpoint(
          () -> {
            try {
              return engineForIp != null ? engineForIp.getExternalIp() : null;
            } catch (Throwable ignored) {
              return null;
            }
          },
          meshRudpPort);
      pds = new PeerDiscoveryScheduler(discovery, PEER_DISCOVERY_INTERVAL_SEC);
      requirePermitted(permitted);
      pds.start();
      LOG.info("AndroidRelayStack: PeerDiscoveryScheduler started");

      long extraCaps =
          isPublicCatalogEnabled()
              ? com.frostwire.search.relay.NodeCapabilities.PUBLIC_CATALOG
              : 0L;
      IdentityRecordPublisher identityPublisher =
          new IdentityRecordPublisher(ident, meshRudpPort, meshRudpPort, role.name(), extraCaps);
      IndexAnnouncementPublisher indexPublisher =
          new IndexAnnouncementPublisher(li, ident, catalogVisibility);
      // Phones join as CLIENT leaves: announce the peer topic so holders can be found, but never
      // the bootstrap topic (that flag is for dedicated relays). With a remote IceBridge the
      // forwarder owns the UDP endpoint, so there is nothing of ours to announce.
      da =
          new DhtAdvertiser(
              identityPublisher,
              indexPublisher,
              DHT_ADVERTISE_INTERVAL_SEC,
              () -> btEngine,
              srv != null,
              false,
              permitted);
      requirePermitted(permitted);
      da.start();
      LOG.info("AndroidRelayStack: DhtAdvertiser started");
      LOG.info(
          "AndroidRelayStack: discovery and publication workers scheduled in "
              + elapsedMs(phaseNs)
              + "ms");

      // All three schedulers begin immediately on their own workers. Discovery
      // still authenticates peers, and the sync still signs registration, but
      // network round trips must not hold up search transport readiness.

      if (li == null || karmaCache == null || pd == null || ident == null || tr == null) {
        throw new IllegalStateException("Wiring inputs must be non-null");
      }
      requirePermitted(permitted);
      AndroidSearchEngines.local().localIndex(li).karmaCache(karmaCache);
      AndroidSearchEngines.distributed()
          .localIndex(li)
          .peerDirectory(pd)
          .identity(ident)
          .searchTransport(tr);
      LOG.info(
          "AndroidRelayStack: LOCAL and DISTRIBUTED search engines wired"
              + " LocalIndex.size="
              + li.size()
              + " remoteIceBridge="
              + useRemote
              + " meshRudp="
              + meshRudpPort);
      LOG.info("AndroidRelayStack: search wiring ready in " + elapsedMs(startupNs) + "ms");

      AndroidRelayStack stack = null;
      // Healthy CLIENT leaves promote to capped forwarders (Gnutella ultrapeer
      // promotion); USE_REMOTE stacks have no local sessions and stay leaves.
      if (role == IceBridgeConfig.Role.CLIENT && LeafPromotionManager.promotionEnabledByEnv()) {
        final LocalRelay promotionServer = srv;
        final IncomingSearchRequestHandler promotionHandler = ih;
        final long promotionStartMs = SystemClock.elapsedRealtime();
        promotion =
            new LeafPromotionManager(
                ConnectivityDetector.instance()::isConnectable,
                () -> promotionServer != null ? promotionServer.sessionCount() : 0,
                () -> SystemClock.elapsedRealtime() - promotionStartMs,
                permitted);
        promotion.addTarget(promotionHandler);
        promotion.start();
      }

      stack =
          new AndroidRelayStack(
              li,
              ident,
              srv,
              cl,
              tr,
              ss,
              ih,
              pd,
              prs,
              pds,
              lanBeacon,
              da,
              ks,
              kcs,
              promotion,
              btEngine,
              indexer,
              endorsementListener,
              karmaWriter,
              karmaCache,
              active,
              permitted);
      li = null;
      srv = null;
      cl = null;
      tr = null;
      ih = null;
      pd = null;
      prs = null;
      pds = null;
      lanBeacon = null;
      da = null;
      ks = null;
      kcs = null;
      promotion = null;
      LOG.info("AndroidRelayStack: started successfully");
      return stack;
    } catch (Throwable t) {
      observer.failed(t);
      active.set(false);
      PublicationOwners failed =
          new PublicationOwners(da, kcs, endorsementListener, karmaWriter, ks);
      failed.stop();
      LOG.warn("Failed to start AndroidRelayStack", t);
      if (AndroidSearchEngines.distributed().searchTransport() == tr) {
        AndroidSearchEngines.distributed().searchTransport(null).peerDirectory(null);
      }
      if (AndroidSearchEngines.distributed().karmaChainWriter() == karmaWriter) {
        AndroidSearchEngines.distributed().karmaChainWriter(null);
      }
      if (ih != null)
        try {
          ih.stop();
        } catch (Throwable ignored) {
        }
      if (tr != null)
        try {
          tr.close();
        } catch (Throwable ignored) {
        }
      if (cl != null)
        try {
          cl.close();
        } catch (Throwable ignored) {
        }
      if (srv != null)
        try {
          srv.close();
        } catch (Throwable failure) {
          LOG.warn("Error closing relay after failed startup", failure);
        }
      if (indexer != null) {
        BTEngineListenerChain.remove(btEngine, indexer);
        indexer.close();
      }
      if (endorsementListener != null) BTEngineListenerChain.remove(btEngine, endorsementListener);
      if (promotion != null) promotion.stop();
      IceBridgeHostCache.getInstance().setPingProber(null);
      if (pds != null)
        try {
          pds.stop();
        } catch (Throwable ignored) {
        }
      if (lanBeacon != null) lanBeacon.close();
      if (prs != null)
        try {
          prs.close();
        } catch (Throwable ignored) {
        }
      retirePublications(failed);
      if (karmaCache != null) karmaCache.close();
      return null;
    }
  }

  private static long elapsedMs(long sinceNs) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - sinceNs);
  }

  private AndroidRelayStack(
      AndroidLocalIndex localIndex,
      IdentityKeys identity,
      LocalRelay server,
      IceBridgeClient client,
      IceBridgeSearchTransport transport,
      RelaySearchService searchService,
      IncomingSearchRequestHandler incomingHandler,
      PeerDirectory peerDirectory,
      PeerRegistrySync peerRegistrySync,
      PeerDiscoveryScheduler peerDiscoveryScheduler,
      AndroidLanBeacon lanBeacon,
      DhtAdvertiser dhtAdvertiser,
      KarmaChainStore karmaStore,
      KarmaChainCommitScheduler karmaScheduler,
      LeafPromotionManager leafPromotion,
      BTEngine btEngine,
      AndroidSharedTorrentIndexer indexer,
      KarmaEndorsementTrigger endorsementListener,
      KarmaChainWriter karmaWriter,
      PeerKarmaCache karmaCache,
      AtomicBoolean active,
      BooleanSupplier permitted) {
    this.localIndex = localIndex;
    this.identity = identity;
    this.server = server;
    this.client = client;
    this.transport = transport;
    this.searchService = searchService;
    this.incomingHandler = incomingHandler;
    this.peerDirectory = peerDirectory;
    this.peerRegistrySync = peerRegistrySync;
    this.peerDiscoveryScheduler = peerDiscoveryScheduler;
    this.lanBeacon = lanBeacon;
    this.publications =
        new PublicationOwners(
            dhtAdvertiser, karmaScheduler, endorsementListener, karmaWriter, karmaStore);
    this.leafPromotion = leafPromotion;
    this.btEngine = btEngine;
    this.indexer = indexer;
    this.endorsementListener = endorsementListener;
    this.karmaWriter = karmaWriter;
    this.karmaCache = karmaCache;
    this.active = active;
    this.permitted = permitted;
  }

  /** The currently running stack, or {@code null} when IceBridge is not up. */
  public static AndroidRelayStack live() {
    return live;
  }

  /**
   * Whether the publication workers of a closed stack are still draining, which makes {@link
   * #start} refuse a new stack until they are done.
   */
  static boolean retiring() {
    synchronized (START_LOCK) {
      return retiringPublications != null;
    }
  }

  /**
   * Returns the shared-torrents index used by this stack. It is owned by the application and stays
   * open when the stack closes.
   *
   * @return the local index
   */
  public AndroidLocalIndex localIndex() {
    return localIndex;
  }

  /**
   * Returns the node identity keys this stack uses to sign and identify itself.
   *
   * @return the identity keys
   */
  public IdentityKeys identity() {
    return identity;
  }

  /**
   * Returns the in-process IceBridge server.
   *
   * @return the server
   */
  public LocalRelay server() {
    return server;
  }

  /** Control client (local embedded or USE_REMOTE). May be null after close. */
  public IceBridgeClient client() {
    return client;
  }

  /**
   * Returns the transport that sends searches over the IceBridge mesh.
   *
   * @return the search transport
   */
  public IceBridgeSearchTransport transport() {
    return transport;
  }

  /**
   * Returns the service that runs searches against the relay network and the local index.
   *
   * @return the search service
   */
  public RelaySearchService searchService() {
    return searchService;
  }

  /**
   * Returns the directory of discovered peers and their trust scores.
   *
   * @return the peer directory
   */
  public PeerDirectory peerDirectory() {
    return peerDirectory;
  }

  /**
   * Fetches {@code peerPub}'s public shared-torrent catalog over the IceBridge mesh on {@code
   * MeshProtocolId.CATALOG}: the same signed request the desktop relay control API exposes as
   * {@code GET /catalog}. A {@link CatalogBrowser} is not thread-safe, so calls are serialized
   * here; this method blocks and must be invoked off the UI thread. Returns an empty list when the
   * stack is not up, the peer does not share its catalog, or the peer does not answer within {@code
   * timeoutMs}.
   */
  public java.util.List<com.frostwire.search.relay.RemoteIndexFetcher.RemoteTorrentEntry>
      browseCatalog(byte[] peerPub, int timeoutMs) {
    IceBridgeSearchTransport t = transport;
    IdentityKeys id = identity;
    if (t == null || id == null || peerPub == null || peerPub.length != 32) {
      return java.util.Collections.emptyList();
    }
    synchronized (CATALOG_BROWSE_LOCK) {
      return new CatalogBrowser(id, t).fetchCatalog(peerPub, timeoutMs);
    }
  }

  /** True when the mesh transport is up, so a catalog browse can be attempted. */
  public boolean canBrowseCatalog() {
    return transport != null && identity != null;
  }

  private static int readConfiguredRudpPort() {
    return readConfiguredPort(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT, 0);
  }

  private static int readConfiguredPort(String prefKey, int fallback) {
    try {
      ConfigurationManager cm = ConfigurationManager.instance();
      String raw = cm.getString(prefKey);
      return IceBridgePortPreferences.configuredPort(
          raw, Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT.equals(prefKey), fallback);
    } catch (Throwable ignored) {
    }
    return fallback;
  }

  private static IceBridgeConfig.Role readConfiguredRole() {
    try {
      String raw = ConfigurationManager.instance().getString(Constants.PREF_KEY_ICEBRIDGE_ROLE);
      if (raw != null && !raw.isEmpty()) {
        return IceBridgeConfig.Role.valueOf(raw.trim().toUpperCase(java.util.Locale.US));
      }
    } catch (Throwable ignored) {
    }
    // Default to full participation (BOTH): originate, answer from the local index, and relay.
    return IceBridgeConfig.Role.BOTH;
  }

  /** icebridge-remote.txt: line1=url, line2=token (optional). */
  private static String[] readRemoteConfigLines(File file) throws java.io.IOException {
    java.util.ArrayList<String> lines = new java.util.ArrayList<>();
    try (java.io.BufferedReader r =
        new java.io.BufferedReader(
            new java.io.InputStreamReader(
                new java.io.FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) {
          continue;
        }
        lines.add(line);
      }
    }
    return lines.toArray(new String[0]);
  }

  /**
   * Schedule indexing for every transfer currently known to {@link TransferManager}. Safe to call
   * multiple times.
   */
  private static java.util.List<BTDownload> liveTransferDownloads() {
    java.util.ArrayList<BTDownload> existing = new java.util.ArrayList<>();
    for (Transfer t : TransferManager.instance().getTransfers()) {
      if (t instanceof UIBittorrentDownload) {
        BTDownload dl = ((UIBittorrentDownload) t).getDl();
        if (dl != null) {
          existing.add(dl);
        }
      }
    }
    return existing;
  }

  private static void reindexExistingTransfers(AndroidSharedTorrentIndexer indexer, String phase) {
    if (indexer == null) {
      return;
    }
    try {
      java.util.List<BTDownload> existing = liveTransferDownloads();
      for (BTDownload download : existing) {
        indexer.downloadAdded(null, download);
      }
      int indexSize = -1;
      try {
        if (AndroidSearchEngines.local().localIndex() != null) {
          indexSize = AndroidSearchEngines.local().localIndex().size();
        }
      } catch (Throwable ignored) {
      }
      LOG.info(
          "AndroidRelayStack: reindex ("
              + phase
              + ") scheduled for "
              + existing.size()
              + " transfer(s); LocalIndex.size="
              + indexSize);
    } catch (Throwable t) {
      LOG.warn("AndroidRelayStack: reindex (" + phase + ") failed", t);
    }
  }

  private static void requirePermitted(BooleanSupplier permitted) {
    if (!permitted.getAsBoolean()) {
      throw new IllegalStateException("Public participation was revoked during startup");
    }
  }

  /** Immediate, nonblocking denial while owned sockets/jobs are closed off main. */
  public void deactivate() {
    active.set(false);
    publications.stop();
    incomingHandler.stop();
    transport.close();
    if (AndroidSearchEngines.distributed().searchTransport() == transport) {
      AndroidSearchEngines.distributed().searchTransport(null).peerDirectory(null);
    }
    if (AndroidSearchEngines.distributed().karmaChainWriter() == karmaWriter) {
      AndroidSearchEngines.distributed().karmaChainWriter(null);
    }
  }

  @Override
  public void close() {
    deactivate();
    if (!cleanupStarted.compareAndSet(false, true)) return;
    if (SystemUtils.isUIThread()) {
      CLEANUP.execute(this::closeBlocking);
    } else {
      closeBlocking();
    }
  }

  private void closeBlocking() {
    synchronized (START_LOCK) {
      if (live != this) {
        LOG.warn("AndroidRelayStack.close() ignored — not the live instance");
        return;
      }
    }
    LOG.info("AndroidRelayStack: shutting down...");
    // Close public endpoints before waiting for native index work or scheduled providers.
    try {
      client.close();
    } catch (Throwable t) {
      LOG.warn("Error closing client", t);
    }
    try {
      if (server != null) server.close();
    } catch (Throwable t) {
      LOG.warn("Error closing server", t);
    }
    IceBridgeHostCache hostCache = IceBridgeHostCache.getInstance();
    hostCache.setPingProber(null);
    // Writes are coalesced; persist this run's pings now, Android rarely runs JVM shutdown hooks.
    hostCache.flush();
    BTEngineListenerChain.remove(btEngine, indexer);
    BTEngineListenerChain.remove(btEngine, endorsementListener);
    indexer.close();
    try {
      if (leafPromotion != null) leafPromotion.stop();
    } catch (Throwable t) {
      LOG.warn("Error stopping LeafPromotionManager", t);
    }
    try {
      peerDiscoveryScheduler.stop();
    } catch (Throwable t) {
      LOG.warn("Error stopping PeerDiscoveryScheduler", t);
    }
    try {
      if (lanBeacon != null) lanBeacon.close();
    } catch (Throwable t) {
      LOG.warn("Error closing AndroidLanBeacon", t);
    }
    try {
      peerRegistrySync.close();
    } catch (Throwable t) {
      LOG.warn("Error closing PeerRegistrySync", t);
    }
    retirePublications(publications);
    karmaCache.close();
    LOG.info("AndroidRelayStack: endpoints closed (LocalIndex kept open)");
    synchronized (START_LOCK) {
      if (live == this) live = null;
    }
  }

  private static void retirePublications(PublicationOwners owners) {
    owners.stop();
    synchronized (START_LOCK) {
      if (retiringPublications == owners) return;
      if (retiringPublications != null)
        throw new IllegalStateException("Previous publication owner still retiring");
      retiringPublications = owners;
    }
    if (owners.closeWhenDrained(PUBLICATION_DRAIN_SECONDS, TimeUnit.SECONDS)) {
      synchronized (START_LOCK) {
        retiringPublications = null;
      }
      return;
    }
    LOG.warn(
        "AndroidRelayStack: deferring store close and replacement startup until publication workers drain");
    synchronized (START_LOCK) {
      retirementTask =
          CLEANUP.scheduleWithFixedDelay(
              AndroidRelayStack::retryRetirement, 1, 1, TimeUnit.SECONDS);
    }
  }

  private static void retryRetirement() {
    PublicationOwners owners;
    synchronized (START_LOCK) {
      owners = retiringPublications;
    }
    if (owners != null && owners.closeWhenDrained(0, TimeUnit.NANOSECONDS)) {
      synchronized (START_LOCK) {
        if (retiringPublications == owners) {
          retirementTask.cancel(false);
          retirementTask = null;
          retiringPublications = null;
        }
      }
    }
  }

  /** Java owners borrow the store; revocation never implies that their provider calls returned. */
  static final class PublicationOwners {
    private final DhtAdvertiser advertiser;
    private final KarmaChainCommitScheduler scheduler;
    private final KarmaEndorsementTrigger trigger;
    private final KarmaChainWriter writer;
    private final KarmaChainStore store;
    private boolean storeClosed;

    PublicationOwners(
        DhtAdvertiser advertiser,
        KarmaChainCommitScheduler scheduler,
        KarmaEndorsementTrigger trigger,
        KarmaChainWriter writer,
        KarmaChainStore store) {
      this.advertiser = advertiser;
      this.scheduler = scheduler;
      this.trigger = trigger;
      this.writer = writer;
      this.store = store;
    }

    void stop() {
      if (advertiser != null) advertiser.stop();
      if (scheduler != null) scheduler.stop();
      if (trigger != null) trigger.close();
      if (writer != null) writer.close();
    }

    synchronized boolean closeWhenDrained(long timeout, TimeUnit unit) {
      if (storeClosed) return true;
      long deadline = System.nanoTime() + unit.toNanos(timeout);
      try {
        if (trigger != null
            && !trigger.awaitStopped(
                Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (scheduler != null
            && !scheduler.awaitStopped(
                Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (writer != null
            && !writer.awaitStopped(
                Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (advertiser != null
            && !advertiser.awaitStopped(
                Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (store != null) store.close();
        storeClosed = true;
        return true;
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        return false;
      } catch (Throwable failure) {
        LOG.warn("AndroidRelayStack: publication drain/store close failed", failure);
        return false;
      }
    }
  }
}
