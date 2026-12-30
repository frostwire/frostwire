package com.limegroup.gnutella;

import com.frostwire.util.FileKinds;
import com.limegroup.gnutella.gui.I18n;
import java.io.Serializable;
import java.util.*;
import java.util.Objects;
import org.limewire.collection.Comparators;
import org.limewire.util.FileUtils;

/**
 * A generic type of media, i.e., "video" or "audio". Many different file formats can be of the same
 * media type. MediaType's are immutable.
 *
 * <p>// See http://www.mrc-cbu.cam.ac.uk/Help/mimedefault.html
 *
 * <p>Implementation note: Since MediaType implements serialization and there are inner anonymous
 * classes be careful where to add new inner classes and fields.
 */
public class MediaType implements Serializable {
  /** Schema name of the books and documents category. */
  public static final String SCHEMA_DOCUMENTS = "document";

  /** Schema name of the programs and archives category. */
  public static final String SCHEMA_PROGRAMS = "application";

  /** Schema name of the audio category. */
  public static final String SCHEMA_AUDIO = "audio";

  /** Schema name of the video category. */
  public static final String SCHEMA_VIDEO = "video";

  /** Schema name of the images category. */
  public static final String SCHEMA_IMAGES = "image";

  /** Schema name of the {@code .torrent} category. */
  public static final String SCHEMA_TORRENTS =
      "torrent"; // possibly magnet might be added in the future

  // These values should match standard MIME content-type
  // categories and/or XSD schema names.
  private static final String SCHEMA_ANY_TYPE = "*";
  // These are used as resource keys to retreive descriptions in the GUI
  private static final String ANY_TYPE = I18n.tr("All Types");
  private static final String DOCUMENTS = I18n.tr("Books/Docs");
  private static final String PROGRAMS = I18n.tr("Programs");
  private static final String AUDIO = I18n.tr("Audio");
  private static final String VIDEO = I18n.tr("Video");
  private static final String IMAGES = I18n.tr("Images");
  private static final String TORRENTS = I18n.tr("Torrents");

  /** Type for 'any file' */
  private static final MediaType TYPE_ANY =
      new MediaType(SCHEMA_ANY_TYPE, ANY_TYPE, null) {
        // required SVUID because we're constructing an anonymous class.
        // the id is taken from old limewire builds, versions 4.4 to 4.12

        public boolean matches(String ext) {
          return true;
        }
      };

  /** Type for 'documents' */
  private static final MediaType TYPE_DOCUMENTS =
      new MediaType(SCHEMA_DOCUMENTS, DOCUMENTS, FileKinds.DOCUMENTS.toArray(new String[0]));

  /** Type for linux/osx programs, used for Aggregator. */
  private static final MediaType TYPE_LINUX_OSX_PROGRAMS =
      new MediaType(
          SCHEMA_PROGRAMS,
          PROGRAMS,
          new String[] {
            "bin", "mdb", "sh", "csh", "awk", "pl", "rpm", "deb", "gz", "gzip", "z", "bz2", "zoo",
            "tar", "tgz", "taz", "shar", "hqx", "sit", "dmg", "7z", "jar", "zip", "nrg", "cue",
            "iso", "jnlp", "rar", "sh", "apk"
          });

  /** Type for windows programs, used for Aggregator. */
  private static final MediaType TYPE_WINDOWS_PROGRAMS =
      new MediaType(
          SCHEMA_PROGRAMS,
          PROGRAMS,
          new String[] {
            "exe", "zip", "jar", "cab", "msi", "msp", "arj", "rar", "ace", "lzh", "lha", "bin",
            "nrg", "cue", "iso", "jnlp", "apk"
          });

  /** Type for 'programs' */
  private static final MediaType TYPE_PROGRAMS =
      new MediaType(
          SCHEMA_PROGRAMS,
          PROGRAMS,
          makeArray(TYPE_LINUX_OSX_PROGRAMS.exts, TYPE_WINDOWS_PROGRAMS.exts));

  /** Type for 'audio' */
  private static final MediaType TYPE_AUDIO =
      new MediaType(SCHEMA_AUDIO, AUDIO, FileKinds.AUDIO.toArray(new String[0]));

  /** Type for 'video' */
  private static final MediaType TYPE_VIDEO =
      new MediaType(SCHEMA_VIDEO, VIDEO, FileKinds.VIDEO.toArray(new String[0]));

  /** Type for 'images' */
  private static final MediaType TYPE_IMAGES =
      new MediaType(SCHEMA_IMAGES, IMAGES, FileKinds.PICTURES.toArray(new String[0]));

  /** Type for 'torrents' */
  private static final MediaType TYPE_TORRENTS =
      new MediaType(SCHEMA_TORRENTS, TORRENTS, new String[] {"torrent"});

  /** All media types. */
  private static final MediaType[] ALL_MEDIA_TYPES =
      new MediaType[] {
        TYPE_AUDIO, TYPE_DOCUMENTS, TYPE_IMAGES, TYPE_PROGRAMS, TYPE_TORRENTS, TYPE_VIDEO, TYPE_ANY
      };

  /** The description of this MediaType. */
  private final String schema;

  /** The key to look up this MediaType. */
  private final String descriptionKey;

  /** The list of extensions within this MediaType. */
  private final Set<String> exts;

  private final String[] extsArray;

  /**
   * @param schema a MIME compliant non-localizable identifier, that matches file categories (and
   *     XSD schema names).
   * @param descriptionKey a media identifier that can be used to retreive a localizable descriptive
   *     text.
   * @param extensions a list of all file extensions of this type. Must be all lowercase. If null,
   *     this matches any file.
   */
  private MediaType(String schema, String descriptionKey, String[] extensions) {
    if (schema == null) {
      throw new NullPointerException("schema must not be null");
    }
    this.schema = schema;
    this.descriptionKey = descriptionKey;
    if (extensions == null) {
      this.exts = Collections.emptySet();
      this.extsArray = new String[0];
    } else {
      Set<String> set = new TreeSet<>(Comparators.caseInsensitiveStringComparator());
      set.addAll(Arrays.asList(extensions));
      this.exts = set;
      this.extsArray = exts.toArray(new String[0]);
    }
  }

  /** Returns all default media types. */
  public static MediaType[] getDefaultMediaTypes() {
    return ALL_MEDIA_TYPES;
  }

  /** Retrieves the media type for the specified schema's description. */
  public static MediaType getMediaTypeForSchema(String schema) {
    for (int i = ALL_MEDIA_TYPES.length; --i >= 0; )
      if (schema.equals(ALL_MEDIA_TYPES[i].schema)) return ALL_MEDIA_TYPES[i];
    return null;
  }

  /** Retrieves the media type for the specified extension. */
  public static MediaType getMediaTypeForExtension(String ext) {
    for (int i = ALL_MEDIA_TYPES.length; --i >= 0; )
      if (ALL_MEDIA_TYPES[i].exts.contains(ext)) return ALL_MEDIA_TYPES[i];
    return null;
  }

  /** Retrieves the any media type. */
  public static MediaType getAnyTypeMediaType() {
    return TYPE_ANY;
  }

  /** Retrieves the audio media type. */
  public static MediaType getAudioMediaType() {
    return TYPE_AUDIO;
  }

  /** Retrieves the video media type. */
  public static MediaType getVideoMediaType() {
    return TYPE_VIDEO;
  }

  /** Retrieves the image media type. */
  public static MediaType getImageMediaType() {
    return TYPE_IMAGES;
  }

  /** Retrieves torrent type. */
  public static MediaType getTorrentMediaType() {
    return TYPE_TORRENTS;
  }

  /** Retrieves the document media type. */
  public static MediaType getDocumentMediaType() {
    return TYPE_DOCUMENTS;
  }

  /** Retrieves the programs media type. */
  public static MediaType getProgramMediaType() {
    return TYPE_PROGRAMS;
  }

  /** Utility that makes an array out of two sets. */
  private static String[] makeArray(Set<String> one, Set<String> two) {
    Set<String> all = new HashSet<>(one);
    all.addAll(two);
    return all.toArray(new String[0]);
  }

  /**
   * Returns true if a file with the given name is of this media type, i.e., the suffix of the
   * filename matches one of this' extensions.
   */
  public boolean matches(String filename) {
    if (exts == null) return true;
    return FileUtils.hasExtension(filename, extsArray);
  }

  /**
   * Returns this' media-type (a MIME content-type category) (previously returned a description key)
   */
  public String toString() {
    return schema;
  }

  /**
   * Returns this' description key in localizable resources (now distinct from the result of the
   * toString method)
   */
  public String getDescriptionKey() {
    return descriptionKey;
  }

  /** Returns the MIME-Type of this. */
  public String getMimeType() {
    return schema;
  }

  /** Returns the extensions for this media type. */
  public Set<String> getExtensions() {
    return exts;
  }

  @Override
  public boolean equals(Object obj) {
    if (obj instanceof MediaType) {
      MediaType type = (MediaType) obj;
      return schema.equals(type.schema) && exts.equals(type.exts);
    }
    return false;
  }

  @Override
  public int hashCode() {
    return Objects.hash(schema, exts);
  }
}
