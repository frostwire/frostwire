/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.ipfs.IpfsAddress;
import com.frostwire.ipfs.IpfsGateway;
import com.frostwire.ipfs.IpfsNode;
import com.frostwire.ipfs.IpfsUrl;
import com.frostwire.ipfs.IpfsWebSeeds;
import com.frostwire.jlibtorrent.AlertListener;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.WebSeedEntry;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.alerts.TorrentAlert;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Lets torrents work with an IPFS node the user already runs (frostwire/frostwire#996, #997): their
 * IPFS web seeds are fetched through the user's own gateway, and finished downloads are added to
 * the node.
 *
 * <p>Nothing here runs on the caller's thread, and nothing here can fail a transfer. Torrents set
 * to I2P only are left alone: neither their web seeds nor their files are ever mentioned to the
 * node.
 */
public final class IpfsTransfers {
  private static final Logger LOG = Logger.getLogger(IpfsTransfers.class);

  /** The extra that keeps the CID a torrent's files got from the node. */
  private static final String CID_EXTRA = "ipfs_cid";

  /** The extras that keep what was changed in a torrent's web seeds, one URL per line. */
  private static final String ADDED_SEEDS_EXTRA = "ipfs_seeds_added";

  private static final String REMOVED_SEEDS_EXTRA = "ipfs_seeds_removed";

  private static final int RE_ADD_TRIES = 40;
  private static final long RE_ADD_PAUSE_MS = 250;
  private static final long FLUSH_WAIT_SECONDS = 30;
  private static final long POLICY_CHECK_NANOS = TimeUnit.SECONDS.toNanos(5);

  /** What the user allows, asked again each time it matters. Never called on the UI thread. */
  public interface Policy {
    /** Returns the gateway to fetch IPFS web seeds through, or null to leave web seeds alone. */
    IpfsAddress gateway();

    /** Returns whether the user's gateway replaces the public ones when it has the content. */
    boolean onlyLocalGateway();

    /** Returns the RPC address of the node to add files to, or null to add none. */
    IpfsAddress node();

    /** Returns whether BitTorrent may be used right now (VPN-Drop protection). */
    boolean networkAllowed();
  }

  private final Policy policy;

  // An upload can take hours, so web seeds don't wait behind it.
  private final ExecutorService seedsQueue =
      ExecutorsHelper.newFixedSizeUnboundedThreadPool(1, "ipfs-web-seeds");
  private final ExecutorService addQueue =
      ExecutorsHelper.newFixedSizeUnboundedThreadPool(1, "ipfs-add");

  /** What was added on its own, by torrent, so a torrent that finishes twice is added once. */
  private final Map<String, List<IpfsNode.Source>> added = new ConcurrentHashMap<>();

  /**
   * Creates the service; it does nothing until told about a transfer.
   *
   * @param policy what the user allows
   */
  public IpfsTransfers(Policy policy) {
    this.policy = policy;
  }

  /**
   * Returns the CID a torrent's files got when they were added to the user's node, or null when
   * they were not.
   *
   * @param dl the transfer
   */
  public static String cid(BTDownload dl) {
    return dl.getExtra().get(CID_EXTRA);
  }

  /**
   * Puts the user's gateway in place of, or before, the public IPFS gateways among the web seeds of
   * a transfer; or takes it out again when the user turned it off. Returns at once.
   *
   * @param dl a transfer that was added, or whose settings changed
   */
  public void updateWebSeeds(BTDownload dl) {
    seedsQueue.execute(
        () -> {
          try {
            applyWebSeeds(dl);
          } catch (Throwable t) {
            LOG.warn("Could not update the IPFS web seeds of a transfer", t);
          }
        });
  }

  /**
   * Adds the files of a transfer that just finished to the user's node, if the user turned that on.
   * Only for what was downloaded now: the torrents that are complete when FrostWire starts, or that
   * the user made, finish too, and are not added. Returns at once.
   *
   * @param dl the transfer that finished
   */
  public void finished(BTDownload dl) {
    if (policy.node() == null) {
      return;
    }
    addQueue.execute(
        () -> {
          try {
            if (dl.getTorrentHandle().status(true).totalPayloadDownload() > 0) {
              addFiles(dl, true);
            }
          } catch (Throwable t) {
            LOG.warn("Could not add a finished download to the IPFS node", t);
          }
        });
  }

  /**
   * Adds the finished files of a transfer to the user's node because the user asked. Returns at
   * once.
   *
   * @param dl the transfer
   * @param done receives the CID, or null when it failed, on a background thread
   */
  public void add(BTDownload dl, Consumer<String> done) {
    addQueue.execute(
        () -> {
          String cid = null;
          try {
            cid = addFiles(dl, false);
          } catch (Throwable t) {
            LOG.warn("Could not add a transfer to the IPFS node", t);
          }
          done.accept(cid);
        });
  }

  // ---- web seeds ----

  /** The web seeds of a torrent in the session. */
  interface Seeds {
    Set<String> urls();

    void add(String url);

    void remove(String url);
  }

  private void applyWebSeeds(BTDownload dl) throws InterruptedException {
    TorrentHandle th = dl.getTorrentHandle();
    TorrentInfo ti = th.isValid() ? th.torrentFile() : null;
    if (ti == null || isI2pOnly(dl)) {
      return;
    }
    Seeds seeds =
        new Seeds() {
          @Override
          public Set<String> urls() {
            return new LinkedHashSet<>(th.urlSeeds());
          }

          @Override
          public void add(String url) {
            th.addUrlSeed(url);
          }

          @Override
          public void remove(String url) {
            th.removeUrlSeed(url);
          }
        };
    Set<String> current = seeds.urls();
    // What the torrent had before this class changed it
    Set<String> original = new LinkedHashSet<>(current);
    original.removeAll(lines(dl, ADDED_SEEDS_EXTRA));
    original.addAll(lines(dl, REMOVED_SEEDS_EXTRA));
    IpfsAddress address = policy.gateway();
    if (address != null) {
      addNative(ti, original);
    }
    List<String> wanted = new ArrayList<>(original);
    if (address != null && IpfsWebSeeds.hasIpfs(original)) {
      if (!policy.networkAllowed()) {
        return;
      }
      IpfsGateway gateway = new IpfsGateway(address);
      int probe = fileToProbe(ti);
      wanted =
          IpfsWebSeeds.plan(
              original,
              content ->
                  probe >= 0 && has(gateway, content, ti, probe) ? content.at(address) : null,
              policy.onlyLocalGateway());
      if (isI2pOnly(dl)) {
        return; // changed while the gateway was asked
      }
    }
    if (new HashSet<>(wanted).equals(current)) {
      return;
    }
    change(seeds, current, wanted, RE_ADD_PAUSE_MS);
    Set<String> now = seeds.urls();
    dl.putExtra(ADDED_SEEDS_EXTRA, joinMissing(now, original));
    dl.putExtra(REMOVED_SEEDS_EXTRA, joinMissing(original, now));
    LOG.info("IPFS web seeds of " + dl.getInfoHash() + " are now " + now);
  }

  /**
   * Changes the web seeds from {@code current} to {@code wanted}. libtorrent connects to the first
   * few of its list and only adds at the end, so to put one first all of them go and come back.
   */
  static void change(Seeds seeds, Set<String> current, List<String> wanted, long pauseMs)
      throws InterruptedException {
    boolean adds = !current.containsAll(wanted);
    for (String url : current) {
      if (adds || !wanted.contains(url)) {
        seeds.remove(url);
      }
    }
    // One whose host name is being resolved stays until that ends, and meanwhile can't be added
    // again, so look until they are all there.
    for (int i = 0; i < RE_ADD_TRIES; i++) {
      List<String> missing = new ArrayList<>(wanted);
      missing.removeAll(seeds.urls());
      if (missing.isEmpty()) {
        return;
      }
      if (i > 0) {
        Thread.sleep(pauseMs);
      }
      for (String url : missing) {
        seeds.add(url);
      }
    }
  }

  private static boolean has(IpfsGateway gateway, IpfsUrl content, TorrentInfo ti, int probe) {
    IpfsUrl file = IpfsWebSeeds.fileOf(content, path(ti.files(), probe), ti.numFiles() == 1);
    return file != null && gateway.has(file, ti.files().fileSize(probe));
  }

  /** libtorrent gives up on ipfs:// web seeds, so they are read from the torrent itself. */
  private static void addNative(TorrentInfo ti, Set<String> seeds) {
    for (WebSeedEntry entry : ti.webSeeds()) {
      IpfsUrl url = IpfsUrl.parse(entry.url());
      if (url != null && url.isNative()) {
        seeds.add(entry.url());
      }
    }
  }

  /** The first file with content, or -1. */
  private static int fileToProbe(TorrentInfo ti) {
    FileStorage files = ti.files();
    for (int i = 0; i < ti.numFiles(); i++) {
      if (!files.padFileAt(i) && files.fileSize(i) > 0) {
        return i;
      }
    }
    return -1;
  }

  private static List<String> lines(BTDownload dl, String extra) {
    String value = dl.getExtra().get(extra);
    return value == null ? List.of() : List.of(value.split("\n"));
  }

  /** What {@code all} has and {@code others} doesn't, one per line, or null for nothing. */
  private static String joinMissing(Collection<String> all, Collection<String> others) {
    List<String> missing = new ArrayList<>(all);
    missing.removeAll(others);
    return missing.isEmpty() ? null : String.join("\n", missing);
  }

  // ---- adding files ----

  private String addFiles(BTDownload dl, boolean automatic) throws IOException {
    IpfsAddress address = policy.node();
    if (address == null || !mayPublish(dl)) {
      LOG.info("Not adding a transfer to the IPFS node: the settings don't allow it");
      return null;
    }
    flush(dl);
    List<IpfsNode.Source> sources = finishedFiles(dl);
    String hash = dl.getInfoHash();
    if (sources.isEmpty() || (automatic && sources.equals(added.get(hash)))) {
      return null;
    }
    LOG.info("Adding " + sources.size() + " files of " + hash + " to the IPFS node " + address);
    String cid = new IpfsNode(address).add(sources, stillAllowed(dl));
    added.put(hash, sources);
    dl.putExtra(CID_EXTRA, cid);
    LOG.info("Added " + hash + " to the IPFS node: " + cid);
    return cid;
  }

  private boolean mayPublish(BTDownload dl) {
    return policy.node() != null && !isI2pOnly(dl) && policy.networkAllowed();
  }

  /** {@link #mayPublish} during an upload, looked at every few seconds and not at every read. */
  private BooleanSupplier stillAllowed(BTDownload dl) {
    return new BooleanSupplier() {
      private long lastCheck = System.nanoTime();
      private boolean allowed = true;

      @Override
      public boolean getAsBoolean() {
        if (System.nanoTime() - lastCheck > POLICY_CHECK_NANOS) {
          allowed = mayPublish(dl);
          lastCheck = System.nanoTime();
        }
        return allowed;
      }
    };
  }

  /**
   * Whether the torrent is I2P only. The mode the engine remembers and the networks the torrent
   * runs with are both asked, so a policy file that can't be read never looks like permission; a
   * torrent that is gone counts as I2P only.
   */
  private static boolean isI2pOnly(BTDownload dl) {
    TorrentHandle th = dl.getTorrentHandle();
    return dl.getNetworkMode() == TorrentNetworkMode.I2P_ONLY
        || th.peerNetworks() == PeerNetworks.I2P_ONLY
        || !th.isValid();
  }

  /** The files the user selected, which must all be complete and on the disk. */
  private static List<IpfsNode.Source> finishedFiles(BTDownload dl) throws IOException {
    TorrentHandle th = dl.getTorrentHandle();
    TorrentInfo ti = th.torrentFile();
    List<IpfsNode.Source> sources = new ArrayList<>();
    if (ti == null) {
      return sources;
    }
    FileStorage files = ti.files();
    Priority[] priorities = th.filePriorities();
    long[] progress = th.fileProgress(TorrentHandle.PIECE_GRANULARITY);
    for (int i = 0; i < ti.numFiles(); i++) {
      boolean selected = i >= priorities.length || priorities[i] != Priority.IGNORE;
      if (!selected || files.padFileAt(i) || isLink(files, i)) {
        continue;
      }
      File file = new File(dl.getSavePath(), files.filePath(i));
      if (progress[i] < files.fileSize(i)
          || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("not complete, or not where it was downloaded: " + file);
      }
      sources.add(new IpfsNode.Source(path(files, i), file, files.fileSize(i)));
    }
    return sources;
  }

  private static boolean isLink(FileStorage files, int index) {
    return files.fileFlags(index).and_(FileStorage.FLAG_SYMLINK).nonZero();
  }

  private static String path(FileStorage files, int index) {
    return files.filePath(index).replace('\\', '/');
  }

  /** Waits until what libtorrent still had in memory is in the files. */
  private static void flush(BTDownload dl) throws IOException {
    TorrentHandle th = dl.getTorrentHandle();
    torrent_handle target = th.swig();
    CountDownLatch flushed = new CountDownLatch(1);
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {AlertType.CACHE_FLUSHED.swig()};
          }

          @Override
          public void alert(Alert<?> alert) {
            if (((TorrentAlert<?>) alert).swig().getHandle().op_eq(target)) {
              flushed.countDown();
            }
          }
        };
    dl.engine().addListener(listener);
    try {
      th.flushCache();
      if (!flushed.await(FLUSH_WAIT_SECONDS, TimeUnit.SECONDS)) {
        throw new IOException("the files were not written to the disk in time");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted", e);
    } finally {
      dl.engine().removeListener(listener);
    }
  }
}
