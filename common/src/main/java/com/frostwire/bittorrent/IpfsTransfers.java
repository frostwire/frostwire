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
import com.frostwire.jlibtorrent.AnnounceEntry;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.alerts.TorrentAlert;
import com.frostwire.jlibtorrent.swig.add_torrent_params;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Lets torrents work with an IPFS node the user already runs (frostwire/frostwire#996, #997): their
 * IPFS web seeds are fetched through the user's own gateway, and finished downloads are added to
 * the node.
 *
 * <p>Nothing here runs on the caller's thread, and nothing here can fail a transfer. Private
 * torrents, and those that may not use the clearnet (I2P only), are left alone: neither their web
 * seeds nor their files are ever mentioned to the node. What the user allows is asked again before
 * each request, so a change stops what was under way.
 */
public final class IpfsTransfers {
  private static final Logger LOG = Logger.getLogger(IpfsTransfers.class);

  /** The extra that keeps the CID a torrent's files got from the node. */
  private static final String CID_EXTRA = "ipfs_cid";

  /** The extra that says what was added and to which node, so nothing is added twice by itself. */
  private static final String ADDED_FILES_EXTRA = "ipfs_added";

  /**
   * The extras with the web seeds this class ever added to a torrent, and the ones of its own it
   * ever removed, one URL per line. They are saved before the web seeds change and stay, so
   * whatever moment the web seeds were saved at, the torrent's own ones can be told apart.
   */
  private static final String ADDED_SEEDS_EXTRA = "ipfs_seeds_added";

  private static final String REMOVED_SEEDS_EXTRA = "ipfs_seeds_removed";

  private static final Pattern I2P_URL =
      Pattern.compile("[^/]*//[^/?#]*\\.i2p([:/?#]|$)", Pattern.CASE_INSENSITIVE);

  private static final long FLUSH_WAIT_SECONDS = 30;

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

  /** Runs between saving how to undo a change of web seeds and making it; tests look there. */
  volatile Runnable beforeSeedsChange = () -> {};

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
   * Puts the user's gateway in place of, or next to, the public IPFS gateways among the web seeds
   * of a transfer; or takes it out again when the user turned it off. Returns at once.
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
   * Adds the finished files of a transfer to the user's node because the user asked. Private and
   * I2P only torrents are refused. Returns at once.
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

  /** Waits for the updates of web seeds asked for so far; for tests. */
  void awaitWebSeeds() throws Exception {
    seedsQueue.submit(() -> {}).get();
  }

  private void applyWebSeeds(BTDownload dl) {
    TorrentHandle th = dl.getTorrentHandle();
    TorrentInfo ti = th.isValid() ? th.torrentFile() : null;
    if (ti == null) {
      return;
    }
    Set<String> current = webSeeds(th);
    Set<String> original = original(dl.getExtra(), current);
    IpfsAddress address = isPublic(dl) ? policy.gateway() : null;
    if (address == null) {
      change(dl, IpfsWebSeeds.plan(current, original, content -> null, false), original);
      return;
    }
    int probe = fileToProbe(th, ti);
    if (probe < 0 || !IpfsWebSeeds.hasIpfs(original)) {
      return;
    }
    boolean onlyLocal = policy.onlyLocalGateway();
    BooleanSupplier allowed =
        () ->
            address.equals(policy.gateway())
                && onlyLocal == policy.onlyLocalGateway()
                && mayUseNetwork(dl);
    IpfsGateway gateway = new IpfsGateway(address);
    // Once something changed nothing more is asked, and what was found out is not used
    boolean[] stopped = {false};
    IpfsWebSeeds.Change change =
        IpfsWebSeeds.plan(
            current,
            original,
            content -> {
              stopped[0] = stopped[0] || !allowed.getAsBoolean();
              return !stopped[0] && has(gateway, content, ti, probe) ? content.at(address) : null;
            },
            onlyLocal);
    if (stopped[0] || !allowed.getAsBoolean()) {
      LOG.info("The IPFS web seeds stay as they are: the settings changed meanwhile");
      return;
    }
    change(dl, change, original);
  }

  private void change(BTDownload dl, IpfsWebSeeds.Change change, Set<String> original) {
    if (change.add().isEmpty() && change.remove().isEmpty()) {
      return;
    }
    Set<String> added = lines(dl.getExtra(), ADDED_SEEDS_EXTRA);
    added.addAll(change.add());
    added.removeAll(original);
    Set<String> removed = lines(dl.getExtra(), REMOVED_SEEDS_EXTRA);
    removed.addAll(change.remove());
    removed.retainAll(original);
    dl.putExtras(
        Map.of(
            ADDED_SEEDS_EXTRA,
            String.join("\n", added),
            REMOVED_SEEDS_EXTRA,
            String.join("\n", removed)));
    beforeSeedsChange.run();
    TorrentHandle th = dl.getTorrentHandle();
    change.remove().forEach(th::removeUrlSeed);
    change.add().forEach(th::addUrlSeed);
    LOG.info("IPFS web seeds of " + dl.getInfoHash() + ": " + change);
  }

  /**
   * The web seeds libtorrent saves with the torrent. {@link TorrentHandle#urlSeeds()} also lists
   * where they redirected to, which is temporary.
   */
  private static Set<String> webSeeds(TorrentHandle th) {
    add_torrent_params saved = th.swig().get_resume_data();
    return new LinkedHashSet<>(Vectors.string_vector2list(saved.get_url_seeds()));
  }

  /** The web seeds the torrent has without the changes of this class. */
  private static Set<String> original(Map<String, String> extra, Set<String> current) {
    Set<String> original = new LinkedHashSet<>(current);
    original.removeAll(lines(extra, ADDED_SEEDS_EXTRA));
    original.addAll(lines(extra, REMOVED_SEEDS_EXTRA));
    return original;
  }

  /** The web seeds of a torrent with these extras that may be told to others. */
  static Set<String> originalWebSeeds(TorrentHandle th, Map<String, String> extra) {
    return original(extra, webSeeds(th));
  }

  /** Whether the user's gateway was ever among the web seeds of a torrent with these extras. */
  static boolean changedWebSeeds(Map<String, String> extra) {
    return extra.containsKey(ADDED_SEEDS_EXTRA);
  }

  /**
   * A magnet link of the torrent as libtorrent makes it, with its web seeds replaced by the
   * torrent's own: libtorrent writes the ones in use, the user's gateway among them.
   */
  static String withOriginalWebSeeds(String magnet, BTDownload dl) {
    if (magnet == null || !(magnet.contains("&ws=") || changedWebSeeds(dl.getExtra()))) {
      return magnet;
    }
    StringBuilder uri = new StringBuilder(magnet.replaceAll("&ws=[^&]*", ""));
    try {
      for (String url : originalWebSeeds(dl.getTorrentHandle(), dl.getExtra())) {
        uri.append("&ws=").append(UrlUtils.encode(url));
      }
    } catch (RuntimeException e) {
      LOG.warn("A magnet link goes without its web seeds", e);
    }
    return uri.toString();
  }

  private static boolean has(IpfsGateway gateway, IpfsUrl content, TorrentInfo ti, int probe) {
    IpfsUrl file = IpfsWebSeeds.fileOf(content, path(ti.files(), probe), ti.numFiles() == 1);
    return file != null && gateway.has(file, ti.files().fileSize(probe));
  }

  /** The first file with content that the user selected, or -1. */
  private static int fileToProbe(TorrentHandle th, TorrentInfo ti) {
    FileStorage files = ti.files();
    Priority[] priorities = th.filePriorities();
    for (int i = 0; i < ti.numFiles(); i++) {
      if (isWanted(files, priorities, i) && files.fileSize(i) > 0) {
        return i;
      }
    }
    return -1;
  }

  private static Set<String> lines(Map<String, String> extra, String key) {
    String value = extra.get(key);
    return value == null || value.isEmpty()
        ? new LinkedHashSet<>()
        : new LinkedHashSet<>(Arrays.asList(value.split("\n")));
  }

  // ---- adding files ----

  private String addFiles(BTDownload dl, boolean automatic) throws IOException {
    IpfsAddress address = policy.node();
    BooleanSupplier allowed =
        () -> address.equals(policy.node()) && isPublic(dl) && mayUseNetwork(dl);
    if (address == null || !allowed.getAsBoolean()) {
      LOG.info("Not adding a transfer to the IPFS node: it is not allowed");
      return null;
    }
    flush(dl);
    List<IpfsNode.Source> sources = finishedFiles(dl);
    String files = address + " " + fingerprint(sources);
    if (sources.isEmpty() || (automatic && files.equals(dl.getExtra().get(ADDED_FILES_EXTRA)))) {
      return null;
    }
    String hash = dl.getInfoHash();
    LOG.info("Adding " + sources.size() + " files of " + hash + " to the IPFS node " + address);
    String cid = new IpfsNode(address).add(sources, allowed);
    dl.putExtras(Map.of(CID_EXTRA, cid, ADDED_FILES_EXTRA, files));
    LOG.info("Added " + hash + " to the IPFS node: " + cid);
    return cid;
  }

  /** Tells one selection of a torrent's files from another. */
  private static String fingerprint(List<IpfsNode.Source> sources) {
    StringBuilder paths = new StringBuilder();
    for (IpfsNode.Source source : sources) {
      paths.append(source.path()).append('\n');
    }
    return sources.size() + "-" + Integer.toHexString(paths.toString().hashCode());
  }

  private boolean mayUseNetwork(BTDownload dl) {
    return clearnetAllowed(dl) && policy.networkAllowed();
  }

  /** Whether the torrent is neither a private nor an I2P only one. */
  private static boolean isPublic(BTDownload dl) {
    TorrentInfo ti = dl.getTorrentHandle().torrentFile();
    return ti != null && !ti.isPrivate() && clearnetAllowed(dl);
  }

  /**
   * Whether the torrent may use the clearnet. The mode the engine remembers and what the torrent
   * runs with are both asked; when it can't be told (the torrent is gone, the session is stopping)
   * the answer is no.
   */
  private static boolean clearnetAllowed(BTDownload dl) {
    try {
      TorrentHandle th = dl.getTorrentHandle();
      return th.isValid()
          && dl.getNetworkMode() != TorrentNetworkMode.I2P_ONLY
          && TorrentNetworkFlags.clearnetAllowed(
              th.peerNetworks(),
              th.isI2pTorrent() || hasI2pTracker(th),
              dl.engine()
                  .settings()
                  .getBoolean(settings_pack.bool_types.allow_i2p_mixed.swigValue()));
    } catch (RuntimeException e) {
      LOG.warn("Can't tell the networks of a torrent: taken as I2P only", e);
      return false;
    }
  }

  private static boolean hasI2pTracker(TorrentHandle th) {
    for (AnnounceEntry tracker : th.trackers()) {
      if (I2P_URL.matcher(tracker.url()).lookingAt()) {
        return true;
      }
    }
    return false;
  }

  /** The files the user selected, which must all be complete and in the torrent's folder. */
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
    Path folder = dl.getSavePath().toPath().toRealPath();
    for (int i = 0; i < ti.numFiles(); i++) {
      if (!isWanted(files, priorities, i)) {
        continue;
      }
      String path = path(files, i);
      if (progress[i] < files.fileSize(i)) {
        throw new IOException("not complete: " + path);
      }
      // The torrent's own folder must not be a link either
      Path top = folder.resolve(path.split("/")[0]).toRealPath(LinkOption.NOFOLLOW_LINKS);
      Path file = folder.resolve(path).toRealPath();
      if (!file.startsWith(top) || !Files.isRegularFile(file)) {
        throw new IOException("not in the torrent's folder: " + path);
      }
      sources.add(new IpfsNode.Source(path, file.toFile(), files.fileSize(i)));
    }
    return sources;
  }

  private static boolean isWanted(FileStorage files, Priority[] priorities, int index) {
    return (index >= priorities.length || priorities[index] != Priority.IGNORE)
        && !files.padFileAt(index)
        && !isLink(files, index);
  }

  private static boolean isLink(FileStorage files, int index) {
    return files.fileFlags(index).and_(FileStorage.FLAG_SYMLINK).nonZero();
  }

  private static String path(FileStorage files, int index) {
    return files.filePath(index).replace('\\', '/');
  }

  /**
   * Waits until what libtorrent still had in memory is in the files. "Finished" comes before that:
   * on Windows more than half of the files just finished were still different when read back, for
   * up to 0.2 seconds.
   */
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
