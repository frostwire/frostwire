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

package com.frostwire.gui.library;

import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.search.NamedMediaType;
import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.Icon;

/**
 * A folder tree node that lists all the files of one media type (audio, video and so on) found in
 * the Library's folders. It has no folder of its own: its content is a cache that scans fill in,
 * safe to use from several threads.
 *
 * @author gubatron
 * @author aldenml
 */
public class MediaTypeSavedFilesDirectoryHolder implements DirectoryHolder {
  private final MediaType type;
  private final Set<File> cache;

  /**
   * Creates the holder for a media type, with an empty cache.
   *
   * @param type the media type whose files it lists
   */
  public MediaTypeSavedFilesDirectoryHolder(MediaType type) {
    this.type = type;
    cache = Collections.synchronizedSet(new HashSet<>());
  }

  /** Returns the media type this node lists. */
  public MediaType getMediaType() {
    return type;
  }

  /**
   * Returns true when the file name has an extension of this holder's media type.
   *
   * @param file the candidate file
   */
  public boolean accept(File file) {
    return type.matches(file.getName());
  }

  /** Returns the icon of the media type. */
  public Icon getIcon() {
    NamedMediaType nmt = NamedMediaType.getFromMediaType(type);
    return nmt.getIcon();
  }

  /** Returns the translated name of the media type, which labels the node. */
  public String getName() {
    return NamedMediaType.getFromMediaType(type).getName();
  }

  /** Returns the tooltip, "Holds the Results for" followed by the media type's description key. */
  public String getDescription() {
    return I18n.tr("Holds the Results for") + " " + type.getDescriptionKey();
  }

  /** Returns null: the node has no folder, its files come from the cache. */
  public File getDirectory() {
    return null;
  }

  /** Returns a snapshot of the cached files, which is empty until a scan filled the cache. */
  public File[] getFiles() {
    return cache.toArray(new File[0]);
  }

  /** Returns 0: the node does not count its files. */
  public int size() {
    return 0;
  }

  /** Live cache; synchronize on the returned set when iterating directly. */
  public Set<File> getCache() {
    return cache;
  }

  /**
   * Adds files found by a scan to the cache.
   *
   * @param files the files to add
   */
  public void addToCache(List<File> files) {
    cache.addAll(files);
  }

  /** Empties the cache. */
  public void clearCache() {
    cache.clear();
  }
}
