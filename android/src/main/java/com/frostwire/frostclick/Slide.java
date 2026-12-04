/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter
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

package com.frostwire.frostclick;

/**
 * One FrostClick promotion, deserialized from the FrostClick JSON feed that FrostWire downloads. It
 * is shown in the promotions view and can be turned into a search result or an HTTP download.
 * Fields are public because the object is filled by JSON mapping; fields that the feed leaves out
 * stay null, 0 or false.
 *
 * @author gubatron
 * @author aldenml
 */
public class Slide {

  /** Open the URL if available, don't download */
  public static final int DOWNLOAD_METHOD_OPEN_URL = 0;

  /** Download the torrent file */
  public static final int DOWNLOAD_METHOD_TORRENT = 1;

  /** Download the file via HTTP */
  public static final int DOWNLOAD_METHOD_HTTP = 2;

  // FLAGS
  /** Flag bit in {@link #flags}: unzip the downloaded file after the download completes. */
  public static final int POST_DOWNLOAD_UNZIP = 1;

  /** Flag bit in {@link #flags}: delete the zip file after it was unzipped. */
  public static final int POST_DOWNLOAD_DELETE_ZIP_FILE = 1 << 1;

  /**
   * Flag bit in {@link #flags}: run the downloaded file when the download completes, with {@link
   * #executeParameters}.
   */
  public static final int POST_DOWNLOAD_EXECUTE = 1 << 2;

  /** Flag bit in {@link #flags}: play {@link #audioURL} in FrostWire's own player. */
  public static final int PREVIEW_AUDIO_USING_FWPLAYER = 1 << 3;

  /** Flag bit in {@link #flags}: open {@link #audioURL} in the browser. */
  public static final int PREVIEW_AUDIO_USING_BROWSER = 1 << 4;

  /** Flag bit in {@link #flags}: play {@link #videoURL} in FrostWire's own player. */
  public static final int PREVIEW_VIDEO_USING_FWPLAYER = 1 << 5;

  /** Flag bit in {@link #flags}: open {@link #videoURL} in the browser. */
  public static final int PREVIEW_VIDEO_USING_BROWSER = 1 << 6;

  /** Flag bit in {@link #flags}: show a button to preview {@link #audioURL}. */
  public static final int SHOW_AUDIO_PREVIEW_BUTTON = 1 << 7;

  /** Flag bit in {@link #flags}: show a button to preview {@link #videoURL}. */
  public static final int SHOW_VIDEO_PREVIEW_BUTTON = 1 << 8;

  /**
   * Flag bit in {@link #flags}: also open {@link #clickURL} in the browser when the user starts the
   * download.
   */
  public static final int OPEN_CLICK_URL_ON_DOWNLOAD = 1 << 9;

  /** Flag bit in {@link #flags}: place the preview buttons on the left side of the slide. */
  public static final int SHOW_PREVIEW_BUTTONS_ON_THE_LEFT = 1 << 10;

  /**
   * Flag bit in {@link #flags}: the slide is an advertisement. The Android promotions view removes
   * these slides.
   */
  public static final int IS_ADVERTISEMENT = 1 << 11;

  /** url of image that will be displayed on this slide */
  public String imageSrc;

  /** http address where to go if user clicks on this slide */
  public String clickURL;

  /** length of time this slide will be shown */
  public long duration;

  /** url of torrent file that should be opened if user clicks on this slide */
  public String torrent;

  /**
   * Address to download the file from when {@link #method} is {@link #DOWNLOAD_METHOD_HTTP}; null
   * when the slide has no HTTP download.
   */
  public String httpDownloadURL;

  /** language (optional filter) = Can be given in the forms of: * en en_US */
  public String language;

  /** os (optional filter) = Can be given in the forms of: windows mac linux */
  public String os;

  /** Title of the promotion */
  public String title;

  /** Name of the content creator, shown with the slide title. */
  public String author;

  /** Download method 0 - Torrent 1 - HTTP */
  public int method;

  /** Optional MD5 checksum of the downloaded file, in hex; may be null. */
  public String md5;

  /** File name to save an HTTP download as. */
  public String saveFileAs;

  /** Command line parameters used when running the file under {@link #POST_DOWNLOAD_EXECUTE}. */
  public String executeParameters;

  /**
   * Optional filter naming the FrostWire versions that should show this slide; null means all
   * versions.
   */
  public String includedVersions;

  /** Address of an audio preview, used according to the {@code PREVIEW_AUDIO_*} flags. */
  public String audioURL;

  /**
   * Address of a video preview, used according to the {@code PREVIEW_VIDEO_*} flags. The Android
   * promotions adapter plays it when present.
   */
  public String videoURL;

  /** Facebook page address of the content creator, may be null. */
  public String facebook;

  /** Twitter account address of the content creator, may be null. */
  public String twitter;

  /** Google Plus page address of the content creator, may be null; the service is discontinued. */
  public String gplus;

  /** YouTube channel address of the content creator, may be null. */
  public String youtube;

  /** Instagram account address of the content creator, may be null. */
  public String instagram;

  /**
   * Bit mask of the {@code POST_DOWNLOAD_*}, {@code PREVIEW_*}, {@code SHOW_*}, {@code
   * OPEN_CLICK_URL_ON_DOWNLOAD} and {@code IS_ADVERTISEMENT} constants.
   */
  public int flags;

  /** Further address carried by the feed entry; not read anywhere in the Android code. */
  public String uri;

  /**
   * True if the downloaded file is an archive that should be uncompressed after downloading; read
   * by {@code HttpSlideSearchResult}.
   */
  public boolean uncompress;

  /** Total size in bytes */
  public long size;
}
