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

import com.frostwire.bittorrent.BTInfoAdditionalMetadataHolder;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.util.PlaybackUtil;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.IconManager;
import com.limegroup.gnutella.gui.tables.LimeTableColumn;
import com.limegroup.gnutella.gui.tables.NameHolder;
import com.limegroup.gnutella.gui.tables.SizeHolder;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import javax.swing.*;
import org.apache.commons.io.FilenameUtils;

/**
 * This class acts as a single line containing all the necessary Library info.
 *
 * @author gubatron
 * @author aldenml
 */
public final class LibraryFilesTableDataLine extends AbstractLibraryTableDataLine<File> {
  static final int ACTIONS_IDX = 0;

  /** Constant for the column indicating the mod time of a file. */
  static final int MODIFICATION_TIME_IDX = 6;

  static final int PAYMENT_OPTIONS_IDX = 7;

  /** Constant for the column with the icon of the file. */
  private static final int ICON_IDX = 1;

  /** Constant for the column with the name of the file. */
  private static final int NAME_IDX = 2;

  /** Constant for the column storing the size of the file. */
  private static final int SIZE_IDX = 3;

  /**
   * Constant for the column storing the file type (extension or more more general type) of the
   * file.
   */
  private static final int TYPE_IDX = 4;

  /** Constant for the column storing the file's path */
  private static final int PATH_IDX = 5;

  private static final int LICENSE_IDX = 8;
  private static final SizeHolder ZERO_SIZED_HOLDER = new SizeHolder(0);

  /**
   * Add the columns to static array _in the proper order_. The *_IDX variables above need to match
   * the corresponding column's position in this array.
   */
  private static LimeTableColumn[] ltColumns;

  /** The model this is being displayed on */
  private final LibraryFilesTableModel _model;

  /** Variable for the type */
  private String _type;

  /** Cached SizeHolder */
  private volatile SizeHolder _sizeHolder;

  /** Variable for the path */
  private String _path;

  // Written under the model's list lock off the EDT by applyResolvedFileData; volatile for the
  // readers that don't take that lock, such as the background sort.
  private volatile Date lastModified;
  private volatile String license;
  private volatile PaymentOptions paymentOptions;
  private LibraryActionsHolder actionsHolder;
  private NameHolder nameCell;
  private volatile PlayableCell cachedSizeCell;
  private PlayableCell cachedTypeCell;
  private PlayableCell cachedPathCell;
  private volatile PlayableCell cachedModTimeCell;

  /**
   * Reused while the icon is the same, so the table's change-detecting refresh only repaints a row
   * when its icon changes (e.g. the native icon replacing the placeholder).
   */
  private PlayableIconCell cachedIconCell;

  // Read off the EDT when the row is built, so selection and Play never touch the disk (#1402).
  private boolean regularFile;
  private boolean playableFile;

  LibraryFilesTableDataLine(LibraryFilesTableModel ltm) {
    super();
    _model = ltm;
  }

  /** Returns the number of columns of the Library files table. */
  public int getColumnCount() {
    return getLimeTableColumns().length;
  }

  /**
   * What a row needs from the file system, read by {@link #resolve} off the EDT: resolving the
   * canonical path can block for seconds on a network share, a sleeping drive or a reparse point.
   */
  record ResolvedFile(File file, String fullPath, boolean directory) {}

  /** Reads what a row needs from the file system. Must not run on the EDT. */
  static ResolvedFile resolve(File file) {
    String fullPath = file.getPath();
    try {
      fullPath = file.getCanonicalPath();
    } catch (IOException ignored) {
    }
    return new ResolvedFile(file, fullPath, file.isDirectory());
  }

  /** {@link #resolve}s every file. Must not run on the EDT. */
  static List<ResolvedFile> resolveAll(List<File> files) {
    List<ResolvedFile> resolved = new ArrayList<>(files.size());
    for (File file : files) {
      resolved.add(resolve(file));
    }
    return resolved;
  }

  /**
   * Initialize the object. It will fail if not given a FileDesc or a File (File is retained for
   * compatibility with the Incomplete folder). Reads the file system: rows shown in the table are
   * built with {@link #initialize(ResolvedFile)} instead.
   */
  public void initialize(File file) {
    initialize(resolve(file));
  }

  /** Initializes the row from a file already {@link #resolve}d off the EDT. */
  void initialize(ResolvedFile resolved) {
    File file = resolved.file();
    super.initialize(file);
    String fullPath = resolved.fullPath();
    String _name = initializer.getName();
    _type = "";
    if (!resolved.directory()) {
      int index = _name.lastIndexOf(".");
      int index2 = fullPath.lastIndexOf(File.separator);
      _path = fullPath.substring(0, index2);
      if (index != -1 && index != 0) {
        _type = _name.substring(index + 1);
        _name = _name.substring(0, index);
      }
    } else {
      _path = fullPath;
    }
    _sizeHolder = ZERO_SIZED_HOLDER;
    lastModified = new Date(0);
    regularFile = !resolved.directory();
    playableFile = regularFile && PlaybackUtil.isPlayableFile(file.getName());
    final LibraryActionsHolder holder =
        new LibraryActionsHolder(this, false, PlaybackUtil.isPlayableFile(file.getName()));
    this.actionsHolder = holder;
    final String displayName = _name;
    this.nameCell = new NameHolder(displayName);
    license = "";
    paymentOptions = new PaymentOptions(null, null);
    BackgroundQueuedExecutorService.schedule(
        () -> {
          SizeHolder sizeHolder;
          Date modTime;
          try {
            if (file.isFile()) {
              sizeHolder = new SizeHolder(file.length());
            } else {
              sizeHolder = ZERO_SIZED_HOLDER;
            }
            modTime = new Date(file.lastModified());
          } catch (Throwable e) {
            sizeHolder = ZERO_SIZED_HOLDER;
            modTime = new Date(0);
          }
          String ext = FilenameUtils.getExtension(file.getName());
          final String finalLicense;
          final PaymentOptions finalPaymentOptions;
          if (file.isFile() && ext != null && ext.toLowerCase().endsWith("torrent")) {
            BTInfoAdditionalMetadataHolder additionalMetadataHolder = null;
            try {
              additionalMetadataHolder = new BTInfoAdditionalMetadataHolder(file, file.getName());
            } catch (Throwable t) {
              System.err.println(
                  "[InvalidTorrent] Can't create BTInfoAdditionalMetadataholder out of "
                      + file.getAbsolutePath());
              t.printStackTrace();
            }
            boolean hasLicense =
                additionalMetadataHolder != null
                    && additionalMetadataHolder.getLicenseBroker() != null;
            boolean hasPaymentOptions =
                additionalMetadataHolder != null
                    && additionalMetadataHolder.getPaymentOptions() != null;
            String l = "";
            PaymentOptions po = new PaymentOptions(null, null);
            if (hasLicense) {
              l = additionalMetadataHolder.getLicenseBroker().getLicenseName();
            }
            if (hasPaymentOptions) {
              po = additionalMetadataHolder.getPaymentOptions();
            }
            po.setItemName(displayName);
            finalLicense = l;
            finalPaymentOptions = po;
          } else {
            finalLicense = license;
            finalPaymentOptions = paymentOptions;
          }
          final SizeHolder finalSizeHolder = sizeHolder;
          final Date finalModTime = modTime;
          // Confirms the name-based guess on disk; the row repaint below picks it up.
          holder.setPlayable(PlaybackUtil.isPlayableFile(file));
          // Not through the EDT: the model applies it under its list lock off the EDT.
          _model.updateResolvedFileData(
              initializer, finalSizeHolder, finalModTime, finalLicense, finalPaymentOptions);
        });
  }

  void applyResolvedFileData(
      SizeHolder sizeHolder, Date modTime, String newLicense, PaymentOptions newPaymentOptions) {
    _sizeHolder = sizeHolder;
    lastModified = modTime;
    cachedSizeCell = null;
    cachedModTimeCell = null;
    license = newLicense;
    paymentOptions = newPaymentOptions;
  }

  /** Whether the row is a file, not a directory, as of when the folder was read. */
  public boolean isRegularFile() {
    return regularFile;
  }

  /** Whether the row is a file with a playable extension, as of when the folder was read. */
  public boolean isPlayableFile() {
    return playableFile;
  }

  /** Returns the file this row shows. */
  public File getFile() {
    return initializer;
  }

  /**
   * Returns the object stored in the specified cell in the table.
   *
   * @param idx The column of the cell to access
   * @return The <code>Object</code> stored at the specified "cell" in the list
   */
  public Object getValueAt(int idx) {
    try {
      switch (idx) {
        case ACTIONS_IDX:
          actionsHolder.setPlaying(false);
          return actionsHolder;
        case ICON_IDX:
          Icon icon = getIcon();
          if (cachedIconCell == null || cachedIconCell.getIcon() != icon) {
            cachedIconCell = new PlayableIconCell(icon);
          }
          return cachedIconCell;
        case NAME_IDX:
          return nameCell;
        case SIZE_IDX:
          if (cachedSizeCell == null) {
            cachedSizeCell =
                new PlayableCell(this, _sizeHolder, _sizeHolder.toString(), false, idx);
          }
          return cachedSizeCell;
        case TYPE_IDX:
          if (cachedTypeCell == null) {
            cachedTypeCell = new PlayableCell(this, _type, false, idx);
          }
          return cachedTypeCell;
        case PATH_IDX:
          if (cachedPathCell == null) {
            cachedPathCell = new PlayableCell(this, _path, false, idx);
          }
          return cachedPathCell;
        case MODIFICATION_TIME_IDX:
          if (cachedModTimeCell == null) {
            cachedModTimeCell =
                new PlayableCell(this, lastModified, lastModified.toString(), false, idx);
          }
          return cachedModTimeCell;
        case PAYMENT_OPTIONS_IDX:
          return paymentOptions;
        case LICENSE_IDX:
          return license;
      }
    } catch (Throwable t) {
      t.printStackTrace();
    }
    return null;
  }

  /**
   * Returns the definition of a column of the Library files table.
   *
   * @param idx column index, 0 for Actions
   */
  public LimeTableColumn getColumn(int idx) {
    return getLimeTableColumns()[idx];
  }

  /**
   * Returns true for every column but the file icon, whose content must not be cut with an
   * ellipsis.
   *
   * @param idx column index
   */
  public boolean isClippable(int idx) {
    return idx != ICON_IDX;
  }

  /** Returns the index of the Name column, which type-ahead search matches against. */
  public int getTypeAheadColumn() {
    return NAME_IDX;
  }

  /**
   * Returns false for every column: none of the values changes after the row is created.
   *
   * @param idx column index
   */
  public boolean isDynamic(int idx) {
    return false;
  }

  /**
   * Returns the tooltip lines of a cell, which is the file's absolute path for every column.
   *
   * @param col column index, not used
   */
  public String[] getToolTipArray(int col) {
    return new String[] {getInitializeObject().getAbsolutePath()};
  }

  private LimeTableColumn[] getLimeTableColumns() {
    if (ltColumns == null) {
      ltColumns =
          new LimeTableColumn[] {
            new LimeTableColumn(
                ACTIONS_IDX,
                "LIBRARY_TABLE_ACTIONS",
                I18n.tr("Actions"),
                18,
                true,
                LibraryActionsHolder.class),
            new LimeTableColumn(
                ICON_IDX,
                "LIBRARY_TABLE_ICON",
                I18n.tr("Icon"),
                GUIMediator.getThemeImage("question_mark"),
                18,
                true,
                PlayableIconCell.class),
            new LimeTableColumn(
                NAME_IDX, "LIBRARY_TABLE_NAME", I18n.tr("Name"), 239, true, NameHolder.class),
            new LimeTableColumn(
                SIZE_IDX, "LIBRARY_TABLE_SIZE", I18n.tr("Size"), 62, true, PlayableCell.class),
            new LimeTableColumn(
                TYPE_IDX, "LIBRARY_TABLE_TYPE", I18n.tr("Type"), 48, true, PlayableCell.class),
            new LimeTableColumn(
                PATH_IDX, "LIBRARY_TABLE_PATH", I18n.tr("Path"), 108, true, PlayableCell.class),
            new LimeTableColumn(
                MODIFICATION_TIME_IDX,
                "LIBRARY_TABLE_MODIFICATION_TIME",
                I18n.tr("Last Modified"),
                20,
                true,
                PlayableCell.class),
            new LimeTableColumn(
                PAYMENT_OPTIONS_IDX,
                "LIBRARY_TABLE_PAYMENT_OPTIONS",
                I18n.tr("Tips/Donations"),
                20,
                false,
                PaymentOptions.class),
            new LimeTableColumn(
                LICENSE_IDX, "LIBRARY_TABLE_LICENSE", I18n.tr("License"), 100, true, String.class),
          };
    }
    return ltColumns;
  }

  private Icon getIcon() {
    // Called from getValueAt on the EDT. IconManager never does the native lookup there: an
    // uncached icon comes back as a placeholder and loads in the background, and the next refresh
    // repaints this row with the native icon.
    return IconManager.instance().getIconForFile(initializer);
  }
}
