# fw: FrostWire for the command line and for AI agents

`fw` searches for torrents, downloads them, creates them, saves the video or audio of a web
page, tells you whether you are behind a VPN and downloads over I2P with its own router, from a
terminal or a script.
It is the crate `frostwire`, a standalone Cargo workspace in the FrostWire monorepo (outside the
Gradle build), built on the same Rust engines as FrostWire:

| Engine | Crate | Used for |
|---|---|---|
| libtorrent 2.1 | [frostwire-rlibtorrent](https://crates.io/crates/frostwire-rlibtorrent) | BitTorrent: downloads, seeding, torrent creation, I2P |
| Telluride | [telluride-rs](https://crates.io/crates/telluride-rs) | video and audio downloads |
| I2P | [frostwire-i2p](https://crates.io/crates/frostwire-i2p) | fw's own I2P router (experimental: nobody has reviewed it for anonymity yet) |
| IceBridge | [icebridge-rs](https://crates.io/crates/icebridge-rs) | identity, DHT discovery, signed search and forwarding |

License: MIT, see [LICENSE](LICENSE) (the FrostWire apps in this repository are GPL-3.0). `fw licenses` prints the licenses of the software inside fw. Minimum Rust: 1.100 (the latest stable).

## Install

[Download FrostWire CLI](https://www.frostwire.com/downloads#fw) for your platform.
On macOS and Linux, extract the ZIP and run `./fw --help`. On Windows, run
`fw.exe --help` from Command Prompt. See [binary releases](docs/RELEASE.md)
for checksums and the release checklist.

Building needs a C++ toolchain, CMake, Boost headers and OpenSSL (for libtorrent):

```sh
# macOS
brew install cmake boost openssl@3
# Debian / Ubuntu
sudo apt-get install cmake libboost-dev libssl-dev

cd cli && make install        # or: cargo install --path . --locked
```

After publication, install the `fw` executable from crates.io with `cargo install frostwire --locked`.
The same native build dependencies apply. See the [API reference](https://docs.frostwire.com/frostwire-cli/latest/frostwire/index.html).

Installing an update is always your choice. Published builds check GitHub once a day. When a newer version is known, every interactive command, including `fw help`, ends with a highlighted notice and a copyable `fw upgrade` command (or `cargo install frostwire --locked` for Cargo installs). JSON and redirected commands omit this footer. `fw --json status` includes the update in its structured result. `fw settings set update_check off` turns that off, and with VPN-Drop protection it waits for the VPN. Run `fw update --check` to compare versions on GitHub. Run `fw update` or `fw upgrade` to download a newer stable build, verify its size and SHA-256 digest, and replace the executable. Restart a running engine separately with `fw stop` and `fw start` when convenient.

## First run

Run `fw` in a terminal to choose how you share, or start with `fw start` and answer
the same two questions before the engine starts. Choose whether to seed after completion,
then whether IceBridge peers may browse your public seeds. Review both choices before saving.
Press Enter to stop at completion and leave automatic listing off, or `q` to cancel.
Existing homes keep their settings.

Scripts, redirected commands and `--json` never prompt. A fresh unattended start or initial
settings write uses a ratio of 1.0 or 24 hours, whichever comes first, with automatic listings
off. These are also the CLI reset defaults. IceBridge discovery is independent.
Use `fw settings list` to check the choices. To stop at completion on all new downloads,
run `fw settings set seeding off`. BitTorrent still uploads pieces during download.

## A session

```text
$ fw start
started: the FrostWire engine is running (pid 78433). Try `fw search <words>` or `fw download <magnet>`.
Support development: https://www.frostwire.com/give

$ fw search --limit 3 big buck bunny
  #   SEEDS        SIZE  NAME                                     ENGINE       INFO HASH
  1     474   263.6 MiB  Big Buck Bunny                           torrentscsv  dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c
  2       1   209.4 MiB  Big Buck Bunny (2008) 720p Bluray nHD …  apibay       a9df29de659e590a8ad3cb084407be38ec2ce4f2
  3       1   885.7 MiB  Big.Buck.Bunny.1080p.Surround            apibay       9ee38ecc0105ed61b0ef93a875325afe784b6fb5

  #          VIEWS    LENGTH  NAME                                                ENGINE       URL
  1       37665552    10m35s  Animated Short Film "Big Buck Bunny", 4K, Full Le…  youtube      https://www.youtube.com/watch?v=f7NwyBnIRTE
download a torrent with `fw download <info hash>` (or its magnet in --json output)
download a video with `fw video <url>` (--audio for the sound only)

$ fw download dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c --wait
$ fw transfers
ID        NAME              STATE          DONE        SIZE         DOWN           UP  PEERS     ETA
dd8255ec  Big Buck Bunny    seeding      100.0%   263.6 MiB            -            -      3       -

$ fw pause dd82 && fw resume dd82     # any unique prefix of 4+ characters
$ fw pause-all && fw resume-all
$ fw limit dd82 --down 2M --up 200K   # this transfer's own limits (kept across restarts)
$ fw limit dd82 --seed-ratio 2 --seed-time 7d   # stop seeding at whichever comes first
$ fw download <magnet> --no-seed      # stop as soon as it is complete
$ fw recheck dd82 && fw announce dd82 # check its files again; ask trackers for peers now
$ fw download dd8255ec --dir ~/Movies   # or --save-dir: this transfer only (default: save_dir)
$ fw i2p start                        # fw's own I2P router (--external: one you already run)
$ fw i2p status                       # ready once it has tunnels, usually within a minute
$ fw download <magnet> --network i2p  # I2P peers only; also clearnet or mixed (default)
$ fw network dd82 clearnet            # change it later; I2P only waits while I2P is off
$ fw get https://example.com/files/ubuntu.iso     # a plain HTTP(S) file; run it again to resume
$ fw peers dd82 && fw trackers dd82 --add udp://tracker.example:1337/announce
$ fw library list --type video --sort size   # your files by type; also search, open, delete
$ fw library search big buck bunny
$ fw logs -n 100 --grep vpn          # the engine's log (also --follow, --clear)
$ fw ipfilter import ~/Downloads/level1.dat  # block lists: eMule .dat, P2P, CIDR, gzip
$ fw ipfilter add 10.0.0.0/8 && fw ipfilter check 10.1.2.3
$ fw move dd82 --dir /Volumes/big/movies   # move its files; it keeps going from there
$ fw rmtransfer dd82 --delete-files --delete-torrent  # stop it and leave nothing behind
$ fw download ./show.torrent --only '*.mkv' --sequential
$ fw files dd82                       # each file's number, priority and progress
$ fw priority dd82 skip 'Sample/*' 3  # skip, low, normal or high, by number or pattern
$ fw --json watch                     # one JSON line per transfer event, for agents
$ fw create-torrent ~/Music/album --seed
$ fw video --audio https://example.com/some-video-page
$ fw vpn
$ fw settings set download_limit 2M
$ fw settings set seed_ratio_limit 2  # also seed_time_limit 12h, seeding off
$ fw settings set search.engines apibay,nyaa  # web engines fw search asks (all by default)
$ fw settings set search.web off      # no web search engines (IceBridge search is separate)
$ fw stop
```

## Search order

`fw search` puts torrents whose names contain every query word first. For example,
`linux mint` matches `LinuxMint-22`. Within each group, more seeds come first.
Newer torrents win ties, with unknown dates last. Videos keep their engine's order.

For each info hash, fw keeps the copy with the most seeds. TorrentDownload can
report an old count, so fw treats it as unknown when the publication date is
missing or more than 90 days old.

## VPN-Drop protection

`fw settings set vpn_required on` holds BitTorrent back while no VPN is connected, and pauses it
when the VPN drops. It also covers the fetching of a .torrent link by `fw download`, fw's own I2P
router, a public IceBridge node, error reports and the daily update check. It does **not** cover
`fw search`, `fw video`, `fw get`, `fw ipfilter import` and `fw update`: they connect without a VPN
too.

## Seeding limits

A finished download stops at the first applicable limit. A transfer with no limits seeds until paused or removed.

| Setting | Per transfer (`fw download`, `fw limit`) | Stops the transfer |
|---|---|---|
| `seed_ratio_limit` | `--seed-ratio R` | once it uploaded R times the size of the wanted files |
| `seed_time_limit` | `--seed-time 30m`, `12h`, `7d` | after it seeded that long |
| `seed_bytes_limit` | `--seed-bytes 5G` | once its cumulative upload reaches the threshold |
| `seeding off` | `--no-seed` | as soon as it is complete |

- A transfer's own value replaces the global one, also with `unlimited`; `fw limit <id>
  --seed-ratio default` or `--seed-defaults` goes back to the settings. `--seed` seeds one
  transfer while `seeding` is off.
- Pieces are still uploaded to peers while a download runs, as BitTorrent does; that upload
  counts towards the ratio. Seeding time counts only while it seeds, not while paused or while
  the engine is off.
- A stopped transfer is `paused` with a `stop_reason`. Limits survive restarts.
  `fw resume <id>` respects the current policy. Raise a target with
  `fw resume <id> --seed-ratio 2` or explicitly clear limits with
  `fw resume <id> --unlimited`. `fw resume-all` leaves policy stops alone. Raising the limit that stopped it with `fw limit`, or
  choosing more of its files, starts it again. Changing a setting does not.
- The global limits never stop what you publish with `fw create-torrent --seed`; a limit you set
  on that transfer does.

### Track contributions and bound traffic

```sh
fw seeds --active                 # also --stopped or --unlimited
fw stats                          # cumulative totals, including removed transfers
fw settings set upload_budget_daily 10G
fw settings set upload_budget_monthly 200G
fw budget
fw watch c12f --until-stopped --timeout 600
fw watch c12f --until-ratio 1.5 --timeout 600
```

Watching a ratio only observes it. Use `fw limit` to make the engine stop there.
Byte thresholds count BitTorrent uploads during the download too. A transfer's threshold
stops seeding once the download finishes. A daily or monthly budget pauses the entire
BitTorrent session, including downloads and intentional seeds, until both UTC windows
have room again. VPN protection still applies. Checks are periodic, so traffic can
exceed a threshold between samples. These are payload counters, not ISP billing totals.
The local `accounting.json` stores counters and active transfer hashes. Removing a
transfer preserves its contribution. A crash can lose changes since the last checkpoint.

### Preserve a scarce file

```sh
fw preserve ./model.torrent --min-seeds 5 --max-upload 100G --duration 30d
```

Use a new transfer. Add `--sha256 HASH` to verify a single file against a trusted publisher
digest before enabling seeding. A mismatch leaves it stopped. A timeout leaves the download
configured to stop at completion. Automatic listing requires `--publish` for this command.
The duration starts after download and optional verification and includes pauses and downtime.
When a tracker reports enough other seeds, fw pauses and periodically checks again. Counts
are estimates and can be stale. With no estimate, preservation continues within its limits.

For a regular download, `--keep-if-seeds-below 3` extends the ratio target only when
a tracker indicates a shortage. Set a time or byte limit to bound that extension.
With unknown availability, ordinary ratio limits still apply.

## For scripts and AI agents

Run `fw skill` to read the [agent guide](FROSTWIRE_CLI_SKILL.md) embedded in your executable. It works offline without a running engine. Save it with `fw skill > SKILL.md` or read `data.markdown` and `data.version` from `fw --json skill`.

When commands or defaults change, review the workflows above the generated marker and run `make skill`. The executable derives its command reference from the parser. Tests compare its output with the website source and parse the examples without executing them.

Every command takes `--json` (or `FW_JSON=1`) and then prints exactly one JSON document on
stdout and nothing on stderr (exceptions are listed in docs/JSON.md):

```sh
$ fw --json status
{"schema_version":1,"ok":true,"command":"status","data":{"running":false,"home":"...","engine":null}}

$ fw --json pause zz
{"schema_version":1,"ok":false,"command":"pause","error":{"code":"invalid_input","message":"`zz` is too short to be a transfer id","hint":"use at least 4 characters of the id shown by `fw transfers`"}}
$ echo $?
5
```

- The envelope, error codes and exit statuses are documented in [docs/JSON.md](docs/JSON.md).
- `fw schema [command]` prints the JSON Schema of each command's output. The schemas are also
  committed under [`schemas/`](schemas/), and a test fails when the code no longer matches them.
- `fw <command> --help` gives examples for every command.
- Colors appear only on a terminal. `NO_COLOR` and `--color never` turn them off.

## Find a torrent through peers

IceBridge, FrostWire's peer-to-peer search, is on by default: `fw start` runs a node, after
saying so once. To turn it off, for good:

```sh
fw icebridge stop                       # works without the engine; also: settings set icebridge.enabled off
```

and to turn it on again, `fw icebridge start`. Someone who turned it off in an earlier fw stays
off.

```sh
fw start
fw --json icebridge status
```

The node announces your IP address and UDP port, forwards other peers' searches, and your
`fw search` goes to the peers too; they can see queries and shared names. If automatic listings are enabled, peers can also find
and browse the public torrents you seed: name, size, file count and hash. Private, paused and
I2P only transfers are never listed. `fw start` says so once, before anything is listed. To disable inherited automatic listings:

```sh
fw settings set icebridge.share_seeding off
fw limit c12f --no-publish
fw limit b34d --publish
```

A transfer's own choice overrides this setting. A manual listing from `fw icebridge share`
is independent. Use `fw icebridge unshare` to withdraw it. Other peers may have cached it.

IceBridge uses its own sockets, separate from BitTorrent's,
so I2P does not cover it:

- with VPN-Drop protection on (`vpn_required`) a public node waits for the VPN and stops when it
  drops;
- if new transfers are I2P only (`i2p.default_network i2p`) it does not start by default;
- `fw icebridge start --local` keeps a node on loopback.

A build from a source checkout starts no public node by itself. `fw icebridge status` says why
a node is not running (`waiting`). The first start makes an identity, which takes a few
seconds; allow time to find peers through the Mainline DHT.

Run `fw icebridge status` to follow discovery. The DHT port and routing nodes belong
to IceBridge, separate from the torrent engine shown by `fw status`. A bootstrap
with no routing nodes warrants checking DNS and outbound UDP. Candidates are
addresses queued for a handshake. If packets go out but none come back, addresses
may be stale or unreachable. Wait for peers before searching. A local node without
a bootstrap address needs an explicit peer.

With `icebridge.share_seeding` on, creating and seeding a public torrent is enough to list it.
With it off, list a torrent by hand. Set the output path so it matches the share command.

```sh
fw create-torrent ./stems --output ./stems.torrent --seed
fw icebridge share ./stems.torrent
```

Only the name, size, file count and v1 info hash are indexed. Private and v2-only torrents
are rejected. No folder is scanned. Sharing a listing does not start a seed.

On another machine with a running node, search the mesh alone.

```sh
fw --json search --engine icebridge stems
```

Inspect `data.results`, check the hash against the publisher's expected hash, then pass
the chosen magnet to `fw download "$MAGNET" --wait`. IceBridge handles discovery.
BitTorrent still needs reachable peers with the content. Signatures authenticate answers,
not ownership or safety of the files.

### When the DHT finds nobody

If `fw icebridge status` says that DNS returned a placeholder address, a proxy or tunnel on this computer answers name lookups with made-up addresses (`198.18.x.x` or `198.19.x.x`), and fw can't reach its first contacts. Exclude `router.bittorrent.com` and `dht.libtorrent.org` from fake IP answers in that program, or use another system resolver. The [agent guide](FROSTWIRE_CLI_SKILL.md#when-the-dht-finds-nobody) shows how to check the resolver and describes a temporary workaround. Read its warning first: the workaround can go around your proxy and show your own IP address to others.

If it finds nobody and there is no such message, the cause is another one, such as blocked UDP.

### Use an IceBridge result for an I2P-only transfer

IceBridge search is public. The result magnet carries only the info hash. An I2P-only
transfer cannot use the clearnet DHT to find peers. Without an I2P tracker of its own it is
announced to `opentracker.dg2.i2p`, an open I2P tracker, unless it is private; `fw trackers`
shows it. That finds peers only if the seed announces there too, so ask the publisher for
the I2P tracker used by the seed, or get the original local torrent file with that tracker.
Set `HASH` to the verified result's `info_hash` and `TRACKER` to the publisher's I2P
announce URL.

```sh
fw i2p start
fw i2p status
# Once the router is ready
MAGNET=$(fw magnet make "$HASH" --tracker "$TRACKER")
fw download "$MAGNET" --network i2p
```

An I2P-only download refuses HTTP(S) torrent URLs because the HTTP client connects
outside I2P. If an existing transfer uses another network, change it explicitly with
`fw network <id> i2p`. Changing modes cannot undo prior public activity.

By default a running node adds IceBridge to the configured web engines; while it has no
peers yet, a search looks as without it. Use
`fw settings set search.web off` to keep default searches on the mesh. An explicit
`--engine` overrides defaults. The IceBridge search window is up to three seconds.
`fw icebridge unshare <full-v1-hash>` withdraws one listing. It cannot recall existing
copies. `fw stop` stops the daemon and `fw start` restores the node and listings.
`fw icebridge stop` disables the node and clears its index without stopping BitTorrent.

## How it works

`fw start` launches a background engine that owns the libtorrent session. Other commands reach it
over 127.0.0.1 using a secret token kept in a private file, so transfers keep running between
commands and survive a restart. Web search, video, torrent creation, magnet links, VPN detection and
settings run in the `fw` process itself. Details are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

| Path (in the home) | What |
|---|---|
| `settings.json` | settings (`fw settings path`) |
| `daemon.json` | the engine's pid, port and token (0600), present while it runs |
| `engine.lock` | locked by the engine while it runs, so that there is only one |
| `daemon.log` | the engine's log |
| `reports/` | crash and freeze reports not sent yet |
| `transfers/<id>.json`, `<id>.torrent` | transfers, restored at `fw start` |
| `icebridge.json` | options of a node started by hand, and explicit public listings |
| `icebridge.told`, `icebridge.recorded` | that you were told about the node; that the choice is in the settings |
| `identity.dat` | the IceBridge identity, same format as FrostWire desktop |

The home is `--home`, else `$FW_HOME`, else `$XDG_CONFIG_HOME/frostwire` (default
`~/.config/frostwire`) on Unix or `%APPDATA%\frostwire` on Windows.
Downloads go to `~/Downloads/FrostWire`. The default folder for `.torrent` files created
with `fw create-torrent` or saved with `fw get` is `~/Downloads/Torrents`.
When you add a torrent URL or magnet, the engine also saves a copy there as
`<info-hash>.torrent` once metadata is available. Removing the transfer leaves this copy intact,
unless you ask with `fw rmtransfer --delete-torrent`.
Use `--dir` for a download or `--output` for a new torrent to choose another location.

## Crash reports

Published builds of `fw` send anonymous crash and freeze reports to FrostWire's developers, so
that bugs get fixed soon. `fw start` tells you the first time, and nothing is sent before that.
To turn them off, and delete the ones not sent yet:

```sh
fw settings set reports off
```

`DO_NOT_TRACK=1` works too; set it before `fw start`, since a running engine does not see it. With
`fw start --foreground` the notice goes to stderr, which is the log of a service. A report has the
versions of fw and its I2P router, the system, the processor type and its number of cores, how long
fw had run, whether it was the engine or a command, and what failed: the line of fw's source code
and the functions that led there, or the name of the engine work that got stuck. It never has the error's text, file names, searches, downloads, peers or settings. While
the engine runs it also says so once a minute, with its version and a random number made anew at
every start, which is how we know what share of runs are free of crashes. The server keeps no IP
address. With VPN-Drop protection on, reports wait for the VPN. Builds from a source checkout send
nothing. The code is in [src/reports.rs](src/reports.rs).

## Status

Pause, stop and completion save fast-resume data so restarts can skip a full file recheck.
Remaining work is listed in [docs/ROADMAP.md](docs/ROADMAP.md):
more search engines and remote engine control.

## Development

```sh
make help        # every target
make gates       # what CI runs: fmt-check check clippy test doc
make coverage    # fails under the floor
make fuzz-replay # replays the fuzz corpora (nightly + cargo-fuzz)
```

[docs/ENGINEERING.md](docs/ENGINEERING.md) covers the gates, [AGENTS.md](AGENTS.md) the house
rules, and [skills/](skills/) the engineering and release skills.
