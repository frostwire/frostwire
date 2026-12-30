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

package com.limegroup.gnutella.settings;

import org.limewire.setting.BooleanSetting;
import org.limewire.setting.IntSetting;
import org.limewire.setting.StringSetting;

/**
 * Settings of the search engines: one enable flag per engine, plus the IceBridge (distributed
 * search relay) options. Persisted in {@code frostwire.props}.
 *
 * @author gubatron
 * @author aldenml
 */
public class SearchEnginesSettings extends LimeProps {
  // In the near future, we will refactor this code to allow a configurable amount of
  // search providers.
  /** Whether The Pirate Bay is queried by search. */
  public static final BooleanSetting TPB_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("TPB_SEARCH2_ENABLED", true);

  /** Whether SoundCloud is queried by search. */
  public static final BooleanSetting SOUNDCLOUD_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("SOUNDCLOUD_SEARCH2_ENABLED", true);

  /** Whether the Internet Archive is queried by search. */
  public static final BooleanSetting INTERNET_ARCHIVE_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("ARCHIVEORG_SEARCH2_ENABLED", true);

  /** Whether FrostClick is queried by search. */
  public static final BooleanSetting FROSTCLICK_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("FROSTCLICK_SEARCH_ENABLED", true);

  /** Whether 1337x is queried by search. */
  public static final BooleanSetting ONE337X_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("ONE337X_SEARCH_ENABLED", true);

  /** Whether Torrentz2 is queried by search. */
  public static final BooleanSetting TORRENTZ2_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("TORRENTZ2_SEARCH_ENABLED", true);

  /** Whether Nyaa is queried by search. */
  public static final BooleanSetting NYAA_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("NYAA_SEARCH_ENABLED", true);

  /**
   * Stored under this name before the engine became ApiBay (frostwire/frostwire#1533). It is still
   * registered so that a user's choice survives: the ApiBay setting defaults to it.
   */
  private static final BooleanSetting LEGACY_MAGNETDL_ENABLED =
      FACTORY.createBooleanSetting("MAGNETDL_ENABLED", true);

  /**
   * Whether ApiBay is queried by search. Defaults to the value of the legacy {@code
   * MAGNETDL_ENABLED} setting so an earlier choice is kept.
   */
  public static final BooleanSetting APIBAY_ENABLED =
      FACTORY.createBooleanSetting("APIBAY_ENABLED", LEGACY_MAGNETDL_ENABLED.getValue());

  /**
   * The switch every engine has, for Telluride. Nothing offers it: pasted links to video and audio
   * sites are always looked up with Telluride.
   */
  public static final BooleanSetting TELLURIDE_ENABLED =
      (BooleanSetting) FACTORY.createBooleanSetting("TELLURIDE_ENABLED", true).setAlwaysSave(true);

  /** Whether YouTube is queried by search. */
  public static final BooleanSetting YT_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("YT_SEARCH_ENABLED", true);

  /** Whether Torrents-CSV is queried by search. */
  public static final BooleanSetting TORRENTSCSV_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("TORRENTSCSV_SEARCH_ENABLED", true);

  /** Whether Knaben is queried by search. Off by default, unlike most engines. */
  public static final BooleanSetting KNABEN_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("KNABEN_SEARCH_ENABLED", false);

  /** Whether BitSearch is queried by search. */
  public static final BooleanSetting BITSEARCH_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("BITSEARCH_SEARCH_ENABLED", true);

  /** Whether TheRARBG is queried by search. */
  public static final BooleanSetting THERARBG_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("THERARBG_SEARCH_ENABLED", true);

  /** Whether TorrentDownload is queried by search. */
  public static final BooleanSetting TORRENTDOWNLOAD_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("TORRENTDOWNLOAD_SEARCH_ENABLED", true);

  /** Whether YTS (movies) is queried by search. */
  public static final BooleanSetting YTS_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("YTS_SEARCH_ENABLED", true);

  /** Whether LinuxTracker is queried by search. */
  public static final BooleanSetting LINUXTRACKER_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("LINUXTRACKER_SEARCH_ENABLED", true);

  /**
   * Diagnostic only: Local search queries this node's {@code LocalIndex} — the same index that
   * answers inbound IceBridge distributed search requests. It does not contact peers. Default off;
   * enable when testing what this node would serve remotely.
   */
  public static final BooleanSetting LOCAL_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("LOCAL_SEARCH_ENABLED", false);

  /**
   * When false (default), Local search and answers to remote distributed search only include
   * torrents still in the transfer table with metadata that are seeding or actively downloading (in
   * the swarm). When true, historical LocalIndex rows may appear even if no longer transferring.
   */
  public static final BooleanSetting LOCAL_SEARCH_INCLUDE_INACTIVE =
      FACTORY.createBooleanSetting("LOCAL_SEARCH_INCLUDE_INACTIVE", false);

  /** Whether the distributed (IceBridge relay network) search engine is queried by search. */
  public static final BooleanSetting DISTRIBUTED_SEARCH_ENABLED =
      FACTORY.createBooleanSetting("DISTRIBUTED_SEARCH_ENABLED", true);

  /**
   * Bind host for the IceBridge rUDP server. Use "0.0.0.0" (default) to accept rUDP from remote
   * peers (cloud forwarder mode / public relay). Use "127.0.0.1" for local-only daemon mode. The
   * control HTTP server always binds to 127.0.0.1 regardless of this setting.
   */
  public static final StringSetting ICEBRIDGE_BIND_HOST =
      (StringSetting)
          FACTORY.createStringSetting("ICEBRIDGE_BIND_HOST", "0.0.0.0").setAlwaysSave(true);

  /**
   * Whether this node takes part in the public IceBridge relay network. When off, startup skips the
   * relay services and only the local index remains available.
   */
  public static final BooleanSetting ICEBRIDGE_ENABLED =
      FACTORY.createBooleanSetting("ICEBRIDGE_ENABLED", true);

  /**
   * Opt-out: publish the torrents this node is actively seeding so IceBridge crawlers can discover
   * and index them. Default true; users can disable it in the setup wizard or IceBridge settings.
   * Download history that is not seeding is never published.
   */
  public static final BooleanSetting ICEBRIDGE_PUBLIC_CATALOG =
      FACTORY.createBooleanSetting("ICEBRIDGE_PUBLIC_CATALOG", true);

  /**
   * Whether the local relay is the Rust program {@code icebridge-relay} instead of {@code
   * icebridge.jar}. The jar still runs when the program is missing or does not work.
   */
  public static final BooleanSetting ICEBRIDGE_USE_RUST_RELAY =
      FACTORY.createBooleanSetting("ICEBRIDGE_USE_RUST_RELAY", false);

  /**
   * Whether to use the remote IceBridge relay at {@link #ICEBRIDGE_REMOTE_URL} instead of a daemon
   * started locally.
   */
  public static final BooleanSetting ICEBRIDGE_USE_REMOTE =
      FACTORY.createBooleanSetting("ICEBRIDGE_USE_REMOTE", false);

  /**
   * Base URL of the remote IceBridge relay used when {@link #ICEBRIDGE_USE_REMOTE} is on; empty
   * when none is configured.
   */
  public static final StringSetting ICEBRIDGE_REMOTE_URL =
      FACTORY.createStringSetting("ICEBRIDGE_REMOTE_URL", "");

  /**
   * Token sent to the remote relay in the {@code X-IceBridge-Token} header; empty for none. A
   * secret: the MCP settings tools never expose it.
   */
  public static final StringSetting ICEBRIDGE_REMOTE_AUTH_TOKEN =
      FACTORY.createStringSetting("ICEBRIDGE_REMOTE_AUTH_TOKEN", "");

  /** Zero lets the child bind a fresh kernel-selected UDP port each app session. */
  public static final IntSetting ICEBRIDGE_RUDP_PORT =
      FACTORY.createIntSetting("ICEBRIDGE_RUDP_PORT", 0);

  private static final BooleanSetting ICEBRIDGE_RUDP_AUTO_MIGRATED =
      (BooleanSetting)
          FACTORY.createBooleanSetting("ICEBRIDGE_RUDP_AUTO_MIGRATED", false).setAlwaysSave(true);

  /*
   * No save here: this class is first loaded by whatever thread touches a setting, often the EDT
   * (setup wizard, options panes). The marker and the port live in the same props file, so the next
   * regular save writes both together; if the app dies before that, the migration simply reruns.
   */
  static {
    if (!ICEBRIDGE_RUDP_AUTO_MIGRATED.getValue()) {
      ICEBRIDGE_RUDP_PORT.setValue(
          RudpPortMigration.port(
              ICEBRIDGE_RUDP_PORT.getValue(), false, ICEBRIDGE_USE_REMOTE.getValue()));
      ICEBRIDGE_RUDP_AUTO_MIGRATED.setValue(true);
    }
  }

  /** Pure upgrade policy, usable without initializing the enclosing settings class. */
  public static final class RudpPortMigration {
    private RudpPortMigration() {}

    /** A later manual 6889 remains an explicit override once the marker has been saved. */
    public static int port(int port, boolean alreadyMigrated, boolean remote) {
      return !alreadyMigrated && !remote && port == 6889 ? 0 : port;
    }
  }

  /**
   * Role of the local IceBridge daemon: {@code FORWARDER}, {@code CLIENT} or {@code BOTH} (the
   * default), see {@code IceBridgeConfig.Role}. An empty value is treated as {@code BOTH}.
   */
  public static final StringSetting ICEBRIDGE_ROLE =
      FACTORY.createStringSetting("ICEBRIDGE_ROLE", "BOTH");

  /**
   * Port of the IceBridge control HTTP server, which binds to 127.0.0.1. 0, the default, means it
   * is assigned automatically.
   */
  public static final IntSetting ICEBRIDGE_CONTROL_HTTP_PORT =
      FACTORY.createIntSetting("ICEBRIDGE_CONTROL_HTTP_PORT", 0); // 0 = auto
}
