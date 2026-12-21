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

package com.frostwire.android.core;

import com.frostwire.android.BuildConfig;

/**
 * Static class containing all constants in one place.
 *
 * @author Angel Leon (@gubatron)
 * @author Alden Torres (@aldenml)
 * @author Jose Molina (@votaguz)
 */
public final class Constants {

  /** isDevelopment */
  public static final boolean IS_BASIC_AND_DEBUG =
      BuildConfig.FLAVOR.equals("basic") && BuildConfig.DEBUG;

  /**
   * True when this APK is the {@code basic} flavor, the one published on Google Play; the other
   * flavor (plus) is distributed from frostwire.com. Selects the build prefix, the update-server
   * parameters, the User-Agent and whether YouTube search defaults on.
   */
  public static final boolean IS_GOOGLE_PLAY_DISTRIBUTION = BuildConfig.FLAVOR.equals("basic");

  private static final String BUILD_PREFIX = !IS_GOOGLE_PLAY_DISTRIBUTION ? "1000" : "";

  /**
   * should manually match the manifest, here for convenience so we can ask for it from static
   * contexts without needing to pass the Android app context to obtain the PackageManager instance.
   */
  public static final String FROSTWIRE_BUILD = BUILD_PREFIX + (BuildConfig.VERSION_CODE % 1000);

  /** Application id of the Android app, also used in the Google Play store URL. */
  public static final String APP_PACKAGE_NAME = "com.frostwire.android";

  /**
   * Human readable version name of the build ({@code BuildConfig.VERSION_NAME}), sent to the update
   * server and in the User-Agent.
   */
  public static final String FROSTWIRE_VERSION_STRING = BuildConfig.VERSION_NAME;

  /** Job id reserved for the engine service job; currently not referenced elsewhere in the app. */
  public static final int JOB_ID_ENGINE_SERVICE = 10001;

  /** Job id used by {@code NotificationUpdateDaemon} for the music playback service job. */
  public static final int JOB_ID_MUSIC_PLAYBACK_SERVICE = 20001;

  // preference keys
  /**
   * String preference holding this installation's random UUID as 32 lowercase hex digits. Generated
   * on first run (default is a fresh random UUID) and read through {@code
   * ConfigurationManager.getUUIDString()}.
   */
  public static final String PREF_KEY_CORE_UUID = "frostwire.prefs.core.uuid";

  /**
   * String preference with the {@code version.build} string last seen by {@code MainActivity},
   * empty on a fresh install; compared at startup to detect that the app was upgraded, then
   * rewritten with the current value.
   */
  public static final String PREF_KEY_CORE_LAST_SEEN_VERSION_BUILD =
      "frostwire.prefs.core.last_seen_version_build";

  /**
   * Long preference, epoch milliseconds, defaulting to the time the configuration was initialized.
   * It is one of the volatile keys that {@code ConfigurationRepository} resets to its default at
   * every initialization, so it effectively records the start of the current process.
   */
  public static final String PREF_KEY_MAIN_APPLICATION_ON_CREATE_TIMESTAMP =
      "frostwire.prefs.core.main_application_on_create_timestamp";

  /**
   * Boolean preference, default true: whether the BitTorrent DHT is enabled in the libtorrent
   * session. Read by {@code MainApplication} when building the session and edited in the torrent
   * settings.
   */
  public static final String PREF_KEY_NETWORK_ENABLE_DHT = "frostwire.prefs.network.enable_dht";

  /**
   * Boolean preference, default false: when true, network activity (transfers, distributed search)
   * is only allowed while connected through Wi-Fi. Read by {@code EngineBroadcastReceiver}, {@code
   * EngineForegroundService} and {@code AndroidRelayStack}; edited in the application settings.
   */
  public static final String PREF_KEY_NETWORK_USE_WIFI_ONLY =
      "frostwire.prefs.network.use_wifi_only";

  /**
   * Boolean preference, default false: when true, BitTorrent traffic is only allowed while a VPN is
   * active. Read by {@code EngineBroadcastReceiver}, {@code EngineForegroundService} and {@code
   * AndroidRelayStack}; edited in the application settings.
   */
  public static final String PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY =
      "frostwire.prefs.network.bittorrent_on_vpn_only";

  /**
   * Boolean preference, default false: when true, the data that transfers move each local calendar
   * day is counted, and transfers stop once it reaches {@link
   * #PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB}. Read for {@code DailyDataLimit} by {@code
   * AndroidDailyDataLimitEnvironment}; edited in the application settings.
   */
  public static final String PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED =
      "frostwire.prefs.network.daily_data_limit_enabled";

  /**
   * String preference holding a whole number of megabytes (1 MB = 1,048,576 bytes), default "500":
   * the data transfers may download plus upload in one day when the daily data limit is on. Stored
   * as a string because an {@code EditTextPreference} edits it. Read for {@code DailyDataLimit} by
   * {@code AndroidDailyDataLimitEnvironment}.
   */
  public static final String PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB =
      "frostwire.prefs.network.daily_data_limit_mb";

  /**
   * Boolean preference, default true: the daily data limit only counts, and only stops, traffic
   * made while the phone is on mobile data; Wi-Fi traffic is free. Read for {@code DailyDataLimit}
   * by {@code AndroidDailyDataLimitEnvironment}.
   */
  public static final String PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY =
      "frostwire.prefs.network.daily_data_limit_mobile_only";

  /**
   * Long preference, default 0: bytes counted against the daily data limit on the day stored in
   * {@link #PREF_KEY_NETWORK_DAILY_DATA_USED_DAY}, kept so a restart does not reset the count.
   * Written for {@code DailyDataLimit} by {@code AndroidDailyDataLimitEnvironment}; not shown in
   * the settings.
   */
  public static final String PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES =
      "frostwire.prefs.internal.daily_data_used_bytes";

  /**
   * Long preference, default -1 (no day yet): the local calendar day, as days since 1970-01-01, of
   * {@link #PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES}. Written for {@code DailyDataLimit} by {@code
   * AndroidDailyDataLimitEnvironment}.
   */
  public static final String PREF_KEY_NETWORK_DAILY_DATA_USED_DAY =
      "frostwire.prefs.internal.daily_data_used_day";

  // I2P Configuration
  /**
   * Boolean preference, default false: whether torrent traffic is routed through an I2P router over
   * its SAM bridge. Read by {@code MainApplication} when configuring the session.
   */
  public static final String PREF_KEY_NETWORK_I2P_ENABLED = "frostwire.prefs.network.i2p_enabled";

  /**
   * Key of the Settings switch that starts and stops FrostWire's own I2P router. Never persisted:
   * the router does not start by itself, so the switch always begins off.
   */
  public static final String PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER =
      "frostwire.prefs.network.i2p_builtin_router";

  /**
   * Boolean preference, default false: the user turned FrostWire's own I2P router on and has not
   * turned it off. It never starts the router; it only keeps the transfers screen's I2P indicator
   * visible while the router is off because the app stopped it.
   */
  public static final String PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON =
      "frostwire.prefs.network.i2p_builtin_router_was_on";

  /** String preference, default {@code 127.0.0.1}: host of the I2P router's SAM bridge. */
  public static final String PREF_KEY_NETWORK_I2P_HOSTNAME = "frostwire.prefs.network.i2p_hostname";

  /**
   * String preference (stored as text for an edit box), default {@code 7656}: TCP port of the I2P
   * SAM bridge; {@code MainApplication} falls back to 7656 when it does not parse as an integer.
   */
  public static final String PREF_KEY_NETWORK_I2P_PORT = "frostwire.prefs.network.i2p_port";

  /**
   * Boolean preference, default false: whether I2P peers may be mixed with regular (clearnet) peers
   * in the same torrents.
   */
  public static final String PREF_KEY_NETWORK_I2P_ALLOW_MIXED =
      "frostwire.prefs.network.i2p_allow_mixed";

  /**
   * String preference, default {@code MIXED}: the network torrents and magnets are added with when
   * the user does not choose one for them (a {@code TorrentNetworkMode} name: MIXED, I2P_ONLY or
   * CLEARNET_ONLY), like the desktop's Options > I2P > Default network for new torrents.
   */
  public static final String PREF_KEY_NETWORK_I2P_DEFAULT_NETWORK_MODE =
      "frostwire.prefs.network.i2p_default_network_mode";

  /** Key of the Settings entry that tests the third-party router's SAM bridge. Not persisted. */
  public static final String PREF_KEY_NETWORK_I2P_TEST_CONNECTION =
      "frostwire.prefs.network.i2p_test_connection";

  /** Key of the Settings entry that shows the I2P log. Not persisted. */
  public static final String PREF_KEY_NETWORK_I2P_LOG = "frostwire.prefs.network.i2p_log";

  /**
   * String preference holding an integer, default {@code 3}: number of inbound I2P tunnels, passed
   * to the SAM session.
   */
  public static final String PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY =
      "frostwire.prefs.network.i2p_inbound_quantity";

  /**
   * String preference holding an integer, default {@code 3}: number of outbound I2P tunnels, passed
   * to the SAM session.
   */
  public static final String PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY =
      "frostwire.prefs.network.i2p_outbound_quantity";

  /**
   * String preference holding an integer, default {@code 3}: number of hops of each inbound I2P
   * tunnel.
   */
  public static final String PREF_KEY_NETWORK_I2P_INBOUND_LENGTH =
      "frostwire.prefs.network.i2p_inbound_length";

  /**
   * String preference holding an integer, default {@code 3}: number of hops of each outbound I2P
   * tunnel.
   */
  public static final String PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH =
      "frostwire.prefs.network.i2p_outbound_length";

  /**
   * String preference, default empty: gateway address to use for NAT-PMP port mapping; empty means
   * the gateway is not overridden. Read by {@code MainApplication} and edited in the torrent
   * settings.
   */
  public static final String PREF_KEY_NETWORK_NATPMP_GATEWAY =
      "frostwire.prefs.network.natpmp_gateway";

  /**
   * String preference holding an integer number of seconds, default {@code 3600}: lease duration
   * requested for NAT-PMP port mappings ({@code MainApplication} falls back to 3600 on a parse
   * error).
   */
  public static final String PREF_KEY_NETWORK_NATPMP_LEASE_DURATION =
      "frostwire.prefs.network.natpmp_lease_duration";

  /**
   * Boolean preference, default false: when true the libtorrent session allows more than one
   * connection from the same peer id. Read by {@code MainApplication}; edited in the torrent
   * settings.
   */
  public static final String PREF_KEY_NETWORK_ALLOW_MULTIPLE_CONNECTIONS_PER_PID =
      "frostwire.prefs.network.allow_multiple_connections_per_pid";

  /**
   * Integer preference, default 20: how many torrent files are downloaded per deep-scan round.
   * Volatile: reset to its default at every startup. Only the defaults are defined in {@code
   * ConfigurationRepository}; no other reader exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_COUNT_DOWNLOAD_FOR_TORRENT_DEEP_SCAN =
      "frostwire.prefs.search.count_download_for_torrent_deep_scan";

  /**
   * Integer preference, default 10: maximum number of deep-scan rounds. Volatile: reset to its
   * default at every startup. No reader outside {@code ConfigurationRepository} exists in the
   * Android sources.
   */
  public static final String PREF_KEY_SEARCH_COUNT_ROUNDS_FOR_TORRENT_DEEP_SCAN =
      "frostwire.prefs.search.count_rounds_for_torrent_deep_scan";

  /**
   * Integer preference in milliseconds, default 2000: pause between deep-scan rounds. Volatile:
   * reset to its default at every startup. No reader outside {@code ConfigurationRepository} exists
   * in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_INTERVAL_MS_FOR_TORRENT_DEEP_SCAN =
      "frostwire.prefs.search.interval_ms_for_torrent_deep_scan";

  /**
   * Integer preference, default 20: minimum seeds a torrent result needs before it is deep-scanned.
   * Volatile: reset to its default at every startup. No reader outside {@code
   * ConfigurationRepository} exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_DEEP_SCAN =
      "frostwire.prefs.search.min_seeds_for_torrent_deep_scan";

  /**
   * Integer preference, default 20: minimum seeds for a torrent search result to be shown.
   * Volatile: reset to its default at every startup. No reader outside {@code
   * ConfigurationRepository} exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_RESULT =
      "frostwire.prefs.search.min_seeds_for_torrent_result";

  /**
   * Integer preference, default 100: maximum number of files of one torrent that are indexed for
   * full-text search. Volatile: reset to its default at every startup. No reader outside {@code
   * ConfigurationRepository} exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_MAX_TORRENT_FILES_TO_INDEX =
      "frostwire.prefs.search.max_torrent_files_to_index";

  /**
   * Integer preference, default 256: maximum number of full-text search results. Volatile: reset to
   * its default at every startup. No reader outside {@code ConfigurationRepository} exists in the
   * Android sources.
   */
  public static final String PREF_KEY_SEARCH_FULLTEXT_SEARCH_RESULTS_LIMIT =
      "frostwire.prefs.search.fulltext_search_results_limit";

  /**
   * Boolean preference, default true, for the Zooqle search engine. Only the default is defined; no
   * other reader exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_USE_ZOOQLE = "frostwire.prefs.search.use_zooqle";

  /**
   * Boolean preference, default true: whether the SoundCloud search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_SOUNDCLOUD =
      "frostwire.prefs.search.use_soundcloud";

  /**
   * Boolean preference, default true: whether the Internet Archive search engine is enabled. Read
   * by {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_ARCHIVEORG =
      "frostwire.prefs.search.use_archiveorg";

  /**
   * Boolean preference, default true: whether the FrostClick search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_FROSTCLICK =
      "frostwire.prefs.search.use_frostclick";

  /**
   * Boolean preference, default true: whether the Nyaa search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_NYAA = "frostwire.prefs.search.use_nyaa";

  /**
   * Boolean preference, default true: whether The Pirate Bay search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_TPB = "frostwire.prefs.search.use_tpb";

  /**
   * Boolean preference, default true: whether the 1337x search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_ONE337X = "frostwire.prefs.search.use_one337x";

  /**
   * Boolean preference, default true: whether the Torrentz2 search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_TORRENTZ2 = "frostwire.prefs.search.use_torrentz2";

  // The stored key keeps its MagnetDL-era name so the user's choice survives the rename to ApiBay
  // (frostwire/frostwire#1533).
  /**
   * Boolean preference, default true: whether the ApiBay search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_APIBAY = "frostwire.prefs.search.use_magnetdl";

  /**
   * Boolean preference: whether the Telluride courier search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}; it has no default in {@code ConfigurationRepository}, so an unset
   * value reads as false.
   */
  public static final String PREF_KEY_SEARCH_USE_TELLURIDE_COURIER =
      "frostwire.prefs.search.use_telluride_courier";

  /**
   * Boolean preference: whether the YouTube search engine is enabled. Defaults to true except in
   * the Google Play release build (true in the plus flavor and in basic debug). Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_YT = "frostwire.prefs.search.use_yt";

  /**
   * Boolean preference, default true: whether the Torrents-CSV search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_TORRENTSCSV =
      "frostwire.prefs.search.use_torrentscsv";

  /**
   * Boolean preference, default true: whether the Knaben search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_KNABEN = "frostwire.prefs.search.use_knaben";

  /**
   * Boolean preference, default true: whether the BitSearch search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_BITSEARCH = "frostwire.prefs.search.use_bitsearch";

  /**
   * Boolean preference, default true: whether FrostWire searches TheRARBG. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_THERARBG = "frostwire.prefs.search.use_therarbg";

  /**
   * Boolean preference, default true: whether the TorrentDownload search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}. Not the same site as the removed TorrentDownloads engine of
   * {@link #PREF_KEY_SEARCH_USE_TORRENTDOWNLOADS}.
   */
  public static final String PREF_KEY_SEARCH_USE_TORRENTDOWNLOAD =
      "frostwire.prefs.search.use_torrentdownload";

  /**
   * Boolean preference, default true: whether the YTS search engine is enabled. Read by {@code
   * AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_YTS = "frostwire.prefs.search.use_yts";

  /**
   * Boolean preference, default true: whether the LinuxTracker search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}.
   */
  public static final String PREF_KEY_SEARCH_USE_LINUXTRACKER =
      "frostwire.prefs.search.use_linuxtracker";

  /** Preference key must match settings_search_engines.xml (use_bt_digg). */
  public static final String PREF_KEY_SEARCH_USE_BTDIGG = "frostwire.prefs.search.use_bt_digg";

  /**
   * Boolean preference, default true, for the TorrentDownloads search engine. Only the default is
   * defined; no other reader exists in the Android sources.
   */
  public static final String PREF_KEY_SEARCH_USE_TORRENTDOWNLOADS =
      "frostwire.prefs.search.use_torrentdownloads";

  /**
   * Boolean preference, default false: whether the local-network search engine is enabled. Read by
   * {@code AndroidSearchEngineAdapter}; forced back to false at startup in non-debug builds.
   */
  public static final String PREF_KEY_SEARCH_USE_LOCAL = "frostwire.prefs.search.use_local";

  /**
   * Boolean preference, default true: legacy switch for the distributed (IceBridge) search engine,
   * read by {@code AndroidSearchEngineAdapter} and the search engines settings. Its value seeds
   * {@link #PREF_KEY_ICEBRIDGE_ENABLED} when that key is missing.
   */
  public static final String PREF_KEY_SEARCH_USE_DISTRIBUTED =
      "frostwire.prefs.search.use_distributed";

  /**
   * Boolean preference, default true: whether this device participates in the IceBridge mesh. Read
   * by {@code AndroidRelayStack}, {@code EngineForegroundService} and the distributed search
   * settings.
   */
  public static final String PREF_KEY_ICEBRIDGE_ENABLED = "frostwire.prefs.icebridge.enabled";

  /** When true, Android uses a remote IceBridge control URL instead of in-process mesh. */
  public static final String PREF_KEY_ICEBRIDGE_USE_REMOTE = "frostwire.prefs.icebridge.use_remote";

  /**
   * String preference, default empty: control URL of the remote IceBridge node used when {@link
   * #PREF_KEY_ICEBRIDGE_USE_REMOTE} is true. Read by {@code AndroidRelayStack}.
   */
  public static final String PREF_KEY_ICEBRIDGE_REMOTE_URL = "frostwire.prefs.icebridge.remote_url";

  /**
   * String preference, default empty: authentication token for the remote IceBridge control URL.
   * Read by {@code AndroidRelayStack}.
   */
  public static final String PREF_KEY_ICEBRIDGE_REMOTE_TOKEN =
      "frostwire.prefs.icebridge.remote_token";

  /**
   * String preference (an edit box value) with the UDP port of the IceBridge mesh data plane. The
   * default {@code "0"} means automatic port selection; a stored legacy {@code 6889} is migrated to
   * {@code "0"} once. Parsed by {@code IceBridgePortPreferences}, read by {@code AndroidRelayStack}
   * and the distributed search settings.
   */
  public static final String PREF_KEY_ICEBRIDGE_RUDP_PORT = "frostwire.prefs.icebridge.rudp_port";

  /**
   * String preference with this device's IceBridge role: {@code BOTH}, {@code FORWARDER} or {@code
   * CLIENT} (case-insensitive when parsed). Default {@code BOTH}: originate searches, answer from
   * the local index and relay. A stored {@code CLIENT} from older builds was upgraded to {@code
   * BOTH} once. Read by {@code AndroidRelayStack} and the distributed search settings.
   */
  public static final String PREF_KEY_ICEBRIDGE_ROLE = "frostwire.prefs.icebridge.role";

  /** Explicit opt-in to advertise the shared-torrent catalog to crawlers. Default false. */
  public static final String PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG =
      "frostwire.prefs.icebridge.public_catalog";

  /**
   * Boolean preference, default true: vibrate the device when a download finishes. Read through
   * {@code ConfigurationManager.vibrateOnFinishedDownload()}.
   */
  public static final String PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD =
      "frostwire.prefs.gui.vibrate_on_finished_download";

  /**
   * Integer preference: id of the media type last selected in the search filter, defaulting to
   * {@link #FILE_TYPE_TORRENTS}. Accessed through {@code
   * ConfigurationManager.getLastMediaTypeFilter()}.
   */
  public static final String PREF_KEY_GUI_LAST_MEDIA_TYPE_FILTER =
      "frostwire.prefs.gui.last_media_type_filter";

  /**
   * Boolean preference, default false: whether the user accepted the terms of use in the first-run
   * wizard. Checked by {@code MainActivity}, {@code WizardActivity} and {@code
   * EngineForegroundService}.
   */
  public static final String PREF_KEY_GUI_TOS_ACCEPTED = "frostwire.prefs.gui.tos_accepted";

  /**
   * Integer preference, default 10: number of finished downloads between rating reminders. Only the
   * default is defined; no other reader exists in the Android sources.
   */
  public static final String PREF_KEY_GUI_FINISHED_DOWNLOADS_BETWEEN_RATINGS_REMINDER =
      "frostwire.prefs.gui.finished_downloads_between_ratings_reminder";

  /**
   * Boolean preference, default false: set to true when the first-run wizard finishes ({@code
   * WizardActivity}); {@code MainActivity} skips the wizard once it is true.
   */
  public static final String PREF_KEY_GUI_INITIAL_SETTINGS_COMPLETE =
      "frostwire.prefs.gui.initial_settings_complete";

  /**
   * Boolean preference, default true: whether the persistent status notification is shown. Read by
   * {@code NotificationUpdateDaemon}; toggled in the settings ({@code OtherFragment}).
   */
  public static final String PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION =
      "frostwire.prefs.gui.enable_permanent_status_notification";

  /**
   * Boolean preference, default false: whether the user dismissed the keyword filter drawer tip
   * about touching tags. Only the default is defined; no other reader exists in the Android
   * sources.
   */
  public static final String PREF_KEY_GUI_SEARCH_KEYWORDFILTERDRAWER_TIP_TOUCHTAGS_DISMISSED =
      "frostwire.prefs.gui.search.keywordfilterdrawer.tip_touchtags_dismissed";

  /**
   * Boolean preference, default false: whether the user has already clicked the search filter
   * drawer button. Only the default is defined; no other reader exists in the Android sources.
   */
  public static final String PREF_KEY_GUI_SEARCH_FILTER_DRAWER_BUTTON_CLICKED =
      "frostwire.prefs.gui.search.search.filter_drawer_button_clicked";

  /**
   * Boolean preference, default true: switch to the transfers screen when a download starts. Read
   * through {@code ConfigurationManager.showTransfersOnDownloadStart()}.
   */
  public static final String PREF_KEY_GUI_SHOW_TRANSFERS_ON_DOWNLOAD_START =
      "frostwire.prefs.gui.show_transfers_on_download_start";

  /**
   * Boolean preference, default true: show the new-transfer confirmation dialog before starting a
   * download. Read by {@code NewTransferDialog} and {@code SearchFragment}.
   */
  public static final String PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG =
      "frostwire.prefs.gui.show_new_transfer_dialog";

  /**
   * Integer preference, a percentage from 0 to 100 (default 50): the chance that the support offer
   * shows the VPN offer instead of the donation offer. {@code SoftwareUpdater} overwrites it with
   * the value sent by the update server and {@code SupportOffer} clamps and reads it.
   */
  public static final String PREF_KEY_GUI_SUPPORT_VPN_THRESHOLD =
      "frostwire.prefs.gui.support_vpn_threshold";

  /**
   * Long preference, epoch milliseconds, default -1 (unknown): set by {@code WizardActivity} to the
   * moment the first-run wizard completes.
   */
  public static final String PREF_KEY_GUI_INSTALLATION_TIMESTAMP =
      "frostwire.prefs.gui.installation_timestamp";

  /**
   * Integer preference: repeat mode of the music player, one of the {@code
   * MusicPlaybackService.REPEAT_*} values (default {@code REPEAT_ALL}). Restored when the playback
   * service starts and saved whenever the mode changes.
   */
  public static final String PREF_KEY_GUI_PLAYER_REPEAT_MODE =
      "com.frostwire.android.player.REPEAT_MODE";

  /**
   * Boolean preference, default false: whether the music player shuffles. Restored when the
   * playback service starts and saved whenever shuffle changes.
   */
  public static final String PREF_KEY_GUI_PLAYER_SHUFFLE_ENABLED =
      "com.frostwire.android.player.SHUFFLE_ENABLED";

  /**
   * Boolean preference, default true: hide the distracting elements of the search screen. Read by
   * {@code SearchFragment}.
   */
  public static final String PREF_KEY_GUI_DISTRACTION_FREE_SEARCH =
      "frostwire.prefs.gui.distraction_free_search";

  /**
   * String preference, default {@code "system"}: the theme choice (lowercase entry such as system,
   * light or dark) managed by {@code ThemeManager} and edited in the application settings.
   */
  public static final String PREF_KEY_GUI_THEME_MODE = "frostwire.prefs.gui.theme_mode";

  /**
   * Long preference, default 0 (unlimited): maximum aggregate download speed. Read by {@code
   * TransferManager}; edited in the torrent settings.
   */
  public static final String PREF_KEY_TORRENT_MAX_DOWNLOAD_SPEED =
      "frostwire.prefs.torrent.max_download_speed";

  /**
   * Long preference, default 0 (unlimited): maximum aggregate upload speed. Read by {@code
   * TransferManager}; edited in the torrent settings.
   */
  public static final String PREF_KEY_TORRENT_MAX_UPLOAD_SPEED =
      "frostwire.prefs.torrent.max_upload_speed";

  /**
   * Long preference, default 4: maximum number of torrents downloading at the same time. Read by
   * {@code TransferManager}.
   */
  public static final String PREF_KEY_TORRENT_MAX_DOWNLOADS =
      "frostwire.prefs.torrent.max_downloads";

  /**
   * Long preference, default 4: maximum number of torrents seeding (uploading) at the same time.
   * Read by {@code TransferManager}.
   */
  public static final String PREF_KEY_TORRENT_MAX_UPLOADS = "frostwire.prefs.torrent.max_uploads";

  /**
   * Long preference, default 200: maximum number of connections of the whole session. Read by
   * {@code TransferManager}.
   */
  public static final String PREF_KEY_TORRENT_MAX_TOTAL_CONNECTIONS =
      "frostwire.prefs.torrent.max_total_connections";

  /**
   * Long preference, default 200: maximum number of peers per torrent. Read by {@code
   * TransferManager}.
   */
  public static final String PREF_KEY_TORRENT_MAX_PEERS = "frostwire.prefs.torrent.max_peers";

  /**
   * Boolean preference, default false: keep seeding torrents after they finish. Read through {@code
   * ConfigurationManager.isSeedFinishedTorrents()}, also by {@code EngineBroadcastReceiver} and
   * {@code UIBTDownloadListener}.
   */
  public static final String PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS =
      "frostwire.prefs.torrent.seed_finished_torrents";

  /**
   * Boolean preference, default true: only seed finished torrents while on Wi-Fi. Read through
   * {@code ConfigurationManager.isSeedingEnabledOnlyForWifi()}.
   */
  public static final String PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS_WIFI_ONLY =
      "frostwire.prefs.torrent.seed_finished_torrents_wifi_only";

  /**
   * Boolean preference, default false: delete the {@code .torrent} file once its transfer has
   * started. Read by {@code TransferManager}.
   */
  public static final String PREF_KEY_TORRENT_DELETE_STARTED_TORRENT_FILES =
      "frostwire.prefs.torrent.delete_started_torrent_files";

  /**
   * Integer preference, 0-based tab index, default 1: the tab last selected in the transfer detail
   * screen, saved and restored by {@code TransferDetailActivity}.
   */
  public static final String PREF_KEY_TORRENT_TRANSFER_DETAIL_LAST_SELECTED_TAB_INDEX =
      "frostwire.prefs.torrent.transfer_detail_last_selected_tab_index";

  /**
   * Boolean preference, default false: when true {@code TransferManager} runs transfers one after
   * another in sequence.
   */
  public static final String PREF_KEY_TORRENT_SEQUENTIAL_TRANSFERS_ENABLED =
      "frostwire.prefs.torrent.sequential_transfers_enabled";

  // Incoming connection port range settings
  /**
   * Integer preference, default {@link #DEFAULT_TORRENT_INCOMING_PORT_START}: first port of the
   * range the torrent session may listen on. Read by {@code MainApplication} and edited with {@code
   * PortRangePreference}.
   */
  public static final String PREF_KEY_TORRENT_INCOMING_PORT_START =
      "frostwire.prefs.torrent.incoming_port_start";

  /**
   * Integer preference, default {@link #DEFAULT_TORRENT_INCOMING_PORT_END}: last port of the
   * incoming range; must be at least the start and at most 65535, otherwise {@code MainApplication}
   * falls back to the defaults.
   */
  public static final String PREF_KEY_TORRENT_INCOMING_PORT_END =
      "frostwire.prefs.torrent.incoming_port_end";

  /**
   * Default first port of the incoming range; when both defaults are in effect, {@code
   * MainApplication} instead picks a random port between 37000 and 57000.
   */
  public static final int DEFAULT_TORRENT_INCOMING_PORT_START = 1024;

  /** Default last port of the incoming range; see {@link #DEFAULT_TORRENT_INCOMING_PORT_START}. */
  public static final int DEFAULT_TORRENT_INCOMING_PORT_END = 57000;

  /**
   * String preference: absolute path of the folder where downloads are stored, defaulting to the
   * root of the external storage. Accessed through {@code ConfigurationManager.getStoragePath()}.
   */
  public static final String PREF_KEY_STORAGE_PATH = "frostwire.prefs.storage.path";

  /**
   * Intent action that {@code MainActivity} answers by showing the shutdown dialog; carried by the
   * "shutdown" pending intent of the status notification built in {@code EngineForegroundService}.
   */
  public static final String ACTION_REQUEST_SHUTDOWN =
      "com.frostwire.android.ACTION_REQUEST_SHUTDOWN";

  /**
   * Intent action that makes {@code MainActivity} show the transfers screen with all transfers;
   * used by the status notification and by {@code UIUtils} and {@code VPNStatusDetailActivity}.
   */
  public static final String ACTION_SHOW_TRANSFERS = "com.frostwire.android.ACTION_SHOW_TRANSFERS";

  /**
   * Intent action for showing the VPN status screen when a VPN is active; used by {@code
   * TransfersFragment} and {@code VPNStatusDetailActivity}.
   */
  public static final String ACTION_SHOW_VPN_STATUS_PROTECTED =
      "com.frostwire.android.ACTION_SHOW_VPN_STATUS_PROTECTED";

  /**
   * Intent action for showing the VPN status screen when no VPN is active; used by {@code
   * TransfersFragment}.
   */
  public static final String ACTION_SHOW_VPN_STATUS_UNPROTECTED =
      "com.frostwire.android.ACTION_SHOW_VPN_STATUS_UNPROTECTED";

  /**
   * Intent action sent by {@code PreviewPlayerActivity} to ask {@code MainActivity} to start the
   * transfer of the file being previewed.
   */
  public static final String ACTION_START_TRANSFER_FROM_PREVIEW =
      "com.frostwire.android.ACTION_START_TRANSFER_FROM_PREVIEW";

  /**
   * Broadcast action meant to signal that the media player started playing; no sender or receiver
   * exists in the Android sources.
   */
  public static final String ACTION_MEDIA_PLAYER_PLAY =
      "com.frostwire.android.ACTION_MEDIA_PLAYER_PLAY";

  /** Broadcast action sent when the user stops the media player (sent by {@code StopListener}). */
  public static final String ACTION_MEDIA_PLAYER_STOPPED =
      "com.frostwire.android.ACTION_MEDIA_PLAYER_STOPPED";

  /**
   * Broadcast action meant to signal that the media player paused; no sender or receiver exists in
   * the Android sources.
   */
  public static final String ACTION_MEDIA_PLAYER_PAUSED =
      "com.frostwire.android.ACTION_MEDIA_PLAYER_PAUSED";

  /**
   * Legacy action name for refreshing the file finger; not referenced elsewhere in the Android
   * sources.
   */
  public static final String ACTION_REFRESH_FINGER = "com.frostwire.android.ACTION_REFRESH_FINGER";

  /**
   * Action broadcast through {@code UIUtils.broadcastAction} by {@code EngineBroadcastReceiver}
   * when a removable (non-primary) external storage volume is mounted.
   */
  public static final String ACTION_NOTIFY_SDCARD_MOUNTED =
      "com.frostwire.android.ACTION_NOTIFY_SDCARD_MOUNTED";

  /**
   * Local broadcast sent by {@code SoftwareUpdater} after reading the update description, with a
   * boolean extra {@code "value"} that is true when a newer build is available; received by {@code
   * MainActivity}.
   */
  public static final String ACTION_NOTIFY_UPDATE_AVAILABLE =
      "com.frostwire.android.NOTIFY_UPDATE_AVAILABLE";

  /**
   * Local broadcast sent by {@code NetworkManager} when the connectivity state is re-evaluated,
   * with a boolean extra {@code "isDataUp"}; received by {@code MainActivity} and {@code
   * EngineBroadcastReceiver}.
   */
  public static final String ACTION_NOTIFY_DATA_INTERNET_CONNECTION =
      "com.frostwire.android.NOTIFY_CHECK_INTERNET_CONNECTION";

  /**
   * Intent extra marking that the intent was launched from the download-complete notification; set
   * by {@code EngineForegroundService} and read by {@code MainActivity}.
   */
  public static final String EXTRA_DOWNLOAD_COMPLETE_NOTIFICATION =
      "com.frostwire.android.EXTRA_DOWNLOAD_COMPLETE_NOTIFICATION";

  /**
   * Intent extra with the absolute path of the finished download; set by {@code
   * EngineForegroundService} and read by {@code MainActivity}.
   */
  public static final String EXTRA_DOWNLOAD_COMPLETE_PATH =
      "com.frostwire.android.EXTRA_DOWNLOAD_COMPLETE_PATH";

  /**
   * Intent extra naming the file type to refresh, one of the {@code FILE_TYPE_*} bytes; not
   * referenced elsewhere in the Android sources.
   */
  public static final String EXTRA_REFRESH_FILE_TYPE =
      "com.frostwire.android.EXTRA_REFRESH_FILE_TYPE";

  /** Intent extra asking {@code MainActivity} to finish itself when launched with it. */
  public static final String EXTRA_FINISH_MAIN_ACTIVITY =
      "com.frostwire.android.EXTRA_FINISH_MAIN_ACTIVITY";

  /**
   * Key prefix for remembering the first visible list position of a My Files fragment; not
   * referenced elsewhere in the Android sources.
   */
  public static final String MY_FILES_FRAGMENT_LISTVIEW_FIRST_VISIBLE_POSITION =
      "com.frostwire.android.BROWSE_PEER_FRAGMENT_LISTVIEW_FIRST_VISIBLE_POSITION.";

  // generic file types
  /** File type id for audio files. */
  public static final byte FILE_TYPE_AUDIO = 0x00;

  /** File type id for pictures. */
  public static final byte FILE_TYPE_PICTURES = 0x01;

  /** File type id for videos. */
  public static final byte FILE_TYPE_VIDEOS = 0x02;

  /** File type id for documents. */
  public static final byte FILE_TYPE_DOCUMENTS = 0x03;

  /** File type id for installable applications (APK files). */
  public static final byte FILE_TYPE_APPLICATIONS = 0x04;

  /** File type id for ringtones. */
  public static final byte FILE_TYPE_RINGTONES = 0x05;

  /** File type id for {@code .torrent} files; the default media type filter. */
  public static final byte FILE_TYPE_TORRENTS = 0x06;

  /** File type id for generic files that fit no other category. */
  public static final byte FILE_TYPE_FILES = 0x07;

  /** File type id used when the type cannot be determined. */
  public static final byte FILE_TYPE_UNKNOWN = 0x08;

  /** MIME type of an Android APK file. */
  public static final String MIME_TYPE_ANDROID_PACKAGE_ARCHIVE =
      "application/vnd.android.package-archive";

  /** MIME type of a {@code .torrent} file. */
  public static final String MIME_TYPE_BITTORRENT = "application/x-bittorrent";

  /** URL where FrostWire checks for software updates */
  private static final String FROM_URL_PARAMETERS =
      "from=android&basic="
          + (IS_GOOGLE_PLAY_DISTRIBUTION && !IS_BASIC_AND_DEBUG ? "1" : "0")
          + "&version="
          + FROSTWIRE_VERSION_STRING
          + "&build="
          + FROSTWIRE_BUILD;

  /**
   * Update-check endpoint of the FrostWire update server, with the platform, flavor, version and
   * build parameters appended.
   */
  public static final String SERVER_UPDATE_URL =
      "https://update.frostwire.com/android?" + FROM_URL_PARAMETERS;

  /** URL of the web page offering more search results. */
  public static final String FROSTWIRE_MORE_RESULTS = "https://www.frostwire.com/more.results";

  /**
   * Promotions endpoint of the FrostWire update server, with the same parameters as {@link
   * #SERVER_UPDATE_URL}.
   */
  public static final String SERVER_PROMOTIONS_URL =
      "https://update.frostwire.com/o.php?" + FROM_URL_PARAMETERS;

  /** URL of the FrostWire support chat. */
  public static final String SUPPORT_URL = "https://www.frostwire.com/chat";

  /** URL of the terms of use shown in the wizard and settings. */
  public static final String TERMS_OF_USE_URL = "https://www.frostwire.com/terms";

  /** URL of the featured downloads page. */
  public static final String ALL_FEATURED_DOWNLOADS_URL =
      "https://www.frostwire.com/featured-downloads/";

  /** URL of the FrostWire preview site. */
  public static final String FROSTWIRE_PREVIEW_DOT_COM_URL = "https://www.frostwire-preview.com/";

  /**
   * URL of the Android download page on frostwire.com, used for over-the-air updates of the plus
   * flavor.
   */
  public static final String FROSTWIRE_ANDROID_DOWNLOAD_PAGE_URL =
      "https://www.frostwire.com/download/?os=android&from=OTA";

  /** URL of the app's Google Play store page. */
  public static final String FROSTWIRE_ANDROID_GOOGLE_PLAY_URL =
      "https://play.google.com/store/apps/details?id=com.frostwire.android";

  /**
   * HTTP User-Agent sent by the app, in the form {@code
   * FrostWire/android-<basic|plus>/<version>/<build>}.
   */
  public static final String USER_AGENT =
      "FrostWire/android-"
          + (Constants.IS_GOOGLE_PLAY_DISTRIBUTION ? "basic" : "plus")
          + "/"
          + Constants.FROSTWIRE_VERSION_STRING
          + "/"
          + Constants.FROSTWIRE_BUILD;

  /** URL of the official Facebook page. */
  public static final String SOCIAL_URL_FACEBOOK_PAGE =
      "https://www.facebook.com/FrostwireOfficial";

  /** URL of the official X (Twitter) profile. */
  public static final String SOCIAL_URL_TWITTER_PAGE = "https://x.com/frostwire";

  /**
   * Send feedback opens a new post on X that starts with "@frostwire ", so feedback reaches the
   * FrostWire account on X and can be answered in public.
   */
  public static final String SOCIAL_URL_X_FEEDBACK =
      "https://x.com/intent/post?text=%40frostwire%20";

  /** URL of the FrostWire GitHub repository. */
  public static final String SOCIAL_URL_GITHUB_PAGE = "https://github.com/frostwire/frostwire";

  /** URL of the FrostWire chat page. */
  public static final String SOCIAL_URL_SLACK_PAGE = "http://www.frostwire.com/chat";

  /** URL of the FrostWire blog. */
  public static final String FROSTWIRE_BLOG_URL = "https://blog.frostwire.com/";

  /**
   * Base URL of the donation page; the caller appends the origin of the click after {@code from=}.
   */
  public static final String FROSTWIRE_GIVE_URL = "https://www.frostwire.com/give/?from=";

  /** URL of the FrostWire stickers shop. */
  public static final String STICKERS_SHOP_URL = "https://www.frostwire.com/stickers";

  /** URL of the contact page. */
  public static final String CONTACT_US_URL = "https://www.frostwire.com/contact";

  /** URL where users are sent to help translate the app (the GitHub repository). */
  public static final String TRANSLATE_HELP_URL = "https://github.com/frostwire/frostwire";

  /** URL of the Android changelog file in the GitHub repository. */
  public static final String CHANGELOG_URL =
      "https://github.com/frostwire/frostwire/blob/master/android/changelog.txt";

  /** URL of the FrostWire VPN offer page. */
  public static final String FROSTWIRE_VPN_URL = "https://www.frostwire.com/vpn.pia";

  /** Alias of {@link #FROSTWIRE_VPN_URL}. */
  public static final String PIA_VPN_URL = FROSTWIRE_VPN_URL;

  /** Notification id of the persistent status notification; owned by the engine service. */
  public static final int NOTIFICATION_FROSTWIRE_STATUS = 112000;

  /** Notification id of the download-finished notification; owned by the engine service. */
  public static final int NOTIFICATION_DOWNLOAD_TRANSFER_FINISHED = 112001;

  /**
   * Notification id of the music player status notification; not referenced elsewhere in the
   * Android sources.
   */
  public static final int NOTIFICATION_FROSTWIRE_PLAYER_STATUS = 112002;

  /**
   * Notification id of the "daily data limit reached" notification; posted and removed by {@code
   * DailyDataLimit}.
   */
  public static final int NOTIFICATION_DAILY_DATA_LIMIT_REACHED = 112003;

  /** Id of the notification channel used for FrostWire notifications. */
  public static final String FROSTWIRE_NOTIFICATION_CHANNEL_ID = "frostwire";

  /** URL of the blog post explaining how to create playlists. */
  public static final String FROSTWIRE_ANDROID_FAQ_HOW_TO_ADD_SONGS_TO_PLAYLIST_URL =
      "https://blog.frostwire.com/2016/12/05/how-to-create-playlists-on-frostwire-for-android/";

  /**
   * Returns a new array with the ids of the notifications owned by the engine service ({@link
   * #NOTIFICATION_FROSTWIRE_STATUS}, {@link #NOTIFICATION_DOWNLOAD_TRANSFER_FINISHED} and {@link
   * #NOTIFICATION_DAILY_DATA_LIMIT_REACHED}), which {@code EngineForegroundService} cancels in its
   * cancel-all-notifications task. The player notification is not included.
   */
  public static int[] engineOwnedNotificationIds() {
    return new int[] {
      NOTIFICATION_FROSTWIRE_STATUS,
      NOTIFICATION_DOWNLOAD_TRANSFER_FINISHED,
      NOTIFICATION_DAILY_DATA_LIMIT_REACHED
    };
  }

  private Constants() {}
}
