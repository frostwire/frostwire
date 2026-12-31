# fw's JSON interface

This document is the contract for scripts and AI agents. Pass `--json` (or set `FW_JSON=1`) and
every command prints **exactly one JSON document** on stdout, followed by a newline, and nothing
on stderr. The exceptions: `--help` and `--version` always print text,
`fw start --foreground` logs the engine to stderr, and `fw watch` prints a stream: one
`watch.event` envelope per line as events happen, then one `watch` envelope (why it stopped).
Read it line by line; every line is a complete envelope. `--json` is a flag and takes no value.
`FW_JSON` accepts `1`, `true`, `yes`, `y` and `on`. A crash (a bug) is reported as `internal`.
Without `--json`, the output is meant for people and may change at any time.

Control characters become spaces in search result names, transfer and parsed magnet names and
video details. Magnet links, tracker and web seed addresses and file paths keep their original
values, escaped as JSON requires.

## Component versions

`fw --json version` returns `fw`, `os`, `arch` and the native `libtorrent` version.
The same data object reports the Rust wrapper (`frostwire_rlibtorrent`), IceBridge
(`icebridge_rs`), its DHT driver (`frostwire_dht`) and the built-in router
(`frostwire_i2p`). These are the executable's build versions, even when the
engine is stopped or a feature is disabled. Older builds omit these four fields.
`build` is the version as one growing number (0.1.3 is 1003), and `release_build` says whether
this is a published build, the only kind that sends crash reports. Both are new in 0.1.3.

## Crash reports

The first `fw --json start` that begins reporting carries `data.notice`, a sentence for the person:
what fw reports and how to turn it off (`fw settings set reports off`). Show it to them. Later
starts omit it.

## Offline agent guide

`fw --json skill` returns the executable version in `data.version` and the complete
UTF-8 Markdown guide in `data.markdown`, including the final newline. Use
`fw schema skill` for its schema. Plain `fw skill` prints just the Markdown.

## Licenses

`fw --json licenses` returns the names, licenses and license texts of the software inside fw in
`data.text`, about 300 KB of plain text for people to read.

## The envelope

Success:

```json
{"schema_version": 1, "ok": true, "command": "transfers", "data": {"transfers": []}}
```

Failure:

```json
{"schema_version": 1, "ok": false, "command": "pause",
 "error": {"code": "not_found", "message": "no transfer has the id `abcd`",
           "hint": "list the transfers and their ids with `fw transfers`"}}
```

- `schema_version` changes only on an incompatible change: a removed or renamed field, or a
  changed type or meaning. New fields can be added at any time without a bump, so ignore fields
  you do not know.
- The key order is fixed (`schema_version`, `ok`, `command`, then `data` or `error`).
- `command` is the command's dotted name: `status`, `download`, `settings.get`, `i2p.start`,
  `magnet.parse`, `video.info`, and so on. A command line that does not parse reports `fw`.
- `error.code` is stable and meant for programs to read. `error.message` and `error.hint` are for
  people, and their wording can change.
- `hint`, when present, is the next thing to try.

## Error codes and exit statuses

| Exit | `code` | Meaning |
|---:|---|---|
| 0 | | success (`ok: true`) |
| 1 | `internal` | a bug or an unexpected condition |
| 2 | `usage` | the command line could not be parsed |
| 3 | `daemon_not_running` | the command needs the engine: run `fw start` |
| 4 | `not_found` | a missing transfer, file, settings key or schema, or a page without video or audio |
| 5 | `invalid_input` | an argument or value is not valid (a bad magnet, size or port, or an id that is too short) |
| 6 | `network` | a network request failed (search, a .torrent URL, a video page) |
| 7 | `io` | reading or writing a file failed |
| 8 | `conflict` | the request conflicts with the current state: an ambiguous id prefix, another engine on this home, a wrong token |
| 9 | `timeout` | `--wait` or engine start/stop took longer than allowed (the download keeps going) |
| 10 | `vpn_required` | VPN-Drop protection is on and there is no VPN (`download`, `resume`, `resume-all`, `create-torrent --seed`, `icebridge start`) |
| 11 | `i2p_unavailable` | no SAM bridge answers at the external router's address (`fw i2p start --external` without `--force`), or I2P is off and the transfer is I2P only (`download`, `resume`) |
| 12 | `engine` | libtorrent refused the request |
| 13 | `unsupported` | reserved: understood but not supported yet (no command returns it today) |

VPN-Drop protection covers BitTorrent (also fetching the .torrent of a link given to `download`),
fw's own I2P router, a public IceBridge node, error reports and the daily update check. `search`,
`video`, `get`, `ipfilter import` and `update` connect without a VPN.

`fw status` is not an error when the engine is stopped: it returns `ok: true` with
`"running": false` and exit status 0. `fw stop` likewise reports `"was_running": false`.

## Schemas

`fw schema` prints every schema, and `fw schema <command>` prints one, for example
`fw schema settings.get`. They are JSON Schema documents generated from the Rust types that
produce the output, so they cannot drift from it. They are also committed under
[`../schemas/`](../schemas/). The test `tests/schemas.rs` fails when the generated schemas differ
from the committed ones, so any change to the interface shows up as a diff in review. After an
intended change, run `make schemas`.

## Transfers

The object behind `transfers`, `show`, `pause`, `resume` and `download.transfer`:

| Field | Type | Notes |
|---|---|---|
| `id` | string | the v1 info hash in hex (the v2 hash for v2-only torrents). Any unique prefix of 4+ characters is accepted |
| `name` | string | until the metadata arrives, the magnet's name, or the `id` if it has none |
| `state` | string | `checking`, `metadata`, `downloading`, `finished`, `seeding`, `paused`, `queued`, `error`, `unknown` |
| `progress` | number | 0.0 to 1.0 |
| `total_bytes`, `done_bytes` | integer | `total_bytes` is 0 until the metadata arrives |
| `download_rate`, `upload_rate` | integer | bytes per second |
| `peers`, `seeds` | integer | connected now |
| `eta_seconds` | integer or null | |
| `save_path` | string | the folder the content goes into |
| `magnet` | string | |
| `error` | string | present only when there is one |
| `network` | string | `mixed`, `i2p` or `clearnet` |
| `download_limit`, `upload_limit` | integer | the transfer's own rate limits, 0 for none |
| `stop_reason` | string | present when a policy paused it, one of `ratio`, `time`, `no_seed`, `bytes`, `swarm` or `deadline`. Without it a `paused` transfer was paused by a person or for I2P |
| `sharing` | object | upload, seeding time and the limits that apply, below |

`sharing` holds `uploaded_bytes` (ever, also while downloading), `ratio` (`uploaded_bytes` over
`total_bytes`, `null` while that is 0), `seeding_seconds`, `ratio_limit` and
`time_limit_seconds` (`null` for none), `no_seed`, and `published` (made with
`create-torrent --seed`, which global limits leave alone). The limits are the ones that apply to
this transfer after its overrides. The nullable `byte_limit` counts all uploaded payload bytes.
`min_seeds` is the desired count of other seeds. `deadline` is Unix time in seconds.
`publish` is the automatic listing override (null inherits the setting). `automatic_listing` is the resolved preference for eligible seeds. Check
`icebridge.status` for actual listings. `custom_limits` indicates transfer overrides and
`budget_blocked` a session held for its upload budget. `seeds` returns the same structure as `transfers`.
`preserve` returns a `download`-shaped report. An ordinary resume past a limit returns
`conflict` unless the limits are changed.

`budget` and `stats` include lifetime upload, download, ratio and seeding time, UTC daily
and monthly usage and allowances in bytes, and `blocked` for a session held by its budget.
Allowances of zero are unlimited. Counters are sampled and may overshoot.

A transfer is complete when its state is `finished` or `seeding`, or when it has a `stop_reason`
and `progress` is 1. `download --wait` succeeds in all three cases, and so does
`watch --until-complete`; both first give the engine up to 15 seconds to write its cache to disk.
When the state becomes `error`, `download --wait` ends with the error `engine`, and
`watch --until-complete` prints the event, whose `transfer.error` says why, and ends with `ok: true`
and the `reason` `error`. The other reasons are `complete`, `removed` and `timeout`, all with exit
status 0: check `data.reason`. Without `--until-complete`, `watch` goes on after an error.

A transfer whose files can't be written, for example because the disk is full, is an `error` too.
`resume`, `resume-all` and a restart of the engine try again at once. For a full or read-only disk
the engine also does by itself about every ten minutes: the state is then `downloading` until
writing fails again. A `watch` event
of a stop is a `state` event to `paused` whose `transfer.stop_reason` says why.

The settings `seed_ratio_limit` (a number, 0 for none), `seed_time_limit` (seconds, 0 for none)
and `seeding` (boolean) give the defaults.

With `--seeding-events`, `--until-stopped` or `--until-ratio`, watch emits additional
seeding transitions and includes the last transfer snapshot for a single ID. A stop can
return any policy reason above, `paused`, `error`, `removed` or `timeout`. A requested
observational ratio returns `ratio_target`. It does not modify the transfer.

## Agent recipes

```sh
# Is the engine up? (exit 0 either way)
fw --json status | jq .data.running

# Search, then download the best result and wait for it
hash=$(fw --json search --limit 1 "debian netinst" | jq -r '.data.results[0].info_hash')
fw --json download "$hash" --wait --timeout 3600

# Ask for structured help on any failure
fw --json download nonsense || echo "failed with $?"
```

## IceBridge discovery

The node is on by default (`icebridge.enabled`). `icebridge.*` reports add `enabled` (false once
turned off) and, while `running` is false, `waiting`: `off`, `notice` (the next `fw start` tells
the person, then it starts), `i2p_only`, `vpn`, `source_build`, `starting`, `failed`, or `null`
when the report was made without an engine. The first `start` that lets the default node run
has the notice in `data.notice`, one line per notice when there are two; show it to the person.

In `icebridge.status`, `data.peers` counts registered IceBridge peers. The optional
`data.dht` snapshot is null when discovery is disabled. Its UDP `port` differs from the
IceBridge service port. `phase` describes the current operation. `routing_nodes` counts
known DHT endpoints at the last snapshot and is null until available. `rounds` counts
completed discovery passes. `candidates` counts addresses queued since startup,
deduplicated within a pass. `last_error` reports a failure in the current or most
recent pass. A completed announce does not guarantee a reachable peer.

`data.packets_in`, `data.packets_out` and `data.hello_rejected` count IceBridge
traffic since the node started, excluding DHT packets. Older engines omit these fields.

## Updates

Once a day, a published `fw` asks GitHub whether a newer version exists: the running engine
does, and so do `search`, `download`, `video` and `get`. Builds from source never ask. With
VPN-Drop protection on it waits for the VPN. `fw settings set update_check off` stops it.

When the check found a newer version, `fw --json status` has `data.update` with the running
version (`current`), the newest one (`latest`), the `command` that installs it and the `url` of
its release notes. Otherwise the field is absent. Nothing is ever installed without a command.

Both `fw --json update` and `fw --json upgrade` return command `update`.
The data includes the invoking `current` version, `latest` stable CLI version
(null if none was found), `update_available` at invocation and `installed`.
Use `--check` to fetch only release metadata, whether the daily check is on or off.
