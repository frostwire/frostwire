# IceBridge Operator Guide

> This is the description of IceBridge as it works today. `DESIGN_RELAY_REGISTRY.md` keeps the original design and its
> history.

## What IceBridge is

**IceBridge is an independent relay network** — not a FrostWire-only feature flag.

| IceBridge (network layer) | FrostWire Distributed Search (app layer) |
|---------------------------|------------------------------------------|
| Node identity, mesh rUDP, NAT/hole-punch, roles | Signed search request/response schemas |
| Control API (`/send`, `/poll`, …) | LocalIndex, karma, Search UI engines |
| DHT announce so **pure forwarders are discoverable** | Happens to *use* IceBridge as transport |
| Protocol-agnostic opaque payloads (IBP1 `protocolId`) | One of possibly many app protocols (SEARCH=1) |
| Multi-hop RELAY mesh (hop TTL between FORWARDER nodes) | Dual-envelope signed search requests (app layer) |

FrostWire desktop/Android are **clients and optional co-located nodes** of that network. A cloud `FORWARDER` must be fully useful **without** any FrostWire GUI process.

**DHT announce (MUST):** standalone `./gradlew icebridge` with `ICEBRIDGE_DHT=true` (default for FORWARDER/BOTH via env) embeds a minimal jlibtorrent session and runs `DhtAdvertiser` so pure cloud forwarders appear on `frostwire-relays-v1` (+ optional bootstrap topic). In-process desktop/Android IceBridge leaves DHT to BTEngine (`dhtEnabled` defaults false on builders).

### Hybrid planes

| Plane | Port (standalone defaults) | Purpose |
|-------|-----------------|---------|
| Identity / bootstrap | none: the rUDP handshake below proves the Ed25519 key; the signed `IdentityRecord` (BEP 46) says role/capabilities | No TCP identity port any more |
| Mesh data | UDP **6889** (`ICEBRIDGE_RUDP_PORT`) | Authenticated rUDP + fragmentation |
| Control API | TCP **8081** bound to **127.0.0.1 only** | `/health`, `/register`, `/route`, `/send`, `/poll`, `/metrics` (SSH tunnel for remote ops) |

Desktop runs a **child** IceBridge process, on a free UDP and a free control port that change with each start unless you set
the UDP port in the options (or attaches to a **remote** standalone). Peer discovery asks the daemon to probe candidates over rUDP (`POST /probe`).

### Content-aware search routing (app layer, `protocolId=8` `INDEX_DIGEST`)

Blind fan-out to `M` random peers does not scale: with a large directory a single holder is
reached only by luck. Instead:

- Each node with a non-empty `LocalIndex` announces a bounded keyword **Bloom filter**
  (`IndexDigest`, `protocolId=8`) to its directory peers via `PeerRegistrySync`. No false
  negatives for indexed tokens, so a real holder is never missed; a false positive only costs one
  extra peer queried.
- Forwarders (`IncomingSearchRequestHandler.forwardRequest`) and requesters
  (`DistributedSearchPerformer.selectPeers`) select **digest matches first**, then fill the
  remaining budget with live peers for exploration. This keeps fan-out bounded while reliably
  reaching holders.
- Tokens are Unicode-normalized (diacritics stripped, lower-cased), so `Inglés` matches `ingles`.

### How a node finds other nodes (discovery)

`PeerDiscovery` runs a pass every 30s. Candidates come from three sources, all of which must pass the
rUDP identity-discovery handshake (`POST /probe`, a HELLO that names our key but not the one we expect, and makes the endpoint prove that it holds its Ed25519 key) before a peer is registered. A candidate is an `ip:udpPort`; the DHT announces the **rUDP** port:

| Source | Candidates | Notes |
|--------|------------|-------|
| Host cache + built-in seeds (`HostCachePeerDiscoverySource`) | every cached server, plus `RelayConstants.seedHosts()` (`virginia1.frostwire.com:6889`; override with `-Dfrostwire.icebridge.seeds=host:port,...`, empty disables) | **preferred**; retried within seconds |
| LAN multicast beacon (`LanPeerBeacon`, UDP 6890, group 239.255.70.88; on Android `AndroidLanBeacon` holds a wifi `MulticastLock` and only runs with the embedded node) | private IPv4 senders and their rUDP port | **preferred**; needed because the DHT only knows our public address and routers refuse to connect a machine to its own public address |
| DHT (`DhtPeerDiscoverySource`) | `frostwire-bootstrap-v1` (preferred), then `frostwire-relays-v1`, then `frostwire-peers-v1` | the relay/peer topics hold every desktop and phone, mostly unreachable |

A pass probes preferred candidates first, the rest shuffled, up to 64, **in parallel** (16 at a time, 3s
connect cap, 15s pass budget). Endpoints that fail back off (30s doubling to 10 min; preferred ones 5s
doubling to 1 min) so successive passes cover the whole list instead of re-probing the same dead ones.
Only the parent process announces on the DHT; the desktop `icebridge.jar` child runs with `--no-dht`.

### Peer liveness and pruning

`PeerDirectory` tracks last contact and consecutive delivery failures per peer
(`CONTACT_TTL_MS`, `AFFIRM_TTL_MS`, `MAX_FAILURES`):

- Any authenticated inbound frame or verified response calls `markContact` and clears the streak.
- Failed sends/forwards call `markFailure`; a peer is dropped at `MAX_FAILURES`.
- `evictUnreachable` (run from the transport maintenance timer) prunes peers that are silent past
  the contact TTL, or never heard from and no longer affirmed by discovery.
- `PeerRegistrySync` ignores stale `/lookup` rows (`MAX_LOOKUP_AGE_MS`) so dead routes are not
  re-imported.

Net effect: searches are never routed to unreachable nodes, and unreachable nodes are removed from
the local peer list instead of being retried forever.


## Roles

- `CLIENT` — join mesh, do not advertise as forwarder (unless auto-elected when connectable).
- `FORWARDER` — help NAT’d peers; announce under relay DHT topic when DHT is available.
- `BOTH` — typical desktop child default.

## Desktop usage

Settings → IceBridge / Search engines:

- Enable IceBridge + Distributed search.
- **Local child**: launches `build/libs/icebridge.jar` (dev) or `icebridge.jar` under user settings (prod).
- **Remote**: set remote URL + bearer token (no local subprocess).

The UDP port is picked for you unless you set one. **Do not** set the same port for two processes on one computer.

Logs print a structured config dump at startup (`[set]` for tokens, never the secret).

The identity file holds the private key of your node. Back it up to keep the same identity:

| System | File |
|--------|------|
| Windows, Linux | `~/.frostwire5/libtorrent/identity.dat` |
| macOS | `~/Library/Preferences/FrostWire5/libtorrent/identity.dat` |

`~` is your home folder. A portable installation keeps the file in its own settings folder, under the same
`libtorrent/identity.dat`.

## Standalone / cloud relay

```bash
cd desktop
cp .env.example .env   # optional
./scripts/icebridge-run-local.sh              # FORWARDER + DHT, java -jar
./scripts/icebridge-run-local.sh --colo       # UDP port 7001, next to desktop
./scripts/icebridge-run-local.sh --background
# or: ./gradlew icebridge
```

Useful env vars:

| Variable | Meaning |
|----------|---------|
| `ICEBRIDGE_HOST` | Bind host (cloud: `0.0.0.0`) |
| `ICEBRIDGE_RUDP_PORT` | UDP mesh |
| `ICEBRIDGE_RELAY_PORT` | ignored by peer verification; non-zero selects standalone forwarder mode |
| `ICEBRIDGE_CONTROL_HTTP_PORT` | Control HTTP (default **8081**, **127.0.0.1 only**) |
| `ICEBRIDGE_ROLE` | `FORWARDER` recommended for cloud |
| `ICEBRIDGE_IDENTITY_FILE` | Identity path |
| `ICEBRIDGE_AUTH_TOKENS_FILE` | Bearer tokens file |
| `ICEBRIDGE_BOOTSTRAP` | Also announce `frostwire-bootstrap-v1` (default true with env) |
| `ICEBRIDGE_DHT` | Embed DHT SessionManager + announcer (default true for FORWARDER/BOTH via env) |

How far searches travel is set by the role: a `FORWARDER` passes each search on to 32 peers, for up
to 7 hops. Leave `ICEBRIDGE_MESH_FANOUT`, `ICEBRIDGE_SEARCH_PEER_FANOUT`, `ICEBRIDGE_MESH_HOP_TTL`,
`ICEBRIDGE_SEARCH_TTL`, `ICEBRIDGE_SOFT_MAX` and `ICEBRIDGE_LEAF_UP_CONNECTIONS` unset to keep it that
way: a value you set always wins. Relays set up with our scripts or `.env.example` up to FrostWire 7.2.3
have older, lower values (8 peers, 2 hops) in their `icebridge.env` or `.env`. Remove those lines and
restart the relay so that searches through it find more.

Generate a control token (prints **once** to stdout):

```bash
java -jar build/libs/icebridge.jar --generate-token --auth-tokens-file icebridge-tokens.txt
```

Firewall: open **UDP rUDP**. No TCP port is needed by peers. Control HTTP should stay **localhost** or firewalled.

### Co-located desktop + standalone

- With the desktop's UDP port left at automatic, both run side by side. Or point desktop at the standalone as a remote.
- If you set the desktop's port to 6889, give the standalone other ports:
  ```bash
  ICEBRIDGE_ROLE=FORWARDER ICEBRIDGE_RELAY_PORT=7000 ICEBRIDGE_RUDP_PORT=7001 \
    ICEBRIDGE_CONTROL_HTTP_PORT=18081 ICEBRIDGE_DHT=true ./gradlew icebridge
  # or: ./scripts/icebridge-run-local.sh --colo
  ```
- Self-discovery is skipped via own Ed25519 pub + loopback filters; public-IP hairpin can still look like “self”.

### EC2 / pure-forwarder DHT smoke

**Critical:** the fat JAR must include **Linux** jlibtorrent natives (`lib/x86_64/*.so`).
`./gradlew icebridgeJar` packs only the native of the system it runs on, which is right when you
build on the server itself. For a jar you build on another computer, use
`./gradlew icebridgeJar -PicebridgeAllPlatforms`: it packs the Linux x86_64/arm64 and macOS natives,
so a Mac-built `icebridge.jar` works on EC2. Verify before upload:

```bash
# Prefer unzip (no JDK jar tool required); jar tf also works
unzip -Z1 desktop/build/libs/icebridge.jar | grep -E 'lib/x86_64/.*\.so'
```

Do not deploy a jar missing the Linux x86_64 native (it will fail on EC2);
arm64 only matters for Graviton hosts.

#### Build and install from the EC2 checkout

The installer keeps the build and privileged installation separate. From the
repository checkout, build as `ubuntu` (never with `sudo`), then run the
printed install command:

```bash
cd ~/frostwire/desktop
./scripts/icebridge-systemd-install.sh --build
# Then copy/paste both printed commands. The first stages the JAR root-owned.
```

#### Manual steps (same outcome)

1. **Build** on a laptop: `cd desktop && ./gradlew icebridgeJar -PicebridgeAllPlatforms` (on EC2 itself: `./gradlew icebridgeJar`)
2. **Upload** `build/libs/icebridge.jar` to the instance (Amazon Linux 2023 or Ubuntu; Java 19 or later) and put it in a root-owned folder: `sudo install -D -o root -g root -m 0644 icebridge.jar /root/icebridge-build/icebridge.jar`. The installer refuses a jar from `/opt/icebridge/`.
3. **Install unit** with `sudo bash scripts/icebridge-systemd-install.sh --jar=/root/icebridge-build/icebridge.jar` (writes `/etc/icebridge/icebridge.env`, generates a token once, systemd `icebridge.service`, `ICEBRIDGE_DHT=true`). Running it again keeps your settings and token: to change a setting, edit `icebridge.env` and restart the service.
4. **Security group** (inbound):
   | Proto | Port | Source | Why |
   |-------|------|--------|-----|
      | UDP | 6889 | `0.0.0.0/0` | rUDP mesh |
   | TCP | 22 | your IP | SSH |
   | ~~Control HTTP~~ | — | **do not open** | Control binds **127.0.0.1 only**; use SSH `-L` |
   Outbound: allow UDP to public DHT bootstrap (or all outbound UDP).
5. **Health**: `ssh -L 18081:127.0.0.1:8081 host` then `curl http://127.0.0.1:18081/health` → `{"ok":true,...}`
6. **Token**: the installer does not print it. Read it with `sudo cat /etc/icebridge/icebridge-tokens.txt`.
7. **Desktop smoke paths**:
   - **A. Remote control plane:** control is **loopback-only**. Tunnel first (`ssh -L 18081:127.0.0.1:8081 host`), then Settings → IceBridge enable + USE_REMOTE + `http://127.0.0.1:18081` + bearer token. **Never** `http://PUBLIC_IP:8081`.
   - **B. Pure DHT (the real M-DHT test):** desktop local child OK; do **not** seed host-cache with the EC2 IP. Wait ≥60s. PeerDiscovery should find EC2 via `frostwire-relays-v1`, the rUDP identity handshake succeeds → **verified** peer (not placeholder). Logs: DHT tick / identity auth success for public IP.
8. **Pass criteria:** desktop PeerDirectory has verified entry whose host is the EC2 public IP (or DNS); optional distributed search to a second peer through the mesh.

#### Logs to expect on the relay

- `IceBridge DHT session started`
- `IceBridge DHT announcer started: peerTopic=false bootstrapTopic=true announcePort=6889` (FORWARDER)
- `DhtAdvertiser started, interval=60s peerTopic=false bootstrapTopic=true`
- No `Failed to load jlibtorrent` / UnsatisfiedLinkError

#### Common failures

| Symptom | Cause | Fix |
|---------|--------|-----|
| UnsatisfiedLinkError / no DHT | Jar built on another system without its natives | Rebuild with `./gradlew icebridgeJar -PicebridgeAllPlatforms`; verify `.so` present |
| Desktop never verifies peer | Security group blocks UDP 6889 | Open the rUDP port (`ss -lunp \| grep 6889` on the host) |
| Auth spam / self | Co-located ports / host-cache | Use pure DHT path; host-cache is UI only |
| Control 401 | Wrong/missing token | `X-IceBridge-Token` from tokens file |
| DHT up but no peers find relay | Outbound UDP blocked | Open egress; wait 1–2 announce intervals |

## Security model

- **What relays can read**: searches and their answers are signed but **not encrypted**. The signature shows who asked
  or answered and that nobody changed the words or the answer; it hides nothing. Each relay that passes a search on, and each peer that answers
  it, can read the words searched for and the public key of the node that asked.
- **Search**: Ed25519 signed request/response; timestamp skew; rate limits on **requesterPub** after verify.
- **Multi-hop search**: enabled. Forwarders keep the requester's signature and add themselves to the unsigned path, which stops loops; each hop lowers the TTL.
- **Control API**: `X-IceBridge-Token` on all routes except `/health`.
- **rUDP**: HELLO auth, app-level fragmentation, session caps, hole-punch requires auth.

## The shared catalog

People can browse the list of torrents a FrostWire app is seeding, and crawlers can index it. **This is on by default.**
Only torrents that are seeding are listed: not paused or private ones, and not the download history.

To turn it off, clear "Share my catalog so people can browse it and crawlers can index it" in Options > Distributed Search >
IceBridge on desktop, or in the distributed search settings on Android. The setup wizard asks as well.

A program that uses the relay classes by itself serves no catalog until it calls
`IncomingSearchRequestHandler.setPublicCatalogEnabled(true)` and gives it a visibility policy.

## Discovery topics (BEP 5)

- `frostwire-peers-v1`
- `frostwire-relays-v1`
- `frostwire-bootstrap-v1`

Identity manifests: BEP 46 salt `frostwire-identity-v1`.

## Debugging checklist

1. `ICEBRIDGE_ENABLED` + distributed search on?
2. Identity loaded (`libtorrent/identity.dat`)?
3. Child healthy (`/health`) or remote reachable with token?
4. Bind conflicts on 6889?
5. PeerDirectory has **verified** peers (not placeholders)?
6. Logs: config dump, “Relay stack ready”, discovery ticks.

## Android

In-process IceBridge (no subprocess). Wired via `AndroidRelayStack`. Real-device validation is still a human QA item.

## Related docs

- `DESIGN_RELAY_REGISTRY.md` — the original design and its history  
- `ICEBRIDGE_ARCHITECTURE_REVIEW.md` — north-star layering review + implementation status matrix  
- `desktop/ICEBRIDGE_REVISION_PLAN.md` — 2026-07 review findings and task waves  
- Skills: `skills/frostwire-engineer`, `skills/frostwire-code-reviewer` (§12 IceBridge)
