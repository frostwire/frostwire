/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.core;

import com.frostwire.android.R;
import java.io.ObjectStreamException;
import java.io.Serializable;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;
import java.util.TreeSet;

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

  // These values should match standard MIME content-type
  // categories and/or XSD schema names.
  /** Schema of user-defined media types ("custom"); not used by any of the built-in types. */
  public static final String SCHEMA_CUSTOM = "custom";

  /** Schema (MIME category) of the documents type, {@code "document"}. */
  public static final String SCHEMA_DOCUMENTS = "document";

  /** Schema (MIME category) of the applications type, {@code "application"}. */
  public static final String SCHEMA_PROGRAMS = "application";

  /** Schema (MIME category) of the audio type, {@code "audio"}. */
  public static final String SCHEMA_AUDIO = "audio";

  /** Schema (MIME category) of the video type, {@code "video"}. */
  public static final String SCHEMA_VIDEO = "video";

  /** Schema (MIME category) of the pictures type, {@code "image"}. */
  public static final String SCHEMA_IMAGES = "image";

  /** Schema of the torrents type, {@code "torrent"}; magnet links might be added in the future. */
  public static final String SCHEMA_TORRENTS = "torrent";

  /**
   * Schema for anything that is not one of the other categories, {@code "other"}; not used by the
   * built-in types.
   */
  public static final String SCHEMA_OTHER = "other";

  // These are used as resource keys to retrieve descriptions in the GUI
  /** String resource id of the localized name of the documents media type (used by the GUI). */
  public static final int DOCUMENTS_STRING_RESOURCE_ID = R.string.media_type_documents;

  /** String resource id of the localized name of the applications media type (used by the GUI). */
  public static final int APPLICATIONS_STRING_RESOURCE_ID = R.string.media_type_applications;

  /** String resource id of the localized name of the audio media type (used by the GUI). */
  public static final int AUDIO_STRING_RESOURCE_ID = R.string.media_type_audio;

  /** String resource id of the localized name of the video media type (used by the GUI). */
  public static final int VIDEO_STRING_RESOURCE_ID = R.string.media_type_video;

  /** String resource id of the localized name of the pictures media type (used by the GUI). */
  public static final int IMAGES_STRING_RESOURCE_ID = R.string.media_type_images;

  /** String resource id of the localized name of the torrents media type (used by the GUI). */
  public static final int TORRENTS_STRING_RESOURCE_ID = R.string.media_type_torrents;

  /** Type for 'documents' */
  private static final MediaType TYPE_DOCUMENTS =
      new MediaType(
          Constants.FILE_TYPE_DOCUMENTS,
          SCHEMA_DOCUMENTS,
          DOCUMENTS_STRING_RESOURCE_ID,
          new String[] {
            "html", "htm", "xhtml", "mht", "mhtml", "xml", "txt", "ans", "asc", "diz", "eml", "pdf",
            "ps", "eps", "epsf", "dvi", "rtf", "wri", "doc", "docx", "mcw", "wps", "xls", "wk1",
            "dif", "csv", "ppt", "tsv", "hlp", "chm", "lit", "tex", "texi", "latex", "info", "man",
            "wp", "wpd", "wp5", "wk3", "wk4", "shw", "sdd", "sdw", "sdp", "sdc", "sxd", "sxw",
            "sxp", "sxc", "abw", "kwd", "mobi", "azw", "aeh", "lrf", "lrx", "cbr", "cbz", "cb7",
            "chm", "dnl", "djvu", "epub", "pdb", "fb2", "xeb", "ceb", "prc", "pkg", "opf", "pdg",
            "pdb", "tr2", "tr3", "cbr", "cbz", "cb7", "cbt", "cba", "zip", "7z", "rar", "gzip",
            "tar", "gz", "cab", "msi", "ace", "sit", "dmg", "taz", "sh", "awk", "pl", "java", "py",
            "rb", "c", "cpp", "h", "hpp"
          });

  /** Type for applications. */
  private static final MediaType TYPE_APPLICATIONS =
      new MediaType(
          Constants.FILE_TYPE_APPLICATIONS,
          SCHEMA_PROGRAMS,
          APPLICATIONS_STRING_RESOURCE_ID,
          new String[] {"apk"});

  /** Type for 'audio' */
  private static final MediaType TYPE_AUDIO =
      new MediaType(
          Constants.FILE_TYPE_AUDIO,
          SCHEMA_AUDIO,
          AUDIO_STRING_RESOURCE_ID,
          new String[] {
            "mp3", "mpa", "mp1", "mpga", "mp2", "ra", "rm", "ram", "rmj", "wma", "wav", "m4a",
            "m4p", "lqt", "ogg", "med", "aif", "aiff", "aifc", "au", "snd", "s3m", "aud", "mid",
            "midi", "rmi", "mod", "kar", "ac3", "shn", "fla", "flac", "cda", "mka", "aac"
          });

  /** Type for 'video' */
  private static final MediaType TYPE_VIDEO =
      new MediaType(
          Constants.FILE_TYPE_VIDEOS,
          SCHEMA_VIDEO,
          VIDEO_STRING_RESOURCE_ID,
          new String[] {
            "mpg", "mpeg", "mpe", "mng", "mpv", "m1v", "vob", "mp2", "mpv2", "mp2v", "m2p", "m2v",
            "mpgv", "vcd", "mp4", "dv", "dvd", "div", "divx", "dvx", "smi", "smil", "rm", "ram",
            "rv", "rmm", "rmvb", "avi", "asf", "asx", "wmv", "qt", "mov", "fli", "flc", "flx",
            "flv", "wml", "vrml", "swf", "dcr", "jve", "nsv", "mkv", "ogm", "cdg", "srt", "sub",
            "idx", "webm", "3gp"
          });

  /** Type for 'images' */
  private static final MediaType TYPE_PICTURES =
      new MediaType(
          Constants.FILE_TYPE_PICTURES,
          SCHEMA_IMAGES,
          IMAGES_STRING_RESOURCE_ID,
          new String[] {
            "gif", "png", "jpg", "jpeg", "jpe", "jif", "jiff", "jfif", "tif", "tiff", "iff", "lbm",
            "ilbm", "eps", "mac", "drw", "pct", "img", "bmp", "dib", "rle", "ico", "ani", "icl",
            "cur", "emf", "wmf", "pcx", "pcd", "tga", "pic", "fig", "psd", "wpg", "dcx", "cpt",
            "mic", "pbm", "pnm", "ppm", "xbm", "xpm", "xwd", "sgi", "fax", "rgb", "ras"
          });

  /** Type for 'torrents' */
  public static final MediaType TYPE_TORRENTS =
      new MediaType(
          Constants.FILE_TYPE_TORRENTS,
          SCHEMA_TORRENTS,
          TORRENTS_STRING_RESOURCE_ID,
          new String[] {"torrent"});

  /**
   * Sentinel returned when no known type matches (for example for an unknown or null extension).
   * Its id is {@code Constants.FILE_TYPE_UNKNOWN}, its schema {@code "unknown://"}, its description
   * resource {@code -1} and it has no extensions.
   */
  public static final MediaType TYPE_UNKNOWN =
      new MediaType(Constants.FILE_TYPE_UNKNOWN, "unknown://", -1, null);

  /** All media types. */
  private static final MediaType[] ALL_MEDIA_TYPES =
      new MediaType[] {
        TYPE_AUDIO, TYPE_DOCUMENTS, TYPE_PICTURES, TYPE_TORRENTS, TYPE_VIDEO, TYPE_APPLICATIONS
      };

  private final int id;

  /** The description of this MediaType. */
  private final String schema;

  /** The key to look up this MediaType. */
  private final int descriptionKeyResourceId;

  /** The list of extensions within this MediaType. */
  private final Set<String> exts;

  /** Whether or not this is one of the default media types. */
  private final boolean isDefault;

  /**
   * Creates a media type; it always counts as a default type ({@link #isDefault()}).
   *
   * @param id one of the {@code Constants.FILE_TYPE_*} values
   * @param schema a MIME compliant non-localizable identifier, that matches file categories (and
   *     XSD schema names).
   * @param descriptionKeyResourceId a media identifier that can be used to retreive a localizable
   *     descriptive text.
   * @param extensions a list of all file extensions of this type. Must be all lowercase. If null,
   *     this matches any file.
   */
  public MediaType(int id, String schema, int descriptionKeyResourceId, String[] extensions) {
    if (schema == null) {
      throw new NullPointerException("schema must not be null");
    }
    this.id = id;
    this.schema = schema;
    this.descriptionKeyResourceId = descriptionKeyResourceId;
    this.isDefault = true;
    if (extensions == null) {
      this.exts = Collections.emptySet();
    } else {
      Set<String> set = new TreeSet<>(new CaseInsensitiveStringComparator());
      set.addAll(Arrays.asList(extensions));
      this.exts = set;
    }
  }

  /** Returns the {@code Constants.FILE_TYPE_*} value this media type represents. */
  public int getId() {
    return id;
  }

  /**
   * Returns true if a file with the given name is of this media type, i.e., the suffix of the
   * filename matches one of this' extensions.
   */
  public boolean matches(String filename) {
    if (exts == null) return true;

    // Get suffix of filename.
    int j = filename.lastIndexOf(".");
    if (j == -1 || j == filename.length()) return false;
    String suffix = filename.substring(j + 1);

    // Match with extensions.
    return exts.contains(suffix);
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
  public int getDescriptionKeyResourceId() {
    return descriptionKeyResourceId;
  }

  /** Returns the MIME-Type of this. */
  public String getMimeType() {
    return schema;
  }

  /** Determines whether or not this is a default media type. */
  public boolean isDefault() {
    return isDefault;
  }

  /** Returns the extensions for this media type. */
  public Set<String> getExtensions() {
    return exts;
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
    if (ext == null) {
      return TYPE_UNKNOWN;
    }

    for (int i = ALL_MEDIA_TYPES.length; --i >= 0; )
      if (ALL_MEDIA_TYPES[i].exts.contains(ext)) return ALL_MEDIA_TYPES[i];
    return TYPE_UNKNOWN;
  }

  /** Determines whether or not the specified schema is a default. */
  public static boolean isDefaultType(String schema) {
    for (int i = ALL_MEDIA_TYPES.length; --i >= 0; )
      if (schema.equals(ALL_MEDIA_TYPES[i].schema)) return true;
    return false;
  }

  @Override
  public boolean equals(Object obj) {
    if (obj instanceof MediaType) {
      MediaType type = (MediaType) obj;
      return schema.equals(type.schema) && exts.equals(type.exts) && isDefault == type.isDefault;
    }
    return false;
  }

  /**
   * Hash code derived from the id and the extension set. Note that {@link #equals(Object)} compares
   * the schema, extensions and default flag instead of the id.
   */
  public int hashCode() {
    return 31 * (1 + this.id) * (11 * getExtensions().hashCode());
  }

  /*
   * We canonicalize the default mediatypes, but since MediaType has
   * a public constructor only 'equals' comparisons should be used.
   */
  Object readResolve() throws ObjectStreamException {
    for (MediaType type : ALL_MEDIA_TYPES) {
      if (equals(type)) {
        return type;
      }
    }
    return this;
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
    return TYPE_PICTURES;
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
  public static MediaType getApplicationsMediaType() {
    return TYPE_APPLICATIONS;
  }

  /** Compares <code>String</code> objects without regard to case. */
  public static final class CaseInsensitiveStringComparator
      implements Comparator<String>, Serializable {

    /** Orders two strings with {@link String#compareToIgnoreCase(String)}. */
    public int compare(String o1, String o2) {
      return o1.compareToIgnoreCase(o2);
    }
  }

  /**
   * Returns the drawable resource id of the My Files icon for a file extension, or the question
   * mark icon when the extension is null or unknown. Matching is case-insensitive.
   */
  public static int getFileTypeIconId(String ext) {
    MediaType mt = MediaType.getMediaTypeForExtension(ext);
    if (mt == MediaType.TYPE_UNKNOWN) {
      return R.drawable.question_mark;
    }
    if (mt.equals(MediaType.getApplicationsMediaType())) {
      return R.drawable.my_files_application_icon_selector_menu;
    } else if (mt.equals(MediaType.getAudioMediaType())) {
      return R.drawable.my_files_audio_icon_selector_menu;
    } else if (mt.equals(MediaType.getDocumentMediaType())) {
      return R.drawable.my_files_document_icon_selector_menu;
    } else if (mt.equals(MediaType.getImageMediaType())) {
      return R.drawable.my_files_picture_icon_selector_menu;
    } else if (mt.equals(MediaType.getVideoMediaType())) {
      return R.drawable.my_files_video_icon_selector_menu;
    } else if (mt.equals(MediaType.getTorrentMediaType())) {
      return R.drawable.my_files_torrent_icon_selector_menu;
    } else {
      return R.drawable.question_mark;
    }
  }
}
