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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.LinkedList;

/**
 * Base class of the ISO base media file format box tree (ISO/IEC 14496-12): a box has a 32-bit
 * size, a four-character type and a payload that is either fields, child boxes or both. The {@code
 * public static final int} constants are the four-character codes as 32-bit big-endian integers,
 * covering box types, handler types and brands. Subclasses are created through a type-to-class
 * mapping; types without a class become {@link UnknownBox}.
 *
 * @author gubatron
 * @author aldenml
 */
public class Box {
  /**
   * Box type {@code uuid}: an extended box whose real type is the 16-byte user type that follows
   * the header.
   */
  public static final int uuid = Bits.make4cc("uuid");

  /** Handler type {@code soun} (in {@code hdlr}) of an audio track. */
  public static final int soun = Bits.make4cc("soun");

  /** Handler type {@code vide} (in {@code hdlr}) of a video track. */
  public static final int vide = Bits.make4cc("vide");

  /** Handler type {@code hint} (in {@code hdlr}) of a hint (streaming) track. */
  public static final int hint = Bits.make4cc("hint");

  /** Type {@code data} of the atom that carries the value inside an iTunes metadata item. */
  public static final int data = Bits.make4cc("data");

  /** Major brand {@code MP4 } (ISO MP4 video) for {@code ftyp}. */
  public static final int MP4_ = Bits.make4cc("MP4 ");

  /** Major brand {@code M4A } (iTunes audio) for {@code ftyp}. */
  public static final int M4A_ = Bits.make4cc("M4A ");

  /** Brand {@code dash} marking DASH segmented MP4 files in {@code ftyp}. */
  public static final int dash = Bits.make4cc("dash");

  /** Compatible brand {@code mp41} (MP4 version 1) for {@code ftyp}. */
  public static final int mp41 = Bits.make4cc("mp41");

  /** Compatible brand {@code mp42} (MP4 version 2) for {@code ftyp}. */
  public static final int mp42 = Bits.make4cc("mp42");

  /** Compatible brand {@code isom} (ISO base media file format) for {@code ftyp}. */
  public static final int isom = Bits.make4cc("isom");

  /** Compatible brand {@code iso6} (ISO base media file format, edition 6) for {@code ftyp}. */
  public static final int iso6 = Bits.make4cc("iso6");

  /**
   * Compatible brand {@code avc1} (H.264/AVC) for {@code ftyp}; also the sample entry code of H.264
   * video.
   */
  public static final int avc1 = Bits.make4cc("avc1");

  /** Four zero bytes; used as an empty brand at the end of the compatible brand lists. */
  public static final int zero = Bits.make4cc("\0\0\0\0");

  /** Media data box {@code mdat}: the sample bytes of all tracks. */
  public static final int mdat = Bits.make4cc("mdat");

  /** File type box {@code ftyp}: brand and compatibility of the file. */
  public static final int ftyp = Bits.make4cc("ftyp");

  /** Movie box {@code moov}: container of all presentation metadata. */
  public static final int moov = Bits.make4cc("moov");

  /** Movie header box {@code mvhd}: timescale, duration and rate of the presentation. */
  public static final int mvhd = Bits.make4cc("mvhd");

  /** Initial object descriptor box {@code iods} of MPEG-4 files. */
  public static final int iods = Bits.make4cc("iods");

  /** Track box {@code trak}: container of one track. */
  public static final int trak = Bits.make4cc("trak");

  /** Track header box {@code tkhd}: id, duration and size of a track. */
  public static final int tkhd = Bits.make4cc("tkhd");

  /**
   * Track reference box {@code tref}: links a track to others (for example a hint track to its
   * media).
   */
  public static final int tref = Bits.make4cc("tref");

  /** Edit box {@code edts}: container of the edit list. */
  public static final int edts = Bits.make4cc("edts");

  /** Edit list box {@code elst}: maps the track timeline to its media. */
  public static final int elst = Bits.make4cc("elst");

  /** User data box {@code udta}: container of free-form metadata. */
  public static final int udta = Bits.make4cc("udta");

  /** Media box {@code mdia}: container of a track's media description. */
  public static final int mdia = Bits.make4cc("mdia");

  /** Media header box {@code mdhd}: timescale, duration and language of a track's media. */
  public static final int mdhd = Bits.make4cc("mdhd");

  /** Handler reference box {@code hdlr}: kind of media (or metadata) handled. */
  public static final int hdlr = Bits.make4cc("hdlr");

  /**
   * Media information box {@code minf}: container of the media header, data information and sample
   * table.
   */
  public static final int minf = Bits.make4cc("minf");

  /** Video media header box {@code vmhd}: marks a video track. */
  public static final int vmhd = Bits.make4cc("vmhd");

  /** Sound media header box {@code smhd}: marks an audio track. */
  public static final int smhd = Bits.make4cc("smhd");

  /** Hint media header box {@code hmhd}: marks a hint track. */
  public static final int hmhd = Bits.make4cc("hmhd");

  /** Null media header box {@code nmhd}: for tracks of other media types. */
  public static final int nmhd = Bits.make4cc("nmhd");

  /** Data information box {@code dinf}: container of the data reference table. */
  public static final int dinf = Bits.make4cc("dinf");

  /** Data reference box {@code dref}: where the media data of a track is located. */
  public static final int dref = Bits.make4cc("dref");

  /** Data entry URL box {@code url } inside {@code dref}. */
  public static final int url_ = Bits.make4cc("url ");

  /** Data entry URN box {@code urn } inside {@code dref}. */
  public static final int urn_ = Bits.make4cc("urn ");

  /** Sample table box {@code stbl}: container of the sample tables of a track. */
  public static final int stbl = Bits.make4cc("stbl");

  /** Sample description box {@code stsd}: the codec configurations of a track. */
  public static final int stsd = Bits.make4cc("stsd");

  /** Decoding time to sample box {@code stts}: sample durations. */
  public static final int stts = Bits.make4cc("stts");

  /** Composition time to sample box {@code ctts}: composition offsets for reordered frames. */
  public static final int ctts = Bits.make4cc("ctts");

  /** Sync sample box {@code stss}: the keyframes of a track. */
  public static final int stss = Bits.make4cc("stss");

  /** Shadow sync sample box {@code stsh}: alternative sync samples. */
  public static final int stsh = Bits.make4cc("stsh");

  /** Sample to group box {@code sbgp}: assigns samples to sample groups. */
  public static final int sbgp = Bits.make4cc("sbgp");

  /** Sample to chunk box {@code stsc}: how many samples each chunk holds. */
  public static final int stsc = Bits.make4cc("stsc");

  /** Sample size box {@code stsz}: size of each sample. */
  public static final int stsz = Bits.make4cc("stsz");

  /** Compact sample size box {@code stz2}: sample sizes in 4, 8 or 16 bits. */
  public static final int stz2 = Bits.make4cc("stz2");

  /** Chunk offset box {@code stco}: 32-bit file offsets of the chunks. */
  public static final int stco = Bits.make4cc("stco");

  /** Chunk offset box {@code co64}: 64-bit file offsets of the chunks. */
  public static final int co64 = Bits.make4cc("co64");

  /** Elementary stream descriptor box {@code esds}: MPEG-4 codec configuration. */
  public static final int esds = Bits.make4cc("esds");

  /** Metadata box {@code meta}: container of metadata boxes. */
  public static final int meta = Bits.make4cc("meta");

  /** Item list box {@code ilst}: the iTunes metadata items. */
  public static final int ilst = Bits.make4cc("ilst");

  /** iTunes item {@code ©nam}: track title. */
  public static final int Cnam = Bits.make4cc("©nam");

  /** iTunes item {@code ©ART}: artist. */
  public static final int CART = Bits.make4cc("©ART");

  /** iTunes item {@code aART}: album artist. */
  public static final int aART = Bits.make4cc("aART");

  /** iTunes item {@code ©alb}: album title. */
  public static final int Calb = Bits.make4cc("©alb");

  /** iTunes item {@code stik}: media kind (music, movie, podcast and so on). */
  public static final int stik = Bits.make4cc("stik");

  /** iTunes item {@code covr}: cover art image. */
  public static final int covr = Bits.make4cc("covr");

  /** iTunes item {@code ©cmt}: comment. */
  public static final int Ccmt = Bits.make4cc("©cmt");

  /** iTunes item {@code ©gen}: free-text genre. */
  public static final int Cgen = Bits.make4cc("©gen");

  /** iTunes item {@code gnre}: numeric genre id. */
  public static final int gnre = Bits.make4cc("gnre");

  /** iTunes item {@code ©day}: release date. */
  public static final int Cday = Bits.make4cc("©day");

  /**
   * iTunes item {@code trkn}: track number; defined here but not decoded, it is read as an {@link
   * UnknownBox}.
   */
  public static final int trkn = Bits.make4cc("trkn");

  /** Free space box {@code free}: padding to be ignored. */
  public static final int free = Bits.make4cc("free");

  /** Free space box {@code skip}: padding to be ignored. */
  public static final int skip = Bits.make4cc("skip");

  /** Movie extends box {@code mvex}: its presence means the file is fragmented. */
  public static final int mvex = Bits.make4cc("mvex");

  /** Track extends box {@code trex}: default values for a track's fragments. */
  public static final int trex = Bits.make4cc("trex");

  /**
   * Segment index box {@code sidx}: locations and durations of the segments of a fragmented file.
   */
  public static final int sidx = Bits.make4cc("sidx");

  /** Movie fragment box {@code moof}: container of one fragment's metadata. */
  public static final int moof = Bits.make4cc("moof");

  /** Movie fragment header box {@code mfhd}: fragment sequence number. */
  public static final int mfhd = Bits.make4cc("mfhd");

  /** Track fragment box {@code traf}: container of one track's data in a fragment. */
  public static final int traf = Bits.make4cc("traf");

  /** Track fragment header box {@code tfhd}: track id and defaults of a fragment. */
  public static final int tfhd = Bits.make4cc("tfhd");

  /** Track fragment decode time box {@code tfdt}: decoding time of the fragment's first sample. */
  public static final int tfdt = Bits.make4cc("tfdt");

  /** Track run box {@code trun}: the samples of a fragment. */
  public static final int trun = Bits.make4cc("trun");

  /**
   * IPMP control box {@code ipmc} (intellectual property management); only used to order children
   * of {@code moov} and {@code meta}.
   */
  public static final int ipmc = Bits.make4cc("ipmc");

  /** Sample padding bits box {@code padb}; only used to order the children of {@code stbl}. */
  public static final int padb = Bits.make4cc("padb");

  /**
   * Sample degradation priority box {@code stdp}; only used to order the children of {@code stbl}.
   */
  public static final int stdp = Bits.make4cc("stdp");

  /**
   * Independent and disposable samples box {@code sdtp}; only used to order children of {@code
   * stbl} and {@code traf}.
   */
  public static final int sdtp = Bits.make4cc("sdtp");

  /** Sample group description box {@code sgpd}; only used to order the children of {@code stbl}. */
  public static final int sgpd = Bits.make4cc("sgpd");

  /**
   * Sub-sample information box {@code subs}; only used to order children of {@code stbl} and {@code
   * traf}.
   */
  public static final int subs = Bits.make4cc("subs");

  /**
   * Movie extends header box {@code mehd}: overall fragment duration; only used to order the
   * children of {@code mvex}.
   */
  public static final int mehd = Bits.make4cc("mehd");

  /**
   * Movie fragment random access box {@code mfra}: container of the random access tables at the end
   * of a fragmented file.
   */
  public static final int mfra = Bits.make4cc("mfra");

  /**
   * Track fragment random access box {@code tfra}; only used to order the children of {@code mfra}.
   */
  public static final int tfra = Bits.make4cc("tfra");

  /**
   * Movie fragment random access offset box {@code mfro}; only used to order the children of {@code
   * mfra}.
   */
  public static final int mfro = Bits.make4cc("mfro");

  /** Copyright box {@code cprt}; only used to order the children of {@code udta}. */
  public static final int cprt = Bits.make4cc("cprt");

  /** Item location box {@code iloc}; only used to order the children of {@code meta}. */
  public static final int iloc = Bits.make4cc("iloc");

  /** Item protection box {@code ipro}: container of protection scheme information. */
  public static final int ipro = Bits.make4cc("ipro");

  /** Item information box {@code iinf}; only used to order the children of {@code meta}. */
  public static final int iinf = Bits.make4cc("iinf");

  /** XML box {@code xml } of {@code meta}; only used to order its children. */
  public static final int xml_ = Bits.make4cc("xml ");

  /** Binary XML box {@code bxml} of {@code meta}; only used to order its children. */
  public static final int bxml = Bits.make4cc("bxml");

  /** Primary item box {@code pitm} of {@code meta}; only used to order its children. */
  public static final int pitm = Bits.make4cc("pitm");

  /** Protection scheme information box {@code sinf}: container for the scheme boxes. */
  public static final int sinf = Bits.make4cc("sinf");

  /** Original format box {@code frma}; only used to order the children of {@code sinf}. */
  public static final int frma = Bits.make4cc("frma");

  /** IPMP information box {@code imif}; only used to order the children of {@code sinf}. */
  public static final int imif = Bits.make4cc("imif");

  /** Scheme type box {@code schm}; only used to order the children of {@code sinf}. */
  public static final int schm = Bits.make4cc("schm");

  /** Scheme information box {@code schi}; only used to order the children of {@code sinf}. */
  public static final int schi = Bits.make4cc("schi");

  private static final HashMap<Integer, BoxLambda> mapping = buildMapping();

  /** Four-character code of this box type, one of the constants of this class. */
  protected final int type;

  /**
   * The 32-bit size field of the box header: the whole box length in bytes, 1 when the real size is
   * in {@code largesize}, or 0 when the box runs to the end of the file.
   */
  protected int size;

  /**
   * The 64-bit size of the whole box in bytes, present only when {@code size} is 1; null otherwise.
   */
  protected Long largesize;

  /** The 16-byte extended type of a {@code uuid} box; null for other boxes. */
  protected byte[] usertype;

  /**
   * The container this box was read from; null for top-level boxes and for boxes built in memory.
   */
  protected Box parent;

  /** The child boxes in file order, or null when this box type holds no children. */
  protected LinkedList<Box> boxes;

  Box(int type) {
    this.type = type;
  }

  /**
   * Finds boxes of a type in a list: first looks at the given boxes, and only when none match,
   * descends into the children of each box (recursively) and collects what it finds there.
   *
   * @param boxes the boxes to search
   * @param type a four-character code constant of this class
   * @param <T> the expected box class; the cast is unchecked
   * @return the matching boxes in order, empty if none
   */
  @SuppressWarnings("unchecked")
  public static <T extends Box> LinkedList<T> find(LinkedList<Box> boxes, int type) {
    LinkedList<T> l = new LinkedList<>();
    for (Box b : boxes) {
      if (b.type == type) {
        l.add((T) b);
      }
    }
    if (l.isEmpty()) {
      for (Box b : boxes) {
        if (b.boxes != null) {
          LinkedList<T> t = find(b.boxes, type);
          if (!t.isEmpty()) {
            l.addAll(t);
          }
        }
      }
    }
    return l;
  }

  /**
   * Finds the first box of a type: the given boxes are checked first, then each box's children
   * depth-first.
   *
   * @param boxes the boxes to search
   * @param type a four-character code constant of this class
   * @param <T> the expected box class; the cast is unchecked
   * @return the first match, or null if there is none
   */
  @SuppressWarnings("unchecked")
  public static <T extends Box> T findFirst(LinkedList<Box> boxes, int type) {
    for (Box b : boxes) {
      if (b.type == type) {
        return (T) b;
      }
    }
    for (Box b : boxes) {
      if (b.boxes != null) {
        T t = findFirst(b.boxes, type);
        if (t != null) {
          return t;
        }
      }
    }
    return null;
  }

  static Box empty(int type) {
    BoxLambda p = mapping.get(type);
    if (p != null) {
      return p.empty();
    } else {
      return new UnknownBox(type);
    }
  }

  private static HashMap<Integer, BoxLambda> buildMapping() {
    HashMap<Integer, BoxLambda> map = new HashMap<>();
    map.put(
        mdat,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MediaDataBox();
          }
        });
    map.put(
        ftyp,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new FileTypeBox();
          }
        });
    map.put(
        moov,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MovieBox();
          }
        });
    map.put(
        mvhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MovieHeaderBox();
          }
        });
    map.put(
        iods,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new ObjectDescriptorBox();
          }
        });
    map.put(
        trak,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackBox();
          }
        });
    map.put(
        tkhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackHeaderBox();
          }
        });
    map.put(
        edts,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new EditBox();
          }
        });
    map.put(
        elst,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new EditListBox();
          }
        });
    map.put(
        udta,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new UserDataBox();
          }
        });
    map.put(
        mdia,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MediaBox();
          }
        });
    map.put(
        mdhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MediaHeaderBox();
          }
        });
    map.put(
        hdlr,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new HandlerBox();
          }
        });
    map.put(
        minf,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MediaInformationBox();
          }
        });
    map.put(
        vmhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new VideoMediaHeaderBox();
          }
        });
    map.put(
        smhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SoundMediaHeaderBox();
          }
        });
    map.put(
        hmhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new HintMediaHeaderBox();
          }
        });
    map.put(
        nmhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new NullMediaHeaderBox();
          }
        });
    map.put(
        dinf,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new DataInformationBox();
          }
        });
    map.put(
        dref,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new DataReferenceBox();
          }
        });
    map.put(
        url_,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new DataEntryUrlBox();
          }
        });
    map.put(
        urn_,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new DataEntryUrnBox();
          }
        });
    map.put(
        stbl,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SampleTableBox();
          }
        });
    map.put(
        stsd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SampleDescriptionBox();
          }
        });
    map.put(
        stts,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TimeToSampleBox();
          }
        });
    map.put(
        ctts,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new CompositionOffsetBox();
          }
        });
    map.put(
        stss,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SyncSampleBox();
          }
        });
    map.put(
        stsh,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new ShadowSyncSampleBox();
          }
        });
    map.put(
        sbgp,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SampleToGroupBox();
          }
        });
    map.put(
        stsc,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SampleToChunkBox();
          }
        });
    map.put(
        stsz,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SampleSizeBox();
          }
        });
    map.put(
        stz2,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new CompactSampleSizeBox();
          }
        });
    map.put(
        stco,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new ChunkOffsetBox();
          }
        });
    map.put(
        co64,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new ChunkLargeOffsetBox();
          }
        });
    map.put(
        esds,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new ESDBox();
          }
        });
    map.put(
        meta,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MetaBox();
          }
        });
    map.put(
        ilst,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleItemListBox();
          }
        });
    map.put(
        Cnam,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleNameBox();
          }
        });
    map.put(
        CART,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleArtistBox();
          }
        });
    map.put(
        aART,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleAlbumArtistBox();
          }
        });
    map.put(
        Calb,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleAlbumBox();
          }
        });
    map.put(
        stik,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleMediaTypeBox();
          }
        });
    map.put(
        covr,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleCoverBox();
          }
        });
    map.put(
        Ccmt,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleCommentBox();
          }
        });
    map.put(
        Cgen,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleGenreBox();
          }
        });
    map.put(
        gnre,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleGenreIDBox();
          }
        });
    map.put(
        Cday,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new AppleYearBox();
          }
        });
    map.put(
        free,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new FreeSpaceBox(free);
          }
        });
    map.put(
        skip,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new FreeSpaceBox(skip);
          }
        });
    map.put(
        mvex,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MovieExtendsBox();
          }
        });
    map.put(
        trex,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackExtendsBox();
          }
        });
    map.put(
        sidx,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new SegmentIndexBox();
          }
        });
    map.put(
        moof,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MovieFragmentBox();
          }
        });
    map.put(
        mfhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new MovieFragmentHeaderBox();
          }
        });
    map.put(
        traf,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackFragmentBox();
          }
        });
    map.put(
        tfhd,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackFragmentHeaderBox();
          }
        });
    map.put(
        tfdt,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackFragmentBaseMediaDecodeTimeBox();
          }
        });
    map.put(
        trun,
        new BoxLambda() {
          @Override
          public Box empty() {
            return new TrackRunBox();
          }
        });
    return map;
  }

  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    throw new UnsupportedOperationException(Bits.make4cc(type));
  }

  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    throw new UnsupportedOperationException(Bits.make4cc(type));
  }

  void update() {
    throw new UnsupportedOperationException(Bits.make4cc(type));
  }

  /**
   * Returns {@code count}, a number of entries read from this box, once this box and the file still
   * have room for that many entries of at least {@code minBytesPerEntry} bytes each. Call it before
   * allocating anything for the entries: a corrupt or hostile count would otherwise allocate
   * gigabytes from a few bytes.
   *
   * <p>Entries with no fields in this box ({@code minBytesPerEntry} 0, such as a trun whose samples
   * all take tfhd's defaults) take no room in it, but each stands for at least one byte of media
   * later in the file: their count is bounded by the rest of the file instead
   * (frostwire/frostwire#1354).
   */
  final int entryCount(InputChannel ch, int count, int minBytesPerEntry) throws IOException {
    long room = ch.remaining();
    long length = length();
    if (length >= 0 && minBytesPerEntry > 0) {
      room = Math.min(room, length);
    }
    if (count < 0 || (long) count * Math.max(1, minBytesPerEntry) > room) {
      throw new IOException("Invalid entry count " + count + " in " + Bits.make4cc(type));
    }
    return count;
  }

  /**
   * The bytes of this box after its first {@code fieldsBytes} bytes of fields. Checked, since the
   * size comes from the file: an {@link IOException} if the box is shorter than those fields, runs
   * to the end of the file, or is too large to hold in memory.
   */
  final int payloadLength(int fieldsBytes) throws IOException {
    long length = length();
    long n = length - fieldsBytes;
    if (length < 0 || n < 0 || n > Integer.MAX_VALUE) {
      throw new IOException("Invalid payload of " + n + " bytes in box " + Bits.make4cc(type));
    }
    return (int) n;
  }

  final long length() {
    long n = size - 8;
    if (size == 1) {
      n = largesize - 16;
    } else if (size == 0) {
      return -1;
    }
    if (type == uuid) {
      n = n - 16;
    }
    if (n < 0) {
      throw new UnsupportedOperationException("negative long value: " + n);
    }
    return n;
  }

  final void length(long value) {
    if (value < 0) {
      throw new IllegalArgumentException("negative long value: " + value);
    }
    long s = value;
    if (type == uuid) {
      s = s + 16;
    }
    if (s <= Integer.MAX_VALUE - 8) {
      size = (int) (s + 8);
      largesize = null;
    } else {
      size = 1;
      largesize = s + 16;
    }
  }

  /**
   * Finds boxes of a type among this box's children, searching deeper only when no direct child
   * matches; see {@link #find(LinkedList, int)}.
   *
   * @param type a four-character code constant of this class
   * @param <T> the expected box class; the cast is unchecked
   * @return the matching boxes, empty if none or if this box has no children
   */
  public final <T extends Box> LinkedList<T> find(int type) {
    return boxes != null ? Box.find(boxes, type) : new LinkedList<T>();
  }

  /**
   * Finds the first box of a type among this box's descendants, direct children first; see {@link
   * #findFirst(LinkedList, int)}.
   *
   * @param type a four-character code constant of this class
   * @param <T> the expected box class; the cast is unchecked
   * @return the first match, or null if none or if this box has no children
   */
  public final <T extends Box> T findFirst(int type) {
    return boxes != null ? Box.findFirst(boxes, type) : null;
  }

  @Override
  public String toString() {
    return Bits.make4cc(type);
  }

  private interface BoxLambda {
    Box empty();
  }
}
