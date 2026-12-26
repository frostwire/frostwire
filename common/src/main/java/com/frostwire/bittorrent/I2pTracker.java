/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.swig.add_torrent_params;
import com.frostwire.jlibtorrent.swig.entry;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.util.UrlUtils;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** DG2, the open tracker listed by i2psnark. Only ever added to a live I2P-only handle. */
final class I2pTracker {
  static final String BACKUP =
      "http://w7tpbzncbcocrqtwwm3nezhnnsw4ozadvi2hmvzdhrqzfxfum7wa.b32.i2p/a";
  private static final Pattern I2P_URL =
      Pattern.compile("[^/]*//[^/?#]*\\.i2p([:/?#]|$)", Pattern.CASE_INSENSITIVE);

  private I2pTracker() {}

  // torrent.cpp sets i2p_torrent for ANY .i2p URL at construction (including a magnet
  // carrying DG2 itself). add_tracker never sets it. This distinction survives save_resume_data
  // but is lost as soon as read_resume_data sees the URL, so filter before serializing.
  private static boolean canHaveBackup(torrent_flags_t flags) {
    return PeerNetworks.fromFlags(flags) == PeerNetworks.I2P_ONLY
        && !TorrentFlags.has(flags, TorrentFlags.I2P_TORRENT);
  }

  static boolean hasI2pTracker(List<AnnounceEntry> trackers) {
    for (AnnounceEntry tracker : trackers) {
      if (I2P_URL.matcher(tracker.url()).lookingAt()) return true;
    }
    return false;
  }

  static void apply(TorrentHandle handle, boolean enabled) {
    if (!handle.isValid() || !canHaveBackup(handle.flags())) return;
    List<AnnounceEntry> trackers = handle.trackers();
    boolean added = trackers.removeIf(t -> BACKUP.equals(t.url()));
    boolean needed = enabled && !hasI2pTracker(trackers) && canAnnounce(handle);
    if (needed && !added) handle.addTracker(new AnnounceEntry(BACKUP));
    if (!needed && added) handle.replaceTrackers(trackers);
  }

  /** Withdraw immediately, even during a mode change while the old handle is still alive. */
  static void metadataReceived(TorrentHandle handle) {
    if (!handle.isValid() || !canHaveBackup(handle.flags())) return;
    TorrentInfo info = handle.torrentFile();
    if (info == null || !info.isValid() || info.isPrivate()) apply(handle, false);
  }

  private static boolean canAnnounce(TorrentHandle handle) {
    TorrentInfo info = handle.torrentFile();
    return info == null ? !handle.status(true).hasMetadata() : info.isValid() && !info.isPrivate();
  }

  /**
   * An unfiltered native snapshot still says i2p=0 for a runtime addition. read_resume_data.cpp
   * sets the bit anyway when parsing the tracker list. Undo both before an add, even if the mode
   * changed while the app was closed. Keep a file's own DG2 and any original I2P designation.
   */
  static AddTorrentParams readResume(byte[] bytes, TorrentInfo file) {
    AddTorrentParams params = AddTorrentParams.readResumeData(bytes);
    if (params.peerNetworks() == PeerNetworks.I2P_ONLY
        && params.trackers().contains(BACKUP)
        && (file == null || file.trackers().stream().noneMatch(t -> BACKUP.equals(t.url())))) {
      Entry original = Entry.bdecode(bytes).dictionary().get("i2p");
      if (original != null
          && original.swig().type() == entry.data_type.int_t
          && original.integer() == 0) {
        params.flags(params.flags().and_(TorrentFlags.I2P_TORRENT.inv()));
        clean(params.swig());
      }
    }
    return params;
  }

  /** The first save alert listener cleans the shared snapshot before any writer sees it. */
  static void clean(add_torrent_params params) {
    if (!canHaveBackup(params.getFlags())) return;
    var urls = params.get_trackers();
    int index = urls.indexOf(BACKUP);
    if (index < 0) return;
    urls.remove(index);
    params.set_trackers(urls);
    var tiers = params.get_tracker_tiers();
    if (index < tiers.size()) {
      tiers.remove(index);
      params.set_tracker_tiers(tiers);
    }
  }

  static void clean(TorrentHandle handle, TorrentInfo copy) {
    List<AnnounceEntry> trackers = copy.trackers();
    if (trackers.removeIf(t -> BACKUP.equals(t.url())) && canHaveBackup(handle.flags())) {
      copy.clearTrackers();
      for (AnnounceEntry tracker : trackers) copy.addTracker(tracker.url(), tracker.tier());
    }
  }

  static String magnet(TorrentHandle handle) {
    String magnet = handle.makeMagnetUri();
    if (magnet == null || !magnet.contains("&tr=") || !canHaveBackup(handle.flags())) return magnet;
    StringJoiner own = new StringJoiner("&");
    for (String param : magnet.split("&")) {
      if (!param.startsWith("tr=") || !BACKUP.equals(UrlUtils.decode(param.substring(3))))
        own.add(param);
    }
    return own.toString();
  }

  static List<AnnounceEntry> own(TorrentHandle handle) {
    List<AnnounceEntry> trackers = handle.trackers();
    if (canHaveBackup(handle.flags())) trackers.removeIf(t -> BACKUP.equals(t.url()));
    return trackers;
  }
}
