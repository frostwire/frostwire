# FrostWire 3.3.2 for Android: four new search engines and a daily data limit

**Four new search engines.** TheRARBG finds movies, TV, music and software. TorrentDownload searches many torrent sites at once. YTS is for movies, and LinuxTracker is for Linux distributions and other free software. They are on from the start, and you can turn each one on or off in Settings, Search. TPB and Bitsearch also look for a working address by themselves now, so a site that moves or a phone that starts offline no longer leaves you without results.

**A daily data limit, if you want one.** Turn on "Daily data limit" in Settings and choose how many MB downloads and uploads may use together each day. When they reach it, torrents pause until midnight and a notification tells you why. It counts only mobile data unless you change that, so Wi-Fi stays free. It is off until you turn it on.

**Video links from Share buttons work again.** Links copied with a social media website's Share button had stopped working, and now they download. If a video is blocked in your region, FrostWire says so. This comes with Telluride 55.

**Much faster video downloads.** The largest video website slows down apps that ask for a whole file at once. FrostWire now asks for it in pieces, so the file arrives as fast as your connection allows.

**Telluride, the engine that finds the videos behind links, is a video backup tool. Use it for your own videos and for videos that are in the public domain, under a Creative Commons license, or otherwise legal for you to download. Please read the [Legal section](https://github.com/frostwire/telluride#legal).**

**Fixes you may notice**

- Your transfers no longer disappear from the list after you turn BitTorrent off and on, and their progress is safe if the app is closed while saving it.
- FrostWire no longer keeps the processor busy, which drains the battery, when its search for other FrostWire devices on your network fails.
- The music player's play queue is more reliable: tapping, removing and moving songs does what you expect, your queue is no longer lost, and Shuffle all works from the start.
- Playing or shuffling thousands of songs no longer fills the phone's memory, which could close the app while music played in the background.
- Changing songs in a very long queue no longer overloads the phone's Bluetooth.
- Tapping a link no longer crashes the app now and then instead of opening the browser.
- The app no longer crashes on Android 12 when a screen reader is on and text changes on screen.
- FrostWire starts more smoothly on slow phones.
- It uses far less memory if you share many torrents.
- Tapping a file in a transfer's Files tab opens it.
- The built-in I2P router joins the network more easily, and stopping it while it starts no longer crashes the app.

**Safer:** this release carries jlibtorrent 2.1.3.5 and Netty 4.2.22, with their latest security fixes, and other machines on your network can no longer cut the connections between FrostWire peers.
