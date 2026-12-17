# FrostWire 3.3.1 for Android: I2P torrents without another app

**FrostWire can now run its own I2P router.** I2P is a network that hides the address of the people who share a torrent from each other. Until now you had to install and set up a separate router app to use it. Now you can turn on "Built-in I2P router" in Settings, I2P Settings. It is off until you turn it on and it never starts by itself, because it uses battery and data while it runs. Give it a few minutes to connect the first time. A small label on the Transfers screen shows whether it is running. If you prefer your own router app, that still works.

**You choose the networks of each torrent.** Set a torrent to Mixed, I2P only or Clearnet only when you add it, or later from its menu. An I2P only torrent never falls back to the normal internet: if I2P is not available it shows "Waiting for I2P", and it resumes by itself when I2P is back.

**Video downloads that failed now work.** Many websites keep their videos on a server with a different name, and FrostWire refused to download from servers it did not know. It now accepts any server with a valid certificate, the way a web browser does. The links of a video website that had stopped working show their results again too.

**Telluride, the engine that finds the videos behind links, is a video backup tool. Use it for your own videos and for videos that are in the public domain, under a Creative Commons license, or otherwise legal for you to download. Please read the [Legal section](https://github.com/frostwire/telluride#legal).**

**Fixes you may notice**

- Android 15 and later no longer kill FrostWire after six hours in the background. FrostWire stops its background work by itself after five and a half hours, and your transfers resume when you open the app.
- The music screens no longer crash when you swipe with more than one finger.
- Tapping Play in the Files tab of a transfer no longer freezes the app.
- FrostWire no longer gives up while starting in the background when the phone is slow to save its settings.
- Update checks are verified with your phone's trusted certificates, so nobody on your network can tamper with them.
- This release carries jlibtorrent 2.1.3.4, with OpenSSL 4.1.1 and fixes for crashes when a torrent is removed.

**Also new:** "Send Feedback" in the menu opens a post to @frostwire on X, where we read and answer it, and the About screen lists the licenses of the open source software in the app.
