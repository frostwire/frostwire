<a href="http://frostwire.com"><img src="http://biz.prlog.org/frostwire/logo.png"></a>

# Hi there FrostWire hacker!

FrostWire is a file sharing client and media management tool that was made using
lots of cool open source projects. It was born from the legendary *LimeWire
Gnutella* client, but it's evolved a hell of a lot since then.

**FrostWire is a BitTorrent client and Web Video Downloader**, it no longer connects to the Gnutella network.

Unlike most BitTorrent clients out there, FrostWire focuses on searching files
and tries hard to make it as easy and convenient as possible to users.

Old FrostWire users were used to the Gnutella experience (searching for single
files), so FrostWire makes use of BitTorrent a little differently to make it
simple for them.

FrostWire will connect to all the major BitTorrent indexes of the internet and
pre-fetch torrents (via the libtorrent DHT or via HTTP if it can't find it on the
DHT), it will then index locally all the available metadata that's indexed by
the torrent file, as the user searches, the local index gets better and better
to yield richer and instant results.

This makes FrostWire a very powerful client that will help you find the rarest
of files on the bittorrent network, sometimes it will find files that even the
best BitTorrent indexes won't yield in the search results.

The main software architecture (how things are organized) depends on the late
*LimeWire 4,* but it has evolved through FrostWire 5, and now the source code
layout has been simplified enourmously for FrostWire 6.

- The BitTorrent power comes from the [frostwire-jlibtorrent](https://github.com/frostwire/frostwire-jlibtorrent) library.
- Video downloading from hundreds of websites comes from [Telluride](/telluride), a small native (Rust) downloader with its own extractors for the most popular video and audio sites, ported from [yt-dlp](https://github.com/yt-dlp/yt-dlp/) and built into one executable with no Python runtime.
- Media files open in the operating system's default player: FrostWire does not bundle a media player on the desktop
- The good looks and the dark theme come from [FlatLaf](https://www.formdev.com/flatlaf/)
- HTTP interaction comes from [OkHttp](https://square.github.io/okhttp/)
- The index of your shared torrents and the karma data are in one [SQLite](https://www.sqlite.org/) database
- JSON parsing comes from [Gson](https://github.com/google/gson), and so on and so on.

# IceBridge client ports

Desktop and Android clients use `0` for the IceBridge rUDP port by default. The
actual UDP bind lets the operating system select an available ephemeral port;
the client advertises that bound port in its identity and mesh registration.
Desktop keeps the selected port across supervised daemon restarts within the
same app session. A fresh app session selects a new port.

The old client default of `6889` is migrated to automatic selection once. Custom
positive ports and explicit environment overrides remain supported. Set a
positive port after migration to pin it again. Standalone IceBridge relays retain
their configured/default listening ports; they do not use the client migration.

This avoids every client on an office, school, or home network requesting the
same UDP port. Peers' routes use their advertised or authenticated observed
endpoints; an unknown peer port is never replaced with our local selected port.

# Installers

If you're just looking for a FrostWire installer here are the latest official builds for [Windows, MacOSX, Linux](https://www.frostwire.com/downloads) and [Android](https://www.frostwire.com/android)

# Build Requirements

Introductions aside, here's how you build this.

Pre-requisites:

* [JDK 27](https://jdk.java.net/27/), the version our CI uses (Android needs another one, see [How to build](../README.md#how-to-build))
* [Gradle](http://www.gradle.org/) (included with the `gradlew` Gradle Wrapper script)
* [Git](http://www.git-scm.com/) to clone, check out the project to your machine.

Make sure your `JAVA_HOME` and your `PATH` environment variables are set correctly.

Example on a Ubuntu system's .bashrc file:

    JAVA_HOME=/usr/src/jdk-27
    PATH=${JAVA_HOME}/bin:${PATH}
    export JAVA_HOME PATH

Most build problems are usually solved by having those environment variables set
correctly. If you are a Windows or Mac user the process is fairly similar.

We recommend using [IntelliJ Idea](https://www.jetbrains.com/idea/) as your development environment.

# Git cloning instructions

We recommend you first clone the repository to your machine from the `origin` repository at https://github.com/frostwire/frostwire

```
git clone git@github.com:/frostwire/frostwire.git
cd frostwire/desktop
```

**If you plan on hacking FrostWire**, fork the repository on github, and then add your fork's uri as a remote

`git remote add myGithubAccount git@github.com:/myGithubAccount/frostwire.git`

If you issue a `git remote -v` it should look something like this (where `myGithubAccount` is your user account):
```
$ git remote -v
origin          git@github.com:/frostwire/frostwire.git (fetch)
origin          git@github.com:/frostwire/frostwire.git (push)
myGithubAccount git@github.com:/myGithubAccount/frostwire.git (fetch)
myGithubAccount git@github.com:/myGithubAccount/frostwire.git (push)
```

# Build Instructions

Be sure that you're in the project root, else then execute:

```bash
cd frostwire/desktop
./gradlew clean build
```

Then run the project with:

`./gradlew run`

And its tests with `./gradlew test`. From the root of the repository, `make desktop-run` and
`make desktop-test` do the same. `make desktop-test-alone` runs each test class in a process of its
own, slowly: it finds tests that pass only after another one. CI does that every day.

Developer debugging (JMX on localhost:9595 and JDWP on localhost:9696) is opt-in:

`./gradlew run -Pdebug`

Release distributions do not enable either unauthenticated listener. Build one with
`./gradlew installDist` or `./gradlew assembleDist`; the standalone `icebridge.jar` is included
under `lib/` and is launched automatically by the installed desktop application.

On Windows, use `gradlew.bat run` instead.

# HAVING ISSUES BUILDING?

"My environment variables are fine, my requirements are met, there's an error during the build."*

It's very hard that it happens but we might have pushed out a broken build.

If you do have any issues building, please yell on the comments of the
offending commit log at github.com so we can address the issue right away.

If the build is not broken, hit us up at the [Developer Forum](http://forum.frostwire.com/)


# Code Organization

| Location        | Contains    |
| ------------- |:-------------:|
| **src/main/java/com/frostwire/**     | The desktop side of transfers, search, the media library and the MCP server for AI agents. |
| **../common/src/main/java/com/frostwire/**     | What desktop and Android share: search, the BitTorrent engine, downloads, mp3 and mp4 parsing. |
| **src/main/java/com/limegroup/gnutella/gui/**      | Everything the user sees on screen is here.Like Java Swing? this is  probably a great place to learn more about it. If you're going to be adding new UI elements make sure you put them inside **com.frostwire.gui.\*** (Most of the stuff on **com.limegroup.gnutella.gui** are legacy code from LimeWire) Good starting points to see how it all works are the **\*Mediator.java** files. Being the McDaddy **GUIMediator.java** |
| **resources/** | This is where most graphical assets are stored.      |
| **lib/jars** | This is where we keep pre-compiled jars from projects we don't maintain.     |
| **lib/native** | This is where we keep native libraries for different operating systems.     |
| **lib/native-src** | This is where we keep the sources of native libraries. |
| **lib/messagebundles**  |   Where we keep the translation files. |
| **lib/icons**  |  Where we keep the FrostWire launcher icons for the differentoperating systems. |


# Coding Guidelines

[5 Object Oriented Programming Principles learned during the last 15 years][3]
[3]: <http://bit.ly/y0hdR4>

* Keep it simple. ([KISS](https://en.wikipedia.org/wiki/KISS_principle))
* Do not repeat yourself. ([DRY](https://en.wikipedia.org/wiki/Don%27t_repeat_yourself)) Re-use your own code and our code. It'll be faster to code, and easier to maintain.
* If you want to help, the [Issue tracker](https://github.com/frostwire/frostwire/issues) is a good place to take a look at.
* Try to follow our coding style and formatting before submitting a patch.
* **All pull requests should come from a feature branch created on your git fork**. We'll review your code and will only merge it to the master branch if it doesn't break the build. If you can include tests for your pull request you get extra bonus points ;)
* When you submit a pull request try to explain what issue you're fixing in detail and how you're fixing in detail it so it's easier for us to read your patches. If it's too hard to explain what you're doing, you're probably making things more complex than they already are. Look and test your code well before submitting patches.
* We prefer well named methods and code re-usability than a lot of comments. Code should be self-explanatory.


# Contribution Guidelines

If you want to contribute code, start by looking at the [open issues on github.com](https://github.com/frostwire/frostwire/issues).

If you want to fix a new issue that's not listed there, create the issue, see if
we can discuss a solution.

Please follow the following procedure when creating features to avoid unnecessary rejections:

* Fork the source.
* Clone it locally
* Create a branch with a descriptive name of the issue you are solving.
* Make sure the name of your feature branch describes what you're trying to fix. If you don't know what to name it and there's an issue created for it, name your branch issue-233 (where 233 would be the number of the issue you're fixing).
* Focus on your patch, do not waste time re-formatting code too much as it makes it hard
  to review the actual fix. Good patches will be rejected if there's too much code formatting
  noise, we are a very small team and we can't waste too much time reviewing if something
  got lost or added in the middle of hundreds of lines that got shifted.
* Code, Commit, Push, Code, Commit, Push, until the feature is fully implemented.
* If you can add tests to demonstrate the issue and the fix, even better.
* Submit a pull request that's as descriptive as possible. Adding (issue #233) to the commit message or in PR comments automatically references them on the issue tracker.
* We'll code review you, maybe ask you for some more changes, and after we've tested it we'll merge your changes.

If your branch has taken a while to be accepted for merging into `master`, it's very likely that the `master` branch will have moved forward while you work. In this case, make sure to sync your `master`.

```bash
git checkout master
git pull upstream master
```

and then rebase your branch to bring it up to speed so it can be merged properly (do not merge `master` into your branch):

```bash
git checkout my-branch
git rebase master
```

As you do this you may have to fix any possible conflicts, just follow the instruction git gives you if this is your first time.

Make sure to squash any cosmetic commits into the body of your work so that we don't pollude the history and you don't get more bitcoins than you should from the rest of the collaborators for things like fixing a typo you just introduced on your branch.

_Repeat and rinse, if you send enough patches to demonstrate you have a good
coding skills, we'll just give you commit access on the real repo and you will
be part of the development team._

### Environment Variables for Runtime Configuration

 **FROSTWIRE_FORCE_UPDATE_MESSAGE** if this env variable is set FrostWire will always show the update dialog for testing purposes

### License

Frostwire Desktop is offered under the [GNU General Public License Version 3 (GPL 3.0)](https://www.gnu.org/licenses/gpl-3.0.txt).


### Official FrostWire sites

[Main Website Frostwire.com](https://www.frostwire.com) |
[FrostWire Discord Chatrooms](https://www.frostwire.com/chat) |
[Facebook](http://www.facebook.com/FrostWireOfficial) |
[Twitter @frostwire](https://twitter.com/frostwire) |
[Tumblr](http://tumblr.frostwire.com)

[Git Repository at GitHub.com](https://github.com/frostwire/frostwire.git)

## Desktop agent skill

When changing MCP behavior, review the workflows in [FROSTWIRE_SKILL.md](FROSTWIRE_SKILL.md).
To refresh the resource and tool lists from the registry, run this in `desktop/` and inspect the diff.

```sh
FW_UPDATE_DESKTOP_SKILL=1 ./gradlew test --tests '*FrostWireMCPServerFactoryTest.publishedSkillMatchesTheServer'
```

The same test checks the committed guide during ordinary test runs.
