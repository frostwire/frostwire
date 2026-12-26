/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.bittorrent;

import static com.frostwire.jlibtorrent.alerts.AlertType.*;

import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.concurrent.concurrent.ThreadExecutor;
import com.frostwire.i2p.EmbeddedI2pRunner;
import com.frostwire.i2p.dht.I2pDht;
import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.alerts.*;
import com.frostwire.jlibtorrent.swig.*;
import com.frostwire.platform.FileSystem;
import com.frostwire.platform.Platforms;
import com.frostwire.search.torrent.TorrentCrawledSearchResult;
import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import com.frostwire.util.StaleJlibtorrentCopies;
import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;

/**
 * The process-wide FrostWire BitTorrent engine: a jlibtorrent {@code SessionManager} configured
 * from the {@link BTContext} the host application publishes in {@link #ctx}. It builds the
 * libtorrent settings (including I2P, NAT-PMP and memory profile), adds and restores downloads,
 * persists session state and per-torrent resume data in {@link BTContext#homeDir}, and notifies a
 * single {@link BTEngineListener}. Obtain the instance with {@code BTEngine.getInstance()} once
 * {@link #ctx} is set, or {@link #getInstanceIfReady()} when the caller must not wait.
 *
 * @author gubatron
 * @author aldenml
 */
public final class BTEngine extends SessionManager {
  private static final Logger LOG = Logger.getLogger(BTEngine.class);
  private static final int[] INNER_LISTENER_TYPES =
      new int[] {
        ADD_TORRENT.swig(),
        METADATA_RECEIVED.swig(),
        I2P.swig(),
        LISTEN_SUCCEEDED.swig(),
        LISTEN_FAILED.swig(),
        EXTERNAL_IP.swig(),
        FASTRESUME_REJECTED.swig(),
        DHT_BOOTSTRAP.swig(),
        TORRENT_LOG.swig(),
        PEER_LOG.swig(),
        AlertType.LOG.swig()
      };
  private static final String TORRENT_ORIG_PATH_KEY = "torrent_orig_path";
  private static final String STATE_VERSION_KEY = "state_version";
  // this constant only changes when the libtorrent settings_pack ABI is
  // incompatible with the previous version. It should only happen from
  // time to time, not in every version
  private static final String STATE_VERSION_VALUE = "1.2.0.6";
  private static final CountDownLatch ctxSetupLatch = new CountDownLatch(1);

  // volatile: set by the startup thread, read by UI threads through getInstanceIfReady()
  /**
   * Start-up configuration. The host application assigns it (and then calls {@link
   * #onCtxSetupComplete()}) before the engine is used; it is {@code volatile} because UI threads
   * read it through {@link #getInstanceIfReady()} while the startup thread sets it.
   */
  public static volatile BTContext ctx;

  private final InnerListener innerListener;

  /** Routes torrent alerts to their download, through one session listener (GitHub #1441). */
  private final TorrentAlertRouter<torrent_handle> downloadAlerts =
      new TorrentAlertRouter<>(TorrentAlertRouter.NATIVE_HANDLES);

  /** Each torrent's extra data by canonical hash, shared by all of its BTDownloads. */
  private final Map<String, Map<String, String>> downloadExtras = new ConcurrentHashMap<>();

  /** What {@link #originalWebSeeds} returns, by canonical hash. Never written anywhere. */
  private final Map<String, List<String>> originalWebSeeds = new ConcurrentHashMap<>();

  /**
   * Every web seed {@link IpfsTransfers} gave to any torrent since the start, without its last
   * slash. Never written anywhere, and never forgotten: a copy can be made of a torrent that is
   * just being removed, or that nobody recognizes by the hash it was asked for with.
   */
  private final Set<String> addedWebSeeds = ConcurrentHashMap.newKeySet();

  /**
   * Held while a download saves its resume data (check that its torrent isn't being removed, then
   * write) and while a removal marks its torrent, so a save that already passed the check finishes
   * before the removal deletes the resume files, and later ones see the mark. Saves all run on the
   * alert thread, so this lock is never contended between saves (frostwire#1496).
   */
  final Object resumeDataLock = new Object();

  /**
   * Canonical hashes of the torrents being removed. All BTDownloads of a torrent check it: an
   * update makes a second one that hears the same save alerts. Cleared when the torrent is added
   * again.
   */
  private final Set<String> removedTorrents = ConcurrentHashMap.newKeySet();

  /** Marks a torrent as being removed; callers hold {@link #resumeDataLock}. */
  void markRemoved(String infoHash) {
    if (infoHash != null) {
      removedTorrents.add(infoHash);
      reAddAlertsToSwallow.remove(infoHash);
      forgetNetworkMode(infoHash);
    }
  }

  /** Whether the torrent is being removed, so its resume data must not be written again. */
  boolean isRemoved(String infoHash) {
    return infoHash != null && removedTorrents.contains(infoHash);
  }

  /** Guards the session .torrent files, see {@link #ensureResumeTorrentFile}. */
  private final Object resumeTorrentLock = new Object();

  /** Runs just before {@link #ensureResumeTorrentFile} writes; tests interleave a writer here. */
  volatile Runnable beforeResumeTorrentBackfill = () -> {};

  /**
   * Runs just before {@link #applyNetworkPolicy} records a hold; tests remove the torrent here, as
   * a removal on another thread can between the mode read and the hold.
   */
  volatile Runnable beforeNetworkHold = () -> {};

  /**
   * Runs in {@link #captureResumeData} after it listens and before it asks; tests queue an older
   * save and a pause here (frostwire/frostwire#1718).
   */
  volatile Runnable beforeResumeCapture = () -> {};

  /**
   * The per-torrent network choice (frostwire/frostwire#1304). Memory-only reads and writes, safe
   * on the EDT; the file is read in {@link #start()} and written on {@link #networkPolicyQueue} and
   * on shutdown.
   */
  private volatile TorrentNetworkPolicyStore networkPolicy;

  /**
   * Torrents whose network mode the user chose as Mixed while adding them, until they are added.
   * Mixed is not stored (it is the default mode), so without this a Mixed choice would be taken for
   * "no choice" and replaced by the default for new torrents.
   */
  private final Set<String> explicitMixedChoices = ConcurrentHashMap.newKeySet();

  /**
   * Canonical hashes of magnets whose metadata is being fetched over I2P only right now: they count
   * as I2P only torrents (held back without I2P) although the policy store does not know them.
   */
  private final Set<String> i2pMetadataFetches = ConcurrentHashMap.newKeySet();

  /** Canonical hash to why an I2P only torrent is paused by the engine. */
  private final Map<String, String> networkBlocked = new ConcurrentHashMap<>();

  /**
   * The live {@link BTDownload}s of each torrent by canonical hash (the engine makes one on each
   * update; the rows of the UI hold them). When a torrent is removed and added again to change its
   * network flags, they all move to the new libtorrent handle, see {@link #reAddWithNetworkMode}.
   */
  private final Map<String, Set<BTDownload>> liveDownloads = new ConcurrentHashMap<>();

  /** Canonical hashes being removed and added again for a network mode change right now. */
  private final Set<String> reAdding = ConcurrentHashMap.newKeySet();

  /** The add alerts of those re-adds that must not announce a new download: it is the same one. */
  private final Set<String> reAddAlertsToSwallow = ConcurrentHashMap.newKeySet();

  /** How long a network mode change waits for libtorrent's resume data and removal alerts. */
  static volatile long RE_ADD_WAIT_MS = 15_000;

  /**
   * Whether the I2P router in use (built-in or third-party) is usable for I2P only torrents, fed by
   * the periodic check ({@link #i2pCheck}) and libtorrent's I2P alerts.
   */
  private final com.frostwire.i2p.I2pAvailability i2pAvailability =
      new com.frostwire.i2p.I2pAvailability();

  /**
   * The I2P only torrents this engine paused because I2P became unusable while they were running;
   * only they are resumed when it is usable again. Loaded at start, written in the background.
   */
  private volatile I2pHoldStore i2pHolds;

  /**
   * Whether FrostWire's built-in router has its client tunnels up, while the engine uses it; null
   * when the engine uses a third-party router (or none). Set by the built-in router's controller.
   */
  private static volatile java.util.function.BooleanSupplier builtinI2pReadiness;

  /** How long a third-party router must answer before it is usable (libtorrent says nothing). */
  static volatile long I2P_CONFIRM_EXTERNAL_MS = 20_000;

  /** How long the built-in router's tunnels must be up before it is usable. */
  static volatile long I2P_CONFIRM_BUILTIN_MS = 5_000;

  /** How often the router is checked while it is not usable. */
  static volatile long I2P_CHECK_MS = 5_000;

  /** How often the router is checked while it is usable (a SAM HELLO, cheap for any router). */
  static volatile long I2P_CHECK_USABLE_MS = 30_000;

  /** How long a check waits for the router's SAM bridge to answer. */
  static volatile int I2P_PROBE_TIMEOUT_MS = 3_000;

  private final I2pDht i2pDht = new I2pDht(this::i2pDownloads);
  private long i2pGeneration;
  private boolean i2pDhtStarted;

  /** The user's DHT setting. libtorrent may still be starting its DHT when it is on. */
  private volatile boolean dhtWanted;

  private final Object i2pMonitorLock = new Object();
  private java.util.concurrent.ScheduledExecutorService i2pMonitor;
  private java.util.concurrent.ScheduledFuture<?> i2pNextCheck;

  /** Runs everything about the network policy that touches the file or libtorrent. */
  private final ExecutorService networkPolicyQueue =
      ExecutorsHelper.newProcessingQueue("BTEngine-NetworkPolicy");

  private final Queue<RestoreDownloadTask> restoreDownloadsQueue;
  private volatile BTEngineListener listener;

  // Cached paused state to avoid blocking EDT calls
  private final PausedStateCache cachedPausedState = new PausedStateCache();

  // The limits and DHT state the Options window shows, for the same reason
  private final SessionLimitsCache limitsCache = new SessionLimitsCache(this::readSessionLimits);

  // Last externally-visible IP reported by libtorrent (external_ip alert).
  // Used to skip our own hairpinned endpoint during peer discovery. Null
  // until the first alert; can change on network rebinding (read fresh).
  private volatile String lastExternalIp;

  // Store priorities for V2-only torrents that are added as paused and need priority application
  // when ADD_TORRENT alert fires
  private final Map<String, Priority[]> pendingV2TorrentPriorities = new HashMap<>();
  private static final long PENDING_SOURCE_TTL_MS = 2 * 60_000L;
  private static final int MAX_PENDING_SOURCE_PEERS = 256;
  private final LinkedHashMap<String, PendingSourcePeer> pendingSourcePeers = new LinkedHashMap<>();
  // Settings are often applied on the Swing EDT; the session state is written on this queue.
  private final SessionStateSaver stateSaver =
      new SessionStateSaver(
          this::saveSettings, ExecutorsHelper.newProcessingQueue("BTEngine-SaveSessionState"));

  private BTEngine() {
    super(false);
    this.innerListener = new InnerListener();
    this.restoreDownloadsQueue = new LinkedList<>();
    // Registered for the engine's lifetime, like the per-download listeners it replaces.
    addListener(new DownloadAlertListener());
  }

  /** Sends the alerts of {@code th} that {@link BTDownload} handles to {@code listener}. */
  void addDownloadListener(TorrentHandle th, AlertListener listener) {
    downloadAlerts.add(th.swig(), listener);
  }

  void removeDownloadListener(AlertListener listener) {
    downloadAlerts.remove(listener);
  }

  /**
   * The extra data of the torrent with canonical hash {@code infoHash}, the same map for all of its
   * downloads; {@code load} reads it the first time. Without a hash it can't be shared.
   */
  Map<String, String> downloadExtra(String infoHash, Supplier<Map<String, String>> load) {
    return infoHash == null
        ? load.get()
        : downloadExtras.computeIfAbsent(infoHash, h -> load.get());
  }

  /**
   * The web seeds a torrent had before {@link IpfsTransfers} put the user's gateway among them, or
   * null when it never did. libtorrent only takes web seeds when a torrent is added, so nothing
   * else changes them.
   */
  List<String> originalWebSeeds(TorrentHandle th) {
    String hash = canonicalInfoHash(th);
    return hash == null ? null : originalWebSeeds.get(hash);
  }

  /**
   * Call it before each change of a torrent's web seeds.
   *
   * @param original the ones it had before the first change; only the first call counts
   * @param added the ones it is about to get, some of which can be original ones that come back
   */
  void keepOriginalWebSeeds(TorrentHandle th, List<String> original, Collection<String> added) {
    originalWebSeeds.putIfAbsent(canonicalInfoHash(th), original);
    for (String url : added) {
      if (!original.contains(url)) {
        addedWebSeeds.add(withoutLastSlash(url));
      }
    }
  }

  /** libtorrent adds a slash to the web seeds of a torrent with several files. */
  private static String withoutLastSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  /** Whether {@link #ownWebSeeds} can answer anything but what it is asked with. */
  boolean webSeedsWereChanged() {
    return !addedWebSeeds.isEmpty() || !originalWebSeeds.isEmpty();
  }

  /**
   * The web seeds for a copy of a torrent that leaves the session (resume data, magnet links,
   * .torrent copies): the ones it had before {@link IpfsTransfers} changed them, while that is
   * known, and never one that was added, whatever the torrent. The address of the user's gateway is
   * the user's own business, and the next start begins from what was there before.
   *
   * @param canonicalHash the torrent's hash, or null when it can't be told
   * @param webSeeds what libtorrent has, read before asking this
   */
  List<String> ownWebSeeds(String canonicalHash, List<String> webSeeds) {
    List<String> original = canonicalHash == null ? null : originalWebSeeds.get(canonicalHash);
    List<String> own = new ArrayList<>(original != null ? original : webSeeds);
    own.removeIf(url -> addedWebSeeds.contains(withoutLastSlash(url)));
    return own;
  }

  /** Leaves a copy of a torrent's metadata with {@link #ownWebSeeds}; false if it had them. */
  private boolean keepOwnWebSeeds(TorrentInfo copy) {
    List<String> webSeeds = new ArrayList<>();
    copy.webSeeds().forEach(seed -> webSeeds.add(seed.url()));
    List<String> own = ownWebSeeds(canonicalInfoHash(copy), webSeeds);
    if (own.equals(webSeeds)) {
      return false;
    }
    List<WebSeedEntry> entries = new ArrayList<>();
    own.forEach(url -> entries.add(new WebSeedEntry(url)));
    copy.setWebSeeds(entries);
    return true;
  }

  /** libtorrent's resume data of a torrent, with {@link #ownWebSeeds}. */
  entry resumeData(String canonicalHash, add_torrent_params params) {
    entry data = add_torrent_params.write_resume_data(params);
    List<String> webSeeds = Vectors.string_vector2list(params.get_url_seeds());
    List<String> own = ownWebSeeds(canonicalHash, webSeeds);
    if (!own.equals(webSeeds)) {
      data.dict().put("url-list", Entry.fromList(own).swig());
    }
    return data;
  }

  /** Drops a removed torrent's extra data, so adding it again starts from its resume file. */
  void forgetDownloadExtra(Map<String, String> extra) {
    downloadExtras.values().removeIf(shared -> shared == extra);
  }

  /**
   * Returns the engine, waiting until the startup code has set up {@link #ctx}. Never call this
   * from the UI thread (Swing EDT, Android main thread): before setup it parks the caller for as
   * long as startup takes. UI code uses {@link #getInstanceIfReady()}.
   */
  public static BTEngine getInstance() {
    if (ctx == null) {
      try {
        ctxSetupLatch.await();
      } catch (InterruptedException e) {
        LOG.error(e.getMessage(), e);
      }
      if (ctx == null && Loader.INSTANCE.isRunning()) {
        throw new IllegalStateException("BTContext can't be null");
      }
    }
    return Loader.INSTANCE;
  }

  /**
   * Returns the engine once the startup code has set up {@link #ctx}, or {@code null} before that.
   * Never waits, so UI refreshers can call it and show a neutral "not connected yet" state until
   * the engine is ready.
   */
  public static BTEngine getInstanceIfReady() {
    return ctx != null ? Loader.INSTANCE : null;
  }

  /**
   * Releases the threads waiting for {@link #ctx} to be ready. The host application calls it right
   * after it has filled in the context; {@link #stop()} also calls it if the context was never set
   * so that waiters do not hang.
   */
  public static void onCtxSetupComplete() {
    ctxSetupLatch.countDown();
  }

  // this is here until we have a properly done OS utils.
  private static String escapeFilename(String s) {
    return s.replaceAll("[\\\\/:*?\"<>|\\[\\]]+", "_");
  }

  /**
   * The DHT routers the session bootstraps from, as {@code host:port} separated by commas. Created
   * trackerless torrents embed them as their {@code nodes} (BEP 5).
   */
  public static String dhtBootstrapNodes() {
    return "dht.libtorrent.org:25401"
        + ","
        + "router.bittorrent.com:6881"
        + ","
        + "dht.transmissionbt.com:6881"
        + ","
        +
        // for DHT IPv6
        "router.silotis.us:6881";
  }

  private static SettingsPack defaultSettings() {
    SettingsPack sp = new SettingsPack();
    // sp.broadcastLSD(true); //setting was deprecated/removed on libtorrent 1.2.4 (Feb 10th 2020)
    sp.validateHttpsTrackers(false);
    // TODO(maintainer, privacy): libtorrent 2.1 has WebTorrent built in and, unless told otherwise,
    // contacts Google's STUN server (SettingsPack.DEFAULT_WEBTORRENT_STUN_SERVER,
    // stun.l.google.com:19302) when a torrent carries wss:// trackers, and accepts WebRTC peers
    // (maxWebtorrentOffers() defaults to 10). Decide whether FrostWire should ship
    // sp.maxWebtorrentOffers(0) (WebRTC off) or sp.setWebtorrentStunServer(<our own STUN server>).
    // Deliberately left at the jlibtorrent defaults until that decision is made.
    if (ctx.optimizeMemory) {
      int maxQueuedDiskBytes = sp.maxQueuedDiskBytes();
      sp.maxQueuedDiskBytes(maxQueuedDiskBytes / 2);
      int sendBufferWatermark = sp.sendBufferWatermark();
      sp.sendBufferWatermark(sendBufferWatermark / 2);
      sp.activeDownloads(4);
      sp.activeSeeds(4);
      sp.maxPeerlistSize(200);
      // sp.setGuidedReadCache(true);
      sp.tickInterval(1000);
      sp.inactivityTimeout(60);
      sp.seedingOutgoingConnections(false);
      sp.connectionsLimit(200);
    } else {
      sp.activeDownloads(10);
      sp.activeSeeds(10);
    }
    return sp;
  }

  static void applyContextSettings(SettingsPack sp, BTContext ctx) {
    sp.natpmpGateway(ctx.natpmpGateway != null ? ctx.natpmpGateway : "");
    sp.natpmpLeaseDuration(ctx.natpmpLeaseDuration);
    sp.allowMultipleConnectionsPerPid(ctx.allowMultipleConnectionsPerPid);
  }

  /** Returns the listener that receives engine events, or {@code null} when none is set. */
  public BTEngineListener getListener() {
    return listener;
  }

  /** Publishes a new listener; callbacks already using an older snapshot may finish. */
  public synchronized void setListener(BTEngineListener listener) {
    this.listener = listener;
  }

  /**
   * See com.frostwire.android.gui.MainApplication#onCreate() for `ctx.interfaces` and the rest of
   * the context
   */
  @Override
  public void start() {
    // jlibtorrent 2.0.12.9 and older left a copy of the native library per start; see the class.
    StaleJlibtorrentCopies.deleteInBackground();
    loadNetworkPolicy();
    loadI2pHolds();
    SessionParams params = loadSettings();
    settings_pack sp = params.swig().getSettings();
    sp.set_str(settings_pack.string_types.listen_interfaces.swigValue(), ctx.interfaces);
    sp.set_int(settings_pack.int_types.max_retry_port_bind.swigValue(), ctx.retries);
    sp.set_str(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), dhtBootstrapNodes());
    sp.set_int(settings_pack.int_types.active_limit.swigValue(), 2000);
    sp.set_int(settings_pack.int_types.stop_tracker_timeout.swigValue(), 0);
    sp.set_int(settings_pack.int_types.alert_queue_size.swigValue(), 5000);
    dhtWanted = ctx.enableDht;
    sp.set_bool(settings_pack.bool_types.enable_dht.swigValue(), ctx.enableDht);
    applyContextSettings(new SettingsPack(sp), ctx);
    // sp.set_bool(settings_pack.bool_types.upnp_ignore_nonrouters.swigValue(), true); // will be
    // dropped in libtorrent 1.2.4.0 (Feb 10th 2020)
    if (ctx.optimizeMemory) {
      sp.set_bool(settings_pack.bool_types.enable_ip_notifier.swigValue(), false);
    }
    // NOTE: generate_fingerprint needs a tag number between 0 and 19, otherwise it returns an
    // invalid character that makes the app crash on android
    String fwFingerPrint =
        libtorrent.generate_fingerprint(
            "FW", ctx.version[0], ctx.version[1], ctx.version[2], ctx.version[3] % 10);
    sp.set_str(settings_pack.string_types.peer_fingerprint.swigValue(), fwFingerPrint);
    String userAgent =
        String.format(
            Locale.ENGLISH,
            "FrostWire/%d.%d.%d libtorrent/%s",
            ctx.version[0],
            ctx.version[1],
            ctx.version[2],
            libtorrent.version());
    sp.set_str(settings_pack.string_types.user_agent.swigValue(), userAgent);
    LOG.info(
        "Peer Fingerprint: " + sp.get_str(settings_pack.string_types.peer_fingerprint.swigValue()));
    LOG.info("User Agent: " + sp.get_str(settings_pack.string_types.user_agent.swigValue()));

    // I2P Configuration
    if (ctx.i2pEnabled && ctx.i2pHostname != null && !ctx.i2pHostname.isEmpty()) {
      sp.set_str(settings_pack.string_types.i2p_hostname.swigValue(), ctx.i2pHostname);
      sp.set_int(settings_pack.int_types.i2p_port.swigValue(), ctx.i2pPort);
      sp.set_bool(settings_pack.bool_types.allow_i2p_mixed.swigValue(), ctx.i2pAllowMixed);
      sp.set_int(settings_pack.int_types.i2p_inbound_quantity.swigValue(), ctx.i2pInboundQuantity);
      sp.set_int(
          settings_pack.int_types.i2p_outbound_quantity.swigValue(), ctx.i2pOutboundQuantity);
      sp.set_int(settings_pack.int_types.i2p_inbound_length.swigValue(), ctx.i2pInboundLength);
      sp.set_int(settings_pack.int_types.i2p_outbound_length.swigValue(), ctx.i2pOutboundLength);
      LOG.info(
          "I2P enabled: SAM bridge at "
              + ctx.i2pHostname
              + ":"
              + ctx.i2pPort
              + " (mixed mode: "
              + ctx.i2pAllowMixed
              + ")");
    } else {
      // Ensure I2P is disabled by setting empty hostname
      sp.set_str(settings_pack.string_types.i2p_hostname.swigValue(), "");
      LOG.info("I2P disabled");
    }

    try {
      super.start(params);
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }
  }

  @Override
  public void stop() {
    super.stop();
    if (ctx == null) {
      onCtxSetupComplete();
    }
  }

  @Override
  protected void onBeforeStart() {
    stateSaver.start();
    addListener(innerListener);
  }

  @Override
  protected void onAfterStart() {
    // Initialize cached paused state on start in the background thread to avoid EDT blocking
    ThreadExecutor.startThread(
        () -> {
          try {
            cachedPausedState.initialize(super.isPaused());
          } catch (Exception e) {
            // If there's an issue getting the initial state, assume it not paused
            cachedPausedState.initialize(false);
          }
          try {
            limitsCache.refresh();
          } catch (Exception e) {
            // Whoever needs them first reads them from the session
          }
        },
        "BTEngine::onAfterStart() cache BTEngine's first paused state in the background");
    startI2pMonitor();
    fireStarted();
  }

  @Override
  protected void onBeforeStop() {
    stopI2pMonitor();
    flushNetworkPolicy();
    flushI2pHolds();
    removeListener(innerListener);
    stateSaver.saveAndStop();
  }

  @Override
  protected void onAfterStop() {
    fireStopped();
  }

  @Override
  public void moveStorage(File dataDir) {
    if (swig() == null) {
      return;
    }
    ctx.dataDir = dataDir; // this will be removed when we start using the platform
    super.moveStorage(dataDir);
  }

  private SessionParams loadSettings() {
    try {
      File f = settingsFile();
      if (f.exists()) {
        byte[] data = FileUtils.readFileToByteArray(f);
        byte_vector buffer = Vectors.bytes2byte_vector(data);
        bdecode_node n = new bdecode_node();
        error_code ec = new error_code();
        int ret = bdecode_node.bdecode(buffer, n, ec);
        if (ret == 0) {
          String stateVersion = n.dict_find_string_value_s(STATE_VERSION_KEY);
          if (!STATE_VERSION_VALUE.equals(stateVersion)) {
            return defaultParams();
          }
          session_params params = session_params.read_session_params(n);
          buffer.clear(); // prevents GC
          SessionParams result = new SessionParams(params);
          applyDiskIo(result);
          return result;
        } else {
          LOG.error("Can't decode session state data: " + ec.message());
          return defaultParams();
        }
      } else {
        return defaultParams();
      }
    } catch (Throwable e) {
      LOG.error("Error loading session state", e);
      return defaultParams();
    }
  }

  /** The disk I/O back-end FrostWire asks libtorrent for. */
  enum DiskIo {
    POSIX,
    MMAP,
    DEFAULT
  }

  /**
   * macOS, Linux and Android keep the single-threaded POSIX back-end: memory-mapped I/O turns disk
   * errors into SIGBUS/SIGSEGV signals that leak to Java and crash the process. Windows keeps the
   * memory-mapped files it used with libtorrent 2.0: libtorrent 2.1 made its new multi-threaded
   * pread() back-end the default, so asking for "the default" would have switched Windows silently.
   * Other systems get libtorrent's default.
   */
  static DiskIo diskIoFor(boolean macOrLinux, boolean windows) {
    if (macOrLinux) {
      return DiskIo.POSIX;
    }
    return windows ? DiskIo.MMAP : DiskIo.DEFAULT;
  }

  private static void applyDiskIo(SessionParams params) {
    switch (diskIoFor(OSUtils.isMacOSX() || OSUtils.isLinux(), OSUtils.isWindows())) {
      case POSIX -> params.setPosixDiskIO();
      case MMAP -> params.setMMapDiskIO();
      default -> params.setDefaultDiskIO();
    }
  }

  private SessionParams defaultParams() {
    SettingsPack sp = defaultSettings();
    SessionParams params = new SessionParams(sp);
    applyDiskIo(params);
    return params;
  }

  @Override
  protected void onApplySettings(SettingsPack sp) {
    stateSaver.requestSave();
  }

  @Override
  public byte[] saveState() {
    if (swig() == null) {
      return null;
    }

    com.frostwire.jlibtorrent.swig.session session = swig();
    session_params params = session.session_state();
    if (params == null) {
      LOG.warn("Unable to save session state, session_params is null");
      return null;
    }
    entry e = session_params.write_session_params(params, save_state_flags_t.all());
    // entry e = entry.from_string_bytes(session_params.write_session_params_buf(params,
    // save_state_flags_t.all()));
    e.set(STATE_VERSION_KEY, STATE_VERSION_VALUE);
    return Vectors.byte_vector2bytes(e.bencode());
  }

  private void saveSettings() {
    if (swig() == null) {
      return;
    }
    try {
      byte[] data = saveState();
      FileUtils.writeByteArrayToFile(settingsFile(), data);
    } catch (Throwable e) {
      LOG.error("Error saving session state", e);
    }
  }

  /**
   * Applies FrostWire's default libtorrent settings to the running session, discarding changes made
   * at run time (limits, I2P and so on). Does nothing when the session is not running.
   */
  public void revertToDefaultConfiguration() {
    if (swig() == null) {
      return;
    }
    SettingsPack sp = defaultSettings();
    applySettings(sp);
  }

  /** Override pause method to maintain the cached state */
  @Override
  public void pause() {
    super.pause();
    cachedPausedState.set(true);
  }

  /** Override resume method to maintain the cached state */
  @Override
  public void resume() {
    super.resume();
    cachedPausedState.set(false);
  }

  private SessionLimits readSessionLimits() {
    return new SessionLimits(
        super.maxConnections(),
        super.maxPeers(),
        super.maxActiveDownloads(),
        super.maxActiveSeeds(),
        super.downloadRateLimit(),
        super.uploadRateLimit(),
        super.isDhtRunning());
  }

  /**
   * The connection limits, rate limits and DHT state, without calling into libtorrent's session
   * thread, which can block for seconds. Safe on the EDT once the engine has started.
   */
  public SessionLimits sessionLimits() {
    return limitsCache.get();
  }

  @Override
  public void maxConnections(int limit) {
    super.maxConnections(limit);
    limitsCache.update(l -> l.withMaxConnections(limit));
  }

  @Override
  public void maxPeers(int limit) {
    super.maxPeers(limit);
    limitsCache.update(l -> l.withMaxPeers(limit));
  }

  @Override
  public void maxActiveDownloads(int limit) {
    super.maxActiveDownloads(limit);
    limitsCache.update(l -> l.withMaxActiveDownloads(limit));
  }

  @Override
  public void maxActiveSeeds(int limit) {
    super.maxActiveSeeds(limit);
    limitsCache.update(l -> l.withMaxActiveSeeds(limit));
  }

  @Override
  public void downloadRateLimit(int bytesPerSecond) {
    super.downloadRateLimit(bytesPerSecond);
    limitsCache.update(l -> l.withDownloadRateLimit(bytesPerSecond));
  }

  @Override
  public void uploadRateLimit(int bytesPerSecond) {
    super.uploadRateLimit(bytesPerSecond);
    limitsCache.update(l -> l.withUploadRateLimit(bytesPerSecond));
  }

  @Override
  public void startDht() {
    dhtWanted = true;
    super.startDht();
    limitsCache.update(l -> l.withDhtRunning(true));
  }

  @Override
  public void stopDht() {
    dhtWanted = false;
    super.stopDht();
    limitsCache.update(l -> l.withDhtRunning(false));
  }

  /**
   * Non-blocking method to check if the engine is paused Uses cached state to avoid EDT blocking
   * calls
   */
  public boolean isPausedCached() {
    return cachedPausedState.get();
  }

  /**
   * Adds a torrent from a {@code .torrent} file. Does nothing if the session is not running or no
   * save directory can be set up; if the torrent is already in the session only its file selection
   * is updated. A copy of the torrent is saved for restoring it after a restart.
   *
   * @param torrent the {@code .torrent} file to add
   * @param saveDir directory to save into, or {@code null} to use {@link BTContext#dataDir}
   * @param selection one flag per file of the torrent, {@code true} to download it, or {@code null}
   *     to download every file
   */
  public void download(File torrent, File saveDir, boolean[] selection) {
    if (swig() == null) {
      return;
    }
    saveDir = setupSaveDir(saveDir);
    if (saveDir == null) {
      return;
    }
    TorrentInfo ti = new TorrentInfo(torrent);
    if (selection == null) {
      selection = new boolean[ti.numFiles()];
      Arrays.fill(selection, true);
    }
    Priority[] priorities = null;
    Sha1Hash infoHashV1 = getSafeHashForFind(ti);
    TorrentHandle th = infoHashV1 != null ? find(infoHashV1) : null;
    boolean torrentHandleExists = th != null;
    if (th != null) {
      if (th.isValid()) {
        priorities = th.filePriorities();
      }
    } else {
      priorities = Priority.array(Priority.IGNORE, ti.numFiles());
    }

    if (priorities != null) {
      for (int i = 0; i < selection.length; i++) {
        priorities[i] = selection[i] ? Priority.NORMAL : Priority.IGNORE;
      }
    }

    download(ti, saveDir, priorities, null, null);
    if (!torrentHandleExists) {
      saveResumeTorrent(ti);
    }
  }

  /**
   * Adds a torrent from its metadata without saving a {@code .torrent} copy; same as the overload
   * with {@code saveTorrentFile} {@code false}.
   *
   * @param ti the torrent metadata
   * @param saveDir directory to save into, or {@code null} to use {@link BTContext#dataDir}
   * @param selection one flag per file, {@code true} to download it, or {@code null} for every file
   * @param peers peers to connect to right away, may be {@code null}
   */
  public void download(TorrentInfo ti, File saveDir, boolean[] selection, List<TcpEndpoint> peers) {
    download(ti, saveDir, selection, peers, false);
  }

  /**
   * Adds a torrent from its metadata. If it is already in the session its file priorities are
   * updated instead.
   *
   * @param ti the torrent metadata
   * @param saveDir directory to save into, or {@code null} to use {@link BTContext#dataDir}
   * @param selection one flag per file, {@code true} to download it, or {@code null} for every file
   * @param peers peers to connect to right away, may be {@code null}
   * @param saveTorrentFile whether to also write the {@code .torrent} file to the torrents
   *     directory
   */
  public void download(
      TorrentInfo ti,
      File saveDir,
      boolean[] selection,
      List<TcpEndpoint> peers,
      boolean saveTorrentFile) {
    download(ti, saveDir, selection, peers, saveTorrentFile, null);
  }

  /** Add a search-result torrent while retaining its verified distributed-source attribution. */
  public void download(
      TorrentInfo ti,
      File saveDir,
      boolean[] selection,
      List<TcpEndpoint> peers,
      boolean saveTorrentFile,
      byte[] distributedSourcePeerPub) {
    if (swig() == null) {
      return;
    }
    saveDir = setupSaveDir(saveDir);
    if (saveDir == null) {
      return;
    }
    if (selection == null) {
      selection = new boolean[ti.numFiles()];
      Arrays.fill(selection, true);
    }
    Priority[] priorities = null;
    Sha1Hash infoHashV1 = getSafeHashForFind(ti);
    TorrentHandle th = infoHashV1 != null ? find(infoHashV1) : null;
    boolean torrentHandleExists = th != null;
    if (torrentHandleExists) {
      try {
        if (th.isValid()) {
          // Rescue metadata-less zombies (e.g. a magnet added while the
          // seeder was unreachable): now that we hold the full .torrent
          // (piece layers included), the zombie must go — merging into it
          // leaves a handle that can never announce torrent_added, so the
          // UI shows nothing and the download stays invisible.
          TorrentInfo existingInfo = null;
          try {
            existingInfo = th.torrentFile();
          } catch (Throwable ignored) {
            // no metadata yet — torrentFile() throws on some handles
          }
          if (existingInfo == null) {
            LOG.info(
                "BTEngine.download(TorrentInfo): replacing metadata-less handle for "
                    + infoHashV1
                    + " with full .torrent bytes");
            remove(th);
            torrentHandleExists = false;
          } else {
            priorities = th.filePriorities();
          }
        }
      } catch (Throwable t) {
        LOG.error("Error loading session state", t);
      }
    }
    if (priorities == null) {
      priorities = Priority.array(Priority.IGNORE, ti.numFiles());
    }
    // Update priorities based on selection
    for (int i = 0; i < selection.length && i < priorities.length; i++) {
      priorities[i] = selection[i] ? Priority.NORMAL : Priority.IGNORE;
    }
    // An existing transfer predates this search result, so do not reattribute it to a new
    // search source. New and replaced handles consume the source on their add/update alert.
    if (!torrentHandleExists) {
      rememberSourcePeer(canonicalInfoHash(ti), distributedSourcePeerPub);
    }
    download(ti, saveDir, priorities, null, peers);

    saveResumeTorrent(ti);
    if (saveTorrentFile) {
      saveTorrent(ti);
    }
  }

  @Override
  public void download(String magnetUri, File saveDir, torrent_flags_t flags) {
    download(magnetUri, saveDir, flags, null);
  }

  /** Add a search-result magnet while retaining its verified source attribution. */
  public void download(
      String magnetUri, File saveDir, torrent_flags_t flags, byte[] distributedSourcePeerPub) {
    if (swig() == null) {
      return;
    }
    saveDir = setupSaveDir(saveDir);
    if (saveDir == null) {
      return;
    }

    AddTorrentParams params = AddTorrentParams.parseMagnetUri(magnetUri);
    InfoHash infoHash = params.getInfoHashes();
    rememberSourcePeer(infoHash, distributedSourcePeerPub);
    LOG.info("BTEngine.download(magnet): explicit peer count=" + params.peers().size());
    TorrentHandle handle = infoHash.hasV1() ? find(infoHash.getV1()) : find(infoHash.getV2());
    if (handle != null && handle.isValid()) {
      for (TcpEndpoint peer : params.peers()) {
        handle.swig().connect_peer(peer.swig());
      }
      resumeUnlessNetworkBlocked(handle);
      fireDownloadUpdate(handle);
      return;
    }
    rememberSourcePeer(infoHash, distributedSourcePeerPub);
    // New to the session: it gets the default mode of new torrents before libtorrent hears of it.
    prepareNewTorrentMode(canonicalInfoHash(infoHash));
    String hash = canonicalInfoHash(infoHash);
    // The network flags are part of the add: libtorrent reads them only then, and for I2P only it
    // then never contacts the clearnet trackers, web seeds, peers or DHT the magnet carries.
    super.download(
        magnetUri, saveDir, networkAddFlags(hash, flags == null ? new torrent_flags_t() : flags));
  }

  /**
   * Fetches a magnet's metadata. When the default mode of new torrents is I2P only (and the magnet
   * is not in the session already) the fetch itself is I2P only: through the I2P router, no
   * clearnet DHT, trackers, peers or web seeds, and no fetch at all, so {@code null}, when I2P is
   * not usable. Any other default is jlibtorrent's fetch as it always was.
   *
   * <p>A torrent in the session answers with the web seeds in use, so whatever comes out is left
   * with {@link #ownWebSeeds}.
   */
  @Override
  public byte[] fetchMagnet(String uri, int timeout, File tempDir) {
    byte[] torrent = fetchMetadata(uri, timeout, tempDir);
    if (torrent == null || !webSeedsWereChanged()) {
      return torrent;
    }
    try {
      TorrentInfo ti = TorrentInfo.bdecode(torrent);
      return keepOwnWebSeeds(ti) ? torrentBytes(ti) : torrent;
    } catch (RuntimeException e) {
      LOG.warn("BTEngine.fetchMagnet(): the metadata cannot be read again", e);
      return null;
    }
  }

  private byte[] fetchMetadata(String uri, int timeout, File tempDir) {
    if (swig() == null) {
      return null;
    }
    AddTorrentParams params;
    String hash;
    try {
      params = AddTorrentParams.parseMagnetUri(uri);
      hash = canonicalInfoHash(params.getInfoHashes());
    } catch (Throwable notAMagnet) {
      return super.fetchMagnet(uri, timeout, tempDir);
    }
    if (!metadataFetchIsI2pOnly(hash)) {
      return super.fetchMagnet(uri, timeout, tempDir);
    }
    InfoHash hashes = params.getInfoHashes();
    TorrentHandle existing = hashes.hasV1() ? find(hashes.getV1()) : find(hashes.getV2());
    if (existing != null && existing.isValid()) {
      // Already in the session: nothing is added, the metadata is read from it.
      return super.fetchMagnet(uri, timeout, tempDir);
    }
    return fetchMagnetI2pOnly(params, hash, timeout, tempDir);
  }

  /** Whether a metadata fetch for this torrent must stay inside I2P. */
  boolean metadataFetchIsI2pOnly(String canonicalHash) {
    TorrentNetworkMode stored = getNetworkMode(canonicalHash);
    TorrentNetworkMode mode =
        stored != TorrentNetworkMode.DEFAULT ? stored : newTorrentNetworkMode();
    return mode == TorrentNetworkMode.I2P_ONLY;
  }

  /** What jlibtorrent names the torrents of a metadata fetch, so its alerts are not announced. */
  private static final String FETCH_MAGNET_NAME_KEY = "fetch_magnet___";

  private byte[] fetchMagnetI2pOnly(
      AddTorrentParams params, String hash, int timeout, File tempDir) {
    String reason = i2pBlockReason();
    if (reason != null) {
      // Fail closed: no I2P to fetch through means no fetch, never the clearnet.
      LOG.warn("BTEngine.fetchMagnet(): not fetching " + hash + " over the clearnet: " + reason);
      return null;
    }
    if (hash == null) {
      return null;
    }
    final java.util.concurrent.atomic.AtomicReference<byte[]> data =
        new java.util.concurrent.atomic.AtomicReference<>();
    final CountDownLatch signal = new CountDownLatch(1);
    final sha1_hash best = params.getInfoHashes().swig().get_best();
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {
              METADATA_RECEIVED.swig(),
              METADATA_FAILED.swig(),
              SAVE_RESUME_DATA.swig(),
              SAVE_RESUME_DATA_FAILED.swig()
            };
          }

          @Override
          public void alert(Alert<?> alert) {
            torrent_handle h = ((TorrentAlert<?>) alert).swig().getHandle();
            if (h == null || !h.is_valid() || h.info_hash().op_ne(best)) {
              return;
            }
            AlertType type = alert.type();
            if (type.equals(METADATA_RECEIVED)) {
              ((TorrentAlert<?>) alert).handle().saveResumeData(TorrentHandle.SAVE_INFO_DICT);
            } else if (type.equals(SAVE_RESUME_DATA)) {
              try {
                add_torrent_params resumeParams = ((SaveResumeDataAlert) alert).params().swig();
                data.set(
                    Vectors.byte_vector2bytes(libtorrent.write_torrent_file_buf_ex(resumeParams)));
              } catch (Throwable e) {
                LOG.error("Error building magnet torrent data", e);
              }
              signal.countDown();
            } else {
              signal.countDown();
            }
          }
        };
    i2pMetadataFetches.add(hash);
    addListener(listener);
    torrent_handle th = null;
    try {
      params.name(FETCH_MAGNET_NAME_KEY + hash);
      params.savePath(tempDir.getAbsolutePath());
      torrent_flags_t flags = params.flags().and_(TorrentFlags.AUTO_MANAGED.inv());
      flags = flags.or_(TorrentFlags.UPLOAD_MODE).or_(TorrentFlags.STOP_WHEN_READY);
      params.flags(TorrentNetworkFlags.overrideIn(flags, TorrentNetworkMode.I2P_ONLY));
      error_code ec = new error_code();
      try {
        th = swig().add_torrent(params.swig(), ec);
        if (ec.value() != 0) {
          throw new IllegalStateException("Can't add the magnet: " + ec.message());
        }
      } finally {
        ec.delete();
      }
      // SessionManager suppresses ADD_TORRENT for temporary metadata fetches.
      I2pTracker.apply(new TorrentHandle(th), isI2pUsable());
      th.resume();
      signal.await(timeout, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Throwable e) {
      LOG.error("Error fetching magnet over I2P", e);
    } finally {
      removeListener(listener);
      if (swig() != null && th != null && th.is_valid()) {
        swig().remove_torrent(th);
      }
      i2pMetadataFetches.remove(hash);
    }
    return data.get();
  }

  /**
   * Downloads the single file of a crawled torrent that the search result points to, skipping the
   * others, and saves the torrent file; same as {@code download(sr, saveDir, false)}.
   *
   * @param sr search result carrying the torrent info and the index of the wanted file
   * @param saveDir directory to save into, or {@code null} to use {@link BTContext#dataDir}
   */
  public void download(TorrentCrawledSearchResult sr, File saveDir) {
    download(sr, saveDir, false);
  }

  /**
   * Downloads the single file of a crawled torrent that the search result points to, skipping the
   * others. If the torrent is already in the session the file is un-skipped.
   *
   * @param sr search result carrying the torrent info and the index of the wanted file
   * @param saveDir directory to save into, or {@code null} to use {@link BTContext#dataDir}
   * @param dontSaveTorrentFile when {@code true} the {@code .torrent} file is not written to the
   *     torrents directory (a resume copy is still kept)
   */
  public void download(TorrentCrawledSearchResult sr, File saveDir, boolean dontSaveTorrentFile) {
    if (swig() == null) {
      return;
    }
    saveDir = setupSaveDir(saveDir);
    if (saveDir == null) {
      return;
    }
    TorrentInfo ti = sr.getTorrentInfo();
    int fileIndex = sr.getFileIndex();
    Sha1Hash infoHashV1 = getSafeHashForFind(ti);
    TorrentHandle th = infoHashV1 != null ? find(infoHashV1) : null;
    boolean exists = th != null;
    if (th != null) {
      Priority[] priorities = th.filePriorities();
      if (priorities[fileIndex] == Priority.IGNORE) {
        priorities[fileIndex] = Priority.NORMAL;
        download(ti, saveDir, priorities, null, null);
      }
    } else {
      Priority[] priorities = Priority.array(Priority.IGNORE, ti.numFiles());
      priorities[fileIndex] = Priority.NORMAL;
      download(ti, saveDir, priorities, null, null);
    }
    if (!exists) {
      saveResumeTorrent(ti);
      if (!dontSaveTorrentFile) {
        saveTorrent(ti);
      }
    }
  }

  /**
   * Re-adds the torrents of the previous run: for every {@code .torrent} in {@link
   * BTContext#homeDir} it reads the saved resume data, works out the save path (falling back to
   * {@link BTContext#dataDir}) and queues the restore task. Does nothing if the session is not
   * running.
   */
  public void restoreDownloads() {
    if (swig() == null) {
      return;
    }
    if (ctx.homeDir == null || !ctx.homeDir.exists()) {
      LOG.warn("Wrong setup with BTEngine home dir");
      return;
    }
    File[] torrents =
        ctx.homeDir.listFiles(
            (dir, name) ->
                name != null && FilenameUtils.getExtension(name).equalsIgnoreCase("torrent"));
    LOG.info(
        "restoreDownloads: "
            + (torrents == null ? 0 : torrents.length)
            + " session torrent file(s) in "
            + ctx.homeDir);
    if (torrents != null) {
      for (File t : torrents) {
        try {
          String fileNameHash = FilenameUtils.getBaseName(t.getName());
          if (fileNameHash != null) {
            TorrentInfo restoredInfo = null;
            try {
              restoredInfo = new TorrentInfo(t);
            } catch (Throwable ignored) {
              // RestoreDownloadTask will report the failure
            }
            File resumeFile = resumeFileFor(fileNameHash, restoredInfo);
            File savePath = readSavePath(resumeFile);
            File checked = setupSaveDir(savePath);
            if (checked == null) {
              checked = setupSaveDir(ctx.dataDir);
            }
            if (checked == null) {
              LOG.warn(
                  "Can't create data dir or mount point is not accessible for infoHash="
                      + fileNameHash);
              continue;
            }
            restoreDownloadsQueue.add(new RestoreDownloadTask(t, checked, null, resumeFile));
          }
        } catch (Throwable e) {
          LOG.error("Error restoring torrent download: " + t, e);
        }
        runNextRestoreDownloadTask();
      }
    }
  }

  File settingsFile() {
    return new File(ctx.homeDir, "settings.dat");
  }

  File resumeTorrentFile(String infoHash) {
    return new File(ctx.homeDir, infoHash + ".torrent");
  }

  /**
   * Ensures the session .torrent file exists for a handle, using the same hash naming the resume
   * backfill and serializer use. Magnet-origin torrents never go through a .torrent-saving download
   * path, so without this the restore scan cannot see them on the next launch.
   *
   * <p>It runs on the alert thread when a transfer is added, while the thread that added it writes
   * the full copy ({@link #saveResumeTorrent}, with the saved .torrent's path). Both write under
   * {@link #resumeTorrentLock}, and this one checks for the file under it too, so it never replaces
   * the full copy with one that has no path.
   */
  void ensureResumeTorrentFile(TorrentHandle th) {
    try {
      if (th == null || !th.isValid()) {
        return;
      }
      String hash = canonicalInfoHash(th);
      if (hash == null) {
        return;
      }
      synchronized (resumeTorrentLock) {
        if (resumeTorrentFile(hash).exists()) {
          return;
        }
        byte[] bytes = sessionTorrentBytes(th, this::keepOwnWebSeeds);
        if (bytes == null) {
          return;
        }
        beforeResumeTorrentBackfill.run();
        FileUtils.writeByteArrayToFile(resumeTorrentFile(hash), bytes);
      }
    } catch (Throwable t) {
      LOG.warn("Error ensuring resume torrent file", t);
    }
  }

  /**
   * The session copy of {@code th}'s metadata, bencoded, or null without metadata yet.
   *
   * <p>Read with torrentFileWithHashes(): torrentFile() drops the v2 piece layers, and re-encoding
   * a v2-only torrent without them throws, so its copy was never written and the transfer vanished
   * after a restart (GitHub #1383). For a v2 magnet download whose piece layers haven't arrived yet
   * this still throws; the next resume save calls {@link #ensureResumeTorrentFile} again.
   *
   * @param keepOwnWebSeeds {@link #keepOwnWebSeeds(TorrentInfo)}
   */
  static byte[] sessionTorrentBytes(TorrentHandle th, Consumer<TorrentInfo> keepOwnWebSeeds) {
    TorrentInfo ti = th.torrentFileWithHashes();
    if (ti == null) {
      return null;
    }
    I2pTracker.clean(th, ti);
    keepOwnWebSeeds.accept(ti);
    return torrentBytes(ti);
  }

  private static byte[] torrentBytes(TorrentInfo ti) {
    return Vectors.byte_vector2bytes(ti.toEntry().swig().bencode());
  }

  File torrentFile(String name) {
    return new File(ctx.torrentsDir, name + ".torrent");
  }

  File resumeDataFile(String infoHash) {
    return new File(ctx.homeDir, infoHash + ".resume");
  }

  /** File of the per-torrent network choices, in the home folder next to the resume files. */
  File networkPolicyFile() {
    return new File(ctx.homeDir, "torrent-network-policy.txt");
  }

  /** Reads the network policy file. Called from {@link #start()}, never from the EDT. */
  private void loadNetworkPolicy() {
    TorrentNetworkPolicyStore store = new TorrentNetworkPolicyStore(networkPolicyFile());
    store.load();
    networkPolicy = store;
  }

  private void flushNetworkPolicy() {
    TorrentNetworkPolicyStore store = networkPolicy;
    if (store != null) {
      store.flushIfDirty();
    }
  }

  /**
   * The network mode chosen for the torrent with this canonical hash ({@link #canonicalInfoHash});
   * {@link TorrentNetworkMode#DEFAULT} when it has none or the engine has not started. Memory only:
   * UI threads may call it.
   */
  public TorrentNetworkMode getNetworkMode(String canonicalHash) {
    TorrentNetworkPolicyStore store = networkPolicy;
    return store == null ? TorrentNetworkMode.DEFAULT : store.get(canonicalHash);
  }

  /**
   * Records the torrent's network mode and writes the policy file in the background. Memory only
   * for the caller, so the EDT may call it. Returns false when the engine has not started, the hash
   * is not valid or the store is full.
   *
   * <p>libtorrent reads a torrent's network flags only when it is added, so when the torrent is
   * already in the session and runs with other flags, it is removed and added again in the
   * background ({@link #reAddWithNetworkMode}); its {@link BTDownload}s follow it.
   */
  public boolean setNetworkMode(String canonicalHash, TorrentNetworkMode mode) {
    TorrentNetworkPolicyStore store = networkPolicy;
    if (store == null) {
      return false;
    }
    TorrentNetworkMode previous = store.get(canonicalHash);
    if (!store.set(canonicalHash, mode)) {
      return false;
    }
    String key = TorrentNetworkPolicyStore.canonicalKey(canonicalHash, null);
    networkPolicyQueue.execute(
        () -> {
          flushNetworkPolicy();
          enforceNetworkPolicy(key, previous);
        });
    return true;
  }

  /**
   * The mode torrents get when they are added without a choice of their own (Options > I2P). Never
   * null.
   */
  public TorrentNetworkMode newTorrentNetworkMode() {
    try {
      BTContext context = ctx;
      TorrentNetworkMode mode =
          context == null || context.newTorrentNetworkMode == null
              ? null
              : context.newTorrentNetworkMode.get();
      return mode == null ? TorrentNetworkMode.DEFAULT : mode;
    } catch (Throwable unreadable) {
      // The setting cannot be read: the safe answer is the one that cannot leak.
      LOG.warn("BTEngine.newTorrentNetworkMode(): cannot read the setting", unreadable);
      return TorrentNetworkMode.I2P_ONLY;
    }
  }

  /**
   * Records the mode the user chose for a torrent while adding it, before it is added. Unlike
   * {@link #setNetworkMode} a Mixed choice is remembered until the torrent is added, so it is not
   * mistaken for "no choice" and replaced by the default mode of new torrents.
   *
   * @return false when the choice could not be recorded: the torrent must not be added then
   */
  public boolean setNetworkModeBeforeAdd(String canonicalHash, TorrentNetworkMode mode) {
    String key = TorrentNetworkPolicyStore.canonicalKey(canonicalHash, null);
    if (key == null || mode == null) {
      return false;
    }
    if (mode == TorrentNetworkMode.MIXED) {
      explicitMixedChoices.add(key);
    } else {
      explicitMixedChoices.remove(key);
    }
    boolean recorded = setNetworkMode(key, mode);
    if (!recorded) {
      explicitMixedChoices.remove(key);
    }
    return recorded;
  }

  /**
   * Gives a torrent that is new to the session its mode: the one chosen for it, else the default of
   * new torrents ({@link #newTorrentNetworkMode()}), written to the policy store before the torrent
   * is added so the add already sees it and a later change of the default does not turn this
   * torrent into another mode. Never call it for a torrent restored from an earlier session or
   * already in the session: those keep what the store says.
   *
   * @throws IllegalStateException when the default is not Mixed and cannot be recorded (engine not
   *     started, store full, no valid hash): the torrent must not be added, never added clearnet
   */
  void prepareNewTorrentMode(String canonicalHash) {
    String key = TorrentNetworkPolicyStore.canonicalKey(canonicalHash, null);
    if (key != null && explicitMixedChoices.remove(key)) {
      return;
    }
    if (key != null && getNetworkMode(key) != TorrentNetworkMode.DEFAULT) {
      return; // chosen for it already (the add dialog)
    }
    TorrentNetworkMode wanted = newTorrentNetworkMode();
    if (wanted == TorrentNetworkMode.DEFAULT) {
      return;
    }
    if (key == null || !setNetworkMode(key, wanted)) {
      throw new IllegalStateException(
          "Cannot add the torrent as " + wanted + ": its network mode cannot be recorded");
    }
  }

  /**
   * Forgets the network mode of a torrent that is gone, and gives the user's mixed mode setting
   * back when it was the last I2P only one.
   */
  private void forgetNetworkMode(String canonicalHash) {
    TorrentNetworkPolicyStore store = networkPolicy;
    if (store == null || canonicalHash == null) {
      return;
    }
    store.remove(canonicalHash);
    explicitMixedChoices.remove(canonicalHash);
    // Added again later with another mode, the torrent must not still look held back.
    networkBlocked.remove(canonicalHash);
    releaseI2pHold(canonicalHash);
    networkPolicyQueue.execute(this::flushNetworkPolicy);
  }

  /**
   * Settings applied from the Options window and elsewhere. A new I2P router address is checked at
   * once: it is not usable until it proved so, and the old one's holds no longer apply. The mixed
   * mode setting is the user's own: it is not touched by the per-torrent network flags.
   */
  @Override
  public void applySettings(SettingsPack sp) {
    boolean bridgeChanged =
        sp != null
            && (sp.swig().has_val(settings_pack.string_types.i2p_hostname.swigValue())
                || sp.swig().has_val(settings_pack.int_types.i2p_port.swigValue()));
    if (bridgeChanged) stopI2pDht();
    super.applySettings(sp);
    if (bridgeChanged) {
      stopI2pDht(); // discard a check racing the settings change
      checkI2pSoon();
    }
  }

  /**
   * Tells the engine whether FrostWire's built-in router has its client tunnels up, for as long as
   * the engine uses that router: a started router is not usable until then (tens of seconds). Pass
   * null when the engine stops using it. Without one the engine checks the router it uses as a
   * third-party router (its SAM bridge answers, and libtorrent reports no failure).
   *
   * @param ready true while the built-in router's client tunnels are up; called on the engine's I2P
   *     check thread, must be cheap and must not block
   */
  public static void setBuiltinI2pReadiness(java.util.function.BooleanSupplier ready) {
    builtinI2pReadiness = ready;
  }

  private void onI2pAlert(I2pAlert alert) {
    String message;
    try {
      message = alert.getError().message();
    } catch (Throwable unreadable) {
      message = "unknown error";
    }
    bridgeFailed(message);
  }

  private volatile String lastLoggedBridgeError;
  private volatile long lastLoggedBridgeErrorAt;

  /**
   * Tells the I2P console about a bridge error. libtorrent repeats the same error every second
   * while the router is down: the same text is logged again only after a minute.
   */
  private void logBridgeError(String message) {
    long now = System.currentTimeMillis();
    if (message != null
        && message.equals(lastLoggedBridgeError)
        && now - lastLoggedBridgeErrorAt < 60_000) {
      return;
    }
    lastLoggedBridgeError = message;
    lastLoggedBridgeErrorAt = now;
    com.frostwire.i2p.I2pEventLog.instance()
        .error(
            com.frostwire.i2p.I2pEventLog.Source.ENGINE,
            "The SAM bridge reported an error, I2P only torrents are held back: " + message);
  }

  /** libtorrent could not open its SAM session: the router is not usable until it proves so. */
  void bridgeFailed(String message) {
    logBridgeError(message);
    if (i2pAvailability.failure(message, monotonicMillis())) {
      onI2pUsableChanged();
    }
  }

  /**
   * libtorrent's SAM accept (how incoming I2P peers reach us) dropped: unless FrostWire caused it a
   * moment ago, the router went away, which libtorrent does not notice by itself.
   */
  private void i2pAcceptFailed(String message) {
    if (i2pAvailability.acceptFailure(message, monotonicMillis())) {
      com.frostwire.i2p.I2pEventLog.instance()
          .error(
              com.frostwire.i2p.I2pEventLog.Source.ENGINE,
              "The I2P router closed FrostWire's SAM connection (" + message + "): it went away.");
      onI2pUsableChanged();
    }
  }

  /** The last failure libtorrent reported about the I2P router, or null. */
  String bridgeError() {
    return i2pAvailability.lastFailure();
  }

  /** Whether the I2P router in use is usable for I2P only torrents right now. Memory only. */
  public boolean isI2pUsable() {
    return i2pAvailability.isUsable();
  }

  private static long monotonicMillis() {
    return System.nanoTime() / 1_000_000L;
  }

  private void startI2pMonitor() {
    synchronized (i2pMonitorLock) {
      if (i2pMonitor == null) {
        i2pMonitor =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
                r -> {
                  Thread t = new Thread(r, "BTEngine-I2pCheck");
                  t.setDaemon(true);
                  return t;
                });
      }
    }
    // A restarted engine starts from scratch: nothing is usable until checked.
    if (i2pAvailability.bridge(null, monotonicMillis())) {
      onI2pUsableChanged();
    }
    checkI2pSoon();
  }

  private void stopI2pMonitor() {
    synchronized (i2pMonitorLock) {
      if (i2pMonitor != null) {
        stopI2pDht();
        i2pMonitor.shutdownNow();
        i2pMonitor = null;
        i2pNextCheck = null;
      }
    }
  }

  /** Runs the I2P check now (in the background) instead of at its next turn. */
  private void checkI2pSoon() {
    scheduleI2pCheck(0);
  }

  private void scheduleI2pCheck(long delayMs) {
    synchronized (i2pMonitorLock) {
      if (i2pMonitor == null) {
        return;
      }
      if (i2pNextCheck != null) {
        i2pNextCheck.cancel(false);
      }
      try {
        i2pNextCheck = i2pMonitor.schedule(this::i2pCheck, delayMs, TimeUnit.MILLISECONDS);
      } catch (java.util.concurrent.RejectedExecutionException stopping) {
        // the engine is stopping
      }
    }
  }

  /**
   * One check of the I2P router in use, on its own thread: is a router configured, does its SAM
   * bridge answer (a HELLO: cheap for any router, built-in or third-party), and for the built-in
   * router, are its client tunnels up. libtorrent reports only failures, never success, so a
   * third-party router counts as usable once it has answered for a while without libtorrent
   * failing. When libtorrent lost its session to a router that came back, it is told to reconnect.
   */
  private void i2pCheck() {
    long generation;
    synchronized (i2pMonitorLock) {
      generation = i2pGeneration;
    }
    boolean usableChanged = false;
    try {
      if (swig() == null) {
        return;
      }
      String host = null;
      int port = 0;
      try {
        SettingsPack sp = settings();
        host = sp.getString(settings_pack.string_types.i2p_hostname.swigValue());
        port = sp.getInteger(settings_pack.int_types.i2p_port.swigValue());
      } catch (Throwable unreadable) {
        // treated as no router: fail closed
      }
      long now = monotonicMillis();
      boolean configured = host != null && !host.isEmpty();
      usableChanged = i2pAvailability.bridge(configured ? host + ":" + port : null, now);
      if (configured) {
        boolean answers =
            com.frostwire.i2p.I2pSamProbe.probe(host, port, I2P_PROBE_TIMEOUT_MS).ok();
        java.util.function.BooleanSupplier builtin = builtinI2pReadiness;
        boolean ready = answers && (builtin == null || readinessOf(builtin));
        synchronized (i2pMonitorLock) {
          // The router was changed or turned off while this one was asked: its answer is void, and
          // a reconnect would put its address back.
          if (generation != i2pGeneration) return;
        }
        long confirm = builtin == null ? I2P_CONFIRM_EXTERNAL_MS : I2P_CONFIRM_BUILTIN_MS;
        usableChanged |= i2pAvailability.check(answers, ready, confirm, monotonicMillis());
        if (i2pAvailability.takeReconnect()) {
          reopenI2pBridge(host, port);
        }
        startI2pDht(generation, builtin, host);
      }
    } catch (Throwable t) {
      LOG.warn("BTEngine.i2pCheck() failed", t);
    } finally {
      if (usableChanged) {
        onI2pUsableChanged();
      }
      com.frostwire.i2p.I2pAvailability.Phase phase = i2pAvailability.phase();
      if (phase != com.frostwire.i2p.I2pAvailability.Phase.NOT_CONFIGURED) {
        scheduleI2pCheck(
            phase == com.frostwire.i2p.I2pAvailability.Phase.AVAILABLE
                ? I2P_CHECK_USABLE_MS
                : I2P_CHECK_MS);
      }
    }
  }

  private static boolean readinessOf(java.util.function.BooleanSupplier builtin) {
    try {
      return builtin.getAsBoolean();
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Makes libtorrent open a new SAM session on the same router: it does not by itself when the
   * router went away and came back. Turning I2P off and on again is the only way libtorrent offers;
   * it goes straight to the session manager so this engine's own reaction to a settings change
   * (which would forget the router's state) is not triggered.
   */
  private void reopenI2pBridge(String host, int port) {
    com.frostwire.i2p.I2pEventLog.instance()
        .info(
            com.frostwire.i2p.I2pEventLog.Source.ENGINE,
            "The I2P router answers again: asking libtorrent for a new SAM session.");
    super.applySettings(
        new SettingsPack().setString(settings_pack.string_types.i2p_hostname.swigValue(), ""));
    super.applySettings(
        new SettingsPack()
            .setString(settings_pack.string_types.i2p_hostname.swigValue(), host)
            .setInteger(settings_pack.int_types.i2p_port.swigValue(), port));
  }

  // A probe can finish after the user disabled I2P or selected another router.
  private void startI2pDht(
      long generation, java.util.function.BooleanSupplier builtin, String host) {
    synchronized (i2pMonitorLock) {
      if (generation != i2pGeneration
          || i2pMonitor == null
          || i2pDhtStarted
          || !isI2pUsable()
          || builtin != builtinI2pReadiness) return;
      if (builtin instanceof EmbeddedI2pRunner runner) {
        i2pDht.startShared(
            runner.directory().toPath(),
            runner::torrentSession,
            () -> i2pDhtAllowed() && builtinI2pReadiness == runner);
      } else if (builtin == null && ctx != null && ctx.homeDir != null) {
        i2pDht.startExternal(
            ctx.homeDir.toPath().resolve("i2p"),
            host,
            () -> i2pDhtAllowed() && builtinI2pReadiness == null);
      } else {
        return;
      }
      i2pDhtStarted = true;
    }
  }

  private void stopI2pDht() {
    synchronized (i2pMonitorLock) {
      i2pGeneration++;
      i2pDhtStarted = false;
      i2pDht.stop();
    }
  }

  /**
   * Whether the node of I2P's DHT may talk now: I2P is usable, the engine is not paused (VPN-Drop
   * protection pauses it) and the user has not turned DHT off. It is read again before each send.
   */
  boolean i2pDhtAllowed() {
    return isI2pUsable() && !isPausedCached() && dhtWanted;
  }

  /** Offers an I2P DHT contact for verification while I2P is usable. */
  public void bootstrapI2pDht(byte[] destinationHash, int queryPort) {
    i2pDht.bootstrap(destinationHash, queryPort);
  }

  private List<I2pDht.Download> i2pDownloads() {
    List<I2pDht.Download> downloads = new ArrayList<>();
    if (!isI2pUsable() || isPausedCached() || swig() == null) return downloads;
    for (TorrentHandle th : getTorrentHandles()) {
      if (th == null || !th.isValid()) continue;
      String hash = canonicalInfoHash(th.infoHashes());
      if (hash == null) continue;
      downloads.add(i2pDownload(th, hash));
    }
    return downloads;
  }

  I2pDht.Download i2pDownload(TorrentHandle th, String hash) {
    return new I2pDht.Download(
        hash,
        () -> i2pDhtState(th, hash),
        () -> th.peerInfo().stream().filter(PeerInfo::isI2p).limit(2).count() < 2,
        peer -> th.connectPeer(new Sha256Hash(peer)));
  }

  private I2pDht.State i2pDhtState(TorrentHandle th, String hash) {
    if (!isI2pUsable()
        || isPausedCached()
        || networkPolicyUnreadable()
        || !getNetworkMode(hash).allowsI2p()
        || !th.isValid()
        || !th.inSession()
        || th.peerNetworks() == PeerNetworks.CLEARNET_ONLY) return I2pDht.State.BLOCKED;
    TorrentStatus status = th.status(true);
    if (status.flags().and_(TorrentFlags.PAUSED).nonZero()) return I2pDht.State.BLOCKED;
    TorrentInfo info = th.torrentFile();
    if (info == null) {
      // A torrent removed since the checks above, a private one too, also answers "no metadata".
      return status.hasMetadata() || !th.inSession() ? I2pDht.State.BLOCKED : I2pDht.State.MAGNET;
    }
    if (!info.isValid() || info.isPrivate() || !status.hasMetadata()) return I2pDht.State.BLOCKED;
    return status.isSeeding() ? I2pDht.State.SEED : I2pDht.State.DOWNLOAD;
  }

  /** The router became usable or stopped being so: every torrent's pause follows. */
  private void onI2pUsableChanged() {
    boolean usable = i2pAvailability.isUsable();
    if (!usable) stopI2pDht();
    com.frostwire.i2p.I2pEventLog.instance()
        .info(
            com.frostwire.i2p.I2pEventLog.Source.ENGINE,
            usable
                ? "I2P is usable: I2P only transfers that were paused for it resume."
                : "I2P is not usable: running I2P only transfers are paused until it is.");
    networkPolicyQueue.execute(this::enforceAllNetworkPolicies);
  }

  /**
   * The flags to add a torrent with: {@code base} with the network flags of the torrent's mode (see
   * {@link TorrentNetworkFlags}), which libtorrent reads only now, and paused when the torrent is
   * {@link TorrentNetworkMode#I2P_ONLY} and no I2P is usable, so it never runs, not even for a
   * moment.
   */
  torrent_flags_t networkAddFlags(String canonicalHash, torrent_flags_t base) {
    TorrentNetworkMode mode = getNetworkMode(canonicalHash);
    torrent_flags_t flags = TorrentNetworkFlags.overrideIn(base, mode);
    if (mode == TorrentNetworkMode.I2P_ONLY && i2pBlockReason() != null) {
      flags = flags.or_(TorrentFlags.PAUSED);
    }
    return flags;
  }

  /**
   * Brings one torrent's pause and fallback tracker in line with its network mode. The networks
   * themselves are enforced by libtorrent through the flags the torrent was added with; what is
   * left for the engine is to fail closed: an I2P only torrent never runs while the I2P router in
   * use is not usable. One that was running (or queued) when that happened is remembered as paused
   * for I2P ({@link I2pHoldStore}) and resumed when the router is usable again or its mode changes;
   * one that was already paused, for any reason, stays paused. Run off the UI thread after editing
   * trackers.
   *
   * @param th the live torrent handle, ignored if null or invalid
   */
  public void applyNetworkPolicy(TorrentHandle th) {
    applyNetworkPolicy(th, th == null ? null : canonicalInfoHash(th));
  }

  private void applyNetworkPolicy(TorrentHandle th, String hash) {
    try {
      if (th == null || !th.isValid()) {
        return;
      }
      TorrentNetworkMode mode = getNetworkMode(hash);
      if (mode != TorrentNetworkMode.I2P_ONLY
          && hash != null
          && i2pMetadataFetches.contains(hash)) {
        mode = TorrentNetworkMode.I2P_ONLY;
      }
      if (mode == TorrentNetworkMode.I2P_ONLY) {
        String reason = i2pBlockReason();
        if (reason != null) {
          // Fail closed: no I2P to talk through means no talking at all, never the clearnet.
          boolean wasRunning = runsOrIsQueued(th);
          beforeNetworkHold.run();
          if (networkBlocked.put(hash, reason) == null) {
            LOG.warn("I2P only torrent " + hash + " is held back: " + reason);
          }
          if (wasRunning) {
            holdForI2p(hash);
          }
          if (isRemoved(hash)) {
            // Removed after the mode was read: markRemoved already cleared the hold, and this
            // must not leave one behind for a torrent that is gone. markRemoved marks the
            // torrent before it clears, so one of the two always sees the other.
            networkBlocked.remove(hash);
            releaseI2pHold(hash);
            return;
          }
          // Like a pause by hand (BTDownload.pause): off the queue, or libtorrent resumes it.
          th.unsetFlags(TorrentFlags.AUTO_MANAGED);
          th.pause();
          I2pTracker.apply(th, false);
          return;
        }
        I2pTracker.apply(th, true);
      }
      if (hash != null) {
        networkBlocked.remove(hash);
        if (releaseI2pHold(hash) && !isUserPaused(hash)) {
          // Paused by us because I2P went away, and nothing holds it back now (I2P is usable, or
          // its mode changed): it runs again. A torrent paused for any other reason is not here.
          LOG.info("I2P only torrent " + hash + " resumes: I2P is usable again");
          th.setFlags(TorrentFlags.AUTO_MANAGED);
          th.resume();
        }
      }
    } catch (Throwable t) {
      LOG.warn("BTEngine.applyNetworkPolicy() failed", t);
    }
  }

  /**
   * True when the policy file could not be read at start: every torrent then looks mixed, which is
   * not the user's choice, so a flag an earlier session set (I2P only) must stay, never be cleared.
   */
  private boolean networkPolicyUnreadable() {
    TorrentNetworkPolicyStore store = networkPolicy;
    return store != null && store.wasUnreadable();
  }

  /** Whether libtorrent would run this torrent: not paused, or paused but waiting in its queue. */
  private static boolean runsOrIsQueued(TorrentHandle th) {
    torrent_flags_t f = th.flags();
    return !f.and_(TorrentFlags.PAUSED).nonZero() || f.and_(TorrentFlags.AUTO_MANAGED).nonZero();
  }

  /** Why an I2P only torrent waits while the router is getting ready (see {@link #blockReason}). */
  static final String I2P_GETTING_READY_REASON =
      "The I2P router is getting ready (building its tunnels); this torrent resumes by itself.";

  /**
   * Why an I2P only torrent must not run now, or null when it may: I2P is not configured (no SAM
   * host), or the router cannot be used (libtorrent reported why, or it does not answer).
   */
  static String blockReason(boolean i2pConfigured, String bridgeError) {
    if (!i2pConfigured) {
      return "I2P is not enabled. Enable it in Options > I2P to download this torrent.";
    }
    if (bridgeError != null) {
      return "The I2P router (SAM bridge) is not usable: " + bridgeError;
    }
    return null;
  }

  /** Why an I2P only torrent must not run now, from the router's availability; null when usable. */
  private String i2pBlockReason() {
    com.frostwire.i2p.I2pAvailability a = i2pAvailability;
    switch (a.phase()) {
      case AVAILABLE:
        return null;
      case NOT_CONFIGURED:
        return blockReason(false, null);
      default:
        if (a.isGettingReady()) {
          return I2P_GETTING_READY_REASON;
        }
        String failure = a.lastFailure();
        return blockReason(true, failure != null ? failure : "it does not answer");
    }
  }

  /**
   * Why the torrent with this canonical hash is held back by its network mode, or null. Memory
   * only: UI threads may call it.
   */
  public String getNetworkBlockReason(String canonicalHash) {
    if (canonicalHash == null || !networkBlocked.containsKey(canonicalHash)) {
      return null;
    }
    String now = i2pBlockReason();
    return now != null ? now : networkBlocked.get(canonicalHash);
  }

  /**
   * Whether the engine paused this I2P only torrent because I2P became unusable while it was
   * running (or the user asked it to run while I2P was unusable): it resumes by itself when I2P is
   * usable again. Memory only: UI threads may call it.
   */
  public boolean isWaitingForI2p(String canonicalHash) {
    I2pHoldStore holds = i2pHolds;
    return holds != null && holds.contains(canonicalHash);
  }

  /** Remembers that this torrent waits for I2P to run, and writes it down in the background. */
  void holdForI2p(String canonicalHash) {
    I2pHoldStore holds = i2pHolds;
    if (holds != null && holds.add(canonicalHash)) {
      networkPolicyQueue.execute(this::flushI2pHolds);
    }
  }

  /**
   * Forgets that this torrent waits for I2P (it runs, the user took it over, or it is gone).
   *
   * @return true when it was waiting
   */
  boolean releaseI2pHold(String canonicalHash) {
    I2pHoldStore holds = i2pHolds;
    if (holds != null && holds.remove(canonicalHash)) {
      networkPolicyQueue.execute(this::flushI2pHolds);
      return true;
    }
    return false;
  }

  /** File of the torrents waiting for I2P, in the home folder next to the resume files. */
  File i2pHoldsFile() {
    return new File(ctx.homeDir, "i2p-holds.txt");
  }

  private void loadI2pHolds() {
    I2pHoldStore holds = new I2pHoldStore(i2pHoldsFile());
    holds.load();
    i2pHolds = holds;
  }

  private void flushI2pHolds() {
    I2pHoldStore holds = i2pHolds;
    if (holds != null) {
      holds.flushIfDirty();
    }
  }

  boolean isNetworkBlocked(TorrentHandle th) {
    if (networkBlocked.isEmpty()) {
      return false;
    }
    String hash = canonicalInfoHash(th);
    return hash != null && networkBlocked.containsKey(hash);
  }

  /**
   * {@code th.resume()}, unless its network mode holds it back (see {@link #blockReason}): then it
   * waits for I2P and runs when I2P is usable.
   */
  void resumeUnlessNetworkBlocked(TorrentHandle th) {
    if (isNetworkBlocked(th)) {
      holdForI2p(canonicalInfoHash(th));
      return;
    }
    th.resume();
  }

  /** Why an I2P only torrent is held back, for a UI that shows its own (translated) text. */
  public enum NetworkHold {
    /** No I2P router is configured. */
    I2P_NOT_ENABLED,
    /** One is configured, but libtorrent cannot use its SAM bridge. */
    BRIDGE_NOT_USABLE,
    /** One is configured and answers, but it is not ready yet (its tunnels are being built). */
    I2P_GETTING_READY
  }

  /** The hold on the torrent with this canonical hash, or null. Memory only. */
  public NetworkHold getNetworkHold(String canonicalHash) {
    String reason = getNetworkBlockReason(canonicalHash);
    if (reason == null) {
      return null;
    }
    if (reason.equals(blockReason(false, null))) {
      return NetworkHold.I2P_NOT_ENABLED;
    }
    return reason.equals(I2P_GETTING_READY_REASON)
        ? NetworkHold.I2P_GETTING_READY
        : NetworkHold.BRIDGE_NOT_USABLE;
  }

  /** Whether the user last paused this torrent by hand (BTDownload.pause), not the engine. */
  private boolean isUserPaused(String canonicalHash) {
    Map<String, String> extra = downloadExtras.get(canonicalHash);
    return extra != null && Boolean.parseBoolean(extra.get(BTDownload.WAS_PAUSED_EXTRA_KEY));
  }

  /** Applies every torrent's network policy: I2P came up, went away or the bridge failed. */
  private void enforceAllNetworkPolicies() {
    if (swig() == null) {
      return;
    }
    for (TorrentHandle th : getTorrentHandles()) {
      applyNetworkPolicy(th);
    }
  }

  /**
   * Applies the network mode of the torrent with this canonical hash, if it is in the session: when
   * libtorrent runs it with other network flags than its mode needs it is removed and added again,
   * else only its pause is brought in line. {@code previous} is the mode it had, which comes back
   * when the torrent cannot be added again.
   */
  private void enforceNetworkPolicy(String canonicalHash, TorrentNetworkMode previous) {
    if (swig() == null || canonicalHash == null) {
      return;
    }
    for (TorrentHandle th : getTorrentHandles()) {
      if (!canonicalHash.equals(canonicalInfoHash(th))) {
        continue;
      }
      TorrentNetworkMode mode = getNetworkMode(canonicalHash);
      boolean needsReAdd;
      try {
        needsReAdd = TorrentNetworkFlags.needsReAdd(mode, TorrentNetworkFlags.currentOf(th));
      } catch (Throwable unreadable) {
        LOG.warn("BTEngine: cannot read the networks of " + canonicalHash, unreadable);
        needsReAdd = false;
      }
      if (needsReAdd && !reAddWithNetworkMode(th, canonicalHash, mode)) {
        // It still runs with its old flags: its mode must say so, never promise what it is not.
        TorrentNetworkPolicyStore store = networkPolicy;
        if (store != null) {
          store.set(canonicalHash, previous);
          flushNetworkPolicy();
        }
      }
      applyNetworkPolicyOfHash(canonicalHash);
    }
  }

  /**
   * A torrent that was added with other network flags than its mode has now (the mode changed
   * between the add and its alert, when no running torrent existed to change) is fixed in the
   * background like any mode change. Not with an unreadable policy file: every torrent then looks
   * like the default, which is not a choice to enforce.
   */
  private void checkNetworkFlagsOfAdded(TorrentHandle th, String hash) {
    if (hash == null || networkPolicyUnreadable()) {
      return;
    }
    try {
      PeerNetworks current = TorrentNetworkFlags.currentOf(th);
      if (TorrentNetworkFlags.needsReAdd(getNetworkMode(hash), current)) {
        TorrentNetworkMode was = TorrentNetworkFlags.modeOf(current);
        networkPolicyQueue.execute(() -> enforceNetworkPolicy(hash, was));
      }
    } catch (Throwable t) {
      LOG.warn("BTEngine.checkNetworkFlagsOfAdded() failed", t);
    }
  }

  /** Applies the pause rule to the (possibly new) handle of the torrent. */
  private void applyNetworkPolicyOfHash(String canonicalHash) {
    for (TorrentHandle th : getTorrentHandles()) {
      if (canonicalHash.equals(canonicalInfoHash(th))) {
        applyNetworkPolicy(th);
      }
    }
  }

  void trackDownload(String canonicalHash, BTDownload dl) {
    if (canonicalHash != null) {
      liveDownloads.computeIfAbsent(canonicalHash, k -> ConcurrentHashMap.newKeySet()).add(dl);
    }
  }

  void untrackDownload(String canonicalHash, BTDownload dl) {
    if (canonicalHash != null) {
      liveDownloads.computeIfPresent(
          canonicalHash,
          (k, set) -> {
            set.remove(dl);
            if (!set.isEmpty()) {
              return set;
            }
            originalWebSeeds.remove(k);
            return null;
          });
    }
  }

  /** Whether the torrent is being removed and added again for a network mode change. */
  boolean isReAdding(String canonicalHash) {
    return canonicalHash != null && reAdding.contains(canonicalHash);
  }

  /**
   * Changes the network flags of a running torrent, which libtorrent reads only when it is added:
   * saves its resume data, removes it keeping the files, and adds it again from that resume data
   * with the flags of {@code mode}. The save path, file priorities and selection, trackers, paused
   * state and progress come back from the resume data, the download extras stay in memory, and
   * every {@link BTDownload} of the torrent moves to the new handle, so the rows that show them
   * keep working. Blocks until libtorrent answers: engine threads only, never the EDT.
   *
   * <p>When the torrent cannot be added with the new flags it is added again with the old ones, so
   * it is never lost.
   *
   * @return true when the torrent now runs with the flags of {@code mode}
   */
  boolean reAddWithNetworkMode(TorrentHandle th, String hash, TorrentNetworkMode mode) {
    if (!reAdding.add(hash)) {
      return false;
    }
    try {
      flushAndWait(th);
      byte[] resume = captureResumeData(th, hash);
      if (resume == null) {
        LOG.warn("BTEngine: no resume data of " + hash + ", not changing its network mode");
        return false;
      }
      // The paused and queued state as it is now. The resume data can come from a save asked for
      // before a pause took effect (frostwire/frostwire#1718); flags() is answered after every
      // pause or resume queued before it.
      torrent_flags_t runState = th.flags().and_(RUN_STATE_FLAGS);
      if (!removeAndWait(th)) {
        LOG.warn("BTEngine: " + hash + " did not leave the session, not changing its network mode");
        return false;
      }
      if (isRemoved(hash)) {
        return false; // the user removed it meanwhile
      }
      TorrentHandle added =
          addFromResumeData(resume, hash, TorrentFlagsOverride.of(mode), runState);
      boolean changed = added != null;
      if (added == null) {
        LOG.warn("BTEngine: cannot add " + hash + " as " + mode + ", adding it as it was");
        added = addFromResumeData(resume, hash, TorrentFlagsOverride.KEEP, runState);
      }
      if (added == null) {
        LOG.error("BTEngine: " + hash + " could not be added again, it is gone from the session");
        return false;
      }
      Set<BTDownload> downloads = liveDownloads.get(hash);
      if (downloads != null) {
        for (BTDownload dl : downloads) {
          dl.rebind(added);
        }
      }
      applyNetworkPolicy(added, hash);
      if (downloads != null) {
        downloads.forEach(dl -> dl.afterReAdd.run());
      }
      return changed;
    } catch (Throwable t) {
      LOG.error("BTEngine.reAddWithNetworkMode() failed for " + hash, t);
      return false;
    } finally {
      reAdding.remove(hash);
    }
  }

  /** What to do with the network flags of resume data being added again. */
  private record TorrentFlagsOverride(TorrentNetworkMode mode) {
    static final TorrentFlagsOverride KEEP = new TorrentFlagsOverride(null);

    static TorrentFlagsOverride of(TorrentNetworkMode mode) {
      return new TorrentFlagsOverride(mode == null ? TorrentNetworkMode.DEFAULT : mode);
    }
  }

  /**
   * Waits until libtorrent wrote what it holds of a torrent in memory to the files. Resume data
   * only has the pieces that are in the files already, and on Windows a finished download can take
   * a moment longer: added again before that, it lost progress. A torrent without its metadata has
   * no files, and libtorrent would never answer.
   */
  private void flushAndWait(TorrentHandle th) throws InterruptedException {
    if (!th.status(true).hasMetadata()) {
      return;
    }
    final torrent_handle target = th.swig();
    final CountDownLatch flushed = new CountDownLatch(1);
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {CACHE_FLUSHED.swig()};
          }

          @Override
          public void alert(Alert<?> alert) {
            if (((TorrentAlert<?>) alert).swig().getHandle().op_eq(target)) {
              flushed.countDown();
            }
          }
        };
    addListener(listener);
    try {
      th.flushCache();
      if (!flushed.await(RE_ADD_WAIT_MS, TimeUnit.MILLISECONDS)) {
        LOG.warn("BTEngine: a torrent's files took too long to write, its last pieces may repeat");
      }
    } finally {
      removeListener(listener);
    }
  }

  /**
   * libtorrent's resume data of the torrent, with its info dictionary; null if it did not come.
   *
   * <p>Other saves of the same torrent can answer first: {@link BTDownload} saves without the info
   * dictionary after every pause or resume, and periodically only if modified. Resume data without
   * the info dictionary would add the torrent back as a bare info hash, waiting for its metadata
   * from peers (never, while it is paused) with no progress; a "not modified" failure is the answer
   * to a conditional save, never to this one. Both are skipped, and this capture waits for an
   * answer that can be its own. A torrent still waiting for its metadata has no info dictionary to
   * wait for: any resume data of it will do.
   *
   * <p>With {@link #ownWebSeeds}: by the time it is used the user may not want the others.
   */
  private byte[] captureResumeData(TorrentHandle th, String hash) {
    final torrent_handle target = th.swig();
    final boolean hasInfo = th.status(true).hasMetadata();
    final java.util.concurrent.atomic.AtomicReference<byte[]> data =
        new java.util.concurrent.atomic.AtomicReference<>();
    final CountDownLatch done = new CountDownLatch(1);
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {SAVE_RESUME_DATA.swig(), SAVE_RESUME_DATA_FAILED.swig()};
          }

          @Override
          public void alert(Alert<?> alert) {
            torrent_handle h = ((TorrentAlert<?>) alert).swig().getHandle();
            if (h == null || !h.op_eq(target)) {
              return;
            }
            if (alert.type().equals(SAVE_RESUME_DATA)) {
              AddTorrentParams params = ((SaveResumeDataAlert) alert).params();
              if (hasInfo && params.torrentInfo() == null) {
                return; // another save's answer, without the info dictionary
              }
              try {
                data.set(Vectors.byte_vector2bytes(resumeData(hash, params.swig()).bencode()));
              } catch (Throwable e) {
                LOG.error("Error serializing the resume data for a network change", e);
              }
            } else if (isNotModified((SaveResumeDataFailedAlert) alert)) {
              return; // another, conditional, save's answer
            }
            done.countDown();
          }
        };
    addListener(listener);
    try {
      beforeResumeCapture.run();
      th.saveResumeData(TorrentHandle.SAVE_INFO_DICT);
      if (!done.await(RE_ADD_WAIT_MS, TimeUnit.MILLISECONDS)) {
        return null;
      }
      return data.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      removeListener(listener);
    }
  }

  /**
   * Whether the failure says the torrent was not modified since its last save: only a conditional
   * save ({@link TorrentHandle#ONLY_IF_MODIFIED}) fails so. Matched by value alone (the category is
   * not exposed); another error with the same value only makes a capture wait for its own answer.
   */
  private static boolean isNotModified(SaveResumeDataFailedAlert alert) {
    return alert.error().value() == libtorrent_errors.resume_data_not_modified.swigValue();
  }

  /** Removes the torrent keeping its files, and waits for libtorrent to say it is gone. */
  private boolean removeAndWait(TorrentHandle th) {
    final torrent_handle target = th.swig();
    final CountDownLatch gone = new CountDownLatch(1);
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {TORRENT_REMOVED.swig()};
          }

          @Override
          public void alert(Alert<?> alert) {
            torrent_handle h = ((TorrentAlert<?>) alert).swig().getHandle();
            if (h != null && h.op_eq(target)) {
              gone.countDown();
            }
          }
        };
    addListener(listener);
    try {
      remove(th);
      return gone.await(RE_ADD_WAIT_MS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } finally {
      removeListener(listener);
    }
  }

  /** The flags that say whether a torrent is paused and queued, as opposed to how it connects. */
  private static final torrent_flags_t RUN_STATE_FLAGS =
      TorrentFlags.PAUSED.or_(TorrentFlags.AUTO_MANAGED);

  /**
   * Adds a torrent from resume data with its network flags set by {@code override}: the mode's, or
   * the resume data's own for {@link TorrentFlagsOverride#KEEP}, and its paused and queued flags
   * set to {@code runState}, the live torrent's. Returns the new handle, or null when libtorrent
   * refuses it.
   */
  private TorrentHandle addFromResumeData(
      byte[] resume, String hash, TorrentFlagsOverride override, torrent_flags_t runState) {
    AddTorrentParams params = I2pTracker.readResume(resume, null);
    torrent_flags_t flags = params.flags().and_(RUN_STATE_FLAGS.inv()).or_(runState);
    if (override.mode() != null) {
      flags = TorrentNetworkFlags.overrideIn(flags, override.mode());
      if (override.mode() == TorrentNetworkMode.I2P_ONLY && i2pBlockReason() != null) {
        // Held back (no I2P to use): it never runs, not even for a moment; if it was running it
        // waits for I2P and runs again when I2P is usable.
        boolean wasRunning =
            !flags.and_(TorrentFlags.PAUSED).nonZero()
                || flags.and_(TorrentFlags.AUTO_MANAGED).nonZero();
        if (wasRunning) {
          holdForI2p(hash);
        }
        flags = flags.or_(TorrentFlags.PAUSED).and_(TorrentFlags.AUTO_MANAGED.inv());
      }
    }
    params.flags(flags);
    reAddAlertsToSwallow.add(hash);
    error_code ec = new error_code();
    try {
      torrent_handle h = swig().add_torrent(params.swig(), ec);
      if (ec.value() != 0 || h == null || !h.is_valid()) {
        reAddAlertsToSwallow.remove(hash);
        LOG.warn("BTEngine: libtorrent refused " + hash + ": " + ec.message());
        return null;
      }
      return new TorrentHandle(h);
    } catch (Throwable t) {
      reAddAlertsToSwallow.remove(hash);
      LOG.warn("BTEngine: cannot add " + hash, t);
      return null;
    } finally {
      ec.delete();
    }
  }

  /**
   * Canonical persistence hash used to name BOTH the session .torrent and its .resume sidecar, and
   * to key every other sidecar such as the network policy: v1 when the torrent has one, else v2.
   * Hybrid/v2 torrents used to record the .torrent under v1 ({@code ti.infoHashV1()}) but the
   * resume under {@code torrent_handle.infoHash()} (v2), so restore looked up {@code <v1>.resume},
   * found nothing, and fell back to the default data dir. The rule itself lives in {@link
   * TorrentNetworkPolicyStore#canonicalKey}, the single implementation.
   */
  public String canonicalInfoHash(TorrentInfo ti) {
    if (ti == null) {
      return null;
    }
    String v1 = null;
    String v2 = null;
    try {
      Sha1Hash h = ti.infoHashV1();
      v1 = h == null ? null : h.toString();
    } catch (Throwable ignored) {
      // fall through to v2
    }
    try {
      Sha256Hash h = ti.infoHashV2();
      v2 = h == null ? null : h.toString();
    } catch (Throwable ignored) {
      // no usable hash
    }
    return TorrentNetworkPolicyStore.canonicalKey(v1, v2);
  }

  String canonicalInfoHash(TorrentHandle th) {
    if (th == null) {
      return null;
    }
    try {
      String hash = canonicalInfoHash(th.torrentFile());
      if (hash != null) {
        return hash;
      }
    } catch (Throwable ignored) {
      // no metadata (yet): the handle's hashes, in the same v1-first order as above
    }
    try {
      String fromHashes = canonicalInfoHash(th.infoHashes());
      if (fromHashes != null) {
        return fromHashes;
      }
    } catch (Throwable ignored) {
      // fall back to the handle hash
    }
    try {
      return th.infoHash().toString().toLowerCase();
    } catch (Throwable ignored) {
      return null;
    }
  }

  private String canonicalInfoHash(InfoHash hashes) {
    if (hashes == null) {
      return null;
    }
    try {
      String v1 = hashes.hasV1() ? hashes.getV1().toString() : null;
      Sha256Hash v2 = hashes.hasV2() ? hashes.getV2() : null;
      return TorrentNetworkPolicyStore.canonicalKey(v1, v2 == null ? null : v2.toString());
    } catch (Throwable unavailable) {
      return null;
    }
  }

  private void rememberSourcePeer(String infoHash, byte[] sourcePeerPub) {
    if (infoHash == null || sourcePeerPub == null || sourcePeerPub.length != 32) {
      return;
    }
    rememberSourcePeer(infoHash, new PendingSourcePeer(sourcePeerPub, System.currentTimeMillis()));
  }

  private void rememberSourcePeer(InfoHash infoHashes, byte[] sourcePeerPub) {
    if (infoHashes == null || sourcePeerPub == null || sourcePeerPub.length != 32) {
      return;
    }
    PendingSourcePeer pending = new PendingSourcePeer(sourcePeerPub, System.currentTimeMillis());
    if (infoHashes.hasV1()) {
      rememberSourcePeer(infoHashes.getV1().toString().toLowerCase(Locale.ROOT), pending);
    }
    try {
      Sha256Hash v2 = infoHashes.getV2();
      if (v2 != null && !v2.isAllZeros()) {
        rememberSourcePeer(v2.toString().toLowerCase(Locale.ROOT), pending);
      }
    } catch (Throwable ignored) {
      // A v1-only magnet has no v2 alias.
    }
  }

  private void rememberSourcePeer(String infoHash, PendingSourcePeer pending) {
    if (infoHash == null || pending == null) {
      return;
    }
    long now = System.currentTimeMillis();
    synchronized (pendingSourcePeers) {
      pendingSourcePeers
          .entrySet()
          .removeIf(entry -> now - entry.getValue().createdAtMs > PENDING_SOURCE_TTL_MS);
      if (!pendingSourcePeers.containsKey(infoHash)
          && pendingSourcePeers.size() >= MAX_PENDING_SOURCE_PEERS) {
        pendingSourcePeers.remove(pendingSourcePeers.keySet().iterator().next());
      }
      pendingSourcePeers.putIfAbsent(infoHash, pending);
    }
  }

  private void applyPendingSourcePeer(TorrentHandle handle, BTDownload download) {
    String infoHash = canonicalInfoHash(handle);
    if (infoHash == null || download == null) {
      return;
    }
    PendingSourcePeer source;
    synchronized (pendingSourcePeers) {
      source = pendingSourcePeers.remove(infoHash);
      if (source == null) {
        try {
          source = pendingSourcePeers.remove(handle.infoHash().toString().toLowerCase(Locale.ROOT));
        } catch (Throwable ignored) {
          // The canonical hash above is the normal path.
        }
      }
      if (source == null) {
        // Without metadata (a magnet) both hashes above are the handle's best one: for a hybrid
        // magnet that is its truncated v2 hash, which no source is remembered under.
        try {
          String hashes = canonicalInfoHash(new InfoHash(handle.swig().info_hashes()));
          if (hashes != null) {
            source = pendingSourcePeers.remove(hashes);
          }
        } catch (Throwable ignored) {
          // A handle whose torrent is gone has no hashes to look up.
        }
      }
      if (source != null) {
        PendingSourcePeer consumed = source;
        pendingSourcePeers.entrySet().removeIf(entry -> entry.getValue() == consumed);
        if (System.currentTimeMillis() - source.createdAtMs > PENDING_SOURCE_TTL_MS) {
          source = null;
        }
      }
    }
    if (source != null) {
      download.setDistributedSourcePeerPub(source.peerPub);
    }
  }

  private static final class PendingSourcePeer {
    final byte[] peerPub;
    final long createdAtMs;

    PendingSourcePeer(byte[] peerPub, long createdAtMs) {
      this.peerPub = peerPub.clone();
      this.createdAtMs = createdAtMs;
    }
  }

  /**
   * Locates the resume sidecar for a restored session torrent by trying the .torrent filename hash
   * first, then both info hashes from its contents. Heals installs written before the naming was
   * unified.
   */
  private File resumeFileFor(String fileNameHash, TorrentInfo ti) {
    java.util.List<String> candidates = new java.util.ArrayList<>(3);
    if (fileNameHash != null && !fileNameHash.isEmpty()) {
      candidates.add(fileNameHash.toLowerCase());
    }
    if (ti != null) {
      try {
        Sha1Hash v1 = ti.infoHashV1();
        if (v1 != null) {
          candidates.add(v1.toString().toLowerCase());
        }
      } catch (Throwable ignored) {
      }
      try {
        Sha256Hash v2 = ti.infoHashV2();
        if (v2 != null && !v2.isAllZeros()) {
          String v2hex = v2.toString().toLowerCase();
          candidates.add(v2hex);
          // Legacy resume naming used torrent_handle.infoHash(), a
          // 20-byte hash: for v2 that is the truncated v2 prefix.
          if (v2hex.length() > 40) {
            candidates.add(v2hex.substring(0, 40));
          }
        }
      } catch (Throwable ignored) {
      }
    }
    for (String candidate : candidates) {
      File file = resumeDataFile(candidate);
      if (file.exists()) {
        return file;
      }
    }
    return resumeDataFile(fileNameHash != null ? fileNameHash.toLowerCase() : "");
  }

  File readSavePath(String infoHash) {
    return readSavePath(resumeDataFile(infoHash));
  }

  private File readSavePath(File resumeFile) {
    File savePath = null;
    try {
      byte[] arr = FileUtils.readFileToByteArray(resumeFile);
      entry e = entry.bdecode(Vectors.bytes2byte_vector(arr));
      savePath = new File(e.dict().get("save_path").string());
    } catch (Throwable e) {
      // can't recover the original torrent path
    }
    return savePath;
  }

  File readTorrentPath(String infoHash) {
    File torrent = null;
    try {
      byte[] arr = FileUtils.readFileToByteArray(resumeTorrentFile(infoHash));
      entry e = entry.bdecode(Vectors.bytes2byte_vector(arr));
      torrent = new File(e.dict().get(TORRENT_ORIG_PATH_KEY).string());
    } catch (Throwable e) {
      // can't recover an original torrent path
    }
    return torrent;
  }

  private void saveTorrent(TorrentInfo ti) {
    File torrentFile;
    try {
      String name = getEscapedFilename(ti);
      torrentFile = torrentFile(name);
      File parent = torrentFile.getParentFile();
      if (parent != null && !parent.exists()) {
        parent.mkdirs();
      }
      byte[] arr = ti.toEntry().bencode();
      FileSystem fs = Platforms.get().fileSystem();
      fs.write(torrentFile, arr);
    } catch (Throwable e) {
      LOG.warn("Error saving torrent info to file", e);
    }
  }

  /**
   * Writes the session copy of {@code ti} with the path of its saved .torrent, replacing a copy
   * {@link #ensureResumeTorrentFile} may have written without it.
   */
  void saveResumeTorrent(TorrentInfo ti) {
    try {
      String name = getEscapedFilename(ti);
      entry e = ti.toEntry().swig();
      e.dict().put(TORRENT_ORIG_PATH_KEY, new entry(torrentFile(name).getAbsolutePath()));
      byte[] arr = Vectors.byte_vector2bytes(e.bencode());
      String hash = canonicalInfoHash(ti);
      if (hash != null) {
        synchronized (resumeTorrentLock) {
          FileUtils.writeByteArrayToFile(resumeTorrentFile(hash), arr);
        }
      } else {
        LOG.warn("Cannot save session torrent - no usable info hash");
      }
    } catch (Throwable e) {
      LOG.warn("Error saving resume torrent", e);
    }
  }

  private String getEscapedFilename(TorrentInfo ti) {
    String name = ti.name();
    if (name == null || name.isEmpty()) {
      Sha1Hash infoHashV1 = getSafeHashForFind(ti);
      name = infoHashV1 != null ? infoHashV1.toString() : "unknown";
    }
    return escapeFilename(name);
  }

  private void fireStarted() {
    BTEngineListener snapshot = listener;
    if (snapshot != null) {
      snapshot.started(this);
    }
  }

  private void fireStopped() {
    BTEngineListener snapshot = listener;
    if (snapshot != null) {
      snapshot.stopped(this);
    }
  }

  private void fireDownloadAdded(TorrentAlert<?> alert) {
    try {
      TorrentHandle th = find(alert.handle().infoHash());
      if (th != null) {
        // Added again after a removal: its resume data may be saved again.
        String canonicalHash = canonicalInfoHash(th);
        if (canonicalHash != null) {
          removedTorrents.remove(canonicalHash);
        }
        // Check if this is a V2-only torrent with stored priorities
        String infoHashStr = alert.handle().infoHash().toString();
        LOG.info("BTEngine.fireDownloadAdded() - alert hash: " + infoHashStr);

        Priority[] storedPriorities;
        synchronized (pendingV2TorrentPriorities) {
          // Try to find stored priorities using the alert hash
          storedPriorities = pendingV2TorrentPriorities.remove(infoHashStr);

          // If not found, try to find by iterating through stored hashes (for debugging)
          if (storedPriorities == null) {
            LOG.info(
                "BTEngine.fireDownloadAdded() - stored priority keys: "
                    + pendingV2TorrentPriorities.keySet());
            // Try to find a matching key by checking if this torrent is V2-only
            try {
              TorrentInfo ti = th.torrentFile();
              if (ti != null) {
                Sha1Hash v1Hash = null;
                try {
                  v1Hash = ti.infoHashV1();
                } catch (Exception e) {
                  // V2-only torrent
                }

                if (v1Hash == null) {
                  // This is a V2-only torrent, try to match by V2 hash
                  Sha256Hash v2Hash = ti.infoHashV2();
                  if (v2Hash != null) {
                    String v2HashStr = v2Hash.toString();
                    LOG.info("BTEngine.fireDownloadAdded() - torrent V2 hash: " + v2HashStr);
                    storedPriorities = pendingV2TorrentPriorities.remove(v2HashStr);
                  }
                }
              }
            } catch (Throwable t) {
              LOG.warn(
                  "BTEngine.fireDownloadAdded() - unable to get torrent info for hash matching", t);
            }
          }
        }

        if (storedPriorities != null) {
          LOG.info(
              "BTEngine.fireDownloadAdded() - applying stored priorities for v2-only torrent: "
                  + infoHashStr);
          try {
            th.prioritizeFiles(storedPriorities);
            resumeUnlessNetworkBlocked(th); // now that priorities are set
          } catch (Throwable t) {
            LOG.warn("BTEngine.fireDownloadAdded() - unable to apply stored priorities", t);
          }
        } else {
          LOG.info(
              "BTEngine.fireDownloadAdded() - no stored priorities found for hash: " + infoHashStr);
        }

        BTDownload dl = new BTDownload(this, th);
        applyPendingSourcePeer(th, dl);
        BTEngineListener snapshot = listener;
        if (snapshot != null) {
          snapshot.downloadAdded(this, dl);
        }
      } else {
        LOG.info("torrent was not successfully added");
      }
    } catch (Throwable e) {
      LOG.error("Unable to create and/or notify the new download", e);
    }
  }

  /** Called by a download on its TORRENT_FINISHED alert, on the alert thread. */
  void fireDownloadFinished(BTDownload dl) {
    BTEngineListener snapshot = listener;
    if (snapshot == null) {
      return;
    }
    try {
      snapshot.downloadFinished(this, dl);
    } catch (Throwable e) {
      LOG.error("Unable to notify a finished download", e);
    }
  }

  private void fireDownloadUpdate(TorrentHandle th) {
    try {
      BTDownload dl = new BTDownload(this, th);
      applyPendingSourcePeer(th, dl);
      BTEngineListener snapshot = listener;
      if (snapshot != null) {
        snapshot.downloadUpdate(this, dl);
      }
    } catch (Throwable e) {
      LOG.error("Unable to notify update the a download", e);
    }
  }

  private void onListenSucceeded(ListenSucceededAlert alert) {
    try {
      String endp = alert.address() + ":" + alert.port();
      String s = "endpoint: " + endp + " type:" + alert.socketType();
      LOG.info("Listen succeeded on " + s);
    } catch (Throwable e) {
      LOG.error("Error adding listen endpoint to internal list", e);
    }
  }

  private void onListenFailed(ListenFailedAlert alert) {
    String endp = alert.address() + ":" + alert.port();
    String s = "endpoint: " + endp + " type:" + alert.socketType();
    ErrorCode error = alert.error();
    String message = error.message() + "/value=" + error.value();
    String op;
    String iface;
    try {
      op = String.valueOf(alert.operation());
    } catch (Throwable ignored) {
      op = "?";
    }
    try {
      iface = String.valueOf(alert.listenInterface());
    } catch (Throwable ignored) {
      iface = "?";
    }
    LOG.info(
        "Listen failed on " + s + " op=" + op + " iface=" + iface + " (error: " + message + ")");
    if (alert.socketType() == com.frostwire.jlibtorrent.alerts.SocketType.I2P) {
      i2pAcceptFailed(error.message());
    }
  }

  private File setupSaveDir(File saveDir) {
    File result = null;
    if (saveDir == null) {
      if (ctx.dataDir != null) {
        result = ctx.dataDir;
      } else {
        LOG.warn(
            "Unable to setup save dir path, review your logic, both saveDir and ctx.dataDir are"
                + " null.");
      }
    } else {
      result = saveDir;
    }
    FileSystem fs = Platforms.get().fileSystem();
    if (result != null && !fs.isDirectory(result) && !fs.mkdirs(result)) {
      result = null;
      LOG.warn("Failed to create save dir to download");
    }
    if (result != null && !fs.canWrite(result)) {
      result = null;
      LOG.warn("Failed to setup save dir with write access");
    }
    return result;
  }

  private void runNextRestoreDownloadTask() {
    RestoreDownloadTask task = null;
    try {
      if (!restoreDownloadsQueue.isEmpty()) {
        task = restoreDownloadsQueue.poll();
      }
    } catch (Throwable t) {
      // on Android, LinkedList's .poll() implementation throws a NoSuchElementException
    }
    if (task != null) {
      task.run();
    }
  }

  /**
   * Adds a torrent from its metadata and, when there is one, its resume data. Same as jlibtorrent's
   * own, except for the network flags: libtorrent reads them only at the add and a resume file has
   * its own, which would win, so the flags are set here from the torrent's mode in the policy store
   * (authoritative: a resume file saved before the user changed the mode must not undo the change).
   * The one exception is a policy file that could not be read at start: every torrent then looks
   * like the default, which is not what the user chose, so the flags of the resume data stay and an
   * I2P only torrent can never turn clearnet because of a damaged file.
   */
  @Override
  public void download(
      TorrentInfo ti,
      File saveDir,
      File resumeFile,
      Priority[] priorities,
      List<TcpEndpoint> peers,
      torrent_flags_t flags) {
    if (swig() == null) {
      return;
    }
    if (!ti.isValid()) {
      throw new IllegalArgumentException("torrent info not valid");
    }
    torrent_handle existing = swig().find_torrent(ti.swig().info_hash());
    if (existing != null && existing.is_valid()) {
      super.download(ti, saveDir, resumeFile, priorities, peers, flags); // only the priorities
      return;
    }
    AddTorrentParams params = null;
    if (resumeFile != null && resumeFile.isFile() && resumeFile.canRead()) {
      try {
        params = I2pTracker.readResume(FileUtils.readFileToByteArray(resumeFile), ti);
      } catch (Throwable e) {
        LOG.warn("BTEngine.download(): unable to read the resume data " + resumeFile, e);
      }
    }
    if (params == null) {
      params = AddTorrentParams.createInstance();
    }
    add_torrent_params p = params.swig();
    params.torrentInfo(ti);
    if (saveDir != null) {
      p.setSave_path(saveDir.getAbsolutePath());
    }
    if (peers != null && !peers.isEmpty()) {
      tcp_endpoint_vector v = new tcp_endpoint_vector();
      for (TcpEndpoint endpoint : peers) {
        v.add(endpoint.swig());
      }
      p.set_peers(v);
    }
    torrent_flags_t all = p.getFlags().or_(flags);
    String hash = canonicalInfoHash(ti);
    if (!networkPolicyUnreadable()) {
      PeerNetworks resumed = PeerNetworks.fromFlags(p.getFlags());
      TorrentNetworkMode mode = getNetworkMode(hash);
      all = TorrentNetworkFlags.overrideIn(all, mode);
      if (TorrentNetworkFlags.needsReAdd(mode, resumed)) {
        LOG.info("BTEngine.download(): " + hash + " resumes as " + mode + ", not as " + resumed);
      }
    }
    p.setFlags(all);
    swig().async_add_torrent(p);
  }

  private void download(
      TorrentInfo ti,
      File saveDir,
      Priority[] priorities,
      @SuppressWarnings("SameParameterValue") File resumeFile,
      List<TcpEndpoint> peers) {
    Sha1Hash infoHashV1 = getSafeHashForFind(ti);
    TorrentHandle th = infoHashV1 != null ? find(infoHashV1) : null;
    if (th != null) {
      // found a download with the same hash, just adjust the priorities if needed
      if (priorities != null) {
        if (ti.numFiles() != priorities.length) {
          throw new IllegalArgumentException(
              "The priorities length should be equals to the number of files");
        }
        th.prioritizeFiles(priorities);
      } else {
        // did they just add the entire torrent (therefore not selecting any priorities)
        final Priority[] wholeTorrentPriorities = Priority.array(Priority.NORMAL, ti.numFiles());
        th.prioritizeFiles(wholeTorrentPriorities);
      }
      fireDownloadUpdate(th);
      resumeUnlessNetworkBlocked(th);
    } else { // new Download (including v2-only torrents)
      if (infoHashV1 == null && priorities != null) {
        // Stored before adding: the ADD_TORRENT alert that applies them can fire before
        // download() returns, and then the torrent stayed paused with every file wanted.
        try {
          Sha256Hash v2Hash = ti.infoHashV2();
          if (v2Hash != null && !v2Hash.isAllZeros()) {
            String hashKey = v2Hash.toString();
            synchronized (pendingV2TorrentPriorities) {
              pendingV2TorrentPriorities.put(hashKey, priorities.clone());
            }
            LOG.info("BTEngine.download() - stored priorities for v2-only torrent: " + hashKey);
          }
        } catch (Throwable t) {
          LOG.warn("BTEngine.download() - unable to store priorities for v2-only torrent", t);
        }
      }
      // A torrent that is new to the session gets the default mode of new torrents, recorded
      // before libtorrent hears of it. Throws when the default cannot be honored (fail closed).
      prepareNewTorrentMode(canonicalInfoHash(ti));
      // Adds paused to avoid the race where default priorities are used
      download(
          ti,
          saveDir,
          resumeFile,
          priorities,
          peers,
          networkAddFlags(canonicalInfoHash(ti), TorrentFlags.PAUSED));

      // For v2-only torrents, we can't find by v1 hash, so we need to find it differently
      // We'll wait a bit and then look for it by iterating through handles or rely on alerts
      if (infoHashV1 != null) {
        // Try to find by v1 hash for v1-only and hybrid torrents
        th = find(infoHashV1);
      }

      if (th != null) {
        LOG.info("BTEngine.download() - new download - torrent_handle found in session");
        // Still paused: the seeds go before th.resume() below lets libtorrent contact them.
        applyNetworkPolicy(th);
        // Re-apply priorities on the handle to be 100% sure they stick
        if (priorities != null && priorities.length == ti.numFiles()) {
          th.prioritizeFiles(priorities);
        }
        try {
          th.setFlags(TorrentFlags.NEED_SAVE_RESUME);
          th.saveResumeData(TorrentHandle.SAVE_INFO_DICT);
        } catch (Throwable t) {
          LOG.warn("BTEngine.download() - unable to trigger initial resume save", t);
        }
        fireDownloadUpdate(th);
        resumeUnlessNetworkBlocked(th);
      } else {
        if (infoHashV1 == null) {
          LOG.info(
              "BTEngine.download() - new v2-only torrent added, will be handled by torrent_added"
                  + " alert");
        } else {
          LOG.warn(
              "BTEngine.download() - new download: torrent was not successfully added, torrent"
                  + " handle not found");
        }
      }
    }
  }

  private void onExternalIpAlert(ExternalIpAlert alert) {
    try {
      // libtorrent perform all kinds of tests
      // to avoid non-usable addresses
      String address = alert.externalAddress().toString();
      LOG.info("External IP: " + address);
      if (address != null && !address.isEmpty()) {
        lastExternalIp = address;
      }
    } catch (Throwable e) {
      LOG.error("Error saving reported external ip", e);
    }
  }

  /**
   * Last external IP reported by libtorrent, or null if unknown yet. Read fresh on every call —
   * carriers rebind it (CGNAT), so never cache it.
   */
  public String getExternalIp() {
    return lastExternalIp;
  }

  private void onFastresumeRejected(FastresumeRejectedAlert alert) {
    try {
      LOG.warn(
          "Failed to load fastresume data, path: "
              + alert.filePath()
              + ", operation: "
              + alert.operation()
              + ", error: "
              + alert.error().message());
    } catch (Throwable e) {
      LOG.error("Error logging fastresume rejected alert", e);
    }
  }

  private void onDhtBootstrap() {
    // long nodes = stats().dhtNodes();
    // LOG.info("DHT bootstrap, total nodes=" + nodes);
  }

  private void printAlert(@SuppressWarnings("rawtypes") Alert alert) {
    LOG.info("Log: " + alert);
  }

  /**
   * Helper method to safely get a hash that can be used with the find() method. For v2-only
   * torrents, this will try to use the torrent handle's infoHash() if available, but for finding
   * existing torrents, we need to handle the case where v1 hash is null.
   *
   * @param ti TorrentInfo object
   * @return Sha1Hash if available, or null if this is a v2-only torrent
   */
  private Sha1Hash getSafeHashForFind(TorrentInfo ti) {
    try {
      return ti.infoHashV1();
    } catch (Exception e) {
      LOG.warn("TorrentInfo.infoHashV1(): " + e.getMessage());
      return null;
    }
  }

  private static class Loader {
    static final BTEngine INSTANCE = new BTEngine();
  }

  private final class DownloadAlertListener implements AlertListener {
    @Override
    public int[] types() {
      return BTDownload.ALERT_TYPES;
    }

    @Override
    public void alert(Alert<?> alert) {
      if (alert instanceof TorrentAlert<?> torrentAlert) {
        if (alert instanceof SaveResumeDataAlert save) {
          I2pTracker.clean(save.swig().getParams());
        }
        downloadAlerts.dispatch(torrentAlert.swig().getHandle(), alert);
      }
    }
  }

  private final class InnerListener implements AlertListener {
    @Override
    public int[] types() {
      return INNER_LISTENER_TYPES;
    }

    @Override
    public void alert(Alert<?> alert) {
      AlertType type = alert.type();
      switch (type) {
        case METADATA_RECEIVED:
          I2pTracker.metadataReceived(((TorrentAlert<?>) alert).handle());
          break;
        case ADD_TORRENT:
          TorrentAlert<?> torrentAlert = (TorrentAlert<?>) alert;
          // Before anyone hears of the torrent: restored and magnet torrents included.
          applyNetworkPolicy(torrentAlert.handle());
          String addedHash = canonicalInfoHash(torrentAlert.handle());
          if (addedHash != null && reAddAlertsToSwallow.remove(addedHash)) {
            // The same download added again for a network mode change: its rows follow it, see
            // BTDownload.rebind. Announcing it would show it twice.
            break;
          }
          checkNetworkFlagsOfAdded(torrentAlert.handle(), addedHash);
          fireDownloadAdded(torrentAlert);
          runNextRestoreDownloadTask();
          break;
        case I2P:
          onI2pAlert((I2pAlert) alert);
          break;
        case LISTEN_SUCCEEDED:
          onListenSucceeded((ListenSucceededAlert) alert);
          break;
        case LISTEN_FAILED:
          onListenFailed((ListenFailedAlert) alert);
          break;
        case EXTERNAL_IP:
          onExternalIpAlert((ExternalIpAlert) alert);
          break;
        case FASTRESUME_REJECTED:
          onFastresumeRejected((FastresumeRejectedAlert) alert);
          break;
        case DHT_BOOTSTRAP:
          onDhtBootstrap();
          break;
        case TORRENT_LOG:
        case PEER_LOG:
        case LOG:
          printAlert(alert);
          break;
      }
    }
  }

  private final class RestoreDownloadTask implements Runnable {
    private final File torrent;
    private final File saveDir;
    private final Priority[] priorities;
    private final File resume;

    public RestoreDownloadTask(File torrent, File saveDir, Priority[] priorities, File resume) {
      this.torrent = torrent;
      this.saveDir = saveDir;
      this.priorities = priorities;
      this.resume = resume;
    }

    @Override
    public void run() {
      try {
        TorrentInfo ti = new TorrentInfo(torrent);
        download(
            ti,
            saveDir,
            resume,
            priorities,
            null,
            networkAddFlags(canonicalInfoHash(ti), TorrentFlags.PAUSED));
      } catch (Throwable e) {
        LOG.error(
            "Unable to restore download from previous session. (" + torrent.getAbsolutePath() + ")",
            e);
        // A corrupt or unloadable session file must not block later restores.
        runNextRestoreDownloadTask();
      }
    }
  }
}
