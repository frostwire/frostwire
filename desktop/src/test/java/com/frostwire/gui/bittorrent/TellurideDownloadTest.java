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

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.transfers.TransferState;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TellurideDownloadTest {
  private static final String PAGE = "https://example.test/videos/v";

  private boolean previousAutoSeed;

  @BeforeEach
  void keepSeedingOffUnlessATestAsksForIt() {
    previousAutoSeed = SharingSettings.SEED_FINISHED_TORRENTS.getValue();
    SharingSettings.SEED_FINISHED_TORRENTS.setValue(false);
  }

  @AfterEach
  void restoreSeedingSetting() {
    SharingSettings.SEED_FINISHED_TORRENTS.setValue(previousAutoSeed);
  }

  private static File script(File dir, String body) throws IOException {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
    File script = new File(dir, "telluride.sh");
    Files.writeString(script.toPath(), "#!/bin/sh\n" + body);
    assertTrue(script.setExecutable(true));
    return script;
  }

  private static void awaitState(TellurideDownload download, TransferState... wanted)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      for (TransferState s : wanted) {
        if (download.getState() == s) {
          return;
        }
      }
      Thread.sleep(20);
    }
    throw new AssertionError("still " + download.getState() + ", wanted " + List.of(wanted));
  }

  /** The row follows Telluride's output and ends at the file it reported. */
  @Test
  void aSuccessfulRunFinishesAtTheReportedFile(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo \"[download] Destination: video.mp4\"\n"
                + "echo '[download]  50.0% of 10.00MiB at 1.00MiB/s ETA 00:05'\n"
                + "echo hello > video.mp4\n"
                + "exit 0\n");
    List<String> errors = Collections.synchronizedList(new ArrayList<>());
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, errors::add);

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals(TransferState.FINISHED, download.getState());
    assertTrue(download.isCompleted());
    assertEquals(new File(tmp, "video.mp4"), download.getSaveLocation());
    assertEquals(100, download.getProgress());
    assertEquals("A title", download.getDisplayName());
    assertEquals(download.getSaveLocation().length(), download.getSize());
    assertTrue(errors.isEmpty());
  }

  /** Telluride's own reason, here a missing ffmpeg, reaches the user, not just "error". */
  @Test
  void aFailureReportsTelluridesReason(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo 'ERROR: ffprobe and ffmpeg not found. Please install or provide the path using"
                + " --ffmpeg-location'\n"
                + "exit 1\n");
    List<String> errors = Collections.synchronizedList(new ArrayList<>());
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, errors::add);

    awaitState(download, TransferState.ERROR, TransferState.FINISHED);

    assertEquals(TransferState.ERROR, download.getState());
    assertTrue(download.getErrorMessage().startsWith("ffprobe and ffmpeg not found"));
    assertEquals(List.of(download.getErrorMessage()), errors);
  }

  /** A zero exit that left no file is not a success. */
  @Test
  void aCleanExitWithoutAFileIsAnError(@TempDir File tmp) throws Exception {
    File telluride = script(tmp, "echo '[download] Destination: missing.mp4'\nexit 0\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});

    awaitState(download, TransferState.ERROR, TransferState.FINISHED);

    assertEquals(TransferState.ERROR, download.getState());
  }

  @Test
  void removingARunningDownloadCancelsItAndDropsThePartFile(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo '[download] Destination: video.mp4'\n"
                + "echo partial > video.mp4.part\n"
                + "i=0\n"
                + "while [ $i -lt 600 ]; do\n"
                + "  echo '[download]  10.0% of 10.00MiB at 1.00MiB/s ETA 00:05'\n"
                + "  sleep 0.1\n"
                + "  i=$((i+1))\n"
                + "done\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});
    awaitState(download, TransferState.DOWNLOADING);
    assertEquals(10, download.getProgress());
    assertFalse(download.isPausable());

    download.remove();
    awaitState(download, TransferState.CANCELED);

    assertFalse(new File(tmp, "video.mp4.part").exists());
    assertFalse(download.isCompleted());
  }

  /** The audio row of a muxed-only page runs `telluride -a <page>` and ends at the mp3. */
  @Test
  void anAudioOnlyRunPassesDashAAndEndsAtTheExtractedMp3(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo \"$*\" > args.txt\n"
                + "echo '[download] Destination: video.mp4'\n"
                + "echo video > video.mp4\n"
                + "echo '[ExtractAudio] Destination: video.mp3'\n"
                + "echo audio > video.mp3\n"
                + "rm video.mp4\n"
                + "exit 0\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, true, "A title", "expected.mp3", tmp, m -> {});

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals(TransferState.FINISHED, download.getState());
    assertEquals(new File(tmp, "video.mp3"), download.getSaveLocation());
    assertEquals("-a -- " + PAGE, Files.readString(new File(tmp, "args.txt").toPath()).trim());
  }

  /**
   * A video+audio page: Telluride downloads both halves, merges them into the final name and
   * deletes the halves. The transfer must end at the merged file, not at the deleted audio half.
   */
  @Test
  void aMergedRunEndsAtTheMergedFileNotAtTheDeletedHalves(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo '[download] Destination: video.f137.mp4'\n"
                + "echo v > video.f137.mp4\n"
                + "echo '[download] Destination: video.f140.m4a'\n"
                + "echo a > video.f140.m4a\n"
                + "echo '[Merger] Merging formats into \"video.mp4\"'\n"
                + "echo merged > video.mp4\n"
                + "rm video.f137.mp4 video.f140.m4a\n"
                + "exit 0\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "video.mp4", tmp, m -> {});

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals(TransferState.FINISHED, download.getState());
    assertEquals(new File(tmp, "video.mp4"), download.getSaveLocation());
  }

  @Test
  void aVideoRunDoesNotPassDashA(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo \"$*\" > args.txt\n"
                + "echo '[download] Destination: video.mp4'\n"
                + "echo video > video.mp4\n"
                + "exit 0\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals("-- " + PAGE, Files.readString(new File(tmp, "args.txt").toPath()).trim());
  }

  @Test
  void aMissingTelluridePutsTheRowInErrorAtOnce(@TempDir File tmp) {
    List<String> errors = new ArrayList<>();
    TellurideDownload download =
        new TellurideDownload(
            new File(tmp, "nope"), PAGE, false, "A title", "expected.mp4", tmp, errors::add);

    assertEquals(TransferState.ERROR, download.getState());
    assertNotNull(download.getErrorMessage());
    assertEquals(1, errors.size());
  }

  @Test
  void progressUnitsBecomeBytesAndEtaBecomesSeconds() {
    assertEquals(1024d, TellurideDownload.unitBytes("KiB"));
    assertEquals(1024d * 1024, TellurideDownload.unitBytes("MiB"));
    assertEquals(1024d * 1024 * 1024, TellurideDownload.unitBytes("GiB"));
    assertEquals(389, TellurideDownload.parseEta("06:29"));
    assertEquals(3629, TellurideDownload.parseEta("1:00:29"));
    assertEquals(-1, TellurideDownload.parseEta("Unknown"));
    assertEquals(-1, TellurideDownload.parseEta(null));
  }

  private static int runAndCountSeeds(File tmp, boolean autoSeed, String body) throws Exception {
    SharingSettings.SEED_FINISHED_TORRENTS.setValue(autoSeed);
    AtomicInteger seeds = new AtomicInteger();
    TellurideDownload download =
        new TellurideDownload(
            script(tmp, body),
            PAGE,
            false,
            "A title",
            "expected.mp4",
            tmp,
            m -> {},
            dl -> seeds.incrementAndGet());
    awaitState(download, TransferState.FINISHED, TransferState.ERROR);
    Thread.sleep(200);
    return seeds.get();
  }

  @Test
  void aFinishedFileIsSeededWhenFinishedDownloadsAreSeeded(@TempDir File tmp) throws Exception {
    String ok = "echo \"[download] Destination: video.mp4\"\necho hello > video.mp4\nexit 0\n";
    assertEquals(1, runAndCountSeeds(tmp, true, ok));
  }

  @Test
  void aFinishedFileIsNotSeededWhenTheSettingIsOff(@TempDir File tmp) throws Exception {
    String ok = "echo \"[download] Destination: video.mp4\"\necho hello > video.mp4\nexit 0\n";
    assertEquals(0, runAndCountSeeds(tmp, false, ok));
  }

  @Test
  void aFailedRunIsNeverSeeded(@TempDir File tmp) throws Exception {
    assertEquals(0, runAndCountSeeds(tmp, true, "echo 'ERROR: it broke'\nexit 1\n"));
  }
}
