# Licensing of FrostWire's embedded I2P router

Question: can the Java I2P router (the one FrostWire Desktop already runs in-process) ship inside the
FrostWire Android APK, which is licensed GPL v3 (`android/COPYING`)?

**Verdict: yes, no blocker.** The one GPL component (`UPnP.java`) is "GPL v2 **or at your option any
later version**", which can be used under GPL v3. Everything else is public domain, BSD, Apache 2.0,
CC0 or LGPL 2.1-or-later, all of which can be combined into a GPL v3 work. Evidence below; what was
not verified is listed at the end.

## What the embedded router needs

Version bundled on Desktop and Android: **I2P 2.14.1** (Maven Central), with the SAM bridge built from
the source of the same release.

| Artifact | Size | Source | License of the artifact |
| --- | --- | --- | --- |
| `net.i2p:i2p:2.14.1` (core API) | 1.31 MB | Maven Central | Public domain, plus the parts listed below |
| `net.i2p:router:2.14.1` | 2.42 MB | Maven Central | Public domain, plus the parts listed below |
| `net.i2p.client:streaming:2.14.1` | 0.17 MB | Maven Central | Public domain |
| `net.i2p.client:mstreaming:2.14.1` | 0.10 MB | Maven Central (transitive of `streaming`; without it every SAM HELLO dies with `NoClassDefFoundError`) | BSD style (`licenses/LICENSE-Ministreaming.txt`) |
| `i2p-sam-2.14.1.jar` (SAM bridge) | 0.14 MB | not on Maven Central: built from the i2p.i2p source at tag `i2p-2.14.1` (see below), tracked as `desktop/lib/jars/i2p-sam-2.14.1.jar` | Public domain |
| reseed, SSL and router family certificates (`i2p/certificates/**.crt`), `hosts.txt`, `blocklist.txt` and `blocklist-tor.txt` | 0.11 MB | copied from the I2P source (`installer/resources`); refresh them when bumping the I2P version | Public keys, a host list and address lists; not code |

### Building the SAM bridge

Do this whenever the router's version changes; `EmbeddedI2pRunnerTest` fails until both come from the
same release. In a clean clone of https://github.com/i2p/i2p.i2p at the release tag:

```bash
git checkout i2p-2.14.1
ant -Djavac.version=1.8 -Djavac.release=8 buildSAM   # writes build/sam.jar
```

Keep the two Java 8 options. I2P now builds for Java 17 by default, and code compiled that way can call
methods that Android 8 and 8.1 do not have: the default 2.14.1 build has one,
`ByteBuffer.position(int)` returning a `ByteBuffer`. I2P's own jars on Maven Central are compiled for
older Java versions too.

## Third-party code inside those jars (from I2P's `LICENSE.txt` at tag `i2p-2.14.1`)

| Component | In | License | Compatible with GPL v3 |
| --- | --- | --- | --- |
| `net.i2p.router.transport.UPnP` (from Freenet) | router.jar | GPL v2 **or any later version** (header of the file at tag `i2p-2.14.1`: "distributed under the GNU General Public License, version 2 (or at your option any later version)") | Yes: the "or later" lets FrostWire use it under v3. A GPL v2-only file would not be compatible; this one is not. |
| CyberLink UPnP (`org.cybergarage.*`) | router.jar | BSD style (`LICENSE-UPnP.txt`) | Yes |
| GeoIP API 1.3.1 (`com.maxmind.geoip`) | router.jar | LGPL, "either version 2 of the License, or (at your option) any later version" (header of `LookupService.java`) | Yes (LGPL combines into a GPL work; LGPL 2.1 section 3 and 6) |
| GeoIP2-java, MaxMind DB reader | router.jar | Apache 2.0 | Yes (Apache 2.0 is compatible with GPL v3) |
| Noise library (`com.southernstorm`) | i2p.jar, router.jar | MIT style | Yes |
| SparseArray | router.jar | Apache 2.0 (AOSP) | Yes |
| SSU HMAC, ElGamal/SHA256 pieces | router.jar, i2p.jar | Bouncy Castle (MIT) | Yes |
| ElGamal/DSA (TheCrypto), Cryptix AES, xlattice crypto filters, SNTP, HashCash | i2p.jar | BSD style | Yes |
| PRNG (`gnu.crypto.prng`, FSF) | i2p.jar | LGPL 2.1 | Yes |
| ML-KEM (Bouncy Castle Java 1.84, relocated by `tools/build-scripts/relocate-i2p-bouncycastle.gradle`) | router.jar | MIT (`LICENSE-Bouncycastle.txt`) | Yes |
| MiniDNS 1.1.1 | i2p.jar | choice of LGPL 2 (or later), Apache 2.0 or DWTFYWTPL | Yes (take Apache 2.0) |
| EdDSA-Java | i2p.jar | CC0 1.0 | Yes |
| SipHashInline, json-simple 2.3.1, HostnameVerifier | i2p.jar | Apache 2.0 | Yes |
| GeoIP data (DB-IP, CC BY 4.0) | not in the Maven jars (`LICENSE.txt` says "not included in most distribution packages") | CC BY 4.0 | Not shipped; no GeoIP data file is in router.jar |

Not shipped, so not relevant: I2PSnark and I2PTunnel (GPL v2 or later), the router console, Jetty,
the installer, GMP/jbigi (GPL v2 / LGPL v3 natives, only in `jbigi.jar`, which we do not bundle).

## Decisions

- The UPnP code stays in router.jar (it is referenced directly by the transport manager, so it cannot
  be removed by shrinking). Because it is GPL v2-or-later it does not need to be excluded for
  licensing. The Android router is started with UPnP turned off anyway (`i2np.upnp.enable=false`):
  libtorrent, not the I2P router, maps FrostWire's own ports, and a phone should not run a second
  UPnP scanner.
- Apache 2.0 components require that recipients get a copy of the license and the NOTICE text. The
  source repository carries them through `LICENSE`; an in-app "open source licenses" entry that lists
  the I2P components is a worthwhile follow-up but not a legal blocker for a GPL source distribution.
- If I2P ever moves a component to GPL v2 **only**, this verdict changes: re-check `LICENSE.txt` and the
  `UPnP.java` header when bumping the I2P version, and update `NOTICES.txt` of both apps (their
  `OpenSourceNoticesTest` fails until the version there matches). Last done for 2.14.1 on 2026-12-21: the only
  changes in the code we ship are ML-KEM and the MiniDNS and json-simple versions.
- **Local shutdown-race patch (`tools/i2p-router-patch/`, GitHub #1730):** For I2P 2.14.1, FrostWire
  compiles and overlays five modified router source files (`RouterContext`, `ECIESAEADEngine`,
  `Elg2KeyFactory`, `X25519KeyFactory`, `MLKEMKeyFactory`) into `i2p-router-relocated.jar` at build
  time (`tools/build-scripts/relocate-i2p-bouncycastle.gradle`) so key-precalc worker threads honor
  shutdown before `run()` entry and are never lazily spawned during `Router.shutdown2()`. All five files are **Public Domain** under I2P's
  `LICENSE.txt` (`Router (router.jar)` — none is in the third-party exception list), so modifying and
  redistributing them imposes no additional license restrictions beyond I2P's `NO WARRANTY` disclaimer;
  FrostWire discloses the local modification in both apps' `NOTICES.txt` and ships the patched Java
  sources in its GPL v3 repository. The build script fails if `net.i2p:router` is bumped away from
  `2.14.1` so the patch is checked against upstream and removed once fixed.

## What was not verified

- I read the `LICENSE.txt` of tags `i2p-2.7.0` and `i2p-2.14.1`, the header of `UPnP.java` at both, and the
  header of `LookupService.java` at `i2p-2.7.0`. I did not open every one of the ~1,000 class sources of the two big jars, so an unlisted
  file with a different header is possible (I2P's `LICENSE.txt` is the project's own statement of
  exceptions, and Desktop has carried the same jars in its tree since 2026-12-03).
- This is an engineering reading, not legal advice.
