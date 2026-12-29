/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.desktop.DesktopPlatform;
import com.frostwire.gui.bittorrent.BittorrentDownload.MetadataLoader;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.platform.Platforms;
import com.frostwire.util.Bencode;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Adding a transfer asked for its license metadata on the EDT, which went through jlibtorrent, the
 * resume file and a bdecode of the .torrent there (Icebase #477fa2478cf3). The lookup must run on
 * the loader's executor, never on the thread asking.
 */
class MetadataLoaderTest {
  @BeforeAll
  static void setPlatform() {
    Platforms.set(new DesktopPlatform());
  }

  private final List<Runnable> queued = new ArrayList<>();
  private final AtomicInteger lookups = new AtomicInteger();

  @Test
  void openingAnotherAlbumKeepsEachTipWithItsTorrent(@TempDir Path dir) throws Exception {
    File folder = Files.createDirectory(dir.resolve("torrents")).toFile();
    File first = new File(folder, "album.torrent");
    Files.write(first.toPath(), album("https://example.org/one"));
    File opened =
        Files.write(dir.resolve("album.torrent"), album("https://example.org/two")).toFile();

    File second = BTDownloadMediator.copyTorrent(opened, folder);

    assertEquals(new File(folder, "album (1).torrent"), second);
    assertEquals(second, BTDownloadMediator.copyTorrent(opened, folder));
    assertEquals(
        "https://example.org/one",
        BittorrentDownload.readMetadata(new TorrentInfo(first), "album")
            .paymentOptions()
            .paypalUrl);
    assertEquals(
        "https://example.org/two",
        BittorrentDownload.readMetadata(new TorrentInfo(second), "album")
            .paymentOptions()
            .paypalUrl);
  }

  private static byte[] album(String tip) {
    return Bencode.encode(
        Map.of(
            "info",
            Map.of(
                "name",
                "album",
                "length",
                1L,
                "piece length",
                16384L,
                "pieces",
                "0123456789abcdefghij",
                "paymentOptions",
                Map.of("paymentOptions", Map.of("paypalUrl", tip)))));
  }

  @Test
  void theLookupRunsOnTheExecutorNotOnTheCaller() {
    MetadataLoader.Loaded result = new MetadataLoader.Loaded(null, null);
    MetadataLoader loader = loader(result);

    assertNull(loader.get(), "nothing is loaded yet");
    assertEquals(0, lookups.get(), "the caller must not look up the metadata itself");
    assertEquals(1, queued.size());

    queued.remove(0).run();
    assertEquals(1, lookups.get());
    assertSame(result, loader.get());
    assertTrue(queued.isEmpty(), "loaded metadata is not looked up again");
  }

  @Test
  void aRunningOrRecentLookupIsNotStartedAgain() {
    MetadataLoader loader = loader(null); // the .torrent can't be read yet

    loader.get();
    loader.get();
    loader.get();
    assertEquals(1, queued.size(), "one lookup at a time");

    queued.remove(0).run();
    loader.get();
    assertTrue(queued.isEmpty(), "an unreadable .torrent is looked up again only after the gate");
  }

  private MetadataLoader loader(MetadataLoader.Loaded result) {
    return new MetadataLoader(
        queued::add,
        () -> {
          lookups.incrementAndGet();
          return result;
        });
  }
}
