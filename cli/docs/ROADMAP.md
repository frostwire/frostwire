# fw roadmap

Only what is still to do, in order. `fw help` shows what fw does today, and `changelog.txt` when
each part came.

1. **More search engines,** ported from `common/src/main/java/com/frostwire/search/`. In order of
   value: 1337x, TPB (HTML), torrentz2, SoundCloud, FrostClick and Telluride-backed video search.
   Each engine gets a fixture test and a fuzzed parser, as the ported ones have.
2. **I2P router.** An anonymity review, and a way to add names to its address book by hand.
3. **IceBridge node.** Tests with Desktop and Android over the public network (`make
   icebridge-interop` covers loopback), browsing what a peer shares, and selective metadata
   exchange.
4. **Remote engines.** An optional `--engine host:port` with TLS and the token, to drive a
   headless box.
5. **A push stream for `fw watch`.** It asks the engine once a second unless `--interval` says
   otherwise; the engine could send the changes itself without changing the output.
6. **Formal verification (Anneal).** No candidate today: fw has no integer kernel of the kind
   frostwire-dht verifies (XOR distance, bucket index). Fuzzing and property tests cover the
   parsers instead. To be revisited if one appears.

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
| 1337x, TPB (HTML), torrentz2 | to do (item 1) |
| YouTube (search page; videos for `fw video`) | ported |
| SoundCloud, FrostClick, Telluride search | to do (item 1) |
| Local search | `fw library search` |
| Distributed (IceBridge) search | in `fw search` |
