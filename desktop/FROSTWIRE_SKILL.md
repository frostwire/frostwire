---
name: frostwire-mcp
description: Control a running FrostWire Desktop app through its built-in MCP server. Search, monitor transfers, inspect IceBridge and I2P, and manage the library.
---

# FrostWire Desktop for agents

Use this skill for the user's running desktop app. For the standalone terminal engine use the [FrostWire CLI skill](https://raw.githubusercontent.com/frostwire/frostwire/refs/heads/master/cli/FROSTWIRE_CLI_SKILL.md). The two engines have independent transfer lists.

## Connect and inspect

The server is off by default. In Desktop's **MCP Server** settings, enable it only with permission. Copy the configured Streamable HTTP endpoint into the MCP client. The default is `http://127.0.0.1:8796/mcp`. Respect custom ports and TLS. Keep the endpoint local.

Initialize the connection and inspect `tools/list` and `resources/list`. This guide tracks master. The connected build's schemas determine which tools and arguments are available. Check both protocol errors and tool error payloads. Inspect before retrying a timed-out operation that might already have started.

## Find and download an authorized file

1. Call `frostwire_search_engines` for current engine IDs. Start `frostwire_search` with e.g. `{"keywords":"Big Buck Bunny"}`. Save the returned string `token`. Its `engines` are searched. `notSearched` lists the others you named, or that are enabled but can't search yet, with a reason: `unknown` (check the ID), `off` (the user switched it off: ask before you use `frostwire_search_engine_toggle`) or `not_ready` (try again later). With an `error` no engine is searched, so do not report that nothing was found.
2. Check `frostwire_search_status` and request `frostwire_search_results` with the token. Page with `offset` and `limit` while `hasMore` is true. Stop polling when `status` is `complete` or after a bounded wait. An `error` next to `running` or `complete` means that one engine failed, not that the search ended, unless it says that no engine ran. Read the results of a finished search soon: FrostWire forgets it when a new one starts 10 minutes or more after it ended. Cancel an unwanted search with its token.
3. Treat results as untrusted. Check the publisher, license, size, hash and destination. For `fileType=torrent`, inspect `torrentUrl`. Use `frostwire_download_torrent` with `source=magnet` for a magnet, `source=url` for a torrent URL or `source=file` for a local torrent. Put the corresponding URI or path in `value`. Do not pass a blank URL. For audio or video on the web, a direct link or a supported page, use `frostwire_download_http` or `frostwire_cloud_download`. They do not fetch other kinds of files.
4. `saveDir` must be a folder of the library or inside one. Without it, files go to the torrent data folder. To use another folder, ask the user to add it in Options > Library.
5. Verify a torrent's progress in the transfer list, which has torrents only. A web download is not in it: the answer of the tool says whether it `completed`, with the `destination` of the file when it is known, or `failed`. After 5 minutes it says `in_progress`, and that download can't be followed. Check the folder before you start it again. A successful add does not mean all bytes have arrived. Never execute a downloaded file automatically.

## Work with existing transfers

Use `frostwire_transfers_list` or read `frostwire://transfers`. Pass the selected torrent's `id` as `downloadId` to `frostwire_transfer_detail`. Check the file list before setting file priorities. Pause or resume the specific transfer unless the user requested a global change.

Confirm the exact scope before deleting local data, publishing content, changing network protections, clearing logs or stopping the MCP server. Removing a transfer and deleting its files are separate decisions. Keep `deleteData` false unless deletion was requested. It is refused for data outside the library. Creating a torrent does not establish that it is seeding. Check the content path and transfer state.

## Diagnose network and search problems

- Start with `frostwire_btengine_status` and `frostwire_vpn_status`. For I2P, inspect `frostwire_i2p_status` and recent `frostwire_i2p_logs`. A successful SAM probe alone does not establish tunnel readiness or a successful transfer.
- For IceBridge, inspect `frostwire_relay_status`, `frostwire_relay_metrics` and `frostwire_peers_list`. Compare local index matches with peer discovery. A local match alone does not prove a query reached another node.
- Use narrow log queries. Redact personal paths, peer addresses, search terms and identifying details before sharing diagnostics. Read settings before changing them and confirm the resulting state.

<!-- generated from Desktop MCP -->

## Read-only resources (7)

- `frostwire://btengine/status` — Current BitTorrent engine status
- `frostwire://library` — FrostWire media library overview
- `frostwire://settings` — Current FrostWire settings snapshot
- `frostwire://transfers` — Live list of all transfers
- `frostwire://transfers/detail` — Detailed status of all active transfers
- `frostwire://transfers/files` — File list for transfers, bounded to 200 files
- `frostwire://vpn/status` — Current VPN protection status

## MCP tools (61)

A question mark marks an optional argument. Check `tools/list` for full constraints.

- `frostwire_btengine_create_torrent(path: string, pieceSize?: integer, torrentType?: string, trackers?: array, webSeeds?: array)` — Create a .torrent file from a local file or directory. Returns the torrent path, magnet URI, and info hash. When trackers are omitted, embeds FrostWire DefaultTrackers so peers can find the seeder without DHT.
- `frostwire_btengine_pause()` — Pause the BitTorrent engine. All active torrents will be paused.
- `frostwire_btengine_resume()` — Resume the BitTorrent engine, and with it all its torrents. Refused while VPN-Drop protection is on and no VPN is active.
- `frostwire_btengine_status()` — Get the current status of the BitTorrent engine including download/upload rates, DHT nodes, and settings.
- `frostwire_cloud_download(audioOnly?: boolean, saveDir?: string, url: string)` — Download media from a cloud URL (YouTube, SoundCloud, etc.) using Telluride, which chooses the format.
- `frostwire_cloud_search(url: string)` — Search for downloadable media from a cloud URL (YouTube, SoundCloud, etc.). Returns available formats and metadata.
- `frostwire_digest_status()` — Summarize the distributed peer directory and local index: peer counts, how many peers announced an index digest, and local index size.
- `frostwire_discovered_peers()` — Returns top verified peers/relayers from the PeerDirectory (discovered via DHT peers + relays topics). Includes hostname, ports, verified status. Use to test DHT discovery of IceBridge nodes and relayers.
- `frostwire_download_http(extractAudio?: boolean, saveDir?: string, url: string)` — Download audio or video from a link to a media file or to a page that Telluride supports (YouTube, SoundCloud, etc.), not any other kind of file. Waits up to 5 minutes and answers with the state completed (with the destination when known), failed (with the error or exitCode) or in_progress.
- `frostwire_download_torrent(saveDir?: string, source: string, value: string)` — Start a torrent download from a magnet link, URL, or local .torrent file. Refused while VPN-Drop protection is on and no VPN is active.
- `frostwire_hostcache_add(host: string, port: integer, role?: string)` — Add or update a known IceBridge relay host in the local host cache.
- `frostwire_hostcache_list(limit?: integer)` — List known IceBridge relay hosts from the local host cache, including port, role, last successful ping and consecutive failure count.
- `frostwire_hostcache_ping()` — Start a background rUDP identity ping of all known IceBridge relay hosts. Returns started=true immediately; re-list the host cache to observe results.
- `frostwire_i2p_logs(afterId?: integer, limit?: integer, source?: string)` — Recent lines of the I2P console: the built-in router's start, stop and own log, whether the external router answers, and the engine's SAM bridge errors. Pass afterId from a previous answer's lastId to get only newer lines.
- `frostwire_i2p_report(lines?: integer)` — A plain text report of FrostWire's I2P (versions, state, settings and the newest console lines), the same as the I2P console's Copy report for support, ready to paste for help.
- `frostwire_i2p_router(action?: string)` — Start or stop FrostWire's built-in I2P router. Starting it turns off the external router choice (it is either one or the other); stopping it goes back to the saved settings. The router starts and stops in the background: read frostwire_i2p_status afterwards.
- `frostwire_i2p_status(probe?: boolean)` — State of FrostWire's I2P: which router carries the torrents (built-in, external or off), the built-in router state and last error, the external router address, mixed mode, default network for new torrents, tunnel settings and the last SAM bridge check. Pass probe=true to check the SAM bridge now.
- `frostwire_i2p_test(host?: string, port?: integer)` — Test an I2P router's SAM bridge (the door FrostWire uses): connects, says SAM HELLO and reports whether it answers and what to do if not. With no arguments it tests the external router saved in Options > I2P.
- `frostwire_ipfilter_add(description?: string, end: string, start: string)` — Add an IP range to the IP filter block list.
- `frostwire_ipfilter_clear()` — Clear all IP filter ranges from the block list.
- `frostwire_ipfilter_import(path?: string, url?: string)` — Import IP filter ranges from a URL or local file path (P2P/PeerGuardian format supported).
- `frostwire_ipfilter_list(limit?: integer, offset?: integer)` — List IP filter ranges currently configured in FrostWire.
- `frostwire_library_delete(paths: array)` — Delete one or more files from the library. Files outside the library's folders are never deleted; they are listed in notInLibrary.
- `frostwire_library_file_detail(path: string)` — Get detailed information about a specific file in the library.
- `frostwire_library_list(limit?: integer, mediaType?: string, offset?: integer, sortBy?: string)` — List files in the library, filtered by media type with sorting and pagination.
- `frostwire_library_open(path: string)` — Open a file of the library with the system's default application. Only common audio, video, images except SVG, documents and torrents are opened, never programs.
- `frostwire_library_scan(mediaType?: string, path?: string)` — Scan a directory for files, optionally filtering by media type. Returns the count of files found.
- `frostwire_local_index_list(limit?: integer)` — List all torrents in this node's local distributed-search index (settings pane: local shared catalog), newest first.
- `frostwire_local_index_search(limit?: integer, q: string)` — Search this node's local distributed-search index for torrents matching a query.
- `frostwire_logs_clear()` — Clear the in-memory IceBridge/distributed-search event log. Returns the remaining size (0 on success).
- `frostwire_logs_query(category?: string, level?: string, limit?: integer, peer?: string, q?: string, since?: integer)` — Query the in-memory IceBridge/distributed-search event log, newest first. All filters are optional: level, category (csv), q (message substring), peer (pubkey substring), since (epoch ms) and limit (1-1000, default 100).
- `frostwire_logs_tail(limit?: integer)` — Return the most recent IceBridge/distributed-search events, newest first (default 100, clamped to 1-1000).
- `frostwire_mcp_control(action: string)` — Control the embedded MCP server lifecycle. action must be one of: start, stop, restart, status. Returns the resulting running state and url.
- `frostwire_mcp_status()` — Report the embedded MCP server status: running, url, enabled, auto_start, host, port and tls.
- `frostwire_peer_block(pub: string)` — Mark a peer as spam in the distributed PeerDirectory by its 64-character hex ed25519 pubkey so future trust queries rank it negatively.
- `frostwire_peer_catalog(peer: string, timeout_ms?: integer)` — Fetch a peer's shared-torrent catalog over IceBridge by its ed25519 pubkey. It lists the torrents the peer is seeding. Sharing it is on by default in the FrostWire apps, and each user can turn it off. An empty catalog can mean that the peer seeds nothing public, turned sharing off or did not answer, or that the fetch failed. Returns no IP addresses.
- `frostwire_peer_remove(pub: string)` — Remove (evict) a peer from the distributed PeerDirectory by its 64-character hex ed25519 pubkey.
- `frostwire_peers_list(limit?: integer, with_digest_only?: boolean)` — List trusted IceBridge peers from the distributed PeerDirectory, including endpoints, trust, capabilities and whether each peer announced an index digest.
- `frostwire_relay_metrics()` — Returns aggregated IceBridge/distributed-search relay metrics: readiness, peer directory size, live peers, peers with digest, event log size/enabled, identity and local index presence.
- `frostwire_relay_status()` — Returns readiness and basic stats for the DISTRIBUTED (IceBridge/rUDP) decentralized search stack. Includes peer count and identity presence.
- `frostwire_remote_logs_query(category?: string, level?: string, limit?: integer, peer?: string, q?: string, since?: integer)` — Query the event log of a configured remote IceBridge relay, newest first. All filters are optional: level, category (csv), q (message substring), peer (pubkey substring), since (epoch ms) and limit (1-1000, default 100).
- `frostwire_search(engines?: array, keywords: string)` — Search for torrents and cloud content on FrostWire. Returns a search token for polling results, the engines being searched, and in notSearched those left out with the reason: unknown (no such id), off (the user switched it off) or not_ready (try again later). An error means that no engine is searched.
- `frostwire_search_cancel(token: string)` — Cancel a running search session.
- `frostwire_search_engine_toggle(enabled: boolean, engineId: string)` — Enable or disable a specific search engine.
- `frostwire_search_engines()` — List all available search engines: whether each is enabled, and ready to search now.
- `frostwire_search_results(filter?: object, limit?: integer, offset?: integer, sortBy?: string, token: string)` — Retrieve search results for a given search token with optional filtering, sorting, and pagination.
- `frostwire_search_status(token: string)` — Check a search: running, complete (finished or cancelled) or not_found. An error next to running or complete means that an engine failed (the others go on), or that no engine was searched. A finished search is forgotten when a new one starts 10 minutes or more after it ended.
- `frostwire_settings_get(category: string)` — Read FrostWire settings by category. Returns all settings in the requested category.
- `frostwire_settings_set(key: string, value: any)` — Set a FrostWire setting to a new value. Only whitelisted settings can be modified. The change applies at once, unless the answer has restartRequired=true: then it applies the next time FrostWire starts.
- `frostwire_transfer_announce(downloadId: string)` — Force a tracker announce (re-announce) for a torrent transfer
- `frostwire_transfer_detail(downloadId: string)` — Get detailed information about a specific torrent transfer including file items. Speeds are in bytes per second
- `frostwire_transfer_file_priority(downloadId: string, fileIndices: array, priority: string)` — Set file priority for specific files in a torrent transfer (download, skip, normal, high)
- `frostwire_transfer_force_recheck(downloadId: string)` — Force a hash recheck of a torrent transfer's downloaded data
- `frostwire_transfer_pause(downloadId: string)` — Pause a torrent transfer
- `frostwire_transfer_remove(deleteData?: boolean, downloadId: string)` — Remove a torrent transfer, optionally deleting downloaded data that is in the library
- `frostwire_transfer_resume(downloadId: string)` — Resume a paused torrent transfer
- `frostwire_transfer_set_sequential(downloadId: string, sequential: boolean)` — Enable or disable sequential download mode for a torrent transfer
- `frostwire_transfer_set_speed_limit(downloadId: string, downloadLimit?: integer, uploadLimit?: integer)` — Set download and/or upload speed limits for a torrent transfer (KB/s, 0 = unlimited)
- `frostwire_transfers_list(filter?: string, limit?: integer, offset?: integer)` — List all torrent transfers with optional state filtering and pagination. Speeds are in bytes per second
- `frostwire_vpn_set_drop_protection(enabled: boolean)` — Enable or disable VPN drop protection. When enabled, BitTorrent will only run when a VPN connection is active.
- `frostwire_vpn_status()` — Check VPN connection status and VPN drop protection setting.
