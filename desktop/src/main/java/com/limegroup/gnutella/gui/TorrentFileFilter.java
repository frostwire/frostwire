package com.limegroup.gnutella.gui;

import java.io.File;
import javax.swing.filechooser.FileFilter;

/**
 * A file chooser filter that shows directories and files whose name ends with {@code .torrent},
 * compared ignoring case.
 */
public class TorrentFileFilter extends FileFilter {
  /** The shared instance of the filter. */
  public static final TorrentFileFilter INSTANCE = new TorrentFileFilter();

  /* (non-Javadoc)
   * @see java.io.FileFilter#accept(java.io.File)
   */
  /**
   * Accepts directories, so the user can navigate, and files named {@code *.torrent}.
   *
   * @param file the candidate file
   */
  public boolean accept(File file) {
    return file.isDirectory() || file.getName().toLowerCase().endsWith(".torrent");
  }

  /* (non-Javadoc)
   * @see javax.swing.filechooser.FileFilter#getDescription()
   */
  /** Returns the localized label shown for this filter in the chooser, {@code "Torrents"}. */
  public String getDescription() {
    return I18n.tr("Torrents");
  }
}
