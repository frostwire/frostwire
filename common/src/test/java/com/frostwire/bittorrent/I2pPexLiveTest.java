/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.i2p.EmbeddedI2pRunner;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.jlibtorrent.PeerInfo;
import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SessionParams;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.Sha256Hash;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Live check that libtorrent's {@code i2p_pex} extension works inside FrostWire's session setup,
 * over the real I2P network. It is slow (I2P tunnels take minutes to build, and libtorrent sends
 * I2P PeX about once a minute per torrent) and depends on the network, so it only runs with {@code
 * FROSTWIRE_I2P_LIVE=1} and is never part of CI:
 *
 * <pre>FROSTWIRE_I2P_LIVE=1 ./gradlew :common:test --tests '*I2pPexLiveTest'</pre>
 *
 * <p>One embedded router and three libtorrent sessions that each open their own SAM session, so
 * each has its own I2P destination: a seed S and two downloaders A and B of the same I2P only
 * torrent. S connects out to A and to B (libtorrent gossips only peers it connected to itself, or
 * that told it their listen port, and an I2P peer cannot). A and B are never told about each other:
 * the only way for A to learn B's destination is S's {@code i2p_pex} message, so seeing B's
 * destination among A's peers (or A's among B's) is the proof.
 *
 * <p>No session offers its own destination, so a loopback {@link SamSniffer} stands between each
 * session and the router and reads it from the {@code NAMING REPLY ... NAME=ME} libtorrent asks for
 * when its SAM session is up.
 */
class I2pPexLiveTest {

  private static final long ROUTER_TIMEOUT_MINUTES = 10;
  private static final long SAM_SESSION_TIMEOUT_MINUTES = 10;
  private static final long PEX_TIMEOUT_MINUTES = 15;

  @Test
  void aSeedIntroducesTwoI2pPeersToEachOtherWithI2pPex(@TempDir File dir) throws Exception {
    assumeTrue("1".equals(System.getenv("FROSTWIRE_I2P_LIVE")), "set FROSTWIRE_I2P_LIVE=1");

    int samPort = freePort();
    I2pRouterLifecycle router =
        new I2pRouterLifecycle(new EmbeddedI2pRunner(new File(dir, "router"), samPort, freePort()));
    CompletableFuture<Void> routerUp = new CompletableFuture<>();
    router.addListener(
        (state, error) -> {
          if (state == State.STARTED) {
            routerUp.complete(null);
          } else if (state == State.OFF && error != null) {
            routerUp.completeExceptionally(new IllegalStateException(error));
          }
        });

    List<SessionManager> sessions = new ArrayList<>();
    List<SamSniffer> sniffers = new ArrayList<>();
    try {
      assertTrue(router.start());
      routerUp.get(ROUTER_TIMEOUT_MINUTES, TimeUnit.MINUTES);

      File content = new File(new File(dir, "seed"), "pex-live.bin");
      content.getParentFile().mkdirs();
      byte[] data = new byte[256 * 1024];
      new Random(1301).nextBytes(data);
      Files.write(content.toPath(), data);
      TorrentBuilder.Result built =
          new TorrentBuilder().path(content).pieceSize(16 * 1024).generate();
      byte[] torrentBytes = built.entry().bencode();

      SamSniffer seedSam = new SamSniffer(samPort);
      SamSniffer aSam = new SamSniffer(samPort);
      SamSniffer bSam = new SamSniffer(samPort);
      sniffers.add(seedSam);
      sniffers.add(aSam);
      sniffers.add(bSam);
      SessionManager seed = session(seedSam.port());
      SessionManager a = session(aSam.port());
      SessionManager b = session(bSam.port());
      sessions.add(seed);
      sessions.add(a);
      sessions.add(b);

      // I2P only: the torrent is an I2P torrent, so libtorrent runs i2p_pex for it.
      TorrentHandle seedHandle = add(seed, torrentBytes, content.getParentFile());
      TorrentHandle aHandle = add(a, torrentBytes, new File(dir, "a"));
      TorrentHandle bHandle = add(b, torrentBytes, new File(dir, "b"));

      Sha256Hash seedId = seedSam.destination(SAM_SESSION_TIMEOUT_MINUTES);
      Sha256Hash aId = aSam.destination(SAM_SESSION_TIMEOUT_MINUTES);
      Sha256Hash bId = bSam.destination(SAM_SESSION_TIMEOUT_MINUTES);

      // Only the seed learns the other two, and it connects out to both.
      seedHandle.connectPeer(aId);
      seedHandle.connectPeer(bId);

      String why =
          "A never got B's destination ("
              + describe(bId)
              + ") nor B got A's ("
              + describe(aId)
              + ") from the seed's i2p_pex";
      boolean introduced =
          waitFor(
              () -> {
                // a retry in case the first connect happened before the seed's SAM session
                // could resolve the destination
                if (!hasPeer(seedHandle, aId) || !hasPeer(seedHandle, bId)) {
                  seedHandle.connectPeer(aId);
                  seedHandle.connectPeer(bId);
                }
                System.out.println(
                    "PEXLIVE seed->A="
                        + hasPeer(seedHandle, aId)
                        + " seed->B="
                        + hasPeer(seedHandle, bId)
                        + " seedPeers="
                        + seedHandle.peerInfo().size()
                        + " A:"
                        + peerSummary(aHandle)
                        + " B:"
                        + peerSummary(bHandle));
                return hasPeer(aHandle, bId) || hasPeer(bHandle, aId);
              },
              PEX_TIMEOUT_MINUTES);
      assertTrue(introduced, why);
    } finally {
      for (SessionManager s : sessions) {
        try {
          s.stop();
        } catch (RuntimeException ignored) {
          // best effort
        }
      }
      for (SamSniffer s : sniffers) {
        s.close();
      }
      router.stop();
    }
  }

  private static String describe(Sha256Hash id) {
    return id.toHex().substring(0, 12);
  }

  private static String peerSummary(TorrentHandle th) {
    StringBuilder sb = new StringBuilder();
    for (PeerInfo p : th.peerInfo()) {
      sb.append(p.isI2p() ? p.i2pDestination().toHex().substring(0, 12) : "ip")
          .append("(src=")
          .append(p.source())
          .append(") ");
    }
    return sb.toString().trim();
  }

  private static boolean hasPeer(TorrentHandle th, Sha256Hash destination) {
    for (PeerInfo p : th.peerInfo()) {
      if (p.isI2p() && destination.toHex().equals(p.i2pDestination().toHex())) {
        return true;
      }
    }
    return false;
  }

  private static TorrentHandle add(SessionManager s, byte[] torrent, File saveDir)
      throws IOException {
    saveDir.mkdirs();
    TorrentInfo ti = new TorrentInfo(torrent);
    s.download(ti, saveDir, null, null, null, PeerNetworks.I2P_ONLY.flags());
    TorrentHandle th = s.find(ti);
    assertTrue(th != null && th.isValid(), "the torrent was not added");
    return th;
  }

  /** A session that only talks I2P, through the given SAM port. */
  private static SessionManager session(int samPort) {
    SettingsPack sp =
        new SettingsPack()
            .i2pHostname("127.0.0.1")
            .i2pPort(samPort)
            .allowI2pMixed(false)
            .i2pInboundQuantity(1)
            .i2pOutboundQuantity(1)
            .listenInterfaces("127.0.0.1:0");
    sp.setEnableDht(false);
    sp.setEnableLsd(false);
    SessionManager s = new SessionManager();
    s.start(new SessionParams(sp));
    return s;
  }

  private static boolean waitFor(BooleanSupplier condition, long minutes)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(minutes);
    while (System.nanoTime() < deadline) {
      if (condition.getAsBoolean()) {
        return true;
      }
      Thread.sleep(5_000);
    }
    return condition.getAsBoolean();
  }

  private static int freePort() throws IOException {
    try (ServerSocket s = new ServerSocket(0)) {
      return s.getLocalPort();
    }
  }

  /**
   * A loopback TCP relay between one libtorrent session and the SAM bridge that reads the session's
   * own destination from the router's reply to {@code NAMING LOOKUP NAME=ME}, and turns it into the
   * SHA-256 hash libtorrent calls the peer's I2P destination.
   */
  static final class SamSniffer implements AutoCloseable {
    private static final Pattern REPLY =
        Pattern.compile("NAMING REPLY RESULT=OK NAME=ME VALUE=(\\S+)");

    private final ServerSocket server;
    private final int samPort;
    private final CompletableFuture<Sha256Hash> destination = new CompletableFuture<>();
    private final List<Socket> open = new ArrayList<>();
    private volatile boolean closed;

    SamSniffer(int samPort) throws IOException {
      this.samPort = samPort;
      this.server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
      Thread t = new Thread(this::acceptLoop, "SamSniffer-accept");
      t.setDaemon(true);
      t.start();
    }

    int port() {
      return server.getLocalPort();
    }

    Sha256Hash destination(long minutes) throws Exception {
      return destination.get(minutes, TimeUnit.MINUTES);
    }

    private void acceptLoop() {
      while (!closed) {
        try {
          Socket client = server.accept();
          Socket upstream = new Socket(InetAddress.getLoopbackAddress(), samPort);
          synchronized (open) {
            open.add(client);
            open.add(upstream);
          }
          pump(client, upstream, false);
          pump(upstream, client, true);
        } catch (IOException e) {
          if (!closed) {
            destination.completeExceptionally(e);
          }
          return;
        }
      }
    }

    private void pump(Socket from, Socket to, boolean sniff) {
      Thread t =
          new Thread(
              () -> {
                StringBuilder line = new StringBuilder();
                byte[] buf = new byte[8192];
                try (InputStream in = from.getInputStream();
                    OutputStream out = to.getOutputStream()) {
                  int n;
                  while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                    out.flush();
                    if (sniff && !destination.isDone()) {
                      line.append(new String(buf, 0, n, StandardCharsets.ISO_8859_1));
                      Matcher m = REPLY.matcher(line);
                      if (m.find()) {
                        destination.complete(hashOf(m.group(1)));
                      }
                      if (line.length() > 65536) {
                        line.delete(0, line.length() - 4096);
                      }
                    }
                  }
                } catch (IOException ignored) {
                  // a closed connection ends the relay
                }
              },
              "SamSniffer-pump");
      t.setDaemon(true);
      t.start();
    }

    /** I2P base64 ('-' and '~' instead of '+' and '/') of a destination, hashed with SHA-256. */
    static Sha256Hash hashOf(String i2pBase64) {
      try {
        byte[] dest = Base64.getDecoder().decode(i2pBase64.replace('-', '+').replace('~', '/'));
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(dest);
        StringBuilder hex = new StringBuilder();
        for (byte x : hash) {
          hex.append(String.format(Locale.ROOT, "%02x", x));
        }
        return new Sha256Hash(hex.toString());
      } catch (Exception e) {
        throw new IllegalStateException("not an I2P destination: " + i2pBase64, e);
      }
    }

    @Override
    public void close() {
      closed = true;
      try {
        server.close();
      } catch (IOException ignored) {
        // closing
      }
      synchronized (open) {
        for (Socket s : open) {
          try {
            s.close();
          } catch (IOException ignored) {
            // closing
          }
        }
      }
    }
  }
}
