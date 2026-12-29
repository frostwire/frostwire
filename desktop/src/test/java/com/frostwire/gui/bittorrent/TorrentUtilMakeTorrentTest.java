/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.desktop.DesktopPlatform;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.platform.Platforms;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A finished download that can't be seeded used to leave the Transfers list all the same, without a
 * word.
 */
class TorrentUtilMakeTorrentTest {
  @TempDir private Path dir;

  private final List<String> reasons = new ArrayList<>();
  private final List<TorrentUtil.MadeTorrent> seeded = new ArrayList<>();

  @BeforeAll
  static void setPlatform() {
    Platforms.set(new DesktopPlatform());
  }

  private void share(Path file, Path torrentsFolder) {
    TorrentUtil.makeOrReport(
        () ->
            TorrentUtil.makeTorrent(
                file.toFile(), torrentsFolder.toFile(), TorrentType.HYBRID, null),
        seeded::add,
        reasons::add);
  }

  private void assertOnlyReported(String reason) {
    assertEquals(List.of(), seeded);
    assertEquals(1, reasons.size());
    assertTrue(reasons.get(0).contains(reason), reasons.get(0));
  }

  @Test
  void makingTwoTorrentsWithTheSameNameKeepsBoth() throws IOException {
    Path song = dir.resolve("song");
    Path folder = dir.resolve("torrents");
    share(Files.write(song, new byte[40000]), folder);
    share(Files.write(song, new byte[50000]), folder);
    assertEquals(40000, new TorrentInfo(seeded.get(0).torrentFile()).totalSize());
    assertEquals(folder.resolve("song (1).torrent").toFile(), seeded.get(1).torrentFile());
    assertEquals(50000, new TorrentInfo(seeded.get(1).torrentFile()).totalSize());
  }

  @Test
  void aFileIsSeededFromTheTorrentThatWasSaved() throws IOException {
    Path song = Files.write(dir.resolve("song.mp3"), new byte[40_000]);
    Path torrents = dir.resolve("made/when/missing");

    share(song, torrents);

    assertEquals(List.of(), reasons);
    File saved = seeded.get(0).torrentFile();
    assertEquals(torrents.resolve("song.mp3.torrent").toFile(), saved);
    assertEquals("song.mp3", new TorrentInfo(saved).name());
    assertEquals(40_000, seeded.get(0).torrent().totalSize());
  }

  @Test
  void anEmptyFileIsReported() throws IOException {
    share(Files.createFile(dir.resolve("empty.mp3")), dir.resolve("torrents"));

    assertOnlyReported("The file or folder is empty.");
    assertFalse(Files.exists(dir.resolve("torrents")), "nothing to save");
  }

  @Test
  void aFolderWithOnlyEmptyFilesIsReported() throws IOException {
    Path album = Files.createDirectory(dir.resolve("album"));
    Files.createFile(album.resolve("empty.mp3"));

    share(album, dir.resolve("torrents"));

    assertOnlyReported("The file or folder is empty.");
  }

  @Test
  void aMissingFileIsReported() {
    share(dir.resolve("gone.mp3"), dir.resolve("torrents"));

    assertOnlyReported("no longer exists");
  }

  @Test
  void aTorrentThatCannotBeSavedIsReported() throws IOException {
    Path song = Files.write(dir.resolve("song.mp3"), new byte[40_000]);
    Path notAFolder = Files.createFile(dir.resolve("torrents"));

    share(song, notAFolder);

    assertOnlyReported(notAFolder.toString());
  }

  @Test
  void aFileThatCannotBeReadIsReported() throws IOException {
    Path song = Files.write(dir.resolve("song.mp3"), new byte[40_000]);
    assumeTrue(
        song.toFile().setReadable(false) && !Files.isReadable(song), "not on Windows, not as root");

    share(song, dir.resolve("torrents"));

    assertEquals(List.of(), seeded);
    assertEquals(1, reasons.size());
  }

  /** The engine gets the torrent on another thread and can refuse it: the row waits for its yes. */
  @Test
  void theRowOfTheDownloadIsRemovedOnlyOnceTheEngineHasTheTorrent() throws IOException {
    String download = source("BittorrentDownload");
    int call =
        download.indexOf(
            "TorrentUtil.makeTorrentAndDownload("
                + "dl.getSaveLocation(),null,showShareTorrentDialog,()->{");
    assertTrue(call > 0, "the row is removed by the callback");
    assertTrue(download.indexOf("BTDownloadMediator.instance().remove(dl);", call) > call);

    assertTrue(
        source("TorrentUtil")
            .contains(".openTorrentForSeed(torrentFile,file.getParentFile(),()->{onSeeded.run();"));
    assertTrue(
        source("BTDownloadMediator")
            .contains(
                "BTEngine.getInstance().download(torrentToAdd,saveDir,null);"
                    + "GUIMediator.safeInvokeLater(onAdded);}catch"));
  }

  private static String source(String name) throws IOException {
    return Files.readString(Path.of("src/main/java/com/frostwire/gui/bittorrent/" + name + ".java"))
        .replaceAll("\\s+", "");
  }
}
