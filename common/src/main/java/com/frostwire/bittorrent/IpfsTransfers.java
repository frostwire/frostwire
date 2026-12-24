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
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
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
  private final ScheduledExecutorService seedsQueue =
      ExecutorsHelper.newScheduledThreadPool(1, "ipfs-web-seeds");
  private final ExecutorService addQueue =
      ExecutorsHelper.newFixedSizeUnboundedThreadPool(1, "ipfs-add");

  /** What libtorrent did not change yet, by transfer. Only the web seeds' thread uses it. */
  private final Map<BTDownload, IpfsWebSeeds.Change> unfinished = new HashMap<>();

  /** The pause before a change of web seeds is tried again; tests make it short. */
  volatile long changePauseMs = 1_000;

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
   * <p>libtorrent downloads from a few web seeds of a torrent at a time, the first ones of its list
   * that work, and the user's gateway comes last: next to several public ones that work it may have
   * to wait until one of them fails.
   *
   * @param dl a transfer that was added, or whose settings changed
   */
  public void updateWebSeeds(BTDownload dl) {
    dl.afterReAdd = () -> updateWebSeeds(dl);
    onSeedsQueue(0, () -> applyWebSeeds(dl));
  }

  /**
   * Adds the files of a transfer that just finished to the user's node, if the user turned that on.
   * Only for what was downloaded now: the torrents that are complete when FrostWire starts, or that
   * the user made, finish too, and are not added. As with {@link #add}, the bytes on the disk are
   * sent. Returns at once.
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
            LOG.warn("Could not add a finished download to the IPFS node: " + kind(t));
          }
        });
  }

  /**
   * Adds the finished files of a transfer to the user's node because the user asked. What is sent
   * is what the files have on the disk by then, which is not compared with the torrent again.
   * Private and I2P only torrents are refused. Returns at once.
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
            LOG.warn("Could not add a transfer to the IPFS node: " + kind(t));
          }
          done.accept(cid);
        });
  }

  /**
   * What went wrong, for the log. Only our own plain exceptions say it in words: the message of
   * others can be a path or an address.
   */
  private static String kind(Throwable t) {
    return t.getClass() == IOException.class ? t.getMessage() : t.getClass().getSimpleName();
  }

  // ---- web seeds ----

  /** Waits for the updates of web seeds asked for so far; for tests. */
  void awaitWebSeeds() throws Exception {
    seedsQueue.submit(() -> {}).get();
  }

  private void onSeedsQueue(long delayMs, Runnable work) {
    seedsQueue.schedule(
        () -> {
          try {
            work.run();
          } catch (Throwable t) {
            LOG.warn("Could not update the IPFS web seeds of a transfer: " + kind(t));
          }
        },
        delayMs,
        TimeUnit.MILLISECONDS);
  }

  private void applyWebSeeds(BTDownload dl) {
    unfinished.remove(dl);
    TorrentHandle th = dl.getTorrentHandle();
    TorrentInfo ti = th.isValid() ? th.torrentFile() : null;
    if (ti == null) {
      return;
    }
    IpfsAddress address = policy.gateway();
    List<String> current = webSeeds(th);
    List<String> kept = dl.engine().originalWebSeeds(th);
    List<String> original = kept != null ? kept : current;
    if (address == null || !isPublic(dl)) {
      change(
          dl,
          IpfsWebSeeds.plan(current, original, content -> null, false),
          original,
          () -> policy.gateway() == null || !isPublic(dl));
      return;
    }
    int probe = fileToProbe(dl, ti);
    if (probe < 0 || !IpfsWebSeeds.hasIpfs(original)) {
      return;
    }
    boolean onlyLocal = policy.onlyLocalGateway();
    BooleanSupplier allowed =
        () ->
            address.equals(policy.gateway())
                && onlyLocal == policy.onlyLocalGateway()
                && isPublic(dl)
                && policy.networkAllowed();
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
    change(dl, change, original, allowed);
  }

  private void change(
      BTDownload dl, IpfsWebSeeds.Change change, List<String> original, BooleanSupplier allowed) {
    if (change.isEmpty()) {
      return;
    }
    LOG.info(
        "IPFS web seeds: "
            + change.add().size()
            + " to add, "
            + change.remove().size()
            + " to remove");
    dl.engine().keepOriginalWebSeeds(dl.getTorrentHandle(), original, change.add());
    tryChange(dl, change, allowed);
  }

  /**
   * Makes a change and looks whether libtorrent did it: a web seed it is looking up in the DNS
   * can't be added again until it is done with it. What is left is tried later, while it is still
   * allowed, without keeping other transfers waiting.
   */
  private void tryChange(BTDownload dl, IpfsWebSeeds.Change change, BooleanSupplier allowed) {
    TorrentHandle th = dl.getTorrentHandle();
    change.remove().forEach(th::removeUrlSeed);
    change.add().forEach(th::addUrlSeed);
    IpfsWebSeeds.Change left = change.left(webSeeds(th));
    if (left.isEmpty()) {
      return;
    }
    unfinished.put(dl, left);
    onSeedsQueue(
        changePauseMs,
        () -> {
          // Nothing is left of it when the transfer was updated again meanwhile
          if (unfinished.remove(dl, left)
              && dl.getTorrentHandle().isValid()
              && allowed.getAsBoolean()) {
            tryChange(dl, left, allowed);
          }
        });
  }

  /**
   * The web seeds libtorrent saves with the torrent. {@link TorrentHandle#urlSeeds()} also lists
   * where they redirected to, which is temporary.
   */
  private static List<String> webSeeds(TorrentHandle th) {
    return Vectors.string_vector2list(th.swig().get_resume_data().get_url_seeds());
  }

  private static boolean has(IpfsGateway gateway, IpfsUrl content, TorrentInfo ti, int probe) {
    IpfsUrl file = IpfsWebSeeds.fileOf(content, path(ti.files(), probe), ti.numFiles() == 1);
    return file != null && gateway.has(file, ti.files().fileSize(probe));
  }

  /** The first file with content that the user selected, or -1. */
  private static int fileToProbe(BTDownload dl, TorrentInfo ti) {
    for (int i : selectedFiles(dl)) {
      if (ti.files().fileSize(i) > 0) {
        return i;
      }
    }
    return -1;
  }

  // ---- adding files ----

  private String addFiles(BTDownload dl, boolean automatic) throws IOException {
    IpfsAddress address = policy.node();
    Set<Integer> selected = selectedFiles(dl);
    BooleanSupplier allowed =
        () ->
            address.equals(policy.node())
                && isPublic(dl)
                && selectedFiles(dl).containsAll(selected)
                && policy.networkAllowed();
    if (address == null || !allowed.getAsBoolean()) {
      LOG.info("Not adding a transfer to the IPFS node: it is not allowed");
      return null;
    }
    flush(dl);
    List<IpfsNode.Source> sources = finishedFiles(dl, selected);
    String files = address + " " + fingerprint(sources);
    if (sources.isEmpty() || (automatic && files.equals(dl.getExtra().get(ADDED_FILES_EXTRA)))) {
      return null;
    }
    LOG.info("Adding " + sources.size() + " files to the IPFS node");
    String cid = new IpfsNode(address).add(sources, allowed);
    dl.putExtras(Map.of(CID_EXTRA, cid, ADDED_FILES_EXTRA, files));
    LOG.info("Added " + sources.size() + " files to the IPFS node");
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

  /**
   * Returns whether a torrent is refused because it may only use I2P. Calls libtorrent: not on the
   * UI thread.
   *
   * @param dl the transfer
   */
  public static boolean isI2pOnly(BTDownload dl) {
    return dl.getTorrentHandle().isValid() && !clearnetAllowed(dl);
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
      LOG.warn("Can't tell the networks of a torrent, taken as I2P only: " + kind(e));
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

  /** The files the user selected, without the ones that only fill space, and the links. */
  private static Set<Integer> selectedFiles(BTDownload dl) {
    TorrentHandle th = dl.getTorrentHandle();
    TorrentInfo ti = th.torrentFile();
    Set<Integer> selected = new LinkedHashSet<>();
    if (ti == null) {
      return selected;
    }
    FileStorage files = ti.files();
    Priority[] priorities = th.filePriorities();
    for (int i = 0; i < ti.numFiles(); i++) {
      if ((i >= priorities.length || priorities[i] != Priority.IGNORE)
          && !files.padFileAt(i)
          && !isLink(files, i)) {
        selected.add(i);
      }
    }
    return selected;
  }

  /** The selected files where they are now, which must all be complete. */
  private static List<IpfsNode.Source> finishedFiles(BTDownload dl, Set<Integer> selected)
      throws IOException {
    TorrentHandle th = dl.getTorrentHandle();
    FileStorage files = th.torrentFile().files();
    long[] progress = th.fileProgress(TorrentHandle.PIECE_GRANULARITY);
    Path folder = new File(th.savePath()).toPath().toRealPath();
    List<IpfsNode.Source> sources = new ArrayList<>();
    for (int i : selected) {
      if (progress[i] < files.fileSize(i)) {
        throw new IOException("a file is not complete");
      }
      String path = path(files, i);
      sources.add(
          new IpfsNode.Source(path, fileWithoutLinks(folder, path).toFile(), files.fileSize(i)));
    }
    return sources;
  }

  /** The real path of a torrent's file, when neither it nor a folder on the way is a link. */
  private static Path fileWithoutLinks(Path folder, String path) throws IOException {
    Path file = folder;
    BasicFileAttributes attributes = null;
    for (String name : path.split("/")) {
      file = file.resolve(name);
      attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      if (attributes.isSymbolicLink() || attributes.isOther()) { // other: a Windows junction
        throw new IOException("a file is reached through a link");
      }
    }
    Path real = file.toRealPath();
    if (attributes == null || !attributes.isRegularFile() || !real.startsWith(folder)) {
      throw new IOException("not a file of the torrent");
    }
    return real;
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
