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
import static org.junit.jupiter.api.Assertions.assertNull;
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
import java.util.function.BooleanSupplier;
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
    awaitStateWithin(download, 30, wanted);
  }

  private static void awaitStateWithin(
      TellurideDownload download, int seconds, TransferState... wanted)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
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
    assertEquals("", download.getHash(), "not a torrent");
    assertEquals(download.getSaveLocation().length(), download.getSize());
    assertTrue(errors.isEmpty());
  }

  /** The sound that follows the video is counted anew: its size may be unknown. */
  @Test
  void aLongDownloadShowsItsHoursAndOneWithoutATotalWhatArrived(@TempDir File tmp)
      throws Exception {
    File telluride =
        script(
            tmp,
            "echo '[download] Destination: video.mp4'\n"
                + "echo '[download]  50.0% of 10.00MiB at 1.00KiB/s ETA 01:02:05'\n"
                + "until [ -f next ]; do sleep 0.05; done\n"
                + "echo '[download]    3.00MiB at    1.00MiB/s (00:00:03)'\n"
                + "exec sleep 60\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});
    try {
      await(() -> download.getProgress() == 50 && download.getETA() == 3725);
      assertEquals(TransferState.DOWNLOADING, download.getState());
      assertEquals(5L << 20, download.getBytesReceived());

      Files.createFile(new File(tmp, "next").toPath());
      await(() -> download.getBytesReceived() == 3L << 20 && download.getETA() == -1);
      assertEquals(TransferState.DOWNLOADING, download.getState());
      assertEquals(-1, download.getProgress());
      assertEquals(-1, download.getSize());
    } finally {
      download.remove();
      awaitState(download, TransferState.CANCELED);
    }
  }

  private static void await(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (!condition.getAsBoolean()) {
      assertTrue(System.nanoTime() < deadline, "not in 30 seconds");
      Thread.sleep(20);
    }
  }

  /** The audio is saved as it is: the reported m4a, not the mp3 name the row expected, is kept. */
  @Test
  void anAudioRunEndsAtTheReportedAsIsFile(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo \"[download] Destination: track.m4a\"\n"
                + "echo '[download] 100.0% of 1.00MiB at 1.00MiB/s ETA 00:00'\n"
                + "echo hello > track.m4a\n"
                + "exit 0\n");
    List<String> errors = Collections.synchronizedList(new ArrayList<>());
    TellurideDownload download =
        new TellurideDownload(
            telluride, PAGE, true, "A title", "A title (audio).mp3", tmp, errors::add);

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals(TransferState.FINISHED, download.getState());
    assertEquals(new File(tmp, "track.m4a"), download.getSaveLocation());
    assertTrue(errors.isEmpty());
  }

  /** Telluride's own reason for a failure reaches the user, not just "error". */
  @Test
  void aFailureReportsTelluridesReason(@TempDir File tmp) throws Exception {
    File telluride = script(tmp, "echo 'ERROR: no audio stream in this page'\n" + "exit 1\n");
    List<String> errors = Collections.synchronizedList(new ArrayList<>());
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, errors::add);

    awaitState(download, TransferState.ERROR, TransferState.FINISHED);

    assertEquals(TransferState.ERROR, download.getState());
    assertTrue(download.getErrorMessage().startsWith("no audio stream"));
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

  /** Telluride prints nothing while it fetches or merges: a cancel must still stop it at once. */
  @Test
  void aCancelStopsAProcessThatPrintsNothing(@TempDir File tmp) throws Exception {
    File telluride = script(tmp, "sleep 120\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});

    download.pause();

    awaitStateWithin(download, 10, TransferState.CANCELED);
  }

  /** A row that is over has no process to move it out of CANCELING. */
  @Test
  void pausingOrRemovingAFailedRowLeavesItAsItIs(@TempDir File tmp) throws Exception {
    File telluride = script(tmp, "echo 'ERROR: nope'\nexit 1\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});
    awaitState(download, TransferState.ERROR);

    download.pause();
    download.remove();

    assertEquals(TransferState.ERROR, download.getState());
  }

  /**
   * Removing with "delete the data" while the process still writes: the file is deleted once the
   * process is dead, not while it writes (it would fail on Windows and be recreated on Unix).
   */
  @Test
  void removingWithDataDeletesTheFileOnlyAfterTheProcessIsDead(@TempDir File tmp) throws Exception {
    File telluride =
        script(
            tmp,
            "echo '[download] Destination: expected.mp4'\n"
                + "sleep 1\n" // Telluride names the file well before it is there
                + "while true; do echo more >> expected.mp4; sleep 0.1; done\n");
    TellurideDownload download =
        new TellurideDownload(telluride, PAGE, false, "A title", "expected.mp4", tmp, m -> {});
    File file = new File(tmp, "expected.mp4");
    long end = System.currentTimeMillis() + 10_000;
    while (!file.isFile()) {
      assertTrue(System.currentTimeMillis() < end, "the process wrote the file");
      Thread.sleep(20);
    }
    download.setDeleteDataWhenRemove(true);

    download.remove();
    awaitStateWithin(download, 10, TransferState.CANCELED);
    Thread.sleep(1000); // a process that is not dead would write it again

    assertFalse(file.exists());
  }

  /** Telluride doesn't download a video again: it names the file that is there and ends. */
  @Test
  void aRepeatedDownloadFinishesAtTheFileThatIsThere(@TempDir File tmp) throws Exception {
    File existing = file(tmp, "My video-[1].mp4");
    TellurideDownload download =
        run(tmp, "echo '[download] My video-[1].mp4 has already been downloaded'\nexit 0\n");

    awaitState(download, TransferState.FINISHED, TransferState.ERROR);

    assertEquals(TransferState.FINISHED, download.getState());
    assertNull(download.getErrorMessage());
    assertEquals(existing, download.getSaveLocation());
    assertEquals(existing.length(), download.getSize());

    download.setDeleteDataWhenRemove(true);
    download.remove();
    assertFalse(existing.exists(), "a finished row removed with its data deletes its file");
  }

  @Test
  void aFailedRowDeletesNoFileThatTellurideDidNotName(@TempDir File tmp) throws Exception {
    File other = file(tmp, "expected.mp4");
    TellurideDownload download = run(tmp, "echo 'ERROR: nope'\nexit 1\n");
    awaitState(download, TransferState.ERROR);

    download.setDeleteDataWhenRemove(true);
    download.remove();

    assertTrue(other.exists());
  }

  /** Telluride names the merged file before it writes it, next to the one from last time. */
  @Test
  void aRepeatedMergeThatFailsKeepsTheFileFromTheEarlierDownload(@TempDir File tmp)
      throws Exception {
    File earlier = file(tmp, "video.mp4");
    TellurideDownload download =
        run(
            tmp,
            "echo '[Merger] Merging formats into \"video.mp4\"'\n"
                + "echo 'ERROR: No space left on device'\nexit 1\n");
    awaitState(download, TransferState.ERROR);

    download.setDeleteDataWhenRemove(true);
    download.remove();

    assertTrue(earlier.exists());
  }

  @Test
  void aCancelledRepeatKeepsTheFileFromTheEarlierDownload(@TempDir File tmp) throws Exception {
    File earlier = file(tmp, "video.mp4");
    TellurideDownload download =
        run(tmp, "echo '[Merger] Merging formats into \"video.mp4\"'\nsleep 120\n");
    long end = System.currentTimeMillis() + 10_000;
    while (!download.getSaveLocation().equals(earlier)) {
      assertTrue(System.currentTimeMillis() < end, "Telluride named the file");
      Thread.sleep(20);
    }

    download.setDeleteDataWhenRemove(true);
    download.remove();
    awaitStateWithin(download, 10, TransferState.CANCELED);

    assertTrue(earlier.exists());
  }

  @Test
  void aCleanExitDoesNotFinishAtAFileThatTellurideDidNotName(@TempDir File tmp) throws Exception {
    file(tmp, "expected.mp4");
    TellurideDownload download = run(tmp, "exit 0\n");

    awaitState(download, TransferState.ERROR, TransferState.FINISHED);

    assertEquals(TransferState.ERROR, download.getState());
  }

  @Test
  void aCancelledRowDeletesNoFileThatTellurideDidNotName(@TempDir File tmp) throws Exception {
    File other = file(tmp, "expected.mp4");
    File otherPart = file(tmp, "expected.mp4.part");
    TellurideDownload download = run(tmp, "sleep 120\n");

    download.setDeleteDataWhenRemove(true);
    download.remove();
    awaitStateWithin(download, 10, TransferState.CANCELED);

    assertTrue(other.exists());
    assertTrue(otherPart.exists());
  }

  private static File file(File dir, String name) throws IOException {
    File file = new File(dir, name);
    Files.writeString(file.toPath(), "not from this download");
    return file;
  }

  /** Starts a download that expects {@code expected.mp4}, until Telluride names a file. */
  private static TellurideDownload run(File dir, String body) throws IOException {
    return new TellurideDownload(
        script(dir, body), PAGE, false, "A title", "expected.mp4", dir, m -> {});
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
    assertEquals(Math.pow(1024, 5), TellurideDownload.unitBytes("PiB"));
    assertEquals(1d, TellurideDownload.unitBytes("B"));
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
