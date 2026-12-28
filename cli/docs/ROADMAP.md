# fw roadmap

Milestone 1 (this crate, 0.1.1) ships the following: the engine and its lifecycle; downloads from
magnets, info hashes, .torrent files and URLs; transfers, pause, resume and rmtransfer; torrent
creation and seeding; magnet tools; video and audio downloads; settings; VPN detection and
VPN-Drop protection; I2P through fw's own router or an external one; an IceBridge node, on by default, with distributed search and forwarding; web search; and the JSON interface with schemas.

**Fast resume — implemented.** Pause, stop and completion save libtorrent snapshots in
`transfers/<id>.fastresume`. Valid snapshots skip the full restart recheck.

**File selection — implemented.** `fw download --only <pattern>` and `--sequential`,
`fw files <id>`, `fw priority <id> <skip|low|normal|high> <number|pattern>...` and
`fw sequential <id> <on|off>`, all kept across restarts.

**Events stream — implemented.** `fw watch [id] [--until-complete] [--timeout]` prints one
`watch.event` envelope per change (present, added, metadata, state, removed). It polls the
engine once a second from the client; a push stream from the engine can replace the polling
later without changing the output.

The next milestones, in order:

1. **Windows in CI and in releases.** frostwire-rlibtorrent builds on Windows since 0.2.1
   (CMake, Boost and OpenSSL through vcpkg), and cli-ci.yml builds and tests fw there (see
   docs/ENGINEERING.md). Release binaries for macOS (arm64, x86-64), Linux
   (x86-64, arm64) and Windows come after that.
2. **More search engines,** ported from `common/src/main/java/com/frostwire/search/`. In order of
   value: 1337x, TPB (HTML), torrentz2, SoundCloud,
   FrostClick and Telluride-backed video search. Each engine gets a fixture test and a
   fuzzed parser, as ApiBay, TorrentsCSV, Knaben, Nyaa, the Internet Archive, Bitsearch,
   TheRARBG, TorrentDownload, YTS, LinuxTracker and YouTube have now. After that, local search over finished
   transfers.
3. **Embedded I2P router — implemented.** `fw i2p start` runs frostwire-i2p inside the engine.
   Further work: an anonymity review of the router, accepting links from other routers, and a
   way to add names to its address book.
4. **IceBridge node — implemented.** The daemon runs signed distributed searches,
   forwards queries and serves explicitly shared names. Further work includes public
   network interoperability testing with Desktop and Android, catalog browsing and
   selective metadata exchange.
5. **Remote engines.** An optional `--engine host:port` with TLS and the token, to drive a
   headless box.
6. **Formal verification (Anneal).** No candidate today: fw has no integer kernel of the kind
   frostwire-dht verifies (XOR distance, bucket index). The parsers are covered by fuzzing and
   property tests instead. To be revisited if one appears.

## Search engines, desktop vs fw

| Engine (desktop) | fw |
|---|---|
| ApiBay (TPB API) | ported |
| TorrentsCSV | ported |
| Knaben (JSON API) | ported |
| Nyaa (RSS feed) | ported |
| Internet Archive (advanced search) | ported |
| Bitsearch (JSON API) | ported |
| TheRARBG (JSON search endpoint) | ported |
| TorrentDownload (RSS feed) | ported |
| YTS (movie API) | ported |
| LinuxTracker (torrent list page) | ported |
| 1337x, TPB (HTML), torrentz2 | to do (item 2) |
| YouTube (search page; videos for `fw video`) | ported |
| SoundCloud, FrostClick, Telluride search | to do (item 2) |
| Local search, distributed (IceBridge) search | items 2 and 4 |
