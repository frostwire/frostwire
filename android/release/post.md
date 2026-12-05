# FrostWire 3.3.0 for Android: video search that feels instant

**A much faster way to find the video behind a link.** Telluride is the engine FrostWire uses to work out what you can download from a link you paste or find in a search: videos from many video websites and social media websites that happen to contain media, and audio from music websites. We rewrote it as a small native program and it replaces the Python runtime that used to start inside the app. In practice a video link resolves in about a second, cloud video search no longer waits for a runtime to unpack itself, and the engine needs much less memory and does less work in the background, so it is easier on your battery. The app is also about 38 MB smaller.

**Telluride is a video backup tool. Use it for your own videos and for videos that are in the public domain, under a Creative Commons license, or otherwise legal for you to download. Please read the [Legal section](https://github.com/frostwire/telluride#legal).**


**More sites, fewer dead links.** Telluride now understands many more video websites and social media websites that happen to contain media by itself, next to the ones it already supported. It also tests the direct links it finds and only lists the ones the site really answers, so a result no longer fails with an error when you tap it. (Pages whose only working video is a stream still need the desktop app.)

**Safer.** This release carries libtorrent 2.1.3 (jlibtorrent 2.1.3.0) with the security fixes made since 2.1.2: the IP filter now applies to WebRTC peers, a bug in the disk cache is fixed, and peer, tracker, DHT and web seed input is handled more carefully. A zip file with a crafted entry name can no longer write files outside the folder it is unpacked into.

**Fixes you may notice**

- Android 16 no longer kills FrostWire in the background after a long download or seeding session: the service now steps out of the foreground and stops first, and pauses your transfers afterwards.
- A torrent you picked only some files of shows the right time remaining instead of "infinite".
- Transfers paused by the Wi-Fi-only, data-saver or battery rules tell their trackers when they resume, so they find peers sooner.
- The Files tab of a transfer with thousands of files opens quickly, and very large torrents list their files as you scroll.
- Fewer crashes: the Transfers screen, the music player, the magnet and download dialogs, the music download confirmation and the ringtone, queue and playlist actions.
- The DHT switch in the BitTorrent settings really turns DHT on and off, and AAC and Matroska audio files are recognized as audio.
