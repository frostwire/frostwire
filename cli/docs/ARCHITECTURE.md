# fw architecture (design note, milestone 1)

## Goals

1. **Agent-first.** Every command has a stable, documented JSON output (`--json`), stable error
   codes, distinct exit statuses, and examples in `--help`. Human output is friendly, but it is
   the second consumer.
2. **Transfers outlive commands.** A download keeps going after `fw download` returns, keeps going
   between commands, and comes back after `fw stop` / `fw start`.
3. **The same engines as FrostWire.** libtorrent through frostwire-rlibtorrent, Telluride through
   telluride-rs, IceBridge identities and the UDP mesh through icebridge-rs, plus ports of desktop's VPN detection,
   I2P SAM probe and search engines. I2P itself comes from frostwire-i2p. There are no new protocol implementations here.
4. **One binary, every platform.** No Unix-only IPC or shell tricks.

## Processes

```text
 fw <command> ──(one JSON line over 127.0.0.1, token-authenticated)──▶ fw daemon (the engine)
     │                                                                    │
     ├─ web search, video, create-torrent, magnet, vpn, settings,             ├─ libtorrent session
     │  i2p probe, icebridge identity: in process                         ├─ transfers/ (persistence)
     │                                                                    ├─ I2P router (when on)
     │                                                                    ├─ watcher: VPN-Drop (5 s), router (1 s)
     │                                                                    └─ fw-reports: stuck work, reports, heartbeat
     └─ reads daemon.json {pid, port, token} from the home
```

- `fw start` spawns `fw --home <home> daemon` (a hidden subcommand), detached from the terminal:
  a new process group on Unix, and `DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP |
  CREATE_NO_WINDOW` on Windows. Its stdout and stderr go to `daemon.log`. `fw start` then pings
  the engine until it answers (30 s timeout, with the log path in the hint).
  `fw start --foreground` runs the engine in the current process instead, for service managers and
  containers.
- On Unix, SIGTERM and SIGINT (Ctrl-C) stop the engine as `fw stop` does: resume data and seeding
  counters are saved and `daemon.json` is removed. A second Ctrl-C ends it at once. SIGHUP also
  stops it when stderr is a terminal; otherwise it is left alone, because `nohup` relies on it
  being ignored. SIGKILL, a power cut and the end of the process on Windows save nothing.
- The engine binds 127.0.0.1 on a random port and then claims the home. It takes the system's
  lock on `engine.lock` and holds it until it ends; the system frees it after a crash. So an engine
  that is busy, starting or saving is never taken for a dead one: `fw start` and `fw stop` wait up
  to 30 s for it to answer or to end, then fail with `timeout`. `locked` in `daemon.json` says that
  its engine holds the lock: such a file without the lock is left over from a crash. Without
  `locked` (engines up to 0.1.3, file systems that have no locks) `daemon.json` alone decides, as
  described next.
- It writes `daemon.json`
  (`pid`, `port`, a 128-bit random `token`, `version`, `started_at`, `locked`, mode 0600) in full under a
  temporary name and hard-links it into place, which fails if the file already exists. Only after
  that does it start the session and restore transfers. A second engine on the same home, even
  one started at the same instant, fails with `conflict`. A `daemon.json` whose port nobody
  listens on is left over from a crash and is replaced.
- **Protocol:** one request per connection. The client sends one JSON line,
  such as `{"token": "...", "request": {"op": "pause", "id": "c12f"}}`, and the engine answers with
  one line, `{"ok": true, "data": ...}` or `{"ok": false, "error": {...}}`. `protocol::Request` lists
  every operation. The engine reads at most 64 KiB of a request, the client 8 MiB of an answer.
  Tokens are compared in constant time.
  - Why TCP on loopback plus a token, rather than a Unix socket? It works the same way on Windows,
    and the token stops other local users and browsers from driving the engine (the file holding
    it is private).
- **Shutdown:** the `shutdown` request answers first, then the accept loop is woken by a
  self-connection. The session stops, and `daemon.json` is removed. `fw stop` waits until the
  engine has freed its lock. A `daemon.json` left behind by a crash is replaced by the next engine.

## The engine

`Engine` (src/engine.rs) owns `SessionManager` behind `RwLock<Option<_>>`, which is `None` once
the engine is stopping, and the settings behind a `Mutex`. Each connection is served on its own
thread (at most 64 at once; more are closed). Request lines are capped at 64 KiB before the token
is checked. Every operation is a short libtorrent call.

- **Settings pack:** `listen_interfaces` (default `0.0.0.0:<port>,[::]:<port>`), peer fingerprint
  `FW` with the `FrostWire CLI <version>` user agent, rate limits, connection limit, DHT, LSD,
  UPnP, NAT-PMP, and the I2P SAM host and port (`i2p_hostname` empty when off, plus
  `allow_i2p_mixed`). `fw settings set` and `fw i2p start/stop` apply changes to a running engine
  (`reload_settings`).
- **Built-in I2P router** (src/router.rs, the frostwire-i2p crate): the watcher thread calls
  `router_tick` every second, which makes the router match the settings and VPN-Drop protection
  (the router makes its own clearnet connections, so it stops without a VPN), and starts a
  crashed one again after 30 s. Its SAM bridge takes a free loopback port, given to libtorrent
  only once the router has tunnels; torrents with I2P trackers are then announced again. Its
  files are in `i2p/`; `hosts.txt` there gets the public trackers of src/i2p_trackers.txt,
  without which their names cannot be found.
- **Transfers:** the id is the info hash in hex. Pause unsets `AUTO_MANAGED` and then pauses;
  resume sets it again and resumes. This is what desktop's `BTDownload` does, so the queue manager
  does not undo a manual pause.
- **Persistence:** `transfers/<id>.json` (`magnet`, `save_dir`, `paused`, `added_at`) is written
  when a transfer is added, paused or resumed. `<id>.torrent` is written as soon as the metadata is
  known, either at add time for .torrent sources or on the first look after a magnet's metadata
  arrives. Pause, completion and orderly shutdown request a disk flush for each torrent with
  metadata. Only after `cache_flushed` does the listener request a libtorrent snapshot.
  The alert listener atomically writes private `<id>.fastresume` files. Pause
  and shutdown wait up to five seconds for replies (one deadline for all transfers on stop).
  Startup uses a matching snapshot with metadata, overriding its location and pause flags from
  the JSON record. Libtorrent validates the files and can recheck if needed. Missing, unreadable,
  mismatched or rejected snapshots fall back to the `.torrent` or magnet and normal checking.
  A resume or active restart consumes the snapshot before downloading, so a crash cannot hide
  later pieces behind an old map. Invalid snapshots are logged and quarantined as
  `.fastresume.rejected`; reads are limited to 32 MiB. Removal deletes the snapshot.
  The flush alert confirms libtorrent has released the files; it cannot guarantee physical
  media durability after power loss. `download --wait` also observes the flush notification.
- **VPN-Drop protection:** when `vpn_required` is on, the engine checks for a VPN before it
  restores any transfer, and pauses the session first if there is none. While it is blocked,
  adding or resuming a transfer fails with `vpn_required` (exit 10). A watcher thread then runs
  `vpn::detect()` every 5 s. If no VPN is found it pauses the whole session, and when one comes back it resumes it. A pause that fails is tried again every round. This
  works like desktop's VPN-Drop guard.
- **File selection:** `--only` patterns, `fw priority` and `fw sequential` are kept in the record
  (`only`, `file_priorities`, `sequential`; left out when unset, so old records load unchanged).
  A .torrent source gets its priorities in the add parameters, so skipped files never start, and
  `--only` matching nothing is refused. A magnet keeps its patterns until a listener on
  `metadata_received` applies them (and saves the `.torrent` at once); if they match nothing,
  every file is skipped and the daemon log says so. Restores apply the saved priorities, whether
  the transfer comes back from a snapshot, the `.torrent` or the magnet. Record updates from the
  alert thread and from requests go through one lock, so neither loses the other's edit.

- **Seeding limits** (src/seeding.rs is the pure part, src/engine/sharing.rs applies it):
  the policy of a transfer is its own choices over the settings. An alert listener stops a
  transfer on `torrent_finished`, so `--no-seed` stops within the alert dispatch (milliseconds),
  and the watcher thread calls `seed_tick` every second for the ratio, the time and anything the
  alert missed. Stopping is a pause as by hand (auto-management off) plus `stop_reason` in the
  record. The bytes uploaded and the time seeded are kept in the record (written every 10
  minutes while they grow, and on pause, stop and shutdown), because libtorrent's own counters live in
  fast resume, which a crash loses; the larger of the two is used. A crash or a kill can lose up to 10
  minutes of them. Records are read from the disk once and then kept in memory.
  A plain resume keeps the policy. Raising limits or waiving them requires an explicit
  choice. A low tracker seed count can defer a ratio stop, but cannot waive a time,
  byte or deadline stop. Only a swarm pause is eligible for automatic reconsideration.
- **Upload budgets** (`src/engine/accounting.rs` and `src/engine/limits.rs`). The engine
  records payload counter deltas and transfer baselines together in `accounting.json`.
  Removing a transfer retains its contribution. Samples count toward the UTC day and
  month in which the engine observed them. A budget hold pauses the entire session,
  including downloads, and clearing it still respects VPN protection. Traffic between
  samples can exceed the allowance.
- **Preservation** (`src/app/preserve.rs`). A new transfer starts with automatic listing
  disabled and stops at completion. If requested, the client checks the single file
  against a supplied SHA-256 before enabling bounded seeding. BitTorrent may still
  upload pieces during the download.

## Crash and freeze reports

src/reports.rs, on by default (`reports`), sends to Icebase, the server that also takes FrostWire
desktop's. Its contract is an allowlist, and it refuses any other field.

- **Crashes:** a panic hook in every process writes the report to `reports/` at once:
  a kind from a fixed list, a crate-relative source line and function names. The
  panic's message stays in the log, since it can hold a path or a search. Crashes inside
  libtorrent's C++ end the process without a panic and are not seen.
- **Stalls:** `reports::busy(name, limit)` marks each request, each round of upkeep and the
  shutdown. The `fw-reports` thread reports work that passes its limit (30 s; a move's own timeout
  and 30 s) once. It counts at most two seconds per look, so a computer that slept is no stall.
- **Heartbeat:** once a minute, version and counts of crashes and stalls under a random id made at
  start and never stored. It feeds the graphs of crash-free and stall-free sessions.
- **Limits:** five reports waiting, five an hour of one crash (kept on disk, so it holds for a
  script that runs a crashing command in a loop), no redirects, no User-Agent.
- **When nothing is sent:** before the notice was shown (`reports/told`), with `reports` off or
  `DO_NOT_TRACK`, when settings.json cannot be read, without a VPN while `vpn_required` is on, and
  in builds that are not published ones. `build.rs` tells those apart: the release workflow sets
  `FW_RELEASE_BUILD=1`, and a crate from crates.io has `.cargo_vcs_info.json`.
- **Trying it:** `FW_ICEBASE_URL` names another server, also for source builds. Only those obey
  `FW_TEST_FAULT=panic:request.list` (or `hang:`) and `FW_TEST_STALL_MS`.

A panic in a request is answered as `internal` and one in the upkeep is tried again the next
round; the engine goes on. When the VPN check itself panics, the engine acts as without a VPN.

## Watching

`fw watch` (src/watch.rs) runs in the client: it asks the engine for the transfers once per
`--interval` (1 s) and reports what changed since the last look. Events are `present` (first
look), `added`, `metadata`, `state` (with `previous_state`) and `removed`; progress and speeds
alone are not events. It needs no long-lived engine connection, so it cannot exhaust the
engine's connection limit or keep it from stopping; when the engine goes away the stream ends
with a `daemon_not_running` failure envelope. `--until-complete` (the transfer finished
or its state is `error`) and `--timeout` end it with a final `watch` envelope, whose `reason` says which.

## IceBridge

The daemon owns the node (`src/mesh.rs`), which is on by default. A thread of its own calls
`Mesh::sync` every half second, so a slow start (the first one mines the identity) or a failed
bind never delays the torrent engine; a failed start is tried again after a minute.
`icebridge::Situation` decides whether it may run: not when `icebridge.enabled` is off, not
before the person was told (`icebridge.told`), not while VPN-Drop protection holds traffic
(unless loopback only), and not by default when new transfers are I2P only or in a build from
source (`FW_ICEBRIDGE_BOOTSTRAP` names a loopback DHT for tests). A node started by hand keeps
its options and shared list in `icebridge.json` and needs none of the default's conditions but
the VPN. `fw` 0.1 left only `identity.dat` after `icebridge stop`; an identity without
`icebridge.json` or `icebridge.recorded` is therefore read as turned off.

A DHT round already in flight cannot be cancelled when the node is dropped; its thread ends
between operations.

The node uses the same 20-bit identity format as desktop. A separate
DHT socket advertises the UDP port under the peers and relays topics. The service sends
capabilities and keyword digests, forwards signed searches and answers from the explicit
index and eligible public seeds. On a fresh home, `src/setup.rs` keeps automatic
listing off unless chosen. Transfer publication overrides take precedence over that
preference. Private, I2P-only and paused transfers cannot be automatically listed.
The node never serves raw metainfo or an unrestricted catalog. Requests consume the
service event queue serially and match the signed nonce before constructing hash-only
magnets. The CLI merges those results with the selected web engines.

For local tests use `fw icebridge start --local --port PORT --peer 127.0.0.1:OTHER` with
reciprocal endpoints, or `--local --bootstrap 127.0.0.1:PORT` with a private DHT router.
The latter discovers peers without explicit IceBridge addresses. The integration tests
use independent CLI homes, real 20-bit identities and real UDP and BitTorrent sessions.

## In-process commands

| Command | Module | Notes |
|---|---|---|
| `search` | src/search.rs | ApiBay, TorrentsCSV, Knaben (JSON POST), Nyaa (RSS), the Internet Archive (advanced search with each item's `btih`), Bitsearch (JSON API), TheRARBG (JSON, the query is a path segment), TorrentDownload (RSS), YTS (movie API, one result per torrent) and LinuxTracker (HTML list scanned by string search) queried in parallel threads, results merged by info hash (most seeds win), ranked by full query-word match, seed count and newest date, with engine order preserved for ties and videos. It fails only when every engine fails. Responses are capped at 8 MiB and names at 150 chars. Base URLs can be overridden with `FW_SEARCH_APIBAY_URL`, `FW_SEARCH_TORRENTSCSV_URL`, `FW_SEARCH_KNABEN_URL`, `FW_SEARCH_NYAA_URL`, `FW_SEARCH_ARCHIVE_URL`, `FW_SEARCH_BITSEARCH_URL`, `FW_SEARCH_THERARBG_URL`, `FW_SEARCH_TORRENTDOWNLOAD_URL`, `FW_SEARCH_YTS_URL` and `FW_SEARCH_LINUXTRACKER_URL` (mirrors, tests). Every engine's magnet is rebuilt from the validated info hash; server magnets and non-http(s) detail links are dropped |
| `video` | src/video.rs | `telluride::app::extract_video` + `download::download_with`; progress goes to stderr on a terminal |
| `create-torrent` | src/create.rs | rlibtorrent `CreateTorrent`: hybrid v1+v2 by default, desktop's 20 default trackers (none for `--private`), `--seed` adds it to the engine with the content's parent as save path |
| `vpn` | src/vpn.rs | port of `DesktopVPNMonitor`: on Unix, tunnel interface names with a real IPv4, then `ip route` defaults, then `netstat`. On Windows, the half-default routes, the PIA kill-switch route, and VPN adapters (37 signatures) that own the lowest-metric default route |
| `i2p` | src/i2p.rs, src/router.rs | fw's own router, see below; for an external one, a port of `I2pSamProbe`: `HELLO VERSION` on the SAM port, with the router console port (7657) checked to tell "SAM is off" from "no router". Reads are capped at 4 KiB |
| `icebridge identity` | src/icebridge.rs | reads, or creates with `--create`, desktop's 200-byte `identity.dat` with 20 bits of proof of work |
| `settings` | src/settings.rs | the keys in `KEYS`, typed parsing (sizes such as `2M`, booleans such as `on`), atomic 0600 writes |

## Output

src/output.rs builds the JSON envelopes (key order is fixed by `serde_json`'s `preserve_order`)
and the styles. Colors are used only when the stream is a terminal and `NO_COLOR` is not set, or
when `--color always` is given. src/lib.rs `main_with_args` is the entry point that tests and the
binary share: clap errors become `usage` (exit 2), and in JSON mode they are a JSON failure too.
src/app.rs runs each command and returns `Done { command, data, human }`, so each command has
exactly one code path for both outputs.

## Decisions

- **`fw status` exits 0 when the engine is stopped.** "Is it running?" is a question, not an
  error, and agents poll it.
- **`fw i2p start --external` refuses without a working router** (`i2p_unavailable`) unless
  `--force` is given. Enabling I2P against nothing would silently stall I2P torrents.
- **Search engines run in process,** not in the engine: a search should not need `fw start`.
- **Tests live in `tests/`** and go through the public API or the real binary (house rule).

## Security notes

- The command port listens only on 127.0.0.1, and requests need the token from a 0600 file in a
  0700 home.
- All untrusted inputs (magnet links, search JSON, SAM replies, route tables, .torrent files,
  settings.json, protocol lines) have size caps, and the parsers that do not go through libtorrent
  have fuzz targets (`fuzz/`).
- Fetching a .torrent URL is capped at 16 MiB, and the file is deleted from `incoming/` once added.
- `unsafe_code = "forbid"`. On Windows the engine is started through windows-spawn (src/detach.rs),
  which hands it only `NUL` and daemon.log, never the caller's pipes.
