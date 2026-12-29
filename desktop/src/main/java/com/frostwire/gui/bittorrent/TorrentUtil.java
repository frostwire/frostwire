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

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.DefaultTrackers;
import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.swig.*;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.LocalIndex;
import com.frostwire.search.relay.SharedTorrentIndexer;
import com.frostwire.transfers.TransferItem;
import com.frostwire.util.Logger;
import com.frostwire.util.UrlUtils;
import com.limegroup.gnutella.gui.DialogOption;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.VPNDropGuard;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import com.limegroup.gnutella.gui.search.TorrentUISearchResult;
import com.limegroup.gnutella.gui.search.UISearchResult;
import com.limegroup.gnutella.settings.SharingSettings;
import com.limegroup.gnutella.util.FrostWireUtils;
import java.awt.*;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * Static helpers for torrents in the Transfers table: finding the transfer that owns a file,
 * building magnet links, asking the user before seeding, and creating torrents from files or
 * folders.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TorrentUtil {
  private static final Logger LOG = Logger.getLogger(TorrentUtil.class);

  /**
   * Finds the BitTorrent transfers that contain each of the given files among their items. It lists
   * every transfer of the table once, however many files are given; do not call it on the EDT.
   *
   * @param files the files to look for, compared with {@code equals} against each item's file
   * @return for each given file its owning transfers in table order, an empty list when no transfer
   *     has it
   */
  public static Map<File, List<BittorrentDownload>> getOwners(Collection<File> files) {
    List<BittorrentDownload> transfers = new ArrayList<>();
    for (BTDownload d : BTDownloadMediator.instance().getDownloads()) {
      if (d instanceof BittorrentDownload) {
        transfers.add((BittorrentDownload) d);
      }
    }
    return ownersOfFiles(
        files, transfers, bt -> bt.getDl().getItems().stream().map(TransferItem::getFile).toList());
  }

  static <T> Map<File, List<T>> ownersOfFiles(
      Collection<File> files, List<T> transfers, Function<T, List<File>> filesOf) {
    Map<File, List<T>> owners = new HashMap<>();
    for (File file : files) {
      owners.put(file, new ArrayList<>());
    }
    for (T transfer : transfers) {
      for (File file : new HashSet<>(filesOf.apply(transfer))) {
        List<T> fileOwners = owners.get(file);
        if (fileOwners != null) {
          fileOwners.add(transfer);
        }
      }
    }
    return owners;
  }

  private static Set<File> getIncompleteFiles() {
    Set<File> set = new HashSet<>();
    List<BTDownload> downloads = BTDownloadMediator.instance().getDownloads();
    for (BTDownload d : downloads) {
      if (d instanceof BittorrentDownload) {
        BittorrentDownload bt = (BittorrentDownload) d;
        com.frostwire.bittorrent.BTDownload dl = bt.getDl();
        set.addAll(dl.getIncompleteFiles());
      }
    }
    return set;
  }

  private static Set<File> getPartsFiles() {
    Set<File> set = new HashSet<>();
    List<BTDownload> downloads = BTDownloadMediator.instance().getDownloads();
    for (BTDownload d : downloads) {
      if (d instanceof BittorrentDownload) {
        BittorrentDownload bt = (BittorrentDownload) d;
        com.frostwire.bittorrent.BTDownload dl = bt.getDl();
        set.add(dl.partsFile());
      }
    }
    return set;
  }

  /**
   * Builds a bare magnet link, {@code magnet:?xt=urn:btih:HASH}, with no name or trackers.
   *
   * @param hash the info-hash, as hex
   */
  public static String getMagnet(String hash) {
    return "magnet:?xt=urn:btih:" + hash;
  }

  /**
   * Returns the magnet link of a search result: the result's own torrent URL when that already is a
   * magnet link, otherwise a bare one made from its hash.
   *
   * @param sr the search result, torrent or not
   */
  public static String getMagnet(UISearchResult sr) {
    if (sr instanceof TorrentUISearchResult) {
      String torrentUrl = ((TorrentUISearchResult) sr).getTorrentUrl();
      if (torrentUrl.startsWith("magnet:?")) {
        return torrentUrl;
      }
    }
    return getMagnet(sr.getHash());
  }

  /**
   * Returns the magnet link of a torrent of any type, with its name and trackers.
   *
   * @param peers the {@code x.pe} parameters to end it with, as {@code BTEngine.magnetPeers()}
   *     gives them
   */
  static String getMagnet(TorrentInfo torrent, String peers) {
    return torrent.makeMagnetUri() + peers;
  }

  /**
   * Returns the link to share a torrent with: a web page that opens its magnet link, or the magnet
   * link itself for a v2-only torrent, because the page's address is made of a v1 hash.
   *
   * @param peers as in {@link #getMagnet(TorrentInfo, String)}
   */
  static String getShareLink(TorrentInfo torrent, String peers) {
    return torrent.infoHashType().has_v1()
        ? "http://maglnk.xyz/"
            + torrent.infoHashV1()
            + "/?"
            + getMagnetURLParameters(torrent, peers)
        : getMagnet(torrent, peers);
  }

  private static String getMagnetURLParameters(TorrentInfo torrent, String peers) {
    StringBuilder sb = new StringBuilder();
    // dn (display name)
    sb.append("dn=");
    sb.append(UrlUtils.encode(torrent.name()));
    // tr (trackers)
    final List<AnnounceEntry> trackers = torrent.trackers();
    for (AnnounceEntry tracker : trackers) {
      final String url = tracker.url();
      sb.append("&tr=");
      sb.append(UrlUtils.encode(url));
    }
    // x.pe (bootstrapping peer(s) ip:port)
    sb.append(peers);
    return sb.toString();
  }

  /**
   * Returns the files of the running torrents that are not real content yet: the incomplete files
   * and the {@code .parts} files, so scanners (the Library, for one) can skip them. Walks all the
   * transfers.
   */
  public static Set<File> getIgnorableFiles() {
    Set<File> set = TorrentUtil.getIncompleteFiles();
    set.addAll(getPartsFiles());
    return set;
  }

  /**
   * Resumes the given transfers after making sure the user accepts seeding. When seeding finished
   * torrents is off and one of the transfers is complete (or {@code downloaders} is null) it shows
   * a yes/no dialog, and turns the seeding setting on if the user agrees. Call it on the EDT. With
   * VPN-Drop protection on, the VPN is looked for in the background first, so this can return
   * before anything is asked or resumed. Nothing is resumed while the VPN drop guard blocks
   * BitTorrent.
   *
   * @param downloaders the transfers to resume, or null to only ask about enabling seeding
   * @param onAllowed runs on the EDT when seeding is allowed, after the transfers were resumed; it
   *     does not run when the user declined or BitTorrent is blocked
   */
  public static void askForPermissionToSeedAndSeedDownloads(
      BTDownload[] downloaders, Runnable onAllowed) {
    VPNDropGuard.runIfAllowed(
        () -> {
          if (askToSeedAndResume(downloaders)) {
            onAllowed.run();
          }
        });
  }

  private static boolean askToSeedAndResume(BTDownload[] downloaders) {
    boolean allowedToResume = true;
    boolean oneIsCompleted = false;
    if (downloaders != null) {
      for (BTDownload downloader : downloaders) {
        if (downloader.isCompleted()) {
          oneIsCompleted = true;
          break;
        }
      }
    }
    if ((oneIsCompleted || downloaders == null)
        && !SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
      DialogOption answer;
      String message1 = "";
      if (downloaders != null) {
        message1 =
            (downloaders.length > 1)
                ? I18n.tr(
                    "One of the transfers is complete and resuming will cause it to start seeding")
                : I18n.tr(
                    "This transfer is already complete, resuming it will cause it to start seeding");
      }
      String message2 = I18n.tr("Do you want to enable torrent seeding?");
      answer = GUIMediator.showYesNoMessage(message1 + "\n\n" + message2, DialogOption.YES);
      allowedToResume = answer.equals(DialogOption.YES);
      if (allowedToResume) {
        SharingSettings.SEED_FINISHED_TORRENTS.setValue(true);
      }
    }
    if (allowedToResume && downloaders != null) {
      for (BTDownload downloader : downloaders) {
        downloader.resume();
      }
    }
    return allowedToResume;
  }

  /**
   * Creates a torrent with the default tracker list (plus DHT) and optionally shows the share
   * dialog. Trackers help the public swarm bootstrap content the mesh advertises via x.pe
   * endpoints.
   *
   * @param file - The file/dir to make a torrent out of
   * @param uiTorrentMakerListener - an optional listener of this process
   * @param showShareTorrentDialog - show the share dialog when done
   */
  public static void makeTorrentAndDownload(
      final File file,
      final UITorrentMakerListener uiTorrentMakerListener,
      final boolean showShareTorrentDialog) {
    makeTorrentAndDownload(file, uiTorrentMakerListener, showShareTorrentDialog, false);
  }

  /**
   * Creates a torrent with the default tracker list (plus DHT), with specified type, and optionally
   * shows the share dialog.
   *
   * @param file - The file/dir to make a torrent out of
   * @param uiTorrentMakerListener - an optional listener of this process
   * @param showShareTorrentDialog - show the share dialog when done
   * @param torrentType - the type of torrent to create (v1, v2, or hybrid)
   */
  public static void makeTorrentAndDownload(
      final File file,
      final UITorrentMakerListener uiTorrentMakerListener,
      final boolean showShareTorrentDialog,
      TorrentType torrentType) {
    makeTorrentAndDownload(
        file, uiTorrentMakerListener, showShareTorrentDialog, false, torrentType);
  }

  /**
   * Builds the libtorrent info-hash holder of a torrent, using the v2 hash when it has one and the
   * v1 hash otherwise.
   *
   * @param ti the torrent's metadata
   */
  public static info_hash_t infoHashTFromTorrentInfo(TorrentInfo ti) {
    Sha256Hash v2 = ti.infoHashV2(); // may be null or all zeros
    if (v2 != null && !v2.isAllZeros()) {
      return new info_hash_t(v2.swig()); // ctor from v2 hash
    }
    Sha1Hash v1 = ti.infoHashV1();
    return new info_hash_t(v1.swig()); // fallback
  }

  /**
   * Gets the appropriate info hash string for the torrent, handling both v1 and v2 torrents. For
   * v2-only torrents, returns the v2 hash; for v1-only or hybrid torrents, returns the v1 hash.
   *
   * @param ti The TorrentInfo object
   * @return The hash string, or null if neither hash is available
   */
  public static String getInfoHashString(TorrentInfo ti) {
    try {
      // For v2-only torrents, use v2 hash
      if (ti.infoHashV1() == null) {
        Sha256Hash v2 = ti.infoHashV2();
        return v2 != null ? v2.toString() : null;
      }
      // For v1-only or hybrid torrents, use v1 hash for compatibility
      return ti.infoHashV1().toString();
    } catch (Exception e) {
      // Fallback: try v2 hash if v1 fails
      try {
        Sha256Hash v2 = ti.infoHashV2();
        return v2 != null ? v2.toString() : null;
      } catch (Exception e2) {
        return null;
      }
    }
  }

  /**
   * @param file - The file/dir to make a torrent out of
   * @param uiTorrentMakerListener - an optional listener of this process
   * @param showShareTorrentDialog - show the share dialog when done
   * @param dhtTrackedOnly - if true, no trackers are added, otherwise adds a list of default
   *     trackers.
   */
  private static void makeTorrentAndDownload(
      final File file,
      final UITorrentMakerListener uiTorrentMakerListener,
      final boolean showShareTorrentDialog,
      boolean dhtTrackedOnly) {
    makeTorrentAndDownload(
        file, uiTorrentMakerListener, showShareTorrentDialog, dhtTrackedOnly, TorrentType.HYBRID);
  }

  /**
   * @param file - The file/dir to make a torrent out of
   * @param uiTorrentMakerListener - an optional listener of this process
   * @param showShareTorrentDialog - show the share dialog when done
   * @param dhtTrackedOnly - if true, no trackers are added, otherwise adds a list of default
   *     trackers.
   * @param torrentType - the type of torrent to create (v1, v2, or hybrid)
   */
  private static void makeTorrentAndDownload(
      final File file,
      final UITorrentMakerListener uiTorrentMakerListener,
      final boolean showShareTorrentDialog,
      boolean dhtTrackedOnly,
      TorrentType torrentType) {
    if (EventQueue.isDispatchThread()) {
      // DO NOT DO THIS ON THE EDT
      TorrentMakerQueue.schedule(
          () ->
              makeTorrentAndDownload(
                  file,
                  uiTorrentMakerListener,
                  showShareTorrentDialog,
                  dhtTrackedOnly,
                  torrentType));
      return;
    }

    if (file == null || !file.exists()) {
      LOG.warn("TorrentUtil:makeTorrentAndDownload refused, file does not exist: " + file);
      if (uiTorrentMakerListener != null) {
        uiTorrentMakerListener.onException();
      }
      return;
    }

    try {
      add_files_listener addf_listener =
          new add_files_listener() {
            @Override
            public boolean pred(String p) {
              return true;
            }
          };
      // libtorrent 2.1 lists the files first and creates the torrent from that list. The listener
      // is a director: only delete() frees it, and so the vector once the torrent has its copy.
      create_file_entry_vector files;
      try {
        files =
            libtorrent.list_files_ex(file.getAbsolutePath(), addf_listener, new create_flags_t());
      } finally {
        addf_listener.delete();
      }
      create_torrent torrentCreator;
      try {
        torrentCreator = getCreateTorrent(dhtTrackedOnly, files, torrentType);
      } finally {
        files.delete();
      }
      final File torrentFile =
          new File(SharingSettings.TORRENTS_DIR_SETTING.getValue(), file.getName() + ".torrent");
      final error_code ec = new error_code();

      // libtorrent.set_piece_hashes_ex crashes on macos because of its use of mmap, which handles
      // memory errors via SIGBUS/SIGSEGV
      // and these signals sometimes leak to java and crash the JVM.
      // In windows this is not an issue because mmap provides structured exception handling.

      // no such issues with the posix disk io version.
      libtorrent.set_piece_hashes_posix_disk_io(
          torrentCreator,
          file.getParentFile().getAbsolutePath(),
          new set_piece_hashes_listener() {
            final AtomicBoolean progressInvoked = new AtomicBoolean(false);
            int totalPieces = torrentCreator.num_pieces();

            @Override
            public void progress(int n_piece) {
              if (n_piece < 0) {
                return;
              }
              if (totalPieces <= 0) {
                totalPieces = torrentCreator.num_pieces();
              }
              if (uiTorrentMakerListener != null) {
                if (!progressInvoked.get()) {
                  progressInvoked.set(true);
                  GUIMediator.safeInvokeLater(uiTorrentMakerListener::beforeOpenForSeedInUIThread);
                }
                GUIMediator.safeInvokeLater(
                    () -> {
                      uiTorrentMakerListener.onPieceProgress(n_piece, totalPieces);
                    });
              }
            }
          },
          ec);

      if (ec.value() != 0 && uiTorrentMakerListener != null) {
        uiTorrentMakerListener.onCreateTorrentError(ec);
        return;
      }
      if (!file.exists()) {
        // The transfer was removed with its data meanwhile: seeding would download it again.
        LOG.warn("TorrentUtil:makeTorrentAndDownload stopped, file was removed: " + file);
        if (uiTorrentMakerListener != null) {
          uiTorrentMakerListener.onException();
        }
        return;
      }
      final entry torrentEntry = torrentCreator.generate();
      byte[] bencoded_torrent_bytes = Vectors.byte_vector2bytes(torrentEntry.bencode());
      FileOutputStream fos = new FileOutputStream(torrentFile);
      BufferedOutputStream bos = new BufferedOutputStream(fos);
      bos.write(bencoded_torrent_bytes);
      bos.flush();
      bos.close();
      final TorrentInfo torrent = TorrentInfo.bdecode(bencoded_torrent_bytes);
      indexCreatedTorrent(torrent, file.getName());
      if (showShareTorrentDialog) {
        // Still on the torrent maker's thread: load the dialog's button icons here, not on the
        // EDT (frostwire/frostwire#1514).
        ShareTorrentDialog.preloadButtonIcons();
      }
      GUIMediator.safeInvokeLater(
          () -> {
            if (uiTorrentMakerListener != null) {
              uiTorrentMakerListener.beforeOpenForSeedInUIThread();
            }
            GUIMediator.instance().openTorrentForSeed(torrentFile, file.getParentFile());
            if (showShareTorrentDialog) {
              new ShareTorrentDialog(GUIMediator.getAppFrame(), torrent).setVisible(true);
            }
          });
    } catch (final Exception e) {
      e.printStackTrace();
      if (uiTorrentMakerListener != null) {
        uiTorrentMakerListener.onException();
      }
    }
  }

  private static void indexCreatedTorrent(TorrentInfo torrent, String name) {
    try {
      LocalIndex index = DesktopSearchEngines.distributed().localIndex();
      if (index == null) {
        LOG.warn("TorrentUtil: no LocalIndex yet, created torrent not in mesh until downloadAdded");
        return;
      }
      IdentityKeys identity = DesktopSearchEngines.distributed().identity();
      SharedTorrentIndexer indexer =
          new SharedTorrentIndexer(
              index,
              identity,
              com.limegroup.gnutella.gui.search.LocalSearchEngineWire::indexChanged);
      indexer.indexTorrentInfo(torrent, name);
    } catch (Throwable t) {
      LOG.warn("TorrentUtil: failed to index created torrent", t);
    }
  }

  private static @NotNull create_torrent getCreateTorrent(
      boolean dhtTrackedOnly, create_file_entry_vector files, TorrentType torrentType) {
    create_torrent torrentCreator = createTorrentWithType(files, torrentType);
    if (!dhtTrackedOnly) {
      for (String tracker : DefaultTrackers.ANNOUNCE_URLS) {
        torrentCreator.add_tracker(tracker, 0);
      }
    }
    torrentCreator.set_priv(false);
    torrentCreator.set_creator(
        "FrostWire "
            + FrostWireUtils.getFrostWireVersion()
            + " build "
            + FrostWireUtils.getBuildNumber());
    return torrentCreator;
  }

  private static create_torrent createTorrentWithType(
      create_file_entry_vector files, TorrentType torrentType) {
    create_torrent torrent;
    int autoPieceSize = 0; // Let libtorrent auto-detect piece size

    switch (torrentType) {
      case V1_ONLY:
        // Create v1-only torrent - use legacy format
        torrent = new create_torrent(files, autoPieceSize, create_torrent.v1_only);
        break;

      case V2_ONLY:
        // Create v2-only torrent - use modern format with v2 features only
        torrent = new create_torrent(files, autoPieceSize, create_torrent.v2_only);
        break;

      case HYBRID:
      default:
        // Create hybrid torrent - supports both v1 and v2 protocols (default)
        torrent = new create_torrent(files, autoPieceSize);
        break;
    }

    return torrent;
  }

  /**
   * Receives the progress of {@link TorrentUtil#makeTorrentAndDownload}. It is called from the
   * thread that makes the torrent unless the method says it runs on the EDT.
   */
  public interface UITorrentMakerListener {
    /**
     * Called when libtorrent fails to create the torrent. Not called on the EDT.
     *
     * @param ec the libtorrent error
     */
    void onCreateTorrentError(final error_code ec);

    /**
     * Called on the EDT right before the torrent is opened for seeding, when its dialogs should
     * close.
     */
    void beforeOpenForSeedInUIThread();

    /**
     * Called when torrent creation fails with an exception, for example for an empty folder. Not
     * called on the EDT.
     */
    void onException();

    /**
     * Called on the EDT as pieces are hashed.
     *
     * @param nPiece number of the piece just hashed, 0-based
     * @param totalPieces total number of pieces of the torrent
     */
    void onPieceProgress(int nPiece, int totalPieces);
  }
}
