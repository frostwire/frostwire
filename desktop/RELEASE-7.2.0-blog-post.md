# FrostWire 7.2.0: a built-in I2P router, a network choice for every torrent, and a native Telluride

**By the FrostWire team** — [github.com/frostwire/frostwire](https://github.com/frostwire/frostwire) · Desktop build 340, December 10, 2026

FrostWire 7.2.0 puts I2P inside FrostWire: turn on its own router from the status bar and choose, for each torrent, whether it uses I2P, the regular internet, or both. The cloud video and audio downloader is now a small native program that needs no Python and no ffmpeg, and this release brings libtorrent's latest security fixes and safer update checks.

## What's new

### I2P, built in, and a network for every torrent

- **FrostWire's own I2P router.** A switch in the status bar (off until you turn it on) starts and stops it, so you don't need a separate I2P program. You can still use your own router: Options > I2P > Router asks you to choose one or the other.
- **Choose the network of each torrent:** Mixed, I2P only or Clearnet only. You choose when you add a torrent, from Transfer Details, or for several torrents at once from the right-click I2P menu in Transfers.
- **Enforced by libtorrent itself.** An I2P only torrent never touches the regular internet (no peers, trackers, DHT or web seeds) and never runs while I2P is off. A Clearnet only torrent refuses I2P peers. Switching a running torrent to I2P only drops its clearnet connections right away.
- **A default network for new torrents** in Options > I2P > Torrents. With I2P only, even a magnet link's metadata is fetched through I2P.
- **Tools > I2P Console** shows what the routers and FrostWire's I2P connection are doing, live, with a bandwidth graph and a report you can copy when you ask for help. **Test connection** tells you what is wrong with an external router, for example that its SAM bridge is turned off.
- Options has its own I2P section with three pages: Router, Torrents and Tunnels. The built-in I2P router was updated from 2.7.0 to 2.14.1.

### Telluride 52: a native downloader, no Python, no ffmpeg

- Telluride, the cloud video and audio downloader, is now a native program written in Rust instead of a bundled Python one: about 4 MB instead of 17 MB. It starts instantly, uses far less memory, and checks the certificates of the sites it downloads from.
- It needs no ffmpeg or any other program. It merges a download's separate video and audio, finishes streaming (HLS) downloads and saves audio-only downloads itself. Audio is saved as it is (an mp3 stays an mp3, AAC becomes .m4a), not converted.
- It understands many more sites by itself: Facebook, Instagram, Threads, X, TikTok and many video sites, next to YouTube, SoundCloud, Vimeo and the rest.
- When a page's only video is a stream (HLS), the download shows in Transfers with progress and Cancel, and the page also offers an audio-only result.
- It tests the direct links it finds and lists only the ones that work. Videos kept on another domain's servers download too: any server with a valid certificate is accepted, checked the way a web browser checks it.
- Cancelling or removing a Telluride download stops it right away, and a merged video and audio download now finishes cleanly instead of ending in an error dialog.

More about the new engine: [Telluride builds 50, 51 and 52](https://blog.frostwire.com/2026/12/10/telluride-builds-50-51-and-52-no-ffmpeg-needed-hardened-and-a-video-website-fixed/).

### libtorrent 2.1.3 security fixes and safer update checks

- libtorrent 2.1.3 (jlibtorrent 2.1.3.3) brings the security fixes made since 2.1.2. It fixes a use-after-free in the disk cache and handles input from peers, trackers, the DHT, web seeds and I2P more safely. It also fixes a native crash when a torrent is removed or FrostWire shuts down, and alerts keep arriving even after an error. Details: [jlibtorrent 2.1.3.3](https://blog.frostwire.com/2026/12/10/jlibtorrent-2-1-3-3-per-torrent-i2p-control-a-jvm-crash-fixed-and-an-alerts-thread-that-survives/).
- Update checks and FrostWire's own web services are verified with your computer's trusted certificates, like a browser does, so nobody on the network can tamper with an update.
- Unpacking a zip with a crafted entry name can no longer write outside its folder.
- FrostWire no longer downloads installers by itself. When a new version is out it tells you and sends you to frostwire.com.

### VPN-Drop protection on Windows

FrostWire now recognizes connected VPNs by their network adapter: WireGuard based VPNs such as NordLynx, Mullvad, Proton and Surfshark, TAP and Wintun adapters, and corporate clients. VPN-Drop protection no longer holds BitTorrent back while your VPN is connected. A VPN program that isn't carrying your traffic no longer counts as a VPN, and the message explains what to do.

### Fewer freezes on slower computers

The Search, Transfers and Library tabs, the first search, the first right-click, Options, tooltips, the tray icon and first-time text and fonts no longer freeze the window while Java reads code or images from a slow disk. All of that is prepared in the background at startup.

### Also new

- About and Help have an **Open source licenses** window with the licenses of the third-party software FrostWire ships.
- The MCP server has I2P tools (status, logs, test, start or stop the router, and a support report). It names a missing or mistyped parameter instead of failing with a Java error.

## Fixes and under the hood

- A torrent with only some files selected no longer shows an infinite time remaining.
- Dropping an https .torrent link starts the download.
- A resumed HTTP download from a server that ignores resume requests restarts instead of producing a corrupt file.
- The update check gives up after 10 seconds instead of waiting forever.
- Windows explains when Application Control blocks one of Java's libraries.
- A damaged installation clears its cached startup archive.
- Plus many smaller fixes; the full list is in the [changelog](https://github.com/frostwire/frostwire/blob/master/desktop/changelog.txt).

## How to update

Download FrostWire 7.2.0 for Windows, macOS (Apple Silicon and Intel) and Linux from [frostwire.com/download](https://www.frostwire.com/download). FrostWire no longer downloads installers by itself; it tells you when a new version is out and sends you to the download page.

## Links

- GitHub release: [frostwire-desktop-7.2.0-build-340](https://github.com/frostwire/frostwire/releases/tag/frostwire-desktop-7.2.0-build-340)
- Full changelog: [changelog.txt](https://github.com/frostwire/frostwire/blob/master/desktop/changelog.txt)
- The new downloader: [Telluride builds 50, 51 and 52](https://blog.frostwire.com/2026/12/10/telluride-builds-50-51-and-52-no-ffmpeg-needed-hardened-and-a-video-website-fixed/)
- The BitTorrent engine: [jlibtorrent 2.1.3.3](https://blog.frostwire.com/2026/12/10/jlibtorrent-2-1-3-3-per-torrent-i2p-control-a-jvm-crash-fixed-and-an-alerts-thread-that-survives/)

Found a bug? Please report it on [GitHub issues](https://github.com/frostwire/frostwire/issues).

Thanks to everyone who reported crashes and freezes, and to the FrostWire users who run this code every day.
