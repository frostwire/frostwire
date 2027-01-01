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
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.ListIterator;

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
   * track and has its chunk offsets recomputed. Overwrites {@code output}.
   *
   * @param input the source MP4, which must contain an audio track ({@code smhd})
   * @param output the file to write, truncated first
   * @param inf the brand and the title, artist, album and cover to write as metadata
   * @param l receives progress as the number of source bytes read so far; may be null
   * @throws IOException if a file cannot be read or written, or the source is malformed
   */
  public static void audio(File input, File output, Mp4Info inf, DemuxerListener l)
      throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(input, "r");
        RandomAccessFile out = new RandomAccessFile(output, "rw")) {
      out.setLength(0);
      ByteBuffer buf = ByteBuffer.allocate(100 * 1024);
      LinkedList<Box> head = IsoFile.head(in, buf);
      if (Box.findFirst(head, Box.mvex) != null) {
        muxFragments(new RandomAccessFile[] {in}, out, inf, buf, l);
      } else {
        TrackBox trak = selectTrack(Box.findFirst(head, Box.moov), false);
        TrackHeaderBox tkhd = trak.findFirst(Box.tkhd);
        trackSimple(tkhd.trackId(), in, out, inf, buf, l);
      }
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

  private static void trackSimple(
      int id,
      RandomAccessFile input,
      RandomAccessFile output,
      Mp4Info inf,
      ByteBuffer buf,
      final DemuxerListener l)
      throws IOException {
    int trackId = id;
    final InputChannel in = new InputChannel(input.getChannel());
    final OutputChannel out = new OutputChannel(output.getChannel());
    final LinkedList<Box> boxes = new LinkedList<>();
    IsoMedia.read(
        in,
        input.length(),
        null,
        buf,
        new IsoMedia.OnBoxListener() {
          @Override
          public boolean onBox(Box b) {
            notifyCount(l, in.count());
            if (b.parent == null) {
              boxes.add(b);
            }
            return b.type != Box.mdat;
          }
        });
    FileTypeBox ftyp = Box.findFirst(boxes, Box.ftyp);
    ftyp.major_brand = inf.majorBrand;
    ftyp.minor_version = 0;
    ftyp.compatible_brands = inf.compatibleBrands;
    MovieBox moov = Box.findFirst(boxes, Box.moov);
    TrackBox trak = null;
    // remove other tracks
    ListIterator<Box> it = moov.boxes.listIterator();
    while (it.hasNext()) {
      Box b = it.next();
      if (b.type != Box.trak) {
        continue;
      }
      TrackHeaderBox tkhd = b.findFirst(Box.tkhd);
      if (tkhd.trackId() != trackId) {
        it.remove();
      } else {
        trak = (TrackBox) b;
      }
    }
    // some fixes
    TrackHeaderBox tkhd = Box.findFirst(boxes, Box.tkhd);
    tkhd.enabled(true);
    tkhd.inMovie(true);
    tkhd.inPreview(true);
    tkhd.inPoster(true);
    MediaHeaderBox mdhd = Box.findFirst(boxes, Box.mdhd);
    mdhd.language("eng");
    // remove old udta boxes
    for (UserDataBox b : moov.<UserDataBox>find(Box.udta)) {
      moov.boxes.remove(b);
    }
    UserDataBox udta = createUdta(inf);
    moov.boxes.add(udta);
    MediaDataBox mdat = Box.findFirst(boxes, Box.mdat);
    SampleToChunkBox stsc = trak.findFirst(Box.stsc);
    SampleSizeBox stsz = trak.findFirst(Box.stsz);
    ChunkOffsetBox stco = trak.findFirst(Box.stco);
    int[] chunkSize = new int[stco.entry_count];
    int chunkIdx = 0;
    int sampleIdx = 0;
    for (int i = 0; i < stsc.entry_count; i++) {
      int a = stsc.entries[i].first_chunk;
      int b = i < stsc.entry_count - 1 ? stsc.entries[i + 1].first_chunk : a + 1;
      for (int j = a; j < b; j++) {
        int sampleSize = 0;
        for (int k = 0; k < stsc.entries[i].samples_per_chunk; k++) {
          sampleSize +=
              stsz.sample_size != 0 ? stsz.sample_size : stsz.entries[sampleIdx].entry_size;
          sampleIdx++;
        }
        chunkSize[chunkIdx] += sampleSize;
        chunkIdx++;
      }
    }
    int[] chunkOffsetOrg = new int[stco.entry_count];
    int offset = (int) (ContainerBox.length(boxes) - mdat.length());
    for (int i = 0; i < stco.entry_count; i++) {
      chunkOffsetOrg[i] = stco.entries[i].chunk_offset;
      stco.entries[i].chunk_offset = offset;
      offset += chunkSize[i];
    }
    IsoMedia.write(out, boxes, buf, IsoMedia.OnBoxListener.ALL);
    for (int i = 0; i < stco.entry_count; i++) {
      int pos = (int) in.count();
      int skp = chunkOffsetOrg[i] - pos;
      if (skp == 0 && i == stco.entry_count - 1) {
        // we are at the end with no more data to copy
        continue;
      }
      IO.skip(in, skp, buf);
      notifyCount(l, in.count());
      IO.copy(in, out, chunkSize[i], buf);
      notifyCount(l, in.count());
    }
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
    OutputChannel out = new OutputChannel(output.getChannel());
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
    LinkedList<Box> boxes = new LinkedList<>();
    FileTypeBox ftyp = new FileTypeBox();
    ftyp.major_brand = inf.majorBrand;
    ftyp.minor_version = 0;
    ftyp.compatible_brands = inf.compatibleBrands;
    ftyp.update();
    boxes.add(ftyp);
    IsoMedia.write(out, boxes, buf, IsoMedia.OnBoxListener.ALL);
    boxes.clear();

    // Index runs in interleaved order. Seek past payloads until we know the exact moov size.
    ArrayList<Chunk> chunks = new ArrayList<>();
    long mediaSize = 0;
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
          if (mdat.length() <= 0 || mdat.length() > in.remaining()) {
            throw new IOException("Invalid fragment media length");
          }
          long end = start + mdat.length();
          mediaSize += indexRuns(ctxs[i], input, box, moofOffset, start, end, chunks);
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
    boxes.add(moov);
    UserDataBox udta = createUdta(inf);
    moov.boxes.add(udta);
    MediaDataBox mdat = new MediaDataBox();
    mdat.length(mediaSize);
    long offset = out.count() + ContainerBox.length(boxes) + (mdat.largesize == null ? 8 : 16);
    for (Chunk chunk : chunks) {
      if (offset > 0xffffffffL) {
        throw new IOException("Chunk offset exceeds stco range");
      }
      chunk.offset.chunk_offset = (int) offset;
      offset += chunk.length;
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
    long r = ch.count();
    b.read(ch, buf);
    r = ch.count() - r;
    long length = b.length();
    if (r < length) {
      if (type != Box.mdat) {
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

  private static long indexRuns(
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
      return 0;
    }

    LinkedList<TrackRunBox> runs = selected.parent.find(Box.trun);
    if (runs.isEmpty()) {
      throw new IOException("Missing fragment runs");
    }
    long base = fragmentBase(ctx.moov, headers, selected, moofOffset);
    long cursor = base;
    long mediaSize = 0;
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
      Chunk chunk = new Chunk(input, cursor);
      chunk.length = processChunk(ctx, selected, run, chunk.offset, end - cursor);
      chunks.add(chunk);
      cursor += chunk.length;
      mediaSize += chunk.length;
    }
    return mediaSize;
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

  private static UserDataBox createUdta(Mp4Info inf) {
    UserDataBox udta = new UserDataBox();
    MetaBox meta = new MetaBox();
    udta.boxes.add(meta);
    HandlerBox hdlr = new HandlerBox();
    hdlr.handler_type = Bits.make4cc("mdir");
    meta.boxes.add(hdlr);
    AppleItemListBox ilst = new AppleItemListBox();
    meta.boxes.add(ilst);
    if (inf.title != null) {
      AppleNameBox cnam = new AppleNameBox();
      cnam.value(inf.title);
      ilst.boxes.add(cnam);
    }
    if (inf.author != null) {
      AppleArtistBox cART = new AppleArtistBox();
      cART.value(inf.author);
      ilst.boxes.add(cART);
      AppleAlbumArtistBox aART = new AppleAlbumArtistBox();
      aART.value(inf.author);
      ilst.boxes.add(aART);
    }
    if (inf.album != null) {
      AppleAlbumBox calb = new AppleAlbumBox();
      calb.value(inf.album);
      ilst.boxes.add(calb);
    }
    AppleMediaTypeBox stik = new AppleMediaTypeBox();
    stik.value(1);
    ilst.boxes.add(stik);
    // moov/udta/meta/ilst/covr/data
    if (inf.jpg != null) {
      AppleCoverBox covr = new AppleCoverBox();
      covr.setJpg(inf.jpg);
      ilst.boxes.add(covr);
    }
    return udta;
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
    final ChunkOffsetBox.Entry offset = new ChunkOffsetBox.Entry();
    long length;

    Chunk(RandomAccessFile input, long start) {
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
