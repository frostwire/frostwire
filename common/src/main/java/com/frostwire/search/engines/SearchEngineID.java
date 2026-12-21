/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.engines;

/** Stable identity of a search engine, shared by both clients (frostwire/frostwire#1002). */
public enum SearchEngineID {
  /** The Pirate Bay, searched through a mirror found at startup. */
  TPB_ID,
  /** SoundCloud tracks. */
  SOUNDCLOUD_ID,
  /** Archive.org items, whose file lists are crawled from the item pages. */
  INTERNET_ARCHIVE_ID,
  /** FrostClick, FrostWire's own catalog (api.frostclick.com). */
  FROSTCLICK_ID,
  /** 1337x torrents, whose details pages are crawled for the torrent. */
  ONE337X_ID,
  /** Nyaa torrents (nyaa.si). */
  NYAA_ID,
  /** Torrentz2 torrent index. */
  TORRENTZ2_ID,
  /** ApiBay, the JSON API behind The Pirate Bay. */
  APIBAY_ID,
  /**
   * Telluride, the video downloader (shown to the user as "Cloud Backup"): it is given a page URL
   * instead of keywords and is not listed with the other engines.
   */
  TELLURIDE_ID,
  /** YouTube. */
  YT_ID,
  /** Torrents-CSV torrent index. */
  TORRENTSCSV_ID,
  /** Knaben torrent meta-search, queried through its JSON API. */
  KNABEN_ID,
  /** Bitsearch torrent index, queried through its JSON API. */
  BITSEARCH_ID,
  /**
   * Test engine that searches the torrents shared from this computer's own local index; only
   * offered in debug builds.
   */
  LOCAL_ID,
  /** Distributed search across other FrostWire peers over the relay network. */
  DISTRIBUTED_ID,
  /** TheRARBG torrent index, queried through the JSON form of its search page. */
  THERARBG_ID,
  /** TorrentDownload, a search over many torrent sites, queried through its RSS feed. */
  TORRENTDOWNLOAD_ID,
  /** YTS movies, queried through its JSON API. */
  YTS_ID,
  /** LinuxTracker, a tracker of Linux distributions and other free software. */
  LINUXTRACKER_ID
}
