/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.container.Mp4Box;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.mp4.FragmentedMp4Extractor;
import androidx.media3.test.utils.FakeExtractorInput;
import androidx.media3.test.utils.FakeExtractorOutput;
import androidx.media3.test.utils.TestExoPlayerBuilder;
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.mp4.Mp4Demuxer;
import com.frostwire.mp4.Mp4Info;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * SoundCloud songs saved by FrostWire 3.3.2 and older are pieces one after another, each with its
 * own index, and no length in the header. The player took the first piece's length for the song's
 * and got stuck when it repeated the song.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MultiPlayerSongInPiecesTest {
  /** Holds the two versions of the silent song. */
  @Rule public final TemporaryFolder folder = new TemporaryFolder();

  /** Checks that the same audio and repeat harness work with an ordinary M4A. */
  @Test
  public void aRegularSongRepeats() throws Exception {
    final File regular = folder.newFile("regular.m4a");
    Mp4Demuxer.audio(songInPieces(), regular, Mp4Info.audio(null, null, null, null), null);
    assertRepeats(regular);
  }

  /** Every preparation, including a queued repeat, must report the full six seconds. */
  @Test
  public void aSongInPiecesRepeats() throws Exception {
    assertRepeats(songInPieces());
  }

  @Test
  public void anIndexOfTheWholeSongIsUsedAtOnceWithATrailingMfra() throws Exception {
    final int padding = 128 * 1024;
    final File song = new File(folder.getRoot(), "single.m4a");
    // The first indexed fragment, padded, and an empty random access box with its size footer.
    final int firstMoof = 724;
    final int fragmentEnd = 1180 + padding;
    final ByteBuffer data = ByteBuffer.allocate(fragmentEnd + 24);
    try (InputStream in = getClass().getResourceAsStream("song_in_pieces.m4a")) {
      data.put(in.readNBytes(1180));
    }
    data.putInt(firstMoof - 12, fragmentEnd - firstMoof); // sidx referenced_size
    data.putInt(padding).putInt(Mp4Box.TYPE_free);
    data.position(fragmentEnd);
    data.putInt(24).putInt(Mp4Box.TYPE_mfra);
    data.putInt(16).putInt(Mp4Box.TYPE_mfro).putInt(0).putInt(24);
    final FakeExtractorInput input = new FakeExtractorInput.Builder().setData(data.array()).build();
    final FakeExtractorOutput output = new FakeExtractorOutput();
    final Extractor extractor =
        Arrays.stream(
                new SongExtractorsFactory()
                    .createExtractors(Uri.fromFile(song), Collections.emptyMap()))
            .filter(e -> e.getUnderlyingImplementation() instanceof FragmentedMp4Extractor)
            .findFirst()
            .orElseThrow();
    try {
      extractor.init(output);
      final PositionHolder position = new PositionHolder();
      assertEquals(Extractor.RESULT_CONTINUE, extractor.read(input, position));
      assertEquals("with the first sample", 2_000_000, output.seekMap.getDurationUs(), 100_000);
      int result;
      do {
        result = extractor.read(input, position);
      } while (result == Extractor.RESULT_CONTINUE);
      assertEquals(Extractor.RESULT_END_OF_INPUT, result);
      assertEquals(2_000_000, output.seekMap.getDurationUs(), 100_000);
    } finally {
      extractor.release();
    }
  }

  private File songInPieces() throws Exception {
    final File song = new File(folder.getRoot(), "song.m4a");
    try (InputStream in = getClass().getResourceAsStream("song_in_pieces.m4a")) {
      Files.copy(in, song.toPath());
    }
    return song;
  }

  private static void assertRepeats(File song) throws Exception {
    final Context context = ApplicationProvider.getApplicationContext();
    // Use the queue's real file extractor with a simulated clock and audio renderer.
    final ExoPlayer player =
        new TestExoPlayerBuilder(context)
            .setMediaSourceFactory(MusicPlaybackService.MultiPlayer.mediaSourceFactory(context))
            .build();
    final AtomicLong length = new AtomicLong(C.TIME_UNSET);
    try {
      player.addListener(
          new Player.Listener() {
            @Override
            public void onTimelineChanged(Timeline timeline, int reason) {
              if (player.getDuration() != C.TIME_UNSET) {
                length.set(player.getDuration());
                assertEquals("never the length of a piece", 6_000, length.get(), 100);
              }
            }
          });
      player.setMediaItem(MediaItem.fromUri(Uri.fromFile(song)));
      player.setRepeatMode(Player.REPEAT_MODE_ALL);
      player.prepare();
      player.play();
      TestPlayerRunHelper.advance(player).untilState(Player.STATE_READY);
      for (int times = 0; times < 3; times++) {
        final long startMs = player.getClock().elapsedRealtime();
        TestPlayerRunHelper.advance(player)
            .untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
        assertEquals("repeat " + times, 6_000, player.getClock().elapsedRealtime() - startMs, 100);
      }
      assertEquals("the whole song's length", 6_000, length.get(), 100);
    } finally {
      player.release();
    }
  }
}
