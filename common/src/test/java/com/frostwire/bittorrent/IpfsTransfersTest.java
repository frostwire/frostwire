/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.ipfs.FakeNodes;
import com.frostwire.ipfs.IpfsAddress;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** IPFS web seeds and uploads with a real libtorrent session and servers on 127.0.0.1. */
@Timeout(120)
class IpfsTransfersTest {
  private static final String CID = "QmdfTbBqBPQ7VNxZEYEj14VmRuZBkqFbiwReogJgS1zR1n";
  private static final String PUBLIC = "http://127.0.0.1:9/ipfs/" + CID;
  private static final String NATIVE = "ipfs://" + CID;
  private static final String MIRROR = "http://127.0.0.1:9/mirror/";
  private static final int SIZE = 300_000;

  @TempDir Path dir;
  private LocalEngine local;
  private FakeNodes.Http node;
  private final Settings settings = new Settings();
  private final IpfsTransfers transfers = new IpfsTransfers(settings);
  private volatile String uploaded;

  private static final class Settings implements IpfsTransfers.Policy {
    volatile IpfsAddress gateway;
    volatile IpfsAddress node;
    volatile boolean onlyLocal;
    volatile boolean allowed = true;

    @Override
    public IpfsAddress gateway() {
      return gateway;
    }

    @Override
    public boolean onlyLocalGateway() {
      return onlyLocal;
    }

    @Override
    public IpfsAddress node() {
      return node;
    }

    @Override
    public boolean networkAllowed() {
      return allowed;
    }
  }

  @BeforeEach
  void start() throws Exception {
    local = LocalEngine.start(dir);
    node = new FakeNodes.Http(this::answer);
  }

  @AfterEach
  void stop() {
    node.close();
    local.close();
  }

  /** A gateway that has {@code CID/<torrent path>}, and the RPC interface, on one port. */
  private void answer(HttpExchange exchange) throws IOException {
    String path = exchange.getRequestURI().getPath();
    if (path.equals("/api/v0/add")) {
      uploaded = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
      String root = uploaded.replaceFirst("(?s).*?filename=\"([^\"%]*).*", "$1");
      exchange.sendResponseHeaders(200, 0);
      exchange
          .getResponseBody()
          .write(("{\"Name\":\"" + root + "\",\"Hash\":\"" + CID + "\"}\n").getBytes());
      return;
    }
    Path file = dir.resolve("content").resolve(path.replaceFirst("^/ipfs/" + CID + "/?", ""));
    if (!path.startsWith("/ipfs/" + CID) || !Files.isRegularFile(file)) {
      exchange.sendResponseHeaders(404, -1);
      return;
    }
    byte[] content = Files.readAllBytes(file);
    String[] range =
        exchange.getRequestHeaders().getFirst("Range").replace("bytes=", "").split("-");
    int from = Integer.parseInt(range[0]);
    int to = Math.min(Integer.parseInt(range[1]), content.length - 1);
    exchange
        .getResponseHeaders()
        .set("Content-Range", "bytes " + from + "-" + to + "/" + content.length);
    exchange.sendResponseHeaders(206, to - from + 1);
    exchange.getResponseBody().write(content, from, to - from + 1);
  }

  private TorrentInfo album(String name, String... seeds) throws Exception {
    Path folder = dir.resolve("content").resolve(name);
    LocalEngine.content(folder.resolve("one.mp3"), SIZE, name.hashCode());
    LocalEngine.content(folder.resolve("cover/two.jpg"), 40_000, 7);
    TorrentInfo ti = LocalEngine.torrent(folder.toFile(), null);
    for (String seed : seeds) {
      ti.addUrlSeed(seed);
    }
    return ti;
  }

  private BTDownload download(TorrentInfo ti, boolean[] selection, SessionManager... seeders)
      throws Exception {
    local.engine.download(ti, dir.resolve("save").toFile(), selection, LocalEngine.peers(seeders));
    return LocalEngine.Events.next(local.events.added, ti.name());
  }

  private static Set<String> seedsOf(BTDownload dl) {
    Set<String> seeds = new LinkedHashSet<>();
    for (String url : dl.getTorrentHandle().urlSeeds()) {
      seeds.add(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
    }
    return seeds;
  }

  private static String bare(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private String localSeed() {
    return node.address() + "/ipfs/" + CID;
  }

  /** Runs what was queued before, and one more look, so nothing is still coming. */
  private void settle(BTDownload dl) throws Exception {
    CompletableFuture<String> last = new CompletableFuture<>();
    transfers.add(dl, last::complete);
    last.get(60, TimeUnit.SECONDS);
  }

  @Test
  void aTorrentIsDownloadedThroughTheLocalGatewayAndAddedToTheNode() throws Exception {
    settings.gateway = node.address();
    settings.node = node.address();
    settings.onlyLocal = true;
    BTDownload dl = download(album("wholeway", PUBLIC, NATIVE), null);

    transfers.updateWebSeeds(dl);

    await(() -> seedsOf(dl).equals(Set.of(localSeed())), "only the local gateway is left");
    // Nobody else has it: libtorrent took it from the loopback web seed, SSRF mitigation on
    BTDownload finished = LocalEngine.Events.next(local.events.finished, "wholeway");
    assertEquals(
        -1,
        Files.mismatch(
            dir.resolve("content/wholeway/one.mp3"), dir.resolve("save/wholeway/one.mp3")));
    assertTrue(
        new SettingsPack(local.engine.swig().get_settings())
            .getBoolean(settings_pack.bool_types.ssrf_mitigation.swigValue()));

    transfers.finished(finished);

    await(() -> CID.equals(IpfsTransfers.cid(dl)), "the CID is kept with the transfer");
    String bytes =
        new String(
            Files.readAllBytes(dir.resolve("content/wholeway/one.mp3")),
            StandardCharsets.ISO_8859_1);
    assertTrue(uploaded.contains(bytes), "the file as it was made");
    assertTrue(uploaded.contains("filename=\"wholeway%2Fcover%2Ftwo.jpg\""));
    assertFalse(uploaded.contains(".pad"));

    // It finishes again (a recheck, another BTDownload of it): nothing new to add
    long uploads = uploads();
    transfers.finished(finished);
    transfers.finished(finished);
    settle(dl); // by hand it is added again
    assertEquals(uploads + 1, uploads());
  }

  private long uploads() {
    return node.requests.stream().filter(r -> r.startsWith("POST")).count();
  }

  @Test
  void theLocalGatewayJoinsThePublicOnesAndLeavesWhenTurnedOff() throws Exception {
    settings.gateway = node.address();
    TorrentInfo ti = album("joins", PUBLIC, MIRROR);
    // Paused with nothing wanted, so it stays as it is
    BTDownload dl = download(ti, new boolean[ti.numFiles()]);

    transfers.updateWebSeeds(dl);
    await(
        () -> seedsOf(dl).equals(Set.of(localSeed(), PUBLIC, bare(MIRROR))),
        "the local gateway joined");

    settings.onlyLocal = true;
    transfers.updateWebSeeds(dl);
    await(() -> seedsOf(dl).equals(Set.of(localSeed(), bare(MIRROR))), "the public one left");

    settings.gateway = null;
    transfers.updateWebSeeds(dl);
    await(() -> seedsOf(dl).equals(Set.of(PUBLIC, bare(MIRROR))), "all is as it was");
    await(
        () -> dl.getExtra().keySet().stream().noneMatch(k -> k.startsWith("ipfs_seeds")),
        "nothing left to undo");
  }

  @Test
  void aGatewayWithoutTheContentOnlyDropsTheNativeWebSeed() throws Exception {
    TorrentInfo ti = album("absent", PUBLIC, NATIVE, MIRROR);
    settings.gateway = node.address();
    settings.onlyLocal = true;
    Files.delete(dir.resolve("content/absent/one.mp3"));
    Files.delete(dir.resolve("content/absent/cover/two.jpg"));
    BTDownload dl = download(ti, null);

    transfers.updateWebSeeds(dl);

    await(() -> !node.requests.isEmpty(), "the gateway was asked");
    await(() -> seedsOf(dl).equals(Set.of(PUBLIC, bare(MIRROR))), "the public ones stay");
  }

  @Test
  void nothingIsAskedWithoutPermissionOrIpfsWebSeeds() throws Exception {
    BTDownload plain = download(album("plain", MIRROR), null);
    BTDownload ipfs = download(album("off", PUBLIC), null);
    Set<String> before = seedsOf(ipfs);

    transfers.updateWebSeeds(ipfs); // off
    settings.gateway = node.address();
    settings.allowed = false;
    transfers.updateWebSeeds(ipfs); // VPN-Drop protection
    Thread.sleep(500);
    settings.allowed = true;
    transfers.updateWebSeeds(plain);
    Thread.sleep(500);

    assertEquals(List.of(), node.requests);
    assertEquals(before, seedsOf(ipfs));
  }

  @Test
  void anI2pOnlyTorrentIsNeverMentionedToTheNode() throws Exception {
    settings.gateway = node.address();
    settings.node = node.address();
    TorrentInfo ti = album("hidden", PUBLIC, NATIVE);
    SessionManager seeder = LocalEngine.seed(ti, dir.resolve("content").toFile());
    try {
      BTDownload dl = download(album("hidden", PUBLIC, NATIVE), null, seeder);
      LocalEngine.Events.next(local.events.finished, "hidden");
      assertTrue(dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));

      transfers.updateWebSeeds(dl);
      transfers.finished(dl);
      CompletableFuture<String> byHand = new CompletableFuture<>();
      transfers.add(dl, cid -> byHand.complete(String.valueOf(cid)));

      assertEquals("null", byHand.get(60, TimeUnit.SECONDS));
      Thread.sleep(500);
      assertEquals(List.of(), node.requests);
      assertNull(IpfsTransfers.cid(dl));
    } finally {
      seeder.stop();
    }
  }

  @Test
  void onlySelectedFilesAreAdded() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("some");
    SessionManager seeder = LocalEngine.seed(ti, dir.resolve("content").toFile());
    try {
      boolean[] selection = new boolean[ti.numFiles()];
      for (int i = 0; i < ti.numFiles(); i++) {
        selection[i] = ti.files().filePath(i).endsWith("two.jpg");
      }
      download(ti, selection, seeder);
      BTDownload dl = LocalEngine.Events.next(local.events.finished, "some");

      transfers.finished(dl);

      await(() -> IpfsTransfers.cid(dl) != null, "added");
      assertTrue(uploaded.contains("some%2Fcover%2Ftwo.jpg"));
      assertFalse(uploaded.contains("one.mp3"));
    } finally {
      seeder.stop();
    }
  }

  @Test
  void whatWasNotDownloadedNowIsOnlyAddedByHand() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("mine");
    // The user's own files, complete from the start, as every finished torrent is at startup
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.finished, "mine");

    transfers.finished(dl);
    settings.allowed = false;
    settle(dl);
    assertEquals(0, uploads(), "not on its own, and not while VPN-Drop protection forbids it");

    settings.allowed = true;
    CompletableFuture<String> cid = new CompletableFuture<>();
    transfers.add(dl, cid::complete);
    assertEquals(CID, cid.get(60, TimeUnit.SECONDS));
    assertEquals(1, uploads());

    settings.node = null;
    transfers.finished(dl);
    settle(dl);
    assertEquals(1, uploads(), "turned off");
  }

  @Test
  void theCidSurvivesARestart() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("kept");
    local.engine.download(
        LocalEngine.torrentFile(ti, dir.resolve("in/kept.torrent")),
        dir.resolve("content").toFile(),
        null);
    BTDownload dl = LocalEngine.Events.next(local.events.finished, "kept");
    settle(dl);
    assertEquals(CID, IpfsTransfers.cid(dl));
    String hash = local.engine.canonicalInfoHash(ti);
    await(
        () ->
            CID.equals(LocalEngine.resumeExtra(local.engine.resumeDataFile(hash)).get("ipfs_cid")),
        "saved");

    local.restart();
    local.engine.restoreDownloads();

    assertEquals(CID, IpfsTransfers.cid(LocalEngine.Events.next(local.events.added, "kept")));
  }

  @Test
  void aFileMissingFromTheDiskOrARemovedTorrentIsNotAdded() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("moved");
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.finished, "moved");
    Files.delete(dir.resolve("content/moved/one.mp3"));
    settle(dl);
    assertNull(IpfsTransfers.cid(dl));

    TorrentHandle th = dl.getTorrentHandle();
    local.engine.remove(th);
    await(() -> !th.isValid(), "removed");
    transfers.updateWebSeeds(dl);
    settle(dl);
    assertEquals(0, uploads());
  }

  /** Web seeds as libtorrent keeps them: a removed one that is being resolved blocks its add. */
  private static class ListedSeeds implements IpfsTransfers.Seeds {
    final List<String> order = new ArrayList<>();
    final Set<String> resolving = new LinkedHashSet<>();
    int blockedAdds;

    ListedSeeds(String... urls) {
      order.addAll(List.of(urls));
    }

    @Override
    public Set<String> urls() {
      return new LinkedHashSet<>(order);
    }

    @Override
    public void add(String url) {
      if (resolving.contains(url)) {
        if (++blockedAdds == 3) {
          resolving.clear();
        }
        return;
      }
      order.add(url);
    }

    @Override
    public void remove(String url) {
      order.remove(url);
    }
  }

  @Test
  void theLocalWebSeedGoesFirstInLibtorrentsList() throws Exception {
    ListedSeeds seeds = new ListedSeeds("a", "b", "c");
    IpfsTransfers.change(seeds, seeds.urls(), List.of("local", "a", "c"), 1);
    assertEquals(List.of("local", "a", "c"), seeds.order);
  }

  @Test
  void aWebSeedThatIsBeingResolvedComesBackToo() throws Exception {
    ListedSeeds seeds = new ListedSeeds("a", "b");
    seeds.resolving.add("a");
    IpfsTransfers.change(seeds, seeds.urls(), List.of("local", "a", "b"), 1);
    assertEquals(Set.of("local", "a", "b"), seeds.urls());
    assertEquals("local", seeds.order.get(0));
  }

  @Test
  void droppingWebSeedsLeavesTheOthersConnected() throws Exception {
    List<String> removed = new ArrayList<>();
    ListedSeeds seeds =
        new ListedSeeds("a", "b") {
          @Override
          public void remove(String url) {
            removed.add(url);
            super.remove(url);
          }
        };
    IpfsTransfers.change(seeds, seeds.urls(), List.of("b"), 1);
    assertEquals(List.of("a"), removed);
    assertEquals(List.of("b"), seeds.order);
  }
}
