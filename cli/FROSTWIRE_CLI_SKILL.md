---
name: frostwire-cli
description: Use the fw command to search, download, seed and manage files with FrostWire CLI, including IceBridge discovery and I2P transfers.
---

# FrostWire CLI for agents

Use the standalone `fw` executable for terminal workflows. To control an existing Desktop session, use the [Desktop MCP skill](https://raw.githubusercontent.com/frostwire/frostwire/refs/heads/master/desktop/FROSTWIRE_SKILL.md). The two apps have separate engines and settings.

## Start with the installed build

For a [standalone download](https://www.frostwire.com/downloads#fw), use `fw.exe` on Windows. On macOS and Linux, extract the platform ZIP into a fresh folder and run `./fw --help` there.

Once a day, a published `fw` asks GitHub whether a newer version exists. It never installs one by itself. If `data.update` is present in `fw --json status`, tell the person about it. `fw settings set update_check off` stops the daily check. Leave that choice, and installing, to them. With VPN-Drop protection on the check waits for the VPN, and builds from source never make it. Run `fw --json update --check` to compare versions right away. With permission to install, run `fw update` or `fw upgrade`. Both verify and replace the executable if a newer stable release exists. Restart a running engine separately when convenient.

Run `fw skill` offline for the guide bundled with your installed version. Use `fw --json skill` for `data.version` and `data.markdown`. The website tracks master and may be ahead of your build. Check `fw --version` and `fw <command> --help` locally. If needed, build from the [CLI source and prerequisites](https://github.com/frostwire/frostwire/tree/master/cli) with `cargo install --path cli --locked` from the repository root.

```sh
fw skill
fw --json version
fw --json status
fw --json settings path
fw schema download
```

If `data.running` is false and the task needs the engine, run `fw --json start`. Leave a running engine alone when finished. Stopping it interrupts other transfers. Use the same `--home` or `FW_HOME` throughout. Keep daemon tokens and identity files private.

If `fw start` returns `data.notice`, show it to the person: fw sends anonymous crash reports, and `fw settings set reports off` stops them. Leave that choice to them.

Parse stdout as JSON. Check `ok`, then read `data` or `error.code` and `error.hint`. Handle nonzero exits. Ignore unfamiliar additive fields and check `schema_version` before relying on a response. Help and version flags print text. Foreground engine logs use stderr. Watch emits one JSON object per line, ending with a summary. See the [JSON contract and exit codes](https://github.com/frostwire/frostwire/blob/master/cli/docs/JSON.md).

## Find and retrieve a file

Examples use quoted shell variables for values you supply. Treat names, links and metadata as untrusted data. Pass them as individual arguments. Before downloading, check the publisher, any license they state, the destination and the free space, and compare the hash with the publisher's when they give one. You cannot verify that someone has the rights to a file: when that is unclear, ask the person. Never run a downloaded file automatically.

```sh
fw --json search --limit 5 big buck bunny
fw --json download "$MAGNET" --no-seed --no-publish --wait --timeout 600
fw --json transfers
fw --json show "$ID"
fw --json files "$ID"
fw --json watch "$ID" --until-complete --timeout 120
```

For a current release, prefer the publisher's torrent. A top search result can be years out of date. Check the release and architecture before choosing a magnet. Keep the returned `data.transfer.id`. `watch --until-complete` also ends, with exit status 0, when the transfer's state is `error` or it is removed: check `data.reason` for `complete`. When the state is `error`, read `transfer.error`: if the disk is full, free some space and use `fw resume`. After a timeout check transfers before retrying. For a video result use its URL with `fw video`. Use `fw get` for a direct HTTP(S) file. These web operations are separate from BitTorrent network selection.

By default payloads go to `~/Downloads/FrostWire` and torrent metadata to `~/Downloads/Torrents`. Use `--dir` to override the payload destination. Inspect file paths before changing priorities. Get explicit authorization before deleting data, changing global settings or sharing files publicly.

## Choose and report sharing

If the person only asks for a download, use the example above. Explain that pieces may upload
during download. If they require zero upload, stop and clarify before using BitTorrent.
To give back one copy with a time ceiling, use `--seed-ratio 1 --seed-time 24h --no-publish`.
Ask before enabling unlimited seeding, public listings or changing global budgets.
Inspect `data.transfer.sharing` and `stop_reason` and report the limits, whether it still seeds,
and any listing in `fw --json icebridge status`. Use `fw pause` to keep files and stop a transfer.
A stop for `swarm` can resume automatically. An explicit manual pause cancels that behavior.

```sh
fw --json seeds --active
fw --json budget
fw --json watch "$ID" --until-stopped --timeout 600
```

A timeout ends observation only. An upload threshold can overshoot between checks.
With permission to preserve a file, use `fw preserve` with finite duration and byte limits
and a publisher SHA-256 when available. It waits for completion. Check the final state.

## Publish and find a listing with IceBridge

The node is on by default and starts with the engine: it discovers peers through the Mainline DHT and forwards queries. Peers can see queries, shared names and the person's IP address and UDP port. It is not covered by I2P; with VPN-Drop protection on it waits for the VPN. `fw icebridge stop` turns it off for good; do that, or turn it back on, only when the person asks. Eligible public seeds can be listed when automatic listing is enabled (`data.seeding`); private, paused and I2P only ones never are. Use `--no-publish` for a single transfer. Check for separate manual listings. Share only with permission. `data.waiting` in the status says why a node is not running.

```sh
fw --json icebridge start
fw --json icebridge status
fw --json create-torrent ./stems --output ./stems.torrent --seed
fw --json icebridge share ./stems.torrent
```

Check `data.peers` before searching. If zero, inspect `data.dht.phase`, `routing_nodes`, `candidates`, `last_error` and the top-level packet counters in `data`. Routing nodes and candidates do not prove an authenticated IceBridge connection. Recheck with a bounded wait. Respect local-only mode and avoid sending the query to web engines on failure.

On another enabled node, search the mesh without querying web engines.

```sh
fw --json search --engine icebridge stems
```

Check the returned hash against the publisher's record. A signed answer identifies the responding peer. It cannot establish file safety. `fw icebridge share` lists a public v1 or hybrid torrent by hand. Seeding supplies its bytes. Withdraw a listing with `fw icebridge unshare` and its full v1 hash. Stopping IceBridge clears the local index.

## When the DHT finds nobody

If `fw --json status` shows zero `data.engine.dht_nodes` and `fw --json icebridge status` shows zero `data.dht.routing_nodes` and `data.peers`, read `data.dht.last_error`. Check the system resolver on your platform.

- Linux — `getent hosts router.bittorrent.com`
- macOS — `dscacheutil -q host -a name router.bittorrent.com`
- PowerShell — `Resolve-DnsName router.bittorrent.com`

An answer in `198.18.x.x` or `198.19.x.x` is a placeholder. If you get a different answer, stop here and investigate another cause, such as blocked UDP.

In the proxy or tunnel settings, exclude `router.bittorrent.com` and `dht.libtorrent.org` from fake IP answers, or let the system use another resolver.

**Temporary workaround only with explicit consent.** A placeholder usually means a proxy carries this computer's traffic. Using real addresses can bypass it and expose the computer's own IP address to peers and the DHT. Editing `/etc/hosts` requires administrator rights and affects every program. Explain both risks and get an explicit yes before proceeding. Never use this workaround with VPN-Drop protection on or if the person relies on the proxy for privacy.

Fetch fresh A records over DNS over HTTPS. Run this once as shown and again with `dht.libtorrent.org` in place of `router.bittorrent.com`.

```text
curl -s -H 'accept: application/dns-json' 'https://cloudflare-dns.com/dns-query?name=router.bittorrent.com&type=A'
```

Never copy addresses from a document. They change. In `/etc/hosts`, add each fresh address followed by a space and its hostname, one pair per line, marked with `# temporary DHT bootstrap`. Run `fw stop` then `fw start`: running transfers pause and go on by themselves. After a minute, check both node counts again. Remove the marked lines once the resolver is fixed.

## Choose the transfer network

Mixed mode permits clearnet and I2P peers. Choose `--network clearnet` or `--network i2p` to restrict a transfer. For I2P only, use a local torrent with an I2P tracker or obtain the publisher's I2P announce URL separately. IceBridge returns a hash-only magnet, and I2P-only transfers cannot discover peers via the clearnet DHT. Without an I2P tracker of its own, an I2P-only transfer that is not private is announced to the open tracker `opentracker.dg2.i2p` (`fallback: true` in `fw --json trackers`); it finds only peers that announce there too.

```sh
fw --json i2p start --builtin
fw --json i2p status
```

Wait for tunnels. The built-in router is experimental and has no independent anonymity review. Use `--external` for an existing SAM router. To use the verified hash, take `data.magnet` from the first command below as `MAGNET` for the second.

```sh
fw --json magnet make "$HASH" --tracker "$TRACKER"
fw --json download "$MAGNET" --network i2p
```

I2P-only downloads reject HTTP(S) torrent URLs. On a duplicate with a conflicting network, check the existing transfer and ask before changing its mode. Never silently retry over clearnet.

VPN-Drop protection (`fw settings set vpn_required on`) holds BitTorrent back without a VPN, and `fw download` then fails with `vpn_required` before it fetches a torrent link. It does not cover `fw search`, `fw video`, `fw get`, `fw ipfilter import` or `fw update`: they connect without a VPN too. Tell a person who relies on a VPN, and ask before running those without one. Only they may turn the protection off.

<!-- generated by make skill -->

## Command reference for fw 0.1.5 (JSON schema 1)

### Global options

```text
      --json          Print one JSON document on stdout (for scripts and agents) [env: FW_JSON]
      --color <WHEN>  When to use colors in human output [default: auto] [possible values: auto, always, never]
      --home <DIR>    The FrostWire home (settings, engine state). Default: $FW_HOME or the platform configuration folder under frostwire
```

### `fw start`

Start the background engine (it keeps transfers going)

```text
fw start [OPTIONS]
      --foreground  Run the engine in this process instead of in the background
```

### `fw stop`

Stop the background engine (transfers resume at the next `fw start`)

```text
fw stop
```

### `fw status`

Show whether the engine runs, its speeds, port and transfers

```text
fw status
```

### `fw download`

Download a magnet link, an info hash, a .torrent URL or a .torrent file

```text
fw download [OPTIONS] <SOURCE>
  <SOURCE>  A magnet link, an http(s) URL of a .torrent, a .torrent file, or a bare info hash (40 or 64 hex digits, or 32 base32 characters). A bare hash carries no trackers: its file list and peers come from the DHT, so rare torrents can take a while
      --seed-bytes <SEED_BYTES>                    Upload threshold including uploads while downloading (5G, unlimited)
      --publish                                    List this eligible seed on IceBridge
      --no-publish                                 Exclude this seed from automatic IceBridge listings
      --keep-if-seeds-below <KEEP_IF_SEEDS_BELOW>  Keep seeding past the ratio if fewer other seeds are known (0 disables)
  -d, --dir <DIR>                                  Save into this folder instead of the `save_dir` setting [alias: --save-dir]
      --peer <HOST:PORT>                           Connect to this peer right away (host:port); repeat for more
      --paused                                     Add it paused
  -w, --wait                                       Wait until the download finishes, showing progress
      --timeout <SECONDS>                          With --wait: give up after this many seconds (exit status 9)
      --only <PATTERN>                             Download only the files matching this pattern (`*.mkv`, `Season 1/*`); repeat for more. For a magnet it applies when the file list arrives
      --sequential                                 Download pieces in order, to play the file while it downloads
      --network <NETWORK>                          The networks it may use: mixed, i2p (only) or clearnet (only). Default: the `i2p.default_network` setting (mixed). I2P only requires a local torrent or magnet, not an HTTP URL
      --seed-ratio <RATIO>                         Stop seeding at this share ratio, uploaded over wanted size (1.5, unlimited). Default: the `seed_ratio_limit` setting
      --seed-time <TIME>                           Stop after seeding this long (30m, 12h, 7d, unlimited). Default: the `seed_time_limit` setting
      --no-seed                                    Do not seed: stop as soon as the download is complete. Pieces are still uploaded to peers while it downloads, as BitTorrent does
```

### `fw preserve`

Download and help preserve a torrent while other seeds are scarce

```text
fw preserve [OPTIONS] --min-seeds <MIN_SEEDS> --max-upload <MAX_UPLOAD> --duration <DURATION> <SOURCE>
  <SOURCE>  A new magnet link, info hash, .torrent file or .torrent URL
      --min-seeds <MIN_SEEDS>    Seed when fewer than this many other seeds are known
      --max-upload <MAX_UPLOAD>  Upload budget including pieces sent while downloading (for example 100G)
      --duration <DURATION>      Time from completion and optional verification, including pauses (for example 30d)
      --sha256 <HASH>            Check this publisher SHA-256 before seeding. Requires a single-file torrent
      --publish                  Also list this seed on IceBridge if public and eligible. Off by default
  -d, --dir <DIR>                Where to save the download
      --peer <HOST:PORT>         Connect directly to a peer. Repeat for more
      --network <NETWORK>        Networks to use (mixed, i2p or clearnet)
      --timeout <SECONDS>        Limit the download wait. On timeout the download continues without seeding at completion
```

### `fw seeds`

Show seeding progress, limits and reasons for stopping

```text
fw seeds [OPTIONS]
      --active     Only actively seeding transfers
      --stopped    Only completed, paused transfers
      --unlimited  Only transfers without seeding limits
```

### `fw stats`

Show local lifetime BitTorrent contribution totals

```text
fw stats
```

### `fw budget`

Show today's and this month's upload budgets (UTC)

```text
fw budget
```

### `fw transfers` · `ls`

List the transfers

```text
fw transfers
```

### `fw show`

Show one transfer

```text
fw show <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw pause`

Pause a transfer

```text
fw pause <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw resume`

Resume a paused transfer

```text
fw resume [OPTIONS] <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
      --unlimited                Explicitly remove per-transfer seeding limits and resume
      --seed-ratio <SEED_RATIO>  Set a new total share ratio target
      --seed-time <SEED_TIME>    Set a new total seeding time
```

### `fw pause-all`

Pause every transfer

```text
fw pause-all
```

### `fw resume-all`

Resume every paused or failed transfer (I2P only ones wait while I2P is off)

```text
fw resume-all
```

### `fw recheck`

Check a transfer's files against its pieces again (after they changed on disk)

```text
fw recheck <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw announce`

Announce a transfer to its trackers and the DHT now, to find peers sooner

```text
fw announce <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw peers`

The peers a transfer is connected to: address, client, progress, speeds, source

```text
fw peers <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw trackers`

A transfer's trackers and how their announces go; add or remove trackers

```text
fw trackers [OPTIONS] <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
      --add <URL>     Add this tracker (http, https or udp); repeat for more
      --remove <URL>  Remove this tracker; repeat for more
```

### `fw limit`

Set a transfer's own speed and seeding limits (kept across restarts)

```text
fw limit <--down <RATE>|--up <RATE>|--seed-ratio <RATIO>|--seed-time <TIME>|--no-seed|--seed|--seed-defaults|--seed-bytes <SEED_BYTES>|--publish|--no-publish|--keep-if-seeds-below <KEEP_IF_SEEDS_BELOW>> <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
      --seed-bytes <SEED_BYTES>                    Upload threshold including uploads while downloading (5G, unlimited)
      --publish                                    List this eligible seed on IceBridge
      --no-publish                                 Exclude this seed from automatic IceBridge listings
      --keep-if-seeds-below <KEEP_IF_SEEDS_BELOW>  Keep seeding past the ratio if fewer other seeds are known (0 disables)
      --down <RATE>                                Download limit (500K, 2M, unlimited)
      --up <RATE>                                  Upload limit (500K, 2M, unlimited)
      --seed-ratio <RATIO>                         Stop seeding at this share ratio (1.5, unlimited, or default for the setting)
      --seed-time <TIME>                           Stop after seeding this long (30m, 7d, unlimited, or default for the setting)
      --no-seed                                    Do not seed it: stop once complete (pieces are still uploaded while downloading)
      --seed                                       Seed it, even when the `seeding` setting is off
      --seed-defaults                              Forget its own seeding choices and follow the settings
```

### `fw files`

List a transfer's files with their progress and priority

```text
fw files <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw priority`

Set the priority of some files of a transfer (skip to not download them)

```text
fw priority <ID> <PRIORITY> <FILES>...
  <ID>        The transfer id, or a unique prefix of 4+ characters
  <PRIORITY>  skip, low, normal or high
  <FILES>...  File numbers (from `fw files`) or patterns
```

### `fw sequential`

Download a transfer's pieces in order (to play it while it downloads), or not

```text
fw sequential <ID> <MODE>
  <ID>    The transfer id, or a unique prefix of 4+ characters
  <MODE>  on or off
```

### `fw watch`

Print an event each time a transfer is added, gets its metadata, changes state or is removed (one JSON envelope per line with --json)

```text
fw watch [OPTIONS] [ID]
  [ID]  Only this transfer (an id, or a unique prefix of 4+ characters)
      --timeout <SECONDS>          Stop after this many seconds
      --until-complete             Stop once the transfer finishes or its state is error (needs an id)
      --until-stopped              Wait until paused, stopped, removed or failed
      --until-ratio <UNTIL_RATIO>  Observe a positive ratio target without changing the transfer
      --seeding-events             Include seeding lifecycle events
      --interval <SECONDS>         Seconds between looks at the engine [default: 1]
```

### `fw network`

Choose the networks a transfer uses: mixed, i2p (only) or clearnet (only)

```text
fw network <ID> <MODE>
  <ID>    The transfer id, or a unique prefix of 4+ characters
  <MODE>  mixed, i2p or clearnet
```

### `fw move`

Move a transfer's files to another folder; it keeps going from there

```text
fw move [OPTIONS] --dir <DIR> <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
  -d, --dir <DIR>          The folder to move into (created when missing) [alias: --save-dir]
      --timeout <SECONDS>  The most seconds to wait for the move (it goes on in the engine after that) [default: 3600]
```

### `fw rmtransfer` · `remove` · `rm`

Stop a transfer and take it off the list (keeps its files unless asked)

```text
fw rmtransfer [OPTIONS] <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
      --delete-files    Also delete the downloaded files
      --delete-torrent  Also delete the .torrent file it was added from or, for a magnet link or URL, the copy saved in Downloads/Torrents (only while that file is still this transfer's torrent)
```

### `fw search`

Search for torrents and videos

```text
fw search [OPTIONS] <QUERY>...
  <QUERY>...  What to search for
  -e, --engine <NAMES>     Use only these engines (comma separated): apibay, torrentscsv, knaben, nyaa, archive, bitsearch, therarbg, torrentdownload, yts, linuxtracker, youtube, icebridge. Without it, the `search.engines` setting decides (all of them by default), and `fw settings set search.web off` turns web search off
  -n, --limit <LIMIT>      The most results to show of each kind (torrents, then videos) [default: 20]
      --timeout <SECONDS>  Seconds to wait for each engine [default: 15]
```

### `fw get` · `fetch`

Download one file over HTTP(S), resuming an interrupted one (not BitTorrent)

```text
fw get [OPTIONS] <URL>
  <URL>  The http:// or https:// URL
  -d, --dir <DIR>          Save in this folder (default: the `save_dir` setting) [alias: --save-dir]
  -o, --name <NAME>        Save as this file name (default: the server's, or the URL's)
      --overwrite          Replace a file of that name
      --timeout <TIMEOUT>  Give up after this many seconds [default: 3600]
```

### `fw video`

Download the video (or audio) of a web page with Telluride

```text
fw video [OPTIONS] <URL>
  <URL>  The page URL
  -a, --audio      Save only the best audio (as it is, never transcoded)
  -i, --info       Only show what is on the page; download nothing
  -d, --dir <DIR>  Save into this folder instead of the `save_dir` setting [alias: --save-dir]
```

### `fw create-torrent`

Create a .torrent (and a magnet link) from a file or a folder

```text
fw create-torrent [OPTIONS] <PATH>
  <PATH>  The file or folder to share
  -o, --output <FILE>        Where to write the .torrent (default: ~/Downloads/Torrents/NAME.torrent)
  -t, --tracker <URL>        A tracker URL; repeat for more (added before FrostWire's default trackers)
      --no-default-trackers  Do not add FrostWire's default trackers
      --web-seed <URL>       A web seed URL (BEP 19); repeat for more
      --comment <COMMENT>    A comment
      --private              A private torrent (no DHT, PEX or LSD; no default trackers)
      --piece-size <BYTES>   Piece size in bytes (a power of two, 16384 or more); libtorrent chooses by default
      --v1-only              Only v1 (SHA-1) metadata, for old clients
      --v2-only              Only v2 (BEP 52) metadata
      --seed                 Start seeding it right away (needs the engine)
```

### `fw torrent-info`

Show what a .torrent file holds

```text
fw torrent-info <FILE>
  <FILE>  The .torrent file
```

### `fw magnet`

Read and build magnet links

```text
fw magnet <COMMAND>
```

### `fw magnet parse`

Show what a magnet link holds

```text
fw magnet parse <URI>
  <URI>  The magnet link
```

### `fw magnet make`

Build a magnet link from an info hash

```text
fw magnet make [OPTIONS] <HASH>
  <HASH>  The info hash (40 or 64 hex digits, or 32 base32 characters)
      --name <NAME>       The display name
  -t, --tracker <URL>     A tracker URL; repeat for more
      --default-trackers  Add FrostWire's default trackers
```

### `fw magnet of`

Print the magnet link of a transfer

```text
fw magnet of <ID>
  <ID>  The transfer id, or a unique prefix of 4+ characters
```

### `fw settings`

Read and change settings (save folder, speed limits, ports, ...)

```text
fw settings <COMMAND>
```

### `fw settings list` · `ls`

List every setting with its value

```text
fw settings list
```

### `fw settings get`

Show one setting

```text
fw settings get <KEY>
  <KEY>  The setting (see `fw settings list`)
```

### `fw settings set`

Change a setting (applied to the running engine at once)

```text
fw settings set <KEY> <VALUE>
  <KEY>    The setting (see `fw settings list`)
  <VALUE>  The new value
```

### `fw settings reset`

Put a setting (or every setting) back to its default

```text
fw settings reset [OPTIONS] [KEY]
  [KEY]  The setting
      --all  Reset every setting
```

### `fw settings path`

Print where the settings file is

```text
fw settings path
```

### `fw vpn`

Tell whether the traffic goes through a VPN

```text
fw vpn
```

### `fw i2p`

Use I2P, with fw's own router or another one (i2pd, Java I2P)

```text
fw i2p <COMMAND>
```

### `fw i2p status`

Show whether I2P is on and whether the router answers

```text
fw i2p status
```

### `fw i2p start`

Use I2P for BitTorrent, with fw's own router (experimental) or one you already run

```text
fw i2p start [OPTIONS]
      --builtin      Use fw's own router (the default until you choose another)
      --external     Use a router that already runs, at i2p.host and i2p.port
      --host <HOST>  The external router's SAM bridge host (saved as i2p.host; implies --external)
      --port <PORT>  The external router's SAM bridge port (saved as i2p.port; implies --external)
      --force        Turn I2P on even when the external router does not answer yet
```

### `fw i2p stop`

Stop using I2P

```text
fw i2p stop
```

### `fw library`

The files you have: list by media type, search, open and delete them

```text
fw library <COMMAND>
```

### `fw library list`

List the files in the save folder (or --dir)

```text
fw library list [OPTIONS]
  -t, --type <TYPE>      Only this media type: audio, video, images, documents, programs, torrents, other
  -s, --sort <SORT>      Order: name, size (biggest first) or date (newest first) [default: name] [possible values: name, size, date]
  -n, --limit <LIMIT>    Show at most this many files [default: 100]
      --offset <OFFSET>  Skip this many first [default: 0]
  -d, --dir <DIR>        The library folder (default: the `save_dir` setting)
```

### `fw library search`

Find files whose path has every word (local search)

```text
fw library search [OPTIONS] <WORDS>...
  <WORDS>...  The words
  -t, --type <TYPE>      Only this media type: audio, video, images, documents, programs, torrents, other
  -s, --sort <SORT>      Order: name, size (biggest first) or date (newest first) [default: name] [possible values: name, size, date]
  -n, --limit <LIMIT>    Show at most this many files [default: 100]
      --offset <OFFSET>  Skip this many first [default: 0]
  -d, --dir <DIR>        The library folder (default: the `save_dir` setting)
```

### `fw library open`

Open a song, video, picture, document or torrent with its usual program (`FW_OPENER` when set). Programs, web pages, archives and files of unknown types are refused

```text
fw library open <PATH>
  <PATH>  The file
```

### `fw library delete`

Delete files from the library (only regular files inside it)

```text
fw library delete [OPTIONS] <PATHS>...
  <PATHS>...  The files
  -d, --dir <DIR>  The library folder (default: the `save_dir` setting)
```

### `fw logs`

Show the engine's log (daemon.log): the last lines, matching ones, or as it grows

```text
fw logs [OPTIONS]
  -n, --lines <LINES>  How many lines [default: 50]
  -g, --grep <TEXT>    Only lines containing this text (any case)
  -f, --follow         Keep printing new lines as the engine writes them (Ctrl-C to stop)
      --clear          Empty the log
```

### `fw ipfilter`

Block address ranges: BitTorrent never talks to them

```text
fw ipfilter <COMMAND>
```

### `fw ipfilter list`

Show the blocked ranges

```text
fw ipfilter list [OPTIONS]
  -n, --limit <LIMIT>  Show at most this many ranges (0: only the count) [default: 100]
```

### `fw ipfilter add`

Block ranges: first-last, a CIDR block or one address

```text
fw ipfilter add [OPTIONS] <RANGES>...
  <RANGES>...  The ranges
  -m, --description <DESCRIPTION>  What they are [default: ""]
```

### `fw ipfilter import`

Read a block list (eMule .dat, P2P, CIDR; gzip too) from a file or an http(s) URL

```text
fw ipfilter import [OPTIONS] <SOURCE>
  <SOURCE>  The file or URL
      --replace  Replace the ranges kept now instead of adding to them
```

### `fw ipfilter clear`

Remove every blocked range

```text
fw ipfilter clear
```

### `fw ipfilter check`

Tell whether an address is blocked, and by which range

```text
fw ipfilter check <ADDRESS>
  <ADDRESS>  The address
```

### `fw icebridge`

IceBridge, FrostWire's peer-to-peer service mesh

```text
fw icebridge <COMMAND>
```

### `fw icebridge start`

Run the node, with these options (it already runs by default)

```text
fw icebridge start [OPTIONS]
      --local                  Bind only to loopback and skip public discovery
      --bootstrap <BOOTSTRAP>  Bootstrap a private loopback DHT instead of supplying IceBridge peers
      --port <PORT>            UDP listening port, random when zero [default: 0]
      --peer <PEER>            Explicit IceBridge peer (IPv4:port). Repeatable
```

### `fw icebridge stop`

Turn the node off, also after restarts, and clear its published index

```text
fw icebridge stop
```

### `fw icebridge status`

Show port, peer count and explicitly shared hashes

```text
fw icebridge status
```

### `fw icebridge share`

Publish a public torrent's name, size and hash to IceBridge search

```text
fw icebridge share <FILE>
  <FILE>  Local .torrent path, v1 or hybrid. Seed the files separately
```

### `fw icebridge unshare`

Withdraw a previously shared torrent

```text
fw icebridge unshare <HASH>
  <HASH>  Full v1 info hash
```

### `fw icebridge identity`

Show (or create) this machine's IceBridge identity

```text
fw icebridge identity [OPTIONS]
      --create       Mine and save a new identity when there is none
      --file <FILE>  Read this identity file instead of the one in the FrostWire home
```

### `fw skill`

Print the offline Markdown guide for agents, including commands and options

```text
fw skill
```

### `fw update` · `upgrade`

Check GitHub and install a newer stable fw release if available

```text
fw update [OPTIONS]
      --check  Only compare versions. Skip download and installation
```

### `fw schema`

Print the JSON Schema of a command's --json output

```text
fw schema [COMMAND]
  [COMMAND]  The command (`transfers`, `settings.get`, ...); every command when absent
```

### `fw licenses`

Print the licenses of the software inside fw

```text
fw licenses
```

### `fw version`

Print fw, libtorrent, Rust wrapper, DHT, IceBridge and I2P versions

```text
fw version
```
