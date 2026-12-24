/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static com.frostwire.bittorrent.LocalEngine.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.ipfs.FakeNodes;
import com.frostwire.ipfs.IpfsAddress;
import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.AlertListener;
import com.frostwire.jlibtorrent.PeerNetworks;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.frostwire.util.UrlUtils;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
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

  /** Runs when the gateway is asked for one byte, before it answers. */
  private volatile Runnable onProbe = () -> {};

  /** Runs when the node starts to get files. */
  private volatile Runnable onUpload = () -> {};

  /** Whether the gateway only answers that it has the files, so the download stays unfinished. */
  private volatile boolean onlyProbes;

  private static final class Settings implements IpfsTransfers.Policy {
    volatile IpfsAddress gateway;
    volatile IpfsAddress node;
    volatile boolean onlyLocal;
    volatile boolean allowed = true;

    /**
     * Runs after each time the VPN is asked about, which is what every look at the rules ends in.
     */
    volatile Runnable afterAsked = () -> {};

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
      boolean answer = allowed;
      afterAsked.run();
      return answer;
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
      onUpload.run();
      uploaded = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
      String root = uploaded.replaceFirst("(?s).*?filename=\"([^\"%]*).*", "$1");
      exchange.sendResponseHeaders(200, 0);
      exchange
          .getResponseBody()
          .write(("{\"Name\":\"" + root + "\",\"Hash\":\"" + CID + "\"}\n").getBytes());
      return;
    }
    boolean probe = "bytes=0-0".equals(exchange.getRequestHeaders().getFirst("Range"));
    if (probe) {
      onProbe.run();
    }
    Path file = dir.resolve("content").resolve(path.replaceFirst("^/ipfs/" + CID + "/?", ""));
    if (!path.startsWith("/ipfs/" + CID) || !Files.isRegularFile(file)) {
      exchange.sendResponseHeaders(404, -1);
      return;
    }
    if (!probe && onlyProbes) {
      exchange.sendResponseHeaders(503, -1);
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
    return album(name, builder -> {}, seeds);
  }

  private TorrentInfo album(String name, Consumer<TorrentBuilder> more, String... seeds)
      throws Exception {
    Path folder = dir.resolve("content").resolve(name);
    LocalEngine.content(folder.resolve("one.mp3"), SIZE, name.hashCode());
    LocalEngine.content(folder.resolve("cover/two.jpg"), 40_000, 7);
    TorrentBuilder builder = new TorrentBuilder().path(folder.toFile());
    more.accept(builder);
    TorrentInfo ti = TorrentInfo.bdecode(builder.generate().entry().bencode());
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
    addByHand(dl);
  }

  private String addByHand(BTDownload dl) throws Exception {
    CompletableFuture<String> last = new CompletableFuture<>();
    transfers.add(dl, last::complete);
    return last.get(60, TimeUnit.SECONDS);
  }

  /** Updates the web seeds and waits until that is done, whatever came out. */
  private void updateNow(BTDownload dl) throws Exception {
    transfers.updateWebSeeds(dl);
    transfers.awaitWebSeeds();
  }

  /** A torrent of the user's own files, complete from the start. */
  private BTDownload complete(TorrentInfo ti) throws Exception {
    local.engine.download(ti, dir.resolve("content").toFile(), null, null);
    return LocalEngine.Events.next(local.events.finished, ti.name());
  }

  private static Set<String> savedSeedsOf(BTDownload dl) {
    return new LinkedHashSet<>(
        Vectors.string_vector2list(dl.getTorrentHandle().swig().get_resume_data().get_url_seeds()));
  }

  @Test
  void aTorrentIsDownloadedThroughTheLocalGatewayAndAddedToTheNode() throws Exception {
    settings.gateway = node.address();
    settings.node = node.address();
    settings.onlyLocal = true;
    BTDownload dl = download(album("wholeway", PUBLIC, NATIVE), null);

    transfers.updateWebSeeds(dl);

    await(() -> seedsOf(dl).equals(Set.of(localSeed(), NATIVE)), "the public gateway left");
    // Nobody else has it: libtorrent took it from the loopback web seed, SSRF mitigation on
    BTDownload finished = LocalEngine.Events.next(local.events.finished, "wholeway");
    assertTrue(
        new SettingsPack(local.engine.swig().get_settings())
            .getBoolean(settings_pack.bool_types.ssrf_mitigation.swigValue()));

    // At once: on Windows the file on the disk is often not whole yet
    transfers.finished(finished);

    await(() -> CID.equals(IpfsTransfers.cid(dl)), "the CID is kept with the transfer");
    String bytes =
        new String(
            Files.readAllBytes(dir.resolve("content/wholeway/one.mp3")),
            StandardCharsets.ISO_8859_1);
    assertTrue(uploaded.contains(bytes), "the file as it was made");
    assertTrue(uploaded.contains("filename=\"wholeway%2Fcover%2Ftwo.jpg\""));
    assertFalse(uploaded.contains(".pad"));
    await(
        () -> same(dir.resolve("content/wholeway/one.mp3"), dir.resolve("save/wholeway/one.mp3")),
        "the file is on the disk");

    // It finishes again (a recheck, another BTDownload of it): nothing new to add
    long uploads = uploads();
    transfers.finished(finished);
    transfers.finished(finished);
    settle(dl); // by hand it is added again
    assertEquals(uploads + 1, uploads());
  }

  @Test
  void whatLibtorrentHasInMemoryIsOnTheDiskBeforeTheUpload() throws Exception {
    settings.node = node.address();
    BTDownload dl = complete(album("flushed"));
    addByHand(dl); // whatever libtorrent flushes on its own when a torrent finishes is over
    AtomicInteger flushes = new AtomicInteger();
    AtomicInteger beforeTheUpload = new AtomicInteger();
    onUpload = () -> beforeTheUpload.set(flushes.get());
    AlertListener listener =
        new AlertListener() {
          @Override
          public int[] types() {
            return new int[] {AlertType.CACHE_FLUSHED.swig()};
          }

          @Override
          public void alert(Alert<?> alert) {
            flushes.incrementAndGet();
          }
        };
    local.engine.addListener(listener);
    try {
      assertEquals(CID, addByHand(dl));
    } finally {
      local.engine.removeListener(listener);
    }
    assertEquals(1, beforeTheUpload.get());
  }

  private static boolean same(Path one, Path other) {
    try {
      return Files.mismatch(one, other) == -1;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private long uploads() {
    return node.requests.stream().filter(r -> r.startsWith("POST")).count();
  }

  @Test
  void theLocalGatewayJoinsThePublicOnesAndLeavesWhenTurnedOff() throws Exception {
    settings.gateway = node.address();
    onlyProbes = true;
    BTDownload dl = download(album("joins", PUBLIC, MIRROR), null);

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
  }

  @Test
  void aGatewayWithoutTheContentChangesNothing() throws Exception {
    TorrentInfo ti = album("absent", PUBLIC, NATIVE, MIRROR);
    settings.gateway = node.address();
    settings.onlyLocal = true;
    Files.delete(dir.resolve("content/absent/one.mp3"));
    Files.delete(dir.resolve("content/absent/cover/two.jpg"));
    BTDownload dl = download(ti, null);

    updateNow(dl);

    assertFalse(node.requests.isEmpty());
    assertEquals(Set.of(PUBLIC, NATIVE, bare(MIRROR)), seedsOf(dl));
  }

  @Test
  void nothingIsAskedWithoutPermissionOrIpfsWebSeeds() throws Exception {
    BTDownload plain = download(album("plain", MIRROR), null);
    BTDownload ipfs = download(album("off", PUBLIC), null);
    Set<String> before = seedsOf(ipfs);

    transfers.updateWebSeeds(ipfs); // off
    settings.gateway = node.address();
    settings.allowed = false;
    updateNow(ipfs); // VPN-Drop protection
    settings.allowed = true;
    updateNow(plain);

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

      updateNow(dl);
      transfers.finished(dl);
      assertNull(addByHand(dl));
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

  @Test
  void aTorrentWithAnI2pTrackerIsI2pOnlyUnlessMixedModeIsOn() throws Exception {
    settings.gateway = node.address();
    settings.node = node.address();
    BTDownload dl =
        complete(album("eepsite", b -> b.addTracker("http://tracker.i2p/announce"), PUBLIC));
    assertEquals(TorrentNetworkMode.MIXED, dl.getNetworkMode(), "nobody chose I2P only");

    updateNow(dl);
    assertNull(addByHand(dl));
    assertEquals(List.of(), node.requests);

    local.engine.applySettings(
        new SettingsPack().setBoolean(settings_pack.bool_types.allow_i2p_mixed.swigValue(), true));
    assertEquals(CID, addByHand(dl));
  }

  @Test
  void aPrivateTorrentIsNeverAddedNorMentionedToTheGateway() throws Exception {
    settings.gateway = node.address();
    settings.node = node.address();
    TorrentInfo ti = album("members", b -> b.setPrivate(true), PUBLIC);
    SessionManager seeder = LocalEngine.seed(ti, dir.resolve("content").toFile());
    try {
      BTDownload dl = download(ti, null, seeder);
      transfers.finished(LocalEngine.Events.next(local.events.finished, "members"));
      updateNow(dl);
      assertNull(addByHand(dl));
      assertEquals(List.of(), node.requests);
      dl.refreshStatusCache();
      assertTrue(dl.isFinished(true));
      assertFalse(dl.isFinishedPublicTorrent(), "nor offered in the menu");
    } finally {
      seeder.stop();
    }
  }

  @Test
  void theMenuReadsFromMemoryWhetherATorrentCanBeAdded() throws Exception {
    BTDownload unfinished = download(album("half", MIRROR), null);
    assertFalse(unfinished.isFinishedPublicTorrent());
    BTDownload dl = complete(album("whole"));
    assertTrue(dl.isFinishedPublicTorrent());
    TorrentHandle th = dl.getTorrentHandle();
    local.engine.remove(th);
    await(() -> !th.isValid(), "libtorrent has nothing left to say");
    assertTrue(dl.isFinishedPublicTorrent());
  }

  @Test
  void whatChangesWhileTheFilesAreFlushedStopsTheUpload() throws Exception {
    BTDownload dl = complete(album("changed"));
    try (FakeNodes.Http other = new FakeNodes.Http(this::answer)) {
      List<Runnable> changes =
          List.of(
              () -> settings.node = null,
              () -> settings.node = other.address(),
              () -> settings.allowed = false,
              () -> dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));
      for (Runnable change : changes) {
        settings.node = node.address();
        settings.allowed = true;
        // The first look says yes, and then it changes
        settings.afterAsked =
            () -> {
              settings.afterAsked = () -> {};
              change.run();
            };
        assertNull(addByHand(dl));
      }
      assertEquals(List.of(), node.requests);
      assertEquals(List.of(), other.requests);
    }
  }

  @Test
  void whatChangesDuringAProbeStopsTheNextOnesAndTheChange() throws Exception {
    onlyProbes = true;
    String first = "http://127.0.0.1:9/ipfs/" + CID;
    List<BTDownload> torrents =
        List.of(
            download(album("onecontent", first), null),
            download(album("twocontents", first, first + "/x"), null));
    int asked = 0;
    for (BTDownload dl : torrents) {
      Set<String> before = seedsOf(dl);
      List<Runnable> changes =
          List.of(
              () -> settings.gateway = null,
              () -> settings.gateway = IpfsAddress.parse("127.0.0.1:9"),
              () -> settings.onlyLocal = true,
              () -> settings.allowed = false,
              () -> dl.setNetworkMode(TorrentNetworkMode.I2P_ONLY));
      for (Runnable change : changes) {
        settings.gateway = node.address();
        settings.onlyLocal = false;
        settings.allowed = true;
        onProbe = change;
        updateNow(dl);
        assertEquals(++asked, node.requests.size(), "one probe and no more: " + node.requests);
        assertEquals(before, seedsOf(dl));
      }
    }
  }

  /** The web seeds in the torrent's resume file, written anew. */
  private Set<String> writtenSeeds(BTDownload dl) throws Exception {
    Path resume =
        local.engine.resumeDataFile(local.engine.canonicalInfoHash(dl.getTorrentHandle())).toPath();
    Files.deleteIfExists(resume);
    dl.getTorrentHandle().saveResumeData();
    await(() -> !resumeSeeds(resume).isEmpty(), "saved");
    assertNotLeaked(Files.readAllBytes(resume));
    return new HashSet<>(resumeSeeds(resume));
  }

  private static List<String> resumeSeeds(Path resume) {
    try {
      return Vectors.string_vector2list(
          AddTorrentParams.readResumeData(Files.readAllBytes(resume)).swig().get_url_seeds());
    } catch (Exception missingOrBeingWritten) {
      return List.of();
    }
  }

  private void assertNotLeaked(byte[] copy) {
    String gateway = node.address().toString().substring("http://".length());
    assertFalse(new String(copy, StandardCharsets.ISO_8859_1).contains(gateway));
  }

  @Test
  void theGatewayIsNeverWrittenAndTheNextStartHasTheOriginalWebSeeds() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    BTDownload dl = download(album("written", PUBLIC, NATIVE, MIRROR), null);
    Set<String> before = savedSeedsOf(dl);
    updateNow(dl);
    assertEquals(Set.of(localSeed(), NATIVE, bare(MIRROR)), seedsOf(dl));

    assertEquals(before, writtenSeeds(dl));

    local.restart();
    local.engine.restoreDownloads();
    BTDownload again = LocalEngine.Events.next(local.events.added, "written");
    assertEquals(before, savedSeedsOf(again), "from the first moment");
    updateNow(again);
    assertEquals(Set.of(localSeed(), NATIVE, bare(MIRROR)), seedsOf(again));
    assertEquals(before, writtenSeeds(again));
  }

  @Test
  void aTorrentAddedAgainForItsNetworkIsLookedAtAgain() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    BTDownload dl = download(album("readded", PUBLIC, MIRROR), null);
    Set<String> before = savedSeedsOf(dl);
    updateNow(dl);
    changeMode(dl, TorrentNetworkMode.I2P_ONLY, PeerNetworks.I2P_ONLY);

    await(() -> before.equals(savedSeedsOf(dl)), "the gateway left");
    assertEquals(before, writtenSeeds(dl));

    changeMode(dl, TorrentNetworkMode.MIXED, PeerNetworks.AUTO);
    await(() -> seedsOf(dl).equals(Set.of(localSeed(), bare(MIRROR))), "the gateway is back");
  }

  @Test
  void aTorrentIsAddedAgainWithItsOriginalWebSeeds() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    BTDownload dl = download(album("snapshot", PUBLIC, MIRROR), null);
    Set<String> before = savedSeedsOf(dl);
    updateNow(dl);
    assertEquals(Set.of(localSeed(), bare(MIRROR)), seedsOf(dl));

    settings.allowed = false; // so nothing is changed after it was added again
    changeMode(dl, TorrentNetworkMode.CLEARNET_ONLY, PeerNetworks.CLEARNET_ONLY);

    assertEquals(before, savedSeedsOf(dl));
  }

  private static void changeMode(BTDownload dl, TorrentNetworkMode mode, PeerNetworks networks) {
    TorrentHandle old = dl.getTorrentHandle();
    assertTrue(dl.setNetworkMode(mode));
    await(
        () -> dl.getTorrentHandle() != old && dl.getTorrentHandle().peerNetworks() == networks,
        "added again");
  }

  /** A torrent with the gateway in place of its public seed, which can't be added for a while. */
  private BTDownload refusing(FakeTorrentHandle handle, int times) {
    handle.hash = local.engine.canonicalInfoHash(new TorrentInfo(handle.metadata.swigParams()));
    handle.status.setSave_path(dir.toString());
    BTDownload dl = new BTDownload(local.engine, new TorrentHandle(handle));
    local.engine.keepOriginalWebSeeds(
        dl.getTorrentHandle(), List.of(PUBLIC, MIRROR), List.of(localSeed()));
    handle.webSeeds.addAll(List.of(MIRROR, localSeed()));
    handle.refusedWebSeeds = times;
    return dl;
  }

  @Test
  void aWebSeedLibtorrentRefusesIsTriedUntilItTakesItAndNobodyWaitsForIt() throws Exception {
    transfers.changePauseMs = 100;
    FakeTorrentHandle resolving = new FakeTorrentHandle(album("resolving", PUBLIC, MIRROR));
    FakeTorrentHandle other = new FakeTorrentHandle(album("other", PUBLIC, MIRROR));
    transfers.updateWebSeeds(refusing(resolving, 15));
    updateNow(refusing(other, 0));

    assertEquals(List.of(MIRROR, PUBLIC), other.webSeeds);
    assertTrue(resolving.refusedWebSeeds > 6, "nobody waits for the first one");
    assertEquals(List.of(MIRROR), resolving.webSeeds, "the gateway left at once");
    await(() -> resolving.webSeeds.equals(List.of(MIRROR, PUBLIC)), "it was taken in the end");
  }

  @Test
  void aWebSeedIsNoLongerTriedOnceTheOptionsChangeOrTheTorrentGoes() throws Exception {
    transfers.changePauseMs = 1;
    FakeTorrentHandle changed = new FakeTorrentHandle(album("changed", PUBLIC, MIRROR));
    changed.onRefusedWebSeed = () -> settings.gateway = node.address();
    updateNow(refusing(changed, 3));
    settle();
    assertEquals(2, changed.refusedWebSeeds);

    settings.gateway = null;
    FakeTorrentHandle gone = new FakeTorrentHandle(album("gone", PUBLIC, MIRROR));
    gone.onRefusedWebSeed = () -> gone.valid = false;
    updateNow(refusing(gone, 3));
    settle();
    assertEquals(2, gone.refusedWebSeeds);
  }

  @Test
  void aNewUpdateTakesThePlaceOfOneThatIsNotDone() throws Exception {
    transfers.changePauseMs = 100;
    FakeTorrentHandle handle = new FakeTorrentHandle(album("twice", PUBLIC, MIRROR));
    BTDownload dl = refusing(handle, 2);
    updateNow(dl);
    updateNow(dl);
    assertEquals(0, handle.refusedWebSeeds);
    updateNow(dl);
    assertEquals(List.of(MIRROR, PUBLIC), handle.webSeeds);
    handle.webSeeds.remove(PUBLIC);
    Thread.sleep(500);
    transfers.awaitWebSeeds();
    assertEquals(List.of(MIRROR), handle.webSeeds, "no old try is left");
  }

  /** Enough time for a try more, if there is one. */
  private void settle() throws Exception {
    Thread.sleep(300);
    transfers.awaitWebSeeds();
  }

  @Test
  void aTorrentNeverChangedIsExportedAsLibtorrentDoes() throws Exception {
    settings.gateway = node.address();
    try (FakeNodes.Http cdn = new FakeNodes.Http(e -> e.sendResponseHeaders(503, -1));
        FakeNodes.Http mirror =
            new FakeNodes.Http(
                exchange -> {
                  exchange.getResponseHeaders().set("Location", cdn.address() + "/x/y");
                  exchange.sendResponseHeaders(302, -1);
                })) {
      BTDownload dl =
          download(
              album("untouched", mirror.address() + "/a/", PUBLIC.replace("/ipfs/", "/")), null);
      TorrentHandle th = dl.getTorrentHandle();
      await(() -> !cdn.requests.isEmpty(), "libtorrent has a web seed that isn't the torrent's");
      updateNow(dl);
      BTDownload changed = download(album("changedone", PUBLIC), null);
      updateNow(changed);
      assertTrue(seedsOf(changed).contains(localSeed()));

      assertEquals(th.makeMagnetUri(), dl.magnetUri());
      Path saved = local.engine.resumeTorrentFile(local.engine.canonicalInfoHash(th)).toPath();
      Files.delete(saved);
      local.engine.ensureResumeTorrentFile(th);
      assertArrayEquals(
          Vectors.byte_vector2bytes(th.torrentFileWithHashes().toEntry().swig().bencode()),
          Files.readAllBytes(saved));
    }
  }

  @Test
  void aMagnetWithAWrongHashNextToTheRightOneDoesNotGetTheGateway() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    TorrentInfo ti = album("mixedup", PUBLIC);
    BTDownload dl = download(ti, null);
    updateNow(dl);
    assertEquals(Set.of(localSeed()), seedsOf(dl));

    String right = "xt=urn:btmh:1220" + ti.infoHashV2().toHex();
    for (String hashes : List.of(right, "xt=urn:btih:" + "ab".repeat(20) + "&" + right)) {
      byte[] fetched =
          local.engine.fetchMagnet("magnet:?" + hashes, 10, dir.resolve("tmp").toFile());
      assertNotLeaked(fetched);
      assertTrue(new String(fetched, StandardCharsets.ISO_8859_1).contains(PUBLIC), hashes);
    }
  }

  @Test
  void aTorrentTheEngineForgotIsNotExportedWithTheGateway() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    TorrentInfo ti = album("forgotten", PUBLIC, MIRROR);
    BTDownload dl = download(ti, null);
    Set<String> before = savedSeedsOf(dl);
    updateNow(dl);
    assertEquals(Set.of(localSeed(), PUBLIC, bare(MIRROR)), seedsOf(dl));
    TorrentHandle th = dl.getTorrentHandle();
    String hash = local.engine.canonicalInfoHash(ti);

    // What a removal does between libtorrent's answer and the question for the originals
    local.engine.untrackDownload(hash, dl);
    local.events.updated.forEach(same -> local.engine.untrackDownload(hash, same));
    local.events.finished.forEach(same -> local.engine.untrackDownload(hash, same));
    assertNull(local.engine.originalWebSeeds(th));

    assertEquals(before, savedOriginal(dl.magnetUri()));
    assertNotLeaked(dl.magnetUri().getBytes(StandardCharsets.UTF_8));
    assertNotLeaked(UrlUtils.decode(dl.magnetUri()).getBytes(StandardCharsets.UTF_8));
    assertEquals(before, writtenSeeds(dl));
    Path saved = local.engine.resumeTorrentFile(hash).toPath();
    Files.delete(saved);
    local.engine.ensureResumeTorrentFile(th);
    byte[] fetched =
        local.engine.fetchMagnet(
            "magnet:?xt=urn:btmh:1220" + ti.infoHashV2().toHex(), 10, dir.resolve("tmp").toFile());
    for (byte[] copy : List.of(Files.readAllBytes(saved), fetched)) {
      assertNotLeaked(copy);
      assertTrue(new String(copy, StandardCharsets.ISO_8859_1).contains(PUBLIC));
    }
  }

  @Test
  void aLinkIsRefusedInsideTheTorrentAndAllowedAboveIt() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("inner");
    Path above = dir.resolve("above");
    try {
      Files.createSymbolicLink(above, dir.resolve("content"));
    } catch (IOException | UnsupportedOperationException e) {
      org.junit.jupiter.api.Assumptions.abort("no symbolic links here");
    }
    local.engine.download(ti, above.toFile(), null, null);
    BTDownload dl = LocalEngine.Events.next(local.events.finished, "inner");
    assertEquals(CID, addByHand(dl));

    // To another file of the same torrent, which the user may not have selected
    Path one = dir.resolve("content/inner/one.mp3");
    Files.move(one, one.resolveSibling("private.mp3"));
    Files.createSymbolicLink(one, one.resolveSibling("private.mp3"));
    assertNull(addByHand(dl));
    Files.delete(one);
    Files.move(one.resolveSibling("private.mp3"), one);
    Path cover = dir.resolve("content/inner/cover");
    Files.move(cover, cover.resolveSibling("private"));
    Files.createSymbolicLink(cover, cover.resolveSibling("private"));
    assertNull(addByHand(dl), "a folder on the way");
    assertEquals(1, uploads());
  }

  @Test
  void aFileNoLongerSelectedStopsTheUpload() throws Exception {
    settings.node = node.address();
    BTDownload dl = complete(album("deselected"));
    TorrentHandle th = dl.getTorrentHandle();
    AtomicInteger asked = new AtomicInteger();
    settings.afterAsked =
        () -> {
          if (asked.incrementAndGet() == 3) { // connected
            th.filePriority(0, Priority.IGNORE);
            await(() -> th.filePriorities()[0] == Priority.IGNORE, "deselected");
          }
        };
    assertNull(addByHand(dl));
    assertEquals(3, asked.get(), "the next look saw the selection");
    settings.afterAsked = () -> {};
    assertEquals(CID, addByHand(dl), "without that file");
  }

  @Test
  void theFilesAreTakenFromWhereTheyAreNow() throws Exception {
    settings.node = node.address();
    BTDownload dl = complete(album("relocated"));
    Path elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
    dl.getTorrentHandle().moveStorage(elsewhere.toString());
    await(() -> Files.exists(elsewhere.resolve("relocated/one.mp3")), "moved");
    await(
        () -> elsewhere.toString().equals(dl.getTorrentHandle().savePath()), "libtorrent says so");
    // Another file of the same size where it was
    LocalEngine.content(dir.resolve("content/relocated/one.mp3"), SIZE, 1);
    LocalEngine.content(dir.resolve("content/relocated/cover/two.jpg"), 40_000, 1);

    assertEquals(CID, addByHand(dl));

    String bytes =
        new String(
            Files.readAllBytes(elsewhere.resolve("relocated/one.mp3")),
            StandardCharsets.ISO_8859_1);
    assertTrue(uploaded.contains(bytes));
  }

  @Test
  void theLogHasNoAddressesCidsOrPaths() throws Exception {
    List<String> logged = new CopyOnWriteArrayList<>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            logged.add(record.getMessage() + " " + record.getThrown());
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    List<Logger> loggers =
        List.of(Logger.getLogger("IpfsTransfers"), Logger.getLogger("IpfsGateway"));
    loggers.forEach(logger -> logger.addHandler(handler));
    try {
      onlyProbes = true;
      settings.gateway = node.address();
      updateNow(download(album("logged", PUBLIC), null));
      settings.gateway = IpfsAddress.parse("127.0.0.1:9");
      updateNow(download(album("unreachable", PUBLIC), null));

      BTDownload dl = complete(album("shared"));
      settings.node = IpfsAddress.parse("127.0.0.1:9");
      assertNull(addByHand(dl));
      settings.node = node.address();
      assertEquals(CID, addByHand(dl));
      Files.delete(dir.resolve("content/shared/one.mp3"));
      assertNull(addByHand(dl));
    } finally {
      loggers.forEach(logger -> logger.removeHandler(handler));
    }
    assertTrue(logged.size() >= 5, logged.toString());
    for (String line : logged) {
      assertTrue(line.endsWith(" null"), "no exception, whose message says it: " + line);
      for (String secret : List.of("127.0.0.1", CID, "shared", dir.getFileName().toString())) {
        assertFalse(line.contains(secret), line);
      }
    }
  }

  @Test
  void whereAWebSeedRedirectsToIsNotTakenForAWebSeed() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    AtomicReference<String> target = new AtomicReference<>();
    try (FakeNodes.Http cdn = new FakeNodes.Http(e -> e.sendResponseHeaders(503, -1));
        FakeNodes.Http mirror =
            new FakeNodes.Http(
                exchange -> {
                  exchange.getResponseHeaders().set("Location", target.get());
                  exchange.sendResponseHeaders(302, -1);
                })) {
      // An IPFS one, the kind this class changes
      target.set(cdn.address() + "/ipfs/" + CID + "/signed");
      String seed = mirror.address() + "/files/";
      BTDownload dl = download(album("redirected", seed, PUBLIC), null);
      await(
          () -> seedsOf(dl).stream().anyMatch(url -> url.startsWith(cdn.address().toString())),
          "libtorrent lists where it was sent");

      updateNow(dl);
      settings.gateway = null;
      updateNow(dl);

      Set<String> saved = new LinkedHashSet<>();
      savedSeedsOf(dl).forEach(url -> saved.add(bare(url)));
      assertEquals(Set.of(bare(seed), PUBLIC), saved);
      assertFalse(dl.magnetUri().contains("ws=" + UrlUtils.encode(cdn.address().toString())));
    }
  }

  @Test
  void noCopyOfTheTorrentCarriesTheUsersGateway() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    settings.onlyLocal = true;
    TorrentInfo ti = album("exported", b -> b.addTracker("http://127.0.0.1:9/a"), PUBLIC, MIRROR);
    BTDownload dl = download(ti, null);
    String before = dl.magnetUri();
    updateNow(dl);
    assertEquals(Set.of(localSeed(), bare(MIRROR)), seedsOf(dl));

    String magnet = dl.magnetUri();
    List<String> seeds =
        Vectors.string_vector2list(AddTorrentParams.parseMagnetUri(magnet).swig().get_url_seeds());
    assertEquals(savedOriginal(before), new HashSet<>(seeds));
    assertEquals(2, seeds.size());
    assertTrue(magnet.contains("&tr="));

    String gateway = node.address().toString().substring("http://".length());
    byte[] fetched = local.engine.fetchMagnet(magnet, 10, dir.resolve("tmp").toFile());
    // The .torrent the engine writes again when its copy is missing
    Path saved = local.engine.resumeTorrentFile(local.engine.canonicalInfoHash(ti)).toPath();
    byte[] first = Files.readAllBytes(saved);
    Files.delete(saved);
    local.engine.ensureResumeTorrentFile(dl.getTorrentHandle());
    byte[] file = Files.readAllBytes(saved);
    for (byte[] copy : List.of(fetched, first, file)) {
      assertFalse(new String(copy, StandardCharsets.ISO_8859_1).contains(gateway));
    }
    assertTrue(new String(file, StandardCharsets.ISO_8859_1).contains(PUBLIC));

    settings.gateway = null;
    updateNow(dl);
    assertEquals(savedOriginal(before), savedOriginal(dl.magnetUri()));
  }

  private static Set<String> savedOriginal(String magnet) {
    return new HashSet<>(
        Vectors.string_vector2list(AddTorrentParams.parseMagnetUri(magnet).swig().get_url_seeds()));
  }

  @Test
  void onlyASelectedFileIsAskedFor() throws Exception {
    onlyProbes = true;
    settings.gateway = node.address();
    TorrentInfo ti = album("chosen", PUBLIC);
    boolean[] selection = new boolean[ti.numFiles()];
    BTDownload none = download(ti, selection);
    updateNow(none);
    assertEquals(List.of(), node.requests, "nothing is selected");

    int last = -1;
    for (int i = 0; i < ti.numFiles(); i++) {
      if (!ti.files().padFileAt(i)) {
        last = i;
      }
    }
    TorrentHandle th = none.getTorrentHandle();
    int chosen = last;
    th.filePriority(chosen, Priority.FOUR);
    await(() -> th.filePriorities()[chosen] == Priority.FOUR, "selected");
    updateNow(none);
    String name = ti.files().fileName(chosen);
    assertTrue(node.requests.get(0).endsWith("/" + name), node.requests.toString());
  }

  @Test
  void eachNodeGetsAFinishedTorrentOnceAndAgainAfterItWasRemoved() throws Exception {
    settings.node = node.address();
    TorrentInfo ti = album("again");
    SessionManager seeder = LocalEngine.seed(ti, dir.resolve("content").toFile());
    try (FakeNodes.Http other = new FakeNodes.Http(this::answer)) {
      BTDownload dl = finishedDownload(ti, seeder);
      transfers.finished(dl);
      transfers.finished(dl);
      await(() -> IpfsTransfers.cid(dl) != null, "added");
      settings.node = other.address();
      transfers.finished(dl);
      await(() -> !other.requests.isEmpty(), "the other node doesn't have it");
      settle(dl);
      assertEquals(1, uploads());

      settings.node = node.address();
      dl.remove(true, true);
      await(() -> !dl.getTorrentHandle().isValid(), "removed");
      await(() -> !Files.exists(dir.resolve("save/again/one.mp3")), "deleted");
      local.events.clear();
      BTDownload anew = finishedDownload(ti, seeder);
      assertNull(IpfsTransfers.cid(anew));
      transfers.finished(anew);
      await(() -> uploads() == 2, "downloaded again, added again");
    } finally {
      seeder.stop();
    }
  }

  private BTDownload finishedDownload(TorrentInfo ti, SessionManager seeder) throws Exception {
    local.engine.download(ti, dir.resolve("save").toFile(), null, LocalEngine.peers(seeder));
    return LocalEngine.Events.next(local.events.finished, ti.name());
  }

  @Test
  void aFolderReplacedByALinkIsNotFollowed() throws Exception {
    settings.node = node.address();
    BTDownload dl = complete(album("linked"));
    Path inside = dir.resolve("content/linked/cover");
    Path elsewhere = dir.resolve("elsewhere");
    Files.move(inside, elsewhere);
    try {
      Files.createSymbolicLink(inside, elsewhere);
    } catch (IOException | UnsupportedOperationException e) {
      org.junit.jupiter.api.Assumptions.abort("no symbolic links here");
    }
    assertNull(addByHand(dl));

    Files.delete(inside);
    Files.move(elsewhere, inside);
    Path top = dir.resolve("content/linked");
    Files.move(top, elsewhere);
    Files.createSymbolicLink(top, elsewhere);
    assertNull(addByHand(dl), "nor the torrent's own folder");
    assertEquals(List.of(), node.requests);

    Files.delete(top);
    Files.move(elsewhere, top);
    assertEquals(CID, addByHand(dl));
  }
}
