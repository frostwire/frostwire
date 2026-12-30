/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.util.List;

/**
 * The file name extensions of each kind of media, in small letters and without the dot, for the
 * search tabs and the libraries of both apps. A few are in two lists, such as {@code rm} for audio
 * and video; the media types of the apps decide between them.
 *
 * <p>This is not what FrostWire can play: see {@link PlaybackUtil}.
 */
public final class FileKinds {
  /** Songs, audiobooks and other sound. */
  public static final List<String> AUDIO =
      List.of(
          "mp3", "mpa", "mp1", "mpga", "mp2", "ra", "rm", "ram", "rmj", "wma", "wav", "m4a", "m4p",
          "lqt", "ogg", "med", "aif", "aiff", "aifc", "au", "snd", "s3m", "aud", "mid", "midi",
          "rmi", "mod", "kar", "ac3", "shn", "fla", "flac", "cda", "mka", "aac", "opus", "oga",
          "m4b", "amr");

  /** Videos and their subtitles. */
  public static final List<String> VIDEO =
      List.of(
          "mpg", "mpeg", "mpe", "mng", "mpv", "m1v", "vob", "mp2", "mpv2", "mp2v", "m2p", "m2v",
          "mpgv", "vcd", "mp4", "dv", "dvd", "div", "divx", "dvx", "smi", "smil", "rm", "ram", "rv",
          "rmm", "rmvb", "avi", "asf", "asx", "wmv", "qt", "mov", "fli", "flc", "flx", "flv", "wml",
          "vrml", "swf", "dcr", "jve", "nsv", "mkv", "ogm", "cdg", "srt", "sub", "idx", "webm",
          "3gp", "m4v");

  /** Pictures. */
  public static final List<String> PICTURES =
      List.of(
          "gif", "png", "jpg", "jpeg", "jpe", "jif", "jiff", "jfif", "tif", "tiff", "iff", "lbm",
          "ilbm", "eps", "mac", "drw", "pct", "img", "bmp", "dib", "rle", "ico", "ani", "icl",
          "cur", "emf", "wmf", "pcx", "pcd", "tga", "pic", "fig", "psd", "wpg", "dcx", "cpt", "mic",
          "pbm", "pnm", "ppm", "xbm", "xpm", "xwd", "sgi", "fax", "rgb", "ras", "webp", "heic",
          "avif", "svg");

  /** Books, texts, tables and slides. Android adds archives and programs. */
  public static final List<String> DOCUMENTS =
      List.of(
          "html", "htm", "xhtml", "mht", "mhtml", "xml", "txt", "ans", "asc", "diz", "eml", "pdf",
          "ps", "eps", "epsf", "dvi", "rtf", "wri", "doc", "mcw", "wps", "xls", "wk1", "dif", "csv",
          "ppt", "tsv", "hlp", "chm", "lit", "tex", "texi", "latex", "info", "man", "wp", "wpd",
          "wp5", "wk3", "wk4", "shw", "sdd", "sdw", "sdp", "sdc", "sxd", "sxw", "sxp", "sxc", "abw",
          "kwd", "mobi", "azw", "aeh", "lrf", "lrx", "cbr", "cbz", "cb7", "dnl", "djvu", "epub",
          "pdb", "fb2", "xeb", "ceb", "prc", "pkg", "opf", "pdg", "tr2", "tr3", "cbt", "cba",
          "docx", "xlsx", "pptx", "odt", "ods", "odp");

  private FileKinds() {}
}
