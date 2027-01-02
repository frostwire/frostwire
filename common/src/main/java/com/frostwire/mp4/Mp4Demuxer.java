/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.mp4;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;

/**
 * Rewrites an MP4 or fragmented MP4 (for example an audio-only stream downloaded in DASH pieces)
 * into a plain, playable MP4 or M4A with a proper {@code ftyp}, track sample tables and iTunes
 * metadata, copying the media bytes without re-encoding. Blocking file I/O: call from a background
 * thread.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Mp4Demuxer {
  /**
   * Extracts the audio track of {@code input} into a standalone file. A fragmented input ({@code
   * mvex} present) is rebuilt into regular sample tables; a regular input keeps only the audio
   * track and has its chunk offsets recomputed. Deletes incomplete output on failure.
   *
   * @param input the source MP4, which must contain an audio track ({@code smhd})
   * @param output the file to overwrite after selecting the audio track
   * @param inf the brand and the title, artist, album and cover to write as metadata
   * @param l receives progress as the number of source bytes read so far; may be null
   * @throws IOException if a file cannot be read or written, or the source is malformed
   */
  public static void audio(File input, File output, Mp4Info inf, DemuxerListener l)
      throws IOException {
    audio(input, output, inf, l, false);
  }

  /**
   * As {@link #audio(File, File, Mp4Info, DemuxerListener)}, but when {@code createNew} is true,
   * atomically claims the output after indexing and throws {@link
   * java.nio.file.FileAlreadyExistsException} on a name collision.
   */
  public static void audio(
      File input, File output, Mp4Info inf, DemuxerListener l, boolean createNew)
      throws IOException {
    boolean deleteOnFailure = false;
    try (RandomAccessFile in = new RandomAccessFile(input, "r")) {
      ByteBuffer buf = ByteBuffer.allocate(100 * 1024);
      InputChannel ch = new InputChannel(in.getChannel());
      MovieBox moov = null;
      // Payload start to exclusive end. Chunks can visit these ranges in any order.
      TreeMap<Long, Long> media = new TreeMap<>();
      while (ch.remaining() > 0) {
        Box box = readNext(ch, buf);
        if (box.type == Box.moov) {
          moov = (MovieBox) box;
          if (moov.findFirst(Box.mvex) != null) {
            break;
          }
        } else if (box.type == Box.mdat) {
          long start = in.getFilePointer();
          long end = box.size == 0 ? in.length() : start + box.length();
          media.put(start, end);
          in.seek(end);
        }
      }
      TrackBox track = selectTrack(moov, false);
      boolean fragmented = moov.findFirst(Box.mvex) != null;
      ArrayList<Chunk> chunks = fragmented ? null : regularChunks(in, moov, track, media);
      if (createNew) {
        Files.createFile(output.toPath());
        deleteOnFailure = true;
      } else if (output.exists() && Files.isSameFile(input.toPath(), output.toPath())) {
        throw new IOException("Cannot extract audio over its source");
      }
      try (RandomAccessFile out = new RandomAccessFile(output, "rw")) {
        deleteOnFailure = true;
        out.setLength(0);
        if (fragmented) {
          in.seek(0);
          muxFragments(new RandomAccessFile[] {in}, out, inf, buf, l);
        } else {
          writeMovie(out, inf, buf, l, moov, chunks, ch.count());
        }
      }
    } catch (IOException | RuntimeException | Error e) {
      if (deleteOnFailure) {
        try {
          Files.deleteIfExists(output.toPath());
        } catch (IOException cleanup) {
          e.addSuppressed(cleanup);
        }
      }
      if (e instanceof RuntimeException && !(e instanceof CancellationException)) {
        throw new IOException("Invalid MP4", e);
      }
      throw e;
    }
  }

  /**
   * Merges a fragmented video MP4 and a fragmented audio MP4 (as served by DASH) into one regular
   * MP4 with two tracks, video first, copying the fragments' media data interleaved fragment by
   * fragment. Overwrites {@code output}.
   *
   * @param video the fragmented MP4 with the video track
   * @param audio the fragmented MP4 with the audio track
   * @param output the file to write, truncated first
   * @param inf the brand and metadata to write
   * @param l receives progress as the total number of source bytes read so far; may be null
   * @throws IOException if a file cannot be read or written, the sources are malformed, or a chunk
   *     offset exceeds the 32-bit table range
   */
  public static void muxFragments(
      File video, File audio, File output, Mp4Info inf, DemuxerListener l) throws IOException {
    try (RandomAccessFile v_in = new RandomAccessFile(video, "r");
        RandomAccessFile a_in = new RandomAccessFile(audio, "r");
        RandomAccessFile out = new RandomAccessFile(output, "rw")) {
      out.setLength(0);
      ByteBuffer buf = ByteBuffer.allocate(100 * 1024);
      muxFragments(new RandomAccessFile[] {v_in, a_in}, out, inf, buf, l);
    }
  }

  private static ArrayList<Chunk> regularChunks(
      RandomAccessFile input, MovieBox moov, TrackBox track, TreeMap<Long, Long> media)
      throws IOException {
    MovieHeaderBox mvhd = moov.findFirst(Box.mvhd);
    TrackHeaderBox tkhd = track.findFirst(Box.tkhd);
    SampleTableBox table = track.findFirst(Box.stbl);
    MediaHeaderBox mdhd = track.findFirst(Box.mdhd);
    if (mvhd == null || mvhd.timescale <= 0 || mdhd == null || mdhd.timescale <= 0) {
      throw new IOException("Missing or invalid movie or audio timescale");
    }
    if (tkhd == null || table == null) {
      throw new IOException("Missing audio track header or sample table");
    }
    moov.boxes.removeIf(box -> box.type == Box.trak && box != track);
    tkhd.enabled(true);
    tkhd.inMovie(true);
    // tkhd already accounts for the edit list and uses the movie timescale.
    mvhd.duration = tkhd.version == 0 ? tkhd.duration & 0xffffffffL : tkhd.duration;
    if (mvhd.duration > 0xffffffffL) {
      mvhd.version = 1;
    }

    SampleToChunkBox runs = sampleTable(table, Box.stsc);
    SampleSizeBox sizes = sampleTable(table, Box.stsz);
    CompactSampleSizeBox compact = sampleTable(table, Box.stz2);
    ChunkOffsetBox offsets = sampleTable(table, Box.stco);
    ChunkLargeOffsetBox large = sampleTable(table, Box.co64);
    SampleDescriptionBox descriptions = sampleTable(table, Box.stsd);
    TimeToSampleBox times = sampleTable(table, Box.stts);
    if (runs == null
        || descriptions == null
        || times == null
        || (sizes == null) == (compact == null)
        || (offsets == null) == (large == null)) {
      throw new IOException("Missing or inconsistent audio sample tables");
    }
    if (runs.entry_count == 0 || runs.entries[0].first_chunk != 1) {
      throw new IOException("Missing first audio chunk");
    }
    int count = sizes != null ? sizes.sample_count : compact.sample_count;
    long timed = 0;
    for (TimeToSampleBox.Entry entry : times.entries) {
      timed += Integer.toUnsignedLong(entry.sample_count);
    }
    if (timed != count) {
      throw new IOException("Audio timing and size tables disagree");
    }
    CompositionOffsetBox composition = sampleTable(table, Box.ctts);
    if (composition != null) {
      long composed = 0;
      for (CompositionOffsetBox.Entry entry : composition.entries) {
        composed += Integer.toUnsignedLong(entry.sample_count);
      }
      if (composed != count) {
        throw new IOException("Audio composition and size tables disagree");
      }
    }
    int chunkCount = offsets != null ? offsets.entry_count : large.entry_count;
    ArrayList<Chunk> chunks = new ArrayList<>(chunkCount);
    int sample = 0;
    for (int i = 0; i < runs.entry_count; i++) {
      SampleToChunkBox.Entry run = runs.entries[i];
      int end = i + 1 < runs.entry_count ? runs.entries[i + 1].first_chunk - 1 : chunkCount;
      int perChunk = run.samples_per_chunk;
      if (run.first_chunk < 1
          || end < run.first_chunk
          || end > chunkCount
          || perChunk <= 0
          || run.sample_description_index < 1
          || run.sample_description_index > descriptions.entry_count) {
        throw new IOException("Invalid audio sample-to-chunk run");
      }
      for (int j = run.first_chunk - 1; j < end; j++) {
        if (perChunk > count - sample) {
          throw new IOException("Too many samples in audio chunks");
        }
        long start =
            offsets != null
                ? Integer.toUnsignedLong(offsets.entries[j].chunk_offset)
                : large.entries[j].chunk_offset;
        Chunk chunk =
            new Chunk(input, start, offsets != null ? offsets.entries[j] : large.entries[j]);
        if (sizes != null && sizes.sample_size != 0) {
          chunk.length = Integer.toUnsignedLong(sizes.sample_size) * perChunk;
          sample += perChunk;
        } else {
          for (int k = 0; k < perChunk; k++, sample++) {
            chunk.length +=
                sizes != null
                    ? Integer.toUnsignedLong(sizes.entries[sample].entry_size)
                    : compact.entries[sample].entry_size;
          }
        }
        Map.Entry<Long, Long> payload = media.floorEntry(start);
        if (payload == null || chunk.length <= 0 || chunk.length > payload.getValue() - start) {
          throw new IOException("Audio chunk outside media data");
        }
        chunks.add(chunk);
      }
    }
    if (sample != count) {
      throw new IOException("Unaccounted audio samples");
    }
    return chunks;
  }

  private static <T extends Box> T sampleTable(SampleTableBox table, int type) throws IOException {
    LinkedList<T> matches = table.find(type);
    if (matches.size() > 1) {
      throw new IOException("Duplicate audio table " + Bits.make4cc(type));
    }
    return matches.peekFirst();
  }

  private static TrackBox selectTrack(MovieBox moov, boolean video) throws IOException {
    if (moov != null) {
      for (TrackBox trak : moov.<TrackBox>find(Box.trak)) {
        if (trak.findFirst(video ? Box.vmhd : Box.smhd) != null) {
          return trak;
        }
      }
    }
    throw new IOException(video ? "Missing video track" : "Missing audio track");
  }

  private static void muxFragments(
      RandomAccessFile[] inputs,
      RandomAccessFile output,
      Mp4Info inf,
      ByteBuffer buf,
      DemuxerListener l)
      throws IOException {
    int n = inputs.length;
    InputChannel[] ins = new InputChannel[n];
    FragmentCtx[] ctxs = new FragmentCtx[n];
    for (int i = 0; i < n; i++) {
      RandomAccessFile input = inputs[i];
      ins[i] = new InputChannel(input.getChannel());
      ctxs[i] = new FragmentCtx();
    }
    for (int i = 0; i < n; i++) {
      FragmentCtx ctx = ctxs[i];
      ctx.moov = readUntil(ins[i], Box.moov, buf);
      ctx.trak = selectTrack(ctx.moov, n == 2 && i == 0);
      TrackHeaderBox tkhd = ctx.trak.findFirst(Box.tkhd);
      if (tkhd == null) {
        throw new IOException("Missing fragment track header");
      }
      ctx.trex = defaultsFor(ctx.moov, tkhd.trackId());
    }
    // Index runs in interleaved order. Seek past payloads until we know the exact moov size.
    ArrayList<Chunk> chunks = new ArrayList<>();
    boolean readChunk;
    long readCount;
    do {
      readChunk = false;
      readCount = 0;
      for (int i = 0; i < n; i++) {
        RandomAccessFile input = inputs[i];
        InputChannel in = ins[i];
        while (in.remaining() > 0) {
          long moofOffset = input.getFilePointer();
          Box box = readNext(in, buf);
          if (box.type != Box.moof) {
            if (box.type == Box.mdat) {
              throw new IOException("Unexpected media without fragment");
            }
            continue;
          }
          MediaDataBox mdat = readUntil(in, Box.mdat, buf);
          long start = input.getFilePointer();
          if (mdat.length() <= 0) {
            throw new IOException("Invalid fragment media length");
          }
          long end = start + mdat.length();
          indexRuns(ctxs[i], input, box, moofOffset, start, end, chunks);
          input.seek(end);
          readChunk = true;
          break;
        }
        readCount += in.count();
      }
      notifyCount(l, readCount);
    } while (readChunk);
    MovieBox moov = new MovieBox();
    MovieHeaderBox mvhd = ctxs[0].moov.findFirst(Box.mvhd);
    if (mvhd == null || mvhd.timescale <= 0) {
      throw new IOException("Missing or invalid movie timescale");
    }
    mvhd.duration = 0;
    moov.boxes.add(mvhd);
    for (int i = 0; i < n; i++) {
      TrackBox trak = createTrak(i + 1, ctxs[i], mvhd);
      moov.boxes.add(trak);
    }
    writeMovie(output, inf, buf, l, moov, chunks, readCount);
  }

  private static void writeMovie(
      RandomAccessFile output,
      Mp4Info inf,
      ByteBuffer buf,
      DemuxerListener l,
      MovieBox moov,
      ArrayList<Chunk> chunks,
      long readCount)
      throws IOException {
    OutputChannel out = new OutputChannel(output.getChannel());
    LinkedList<Box> boxes = new LinkedList<>();
    FileTypeBox ftyp = new FileTypeBox();
    ftyp.major_brand = inf.majorBrand;
    ftyp.minor_version = 0;
    ftyp.compatible_brands = inf.compatibleBrands;
    boxes.add(ftyp);
    boxes.add(moov);
    addMetadata(moov, inf);
    long mediaSize = 0;
    for (Chunk chunk : chunks) {
      mediaSize = Math.addExact(mediaSize, chunk.length);
    }
    MediaDataBox mdat = new MediaDataBox();
    mdat.length(mediaSize);
    int header = mdat.largesize == null ? 8 : 16;
    long offset = ContainerBox.length(boxes) + header;
    // Moving moov ahead of the samples can push a formerly 32-bit audio offset past 4 GiB.
    if (mediaSize > 0xffffffffL - offset && moov.find(Box.trak).size() == 1) {
      SampleTableBox table = moov.findFirst(Box.stbl);
      if (table.boxes.removeIf(box -> box.type == Box.stco)) {
        ChunkLargeOffsetBox large = new ChunkLargeOffsetBox();
        large.entry_count = chunks.size();
        large.entries = new ChunkLargeOffsetBox.Entry[large.entry_count];
        for (int i = 0; i < large.entry_count; i++) {
          large.entries[i] = new ChunkLargeOffsetBox.Entry();
          chunks.get(i).offset = large.entries[i];
        }
        table.boxes.add(large);
        offset = ContainerBox.length(boxes) + header;
      }
    }
    for (Chunk chunk : chunks) {
      if (chunk.offset instanceof ChunkLargeOffsetBox.Entry) {
        ((ChunkLargeOffsetBox.Entry) chunk.offset).chunk_offset = offset;
      } else {
        if (offset > 0xffffffffL) {
          throw new IOException("Chunk offset exceeds stco range");
        }
        ((ChunkOffsetBox.Entry) chunk.offset).chunk_offset = (int) offset;
      }
      offset = Math.addExact(offset, chunk.length);
    }
    boxes.add(mdat);
    IsoMedia.write(out, boxes, buf, IsoMedia.OnBoxListener.ALL);
    for (Chunk chunk : chunks) {
      chunk.input.seek(chunk.start);
      IO.copy(new InputChannel(chunk.input.getChannel()), out, chunk.length, buf);
      readCount += chunk.length;
      notifyCount(l, readCount);
    }
  }

  @SuppressWarnings("unchecked")
  private static <T extends Box> T readNext(final InputChannel ch, final ByteBuffer buf)
      throws IOException {
    long start = ch.count();
    IO.read(ch, 8, buf);
    int size = buf.getInt();
    int type = buf.getInt();
    Long largesize = null;
    if (size == 1) {
      IO.read(ch, 8, buf);
      largesize = buf.getLong();
    }
    byte[] usertype = null;
    if (type == Box.uuid) {
      usertype = new byte[16];
      IO.read(ch, 16, buf);
      buf.get(usertype);
    }
    Box b = Box.empty(type);
    b.size = size;
    b.largesize = largesize;
    b.usertype = usertype;
    if (type == Box.mdat && size < 0) {
      b.length(Integer.toUnsignedLong(size) - 8);
    }
    IsoMedia.checkHeader(ch, b, ch.count() - start, -1);
    if (type == Box.mdat && b.length() > ch.remaining()) {
      throw new IOException("Box exceeds file size");
    }
    long r = ch.count();
    b.read(ch, buf);
    r = ch.count() - r;
    long length = b.length();
    if (length >= 0 && r > length) {
      throw new IOException("Box read past its end");
    }
    if (r < length && type != Box.mdat) {
      if (b.boxes == null) {
        IO.skip(ch, length - r, buf);
      } else {
        IsoMedia.read(ch, length - r, b, buf, null);
      }
    }
    return (T) b;
  }

  @SuppressWarnings("unchecked")
  private static <T extends Box> T readUntil(final InputChannel ch, int type, final ByteBuffer buf)
      throws IOException {
    Box b;
    do {
      b = readNext(ch, buf);
      if (type == Box.mdat && b.type == Box.moof) {
        throw new IOException("Missing fragment media");
      }
    } while (b.type != type);
    return (T) b;
  }

  private static TrackExtendsBox defaultsFor(MovieBox moov, int id) throws IOException {
    for (TrackExtendsBox defaults : moov.<TrackExtendsBox>find(Box.trex)) {
      if (defaults.trackId() == id) {
        return defaults;
      }
    }
    throw new IOException("Missing fragment defaults for track " + id);
  }

  private static long fragmentBase(
      MovieBox moov,
      LinkedList<TrackFragmentHeaderBox> headers,
      TrackFragmentHeaderBox selected,
      long moofOffset)
      throws IOException {
    // An implicit base follows the preceding traf's data, even for a track we don't copy.
    long cursor = moofOffset;
    for (TrackFragmentHeaderBox tfhd : headers) {
      long base;
      if (tfhd.baseDataOffsetPresent()) {
        base = tfhd.base_data_offset;
      } else if ((tfhd.flags & 0x20000) != 0) { // default-base-is-moof
        base = moofOffset;
      } else {
        base = cursor;
      }
      if (tfhd == selected) {
        return base;
      }
      cursor = base;
      for (TrackRunBox run : tfhd.parent.<TrackRunBox>find(Box.trun)) {
        if (run.dataOffsetPresent()) {
          cursor = base + run.data_offset;
        }
        if (run.sampleSizePresent()) {
          for (TrackRunBox.Entry entry : run.entries) {
            cursor += entry.sample_size;
          }
        } else {
          int size =
              tfhd.defaultSampleSizePresent()
                  ? tfhd.default_sample_size
                  : defaultsFor(moov, tfhd.track_ID).default_sample_size;
          cursor += (long) run.sample_count * size;
        }
      }
    }
    throw new IOException("Missing track fragment header");
  }

  private static void indexRuns(
      FragmentCtx ctx,
      RandomAccessFile input,
      Box box,
      long moofOffset,
      long start,
      long end,
      ArrayList<Chunk> chunks)
      throws IOException {
    LinkedList<TrackFragmentHeaderBox> headers = box.find(Box.tfhd);
    TrackFragmentHeaderBox selected = null;
    for (TrackFragmentHeaderBox tfhd : headers) {
      if (tfhd.track_ID == ctx.trex.trackId()) {
        if (selected != null) {
          throw new IOException("Multiple fragments for track " + tfhd.track_ID + " in one moof");
        }
        selected = tfhd;
      }
    }
    if (selected == null || selected.durationIsEmpty()) {
      return;
    }

    LinkedList<TrackRunBox> runs = selected.parent.find(Box.trun);
    if (runs.isEmpty()) {
      throw new IOException("Missing fragment runs");
    }
    long base = fragmentBase(ctx.moov, headers, selected, moofOffset);
    long cursor = base;
    for (TrackRunBox run : runs) {
      if (run.dataOffsetPresent()) {
        cursor = base + run.data_offset;
        // Some legacy files omit default-base-is-moof but point exactly past the prior traf.
        if (cursor >= end
            && !selected.baseDataOffsetPresent()
            && base == moofOffset + run.data_offset) {
          base = moofOffset;
          cursor = base + run.data_offset;
        }
      }
      if (cursor < start || cursor >= end || run.sample_count == 0) {
        throw new IOException("Invalid fragment run offset or count");
      }
      ChunkOffsetBox.Entry offset = new ChunkOffsetBox.Entry();
      Chunk chunk = new Chunk(input, cursor, offset);
      chunk.length = processChunk(ctx, selected, run, offset, end - cursor);
      chunks.add(chunk);
      cursor += chunk.length;
    }
  }

  private static long processChunk(
      FragmentCtx ctx,
      TrackFragmentHeaderBox tfhd,
      TrackRunBox trun,
      ChunkOffsetBox.Entry offset,
      long available)
      throws IOException {
    int defaultDuration =
        tfhd.defaultSampleDurationPresent()
            ? tfhd.default_sample_duration
            : ctx.trex.default_sample_duration;
    int defaultSize =
        tfhd.defaultSampleSizePresent() ? tfhd.default_sample_size : ctx.trex.default_sample_size;
    long remaining = available;
    SampleToChunkBox.Entry stscEntry = new SampleToChunkBox.Entry();
    stscEntry.first_chunk = ctx.chunkNumber;
    stscEntry.samples_per_chunk = trun.sample_count;
    stscEntry.sample_description_index =
        tfhd.sampleDescriptionIndexPresent()
            ? tfhd.sample_description_index
            : ctx.trex.default_sample_description_index;
    ctx.stscList.add(stscEntry);
    ctx.stcoList.add(offset);
    boolean first = true;
    for (TrackRunBox.Entry entry : trun.entries) {
      int duration = trun.sampleDurationPresent() ? entry.sample_duration : defaultDuration;
      int size = trun.sampleSizePresent() ? entry.sample_size : defaultSize;
      if (duration < 0 || size <= 0 || size > remaining) {
        throw new IOException("Invalid fragment sample duration or size");
      }
      remaining -= size;
      ctx.duration += duration;
      TimeToSampleBox.Entry last = ctx.sttsList.peekLast();
      if (last == null || last.sample_delta != duration) {
        last = new TimeToSampleBox.Entry();
        last.sample_delta = duration;
        ctx.sttsList.add(last);
      }
      last.sample_count++;
      if (trun.sampleCompositionTimeOffsetsPresent()) {
        if (ctx.cttsList.isEmpty()
            || ctx.cttsList.get(ctx.cttsList.size() - 1).sample_offset
                != entry.sample_composition_time_offset) {
          CompositionOffsetBox.Entry e = new CompositionOffsetBox.Entry();
          e.sample_count = 1;
          e.sample_offset = entry.sample_composition_time_offset;
          ctx.cttsList.add(e);
        } else {
          CompositionOffsetBox.Entry e = ctx.cttsList.get(ctx.cttsList.size() - 1);
          e.sample_count += 1;
        }
      }
      SampleSizeBox.Entry stszEntry = new SampleSizeBox.Entry();
      stszEntry.entry_size = size;
      ctx.stszList.add(stszEntry);
      int sampleFlags;
      if (trun.sampleFlagsPresent()) {
        sampleFlags = entry.sample_flags;
      } else {
        if (first && trun.firstSampleFlagsPresent()) {
          sampleFlags = trun.first_sample_flags;
        } else {
          if (tfhd.defaultSampleFlagsPresent()) {
            sampleFlags = tfhd.default_sample_flags;
          } else {
            sampleFlags = ctx.trex.default_sample_flags;
          }
        }
      }
      // is difference sample
      if (((sampleFlags & 0x00010000) >> 16) > 0) {
        // iframe
        SyncSampleBox.Entry e = new SyncSampleBox.Entry();
        e.sample_number = ctx.sampleNumber;
        ctx.stssList.add(e);
      }
      ctx.sampleNumber++;
      first = false;
    }
    ctx.chunkNumber++;
    return available - remaining;
  }

  private static TrackBox createTrak(int id, FragmentCtx ctx, MovieHeaderBox mvhd)
      throws IOException {
    if (ctx.stszList.isEmpty()) {
      throw new IOException("Missing fragment samples");
    }
    TrackBox trak = ctx.trak;
    SampleTableBox stbl = trak.findFirst(Box.stbl);
    TrackHeaderBox tkhd = trak.findFirst(Box.tkhd);
    if (stbl == null || tkhd == null) {
      throw new IOException("Missing fragment track header or sample table");
    }
    stbl.boxes.removeIf(
        box ->
            box.type == Box.stts
                || box.type == Box.stsz
                || box.type == Box.stsc
                || box.type == Box.stco
                || box.type == Box.co64);
    TimeToSampleBox stts = new TimeToSampleBox();
    stbl.boxes.add(stts);
    stts.entry_count = ctx.sttsList.size();
    stts.entries = ctx.sttsList.toArray(new TimeToSampleBox.Entry[0]);
    CompositionOffsetBox ctts = stbl.findFirst(Box.ctts);
    if (ctts != null) {
      ctts.entry_count = ctx.cttsList.size();
      ctts.entries = ctx.cttsList.toArray(new CompositionOffsetBox.Entry[0]);
    }
    SyncSampleBox stss = stbl.findFirst(Box.stss);
    if (stss != null) {
      stss.entry_count = ctx.stssList.size();
      stss.entries = ctx.stssList.toArray(new SyncSampleBox.Entry[0]);
    }
    SampleSizeBox stsz = new SampleSizeBox();
    stbl.boxes.add(stsz);
    stsz.sample_count = ctx.stszList.size();
    stsz.entries = ctx.stszList.toArray(new SampleSizeBox.Entry[0]);
    SampleToChunkBox stsc = new SampleToChunkBox();
    stbl.boxes.add(stsc);
    stsc.entry_count = ctx.stscList.size();
    stsc.entries = ctx.stscList.toArray(new SampleToChunkBox.Entry[0]);
    ChunkOffsetBox stco = new ChunkOffsetBox();
    stbl.boxes.add(stco);
    stco.entry_count = ctx.stcoList.size();
    stco.entries = ctx.stcoList.toArray(new ChunkOffsetBox.Entry[0]);
    tkhd.trackId(id);
    tkhd.enabled(true);
    tkhd.inMovie(true);
    tkhd.inPreview(true);
    tkhd.inPoster(true);
    MediaHeaderBox mdhd = trak.findFirst(Box.mdhd);
    if (mdhd == null || mdhd.timescale <= 0) {
      throw new IOException("Missing or invalid media timescale");
    }
    mdhd.language("eng");
    mdhd.duration = ctx.duration;
    double movieUnits = (double) mvhd.timescale / mdhd.timescale;
    tkhd.duration = Math.round(ctx.duration * movieUnits);
    EditListBox edits = trak.findFirst(Box.elst);
    if (edits != null && edits.entry_count > 0) {
      tkhd.duration = 0;
      for (EditListBox.Entry edit : edits.entries) {
        // Zero means "to the end" in a fragmented file, and "nothing" in a regular one.
        if (edit.segment_duration == 0 && edit.media_time >= 0) {
          edit.segment_duration =
              Math.round(Math.max(0, ctx.duration - edit.media_time) * movieUnits);
        }
        tkhd.duration += edit.segment_duration;
      }
    }
    mvhd.duration = Math.max(mvhd.duration, tkhd.duration);
    if (mdhd.duration > 0xffffffffL) {
      mdhd.version = 1;
    }
    if (tkhd.duration > 0xffffffffL) {
      tkhd.version = 1;
      mvhd.version = 1;
    }
    return trak;
  }

  private static void addMetadata(MovieBox moov, Mp4Info inf) {
    UserDataBox udta = null;
    for (Box child : moov.boxes) {
      if (child.type == Box.udta) {
        udta = (UserDataBox) child;
        break;
      }
    }
    if (udta == null) {
      udta = new UserDataBox();
      moov.boxes.add(udta);
    }
    AppleItemListBox ilst = udta.findFirst(Box.ilst);
    if (ilst == null) {
      MetaBox meta = new MetaBox();
      udta.boxes.add(meta);
      HandlerBox hdlr = new HandlerBox();
      hdlr.handler_type = Bits.make4cc("mdir");
      meta.boxes.add(hdlr);
      ilst = new AppleItemListBox();
      meta.boxes.add(ilst);
    }
    if (inf.title != null) {
      AppleNameBox cnam = new AppleNameBox();
      cnam.value(inf.title);
      putTag(ilst, cnam);
    }
    if (inf.author != null) {
      AppleArtistBox cART = new AppleArtistBox();
      cART.value(inf.author);
      putTag(ilst, cART);
      AppleAlbumArtistBox aART = new AppleAlbumArtistBox();
      aART.value(inf.author);
      putTag(ilst, aART);
    }
    if (inf.album != null) {
      AppleAlbumBox calb = new AppleAlbumBox();
      calb.value(inf.album);
      putTag(ilst, calb);
    }
    AppleMediaTypeBox stik = new AppleMediaTypeBox();
    stik.value(1);
    putTag(ilst, stik);
    // moov/udta/meta/ilst/covr/data
    if (inf.jpg != null) {
      AppleCoverBox covr = new AppleCoverBox();
      covr.setJpg(inf.jpg);
      putTag(ilst, covr);
    }
  }

  private static void putTag(AppleItemListBox items, Box tag) {
    items.boxes.removeIf(old -> old.type == tag.type);
    items.boxes.add(tag);
  }

  private static void notifyCount(DemuxerListener l, long count) {
    if (l != null) {
      l.onRead(count);
    }
  }

  /** Progress callback for {@link Mp4Demuxer}. */
  public interface DemuxerListener {
    /**
     * Reports how many source bytes have been consumed so far.
     *
     * @param count cumulative bytes read from the input (summed over both inputs when muxing two
     *     files); called on the thread running the demuxer
     */
    void onRead(long count);
  }

  private static final class Chunk {
    final RandomAccessFile input;
    final long start;
    BoxEntry offset;
    long length;

    Chunk(RandomAccessFile input, long start, BoxEntry offset) {
      this.offset = offset;
      this.input = input;
      this.start = start;
    }
  }

  private static final class FragmentCtx {
    final LinkedList<TimeToSampleBox.Entry> sttsList;
    final LinkedList<CompositionOffsetBox.Entry> cttsList;
    final LinkedList<SyncSampleBox.Entry> stssList;
    final ArrayList<SampleSizeBox.Entry> stszList;
    final LinkedList<SampleToChunkBox.Entry> stscList;
    final LinkedList<ChunkOffsetBox.Entry> stcoList;
    MovieBox moov;
    TrackBox trak;
    TrackExtendsBox trex;
    long duration;
    int sampleNumber;
    int chunkNumber;

    public FragmentCtx() {
      sttsList = new LinkedList<>();
      cttsList = new LinkedList<>();
      stssList = new LinkedList<>();
      stszList = new ArrayList<>();
      stscList = new LinkedList<>();
      stcoList = new LinkedList<>();
      sampleNumber = 1;
      chunkNumber = 1;
    }
  }
}
