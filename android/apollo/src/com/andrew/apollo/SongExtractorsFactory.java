/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.extractor.ChunkIndex;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ForwardingExtractor;
import androidx.media3.extractor.ForwardingExtractorOutput;
import androidx.media3.extractor.ForwardingExtractorsFactory;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.mp4.FragmentedMp4Extractor;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Keeps a queued repeat of a local song from shortening the playing song's timeline. */
final class SongExtractorsFactory extends ForwardingExtractorsFactory {
  private final DefaultExtractorsFactory local =
      new DefaultExtractorsFactory()
          .setFragmentedMp4ExtractorFlags(FragmentedMp4Extractor.FLAG_MERGE_FRAGMENTED_SIDX);

  SongExtractorsFactory() {
    super(new DefaultExtractorsFactory());
  }

  @Override
  public Extractor[] createExtractors(Uri uri, Map<String, List<String>> responseHeaders) {
    if (!"file".equals(uri.getScheme()) && !"content".equals(uri.getScheme())) {
      return super.createExtractors(uri, responseHeaders);
    }
    final Extractor[] extractors = local.createExtractors(uri, responseHeaders);
    for (int i = 0; i < extractors.length; i++) {
      if (extractors[i] instanceof FragmentedMp4Extractor) {
        extractors[i] = new SongExtractor(extractors[i]);
      }
    }
    return extractors;
  }

  /** Tells the length of a song only once it is the whole song's. */
  private static final class SongExtractor extends ForwardingExtractor {
    private ExtractorOutput output;
    private ChunkIndex index;
    private boolean toldUnknown;

    SongExtractor(Extractor extractor) {
      super(extractor);
    }

    @Override
    public void init(ExtractorOutput output) {
      this.output = output;
      super.init(
          new ForwardingExtractorOutput(output) {
            @Override
            public void seekMap(SeekMap map) {
              if (map instanceof ChunkIndex chunks) {
                index = chunks;
              } else {
                super.seekMap(map);
              }
            }
          });
    }

    /**
     * SoundCloud songs saved by FrostWire 3.3.2 and older are pieces one after another, each with
     * its own index. Media3 1.11.1 passes on the first one, and after the first piece finds and
     * merges the others. Until then the length is unknown, which also lets the song start.
     */
    @Override
    public int read(ExtractorInput input, PositionHolder seekPosition) throws IOException {
      final int result = super.read(input, seekPosition);
      if (index == null) {
        return result;
      }
      if (result == RESULT_CONTINUE && mayHaveMorePieces(input)) {
        if (!toldUnknown) {
          toldUnknown = true;
          output.seekMap(new SeekMap.Unseekable(C.TIME_UNSET));
        }
        return result;
      }
      output.seekMap(index);
      index = null;
      return result;
    }

    /** Whether the index leaves out more than what may follow the sound, such as an mfra box. */
    private boolean mayHaveMorePieces(ExtractorInput input) {
      if (index.length == 0) {
        return false;
      }
      final int last = index.length - 1;
      final long end = index.offsets[last] + index.sizes[last];
      return input.getPosition() <= end && input.getLength() - end > end / 100;
    }
  }
}
