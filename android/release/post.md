# FrostWire 3.3.3 for Android: downloads that keep going, and full-length songs

**Downloads keep going in the background.** On Android 15 and later, FrostWire stopped your transfers after about six hours in the background, and on some phones it then closed. That is fixed. Web, video and SoundCloud downloads also continue by themselves when the connection drops for a moment, even near the end of a large file.

**SoundCloud songs have their full length.** Music players showed 10 seconds for some songs, and FrostWire's player could get stuck when it repeated one. New downloads are saved as regular music files, and the songs you already have play correctly too.

**Less work for your phone.** Torrents that do nothing are checked far less often, sharing many torrents takes much less processor time and memory, and the status notification updates far less often while the screen is off. On Android 12 and later, FrostWire no longer starts by itself after you restart the phone.

**Faster and fuller distributed search.** Results appear as soon as each device answers, not all together at the end. You also get more of what other people share, as they update. There is a new relay written in Rust, the same one our own server runs. It is off for now: you can turn it on in the settings of Distributed Search.

**Telluride 56.** Slow video downloads no longer fail every minute, and more links work, even those without a file extension.

**Telluride, the engine that finds the videos behind links, is a video backup tool. Use it for your own videos and for videos that are in the public domain, under a Creative Commons license, or otherwise legal for you to download. Please read the [Legal section](https://github.com/frostwire/telluride#legal).**

**Fixes you may notice**

- FrostWire no longer closes by itself on devices without Google's services, such as Amazon Fire tablets.
- Songs and videos with the same file name are all kept when you download them at the same time.
- Files with long titles in Japanese, Chinese, Thai, Hindi and other scripts are saved. Those downloads used to end in an error.
- A new download shows at the top of Transfers as soon as it starts.
- FrostWire says that there is no space left only when that is true, and a torrent that stopped for lack of space can go on once you free some.
- Nyaa shows all of its search results.
- Large videos whose sound comes in a separate file play with their sound.
- With shuffle on, the play queue keeps its order after the app restarts, and very long queues open right away.

**Safer and more private**

- Other apps on your phone can no longer close FrostWire or make it hand over its private files.
- Video and music downloads check the certificate of the server they come from, as a browser does.
- FrostWire no longer asks for nine permissions that it doesn't use.
- FrostWire now sends crash and freeze reports, the reasons Android stopped the app (on Android 11 and later), and session counts to Icebase, our own report server. You can turn this off in Settings, Other.
