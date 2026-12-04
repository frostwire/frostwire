package com.frostwire.mp3;

/**
 * Version and origin of the embedded tag-reading code, which is FrostWire's copy of the mp3agic
 * library; the version here is mp3agic's, not FrostWire's.
 */
public class Version {
  private static final int MAJOR_VERSION = 0;
  private static final int MINOR_VERSION = 6;
  private static final String URL = "http://github.com/mpatric/mp3agic";

  /**
   * Returns the version together with the project URL.
   *
   * @return text of the form {@code 0.6 - http://github.com/mpatric/mp3agic}
   */
  public static String asString() {
    return getVersion() + " - " + Version.getUrl();
  }

  /** Returns the major part of the mp3agic version this code was taken from (0). */
  public static int getMajorVersion() {
    return MAJOR_VERSION;
  }

  /** Returns the minor part of the mp3agic version this code was taken from (6). */
  public static int getMinorVersion() {
    return MINOR_VERSION;
  }

  /**
   * Returns the version as {@code major.minor}.
   *
   * @return {@code "0.6"}
   */
  public static String getVersion() {
    return MAJOR_VERSION + "." + MINOR_VERSION;
  }

  /** Returns the URL of the upstream mp3agic project. */
  public static String getUrl() {
    return URL;
  }
}
