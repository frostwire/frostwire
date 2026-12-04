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

package com.limegroup.gnutella.gui;

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.settings.ApplicationSettings;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.io.FilenameFilter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.*;
import javax.swing.filechooser.FileFilter;
import org.apache.commons.io.FilenameUtils;
import org.limewire.util.CommonUtils;

/**
 * This is a utility class that displays a file chooser dialog to the user, automatically selecting
 * the appropriate dialog based on the operating system, the current theme, etc. For example, if the
 * user is on OS X and is not using the default theme, this displays the standard `MetalLookAndFeel`
 * file chooser, as that is the only one that will appear with themes.
 */
public final class FileChooserHandler {
  private FileChooserHandler() {}

  /** What was found out about the saved directory: its path and whether it is a directory. */
  record Resolution(String path, boolean usable) {}

  /** The last answer from the disk about the saved directory, or null before the first one. */
  private static final java.util.concurrent.atomic.AtomicReference<Resolution> RESOLVED =
      new java.util.concurrent.atomic.AtomicReference<>();

  /**
   * Returns the last directory that was used in a FileChooser. Asking the disk whether it still
   * exists can take seconds when it is on a disconnected network drive or a sleeping disk, so on
   * the EDT this never does: it uses what an earlier lookup found, and until there is one it
   * answers with the current directory and looks in the background (Icebase #a8bcddbf3e81,
   * #597016347eb8, frostwire/frostwire#1411). Other threads look themselves, which also warms the
   * answer for the EDT ({@link ShellFolderWarmUp} does it ahead of the first chooser).
   */
  public static File getLastInputDirectory() {
    return resolveLastInputDirectory(
        ApplicationSettings.LAST_FILECHOOSER_DIRECTORY.getValue(),
        SwingUtilities.isEventDispatchThread(),
        dir -> dir.exists() && dir.isDirectory(),
        com.limegroup.gnutella.gui.util.DesktopParallelExecutor::execute,
        RESOLVED);
  }

  /** The decision behind {@link #getLastInputDirectory()}, with its disk and thread seams. */
  static File resolveLastInputDirectory(
      File saved,
      boolean onEdt,
      java.util.function.Predicate<File> isDirectory,
      java.util.function.Consumer<Runnable> background,
      java.util.concurrent.atomic.AtomicReference<Resolution> resolved) {
    if (saved == null || saved.getPath().isEmpty()) {
      return CommonUtils.getCurrentDirectory();
    }
    String path = saved.getPath();
    Resolution known = resolved.get();
    if (known != null && known.path().equals(path)) {
      return known.usable() ? saved : CommonUtils.getCurrentDirectory();
    }
    if (!onEdt) {
      boolean usable = isDirectory.test(saved);
      resolved.set(new Resolution(path, usable));
      return usable ? saved : CommonUtils.getCurrentDirectory();
    }
    background.accept(() -> resolved.set(new Resolution(path, isDirectory.test(saved))));
    return CommonUtils.getCurrentDirectory();
  }

  /** Sets the last directory that was used for the FileChooser. */
  public static void setLastInputDirectory(File file) {
    if (file != null) {
      if (!file.exists() || !file.isDirectory()) file = file.getParentFile();
      if (file != null) {
        if (file.exists() && file.isDirectory()) {
          ApplicationSettings.LAST_FILECHOOSER_DIRECTORY.setValue(file);
          RESOLVED.set(new Resolution(file.getPath(), true));
        }
      }
    }
  }

  /**
   * Same as `getInputDirectory` that takes no arguments, except this allows the caller to specify
   * the parent component of the chooser.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  public static File getInputDirectory(Component parent) {
    return getInputDirectory(parent, I18n.tr("Select Folder"), getLastInputDirectory());
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser as well as other options.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param directory the directory to open the dialog to
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  private static File getInputDirectory(Component parent, String titleKey, File directory) {
    return getInputDirectory(parent, titleKey, I18n.tr("Select"), directory);
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser as well as other options.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param approveKey the key for the locale-specific string to use for the approve button text
   * @param directory the directory to open the dialog to
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  private static File getInputDirectory(
      Component parent, String titleKey, String approveKey, File directory) {
    return getInputDirectory(parent, titleKey, approveKey, directory, null);
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser as well as other options.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param approveKey the key for the locale-specific string to use for the approve button text
   * @param directory the directory to open the dialog to
   * @param filter the `FileFilter` instance for customizing the files that are displayed -- if this
   *     is null, no filter is used
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  public static File getInputDirectory(
      Component parent, String titleKey, String approveKey, File directory, FileFilter filter) {
    List<File> dirs =
        getInput(
            parent,
            titleKey,
            approveKey,
            directory,
            JFileChooser.DIRECTORIES_ONLY,
            JFileChooser.APPROVE_OPTION,
            false,
            filter);
    assert (dirs == null || dirs.size() <= 1) : "selected more than one folder: " + dirs;
    if (dirs != null && dirs.size() == 1) {
      return dirs.get(0);
    } else {
      return null;
    }
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param filter the `FileFilter` instance for customizing the files that are displayed -- if this
   *     is null, no filter is used
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  public static File getInputFile(Component parent, FileFilter filter) {
    return getInputFile(
        parent, I18n.tr("Select Folder"), I18n.tr("Select"), getLastInputDirectory(), filter);
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param directory the directory to open the dialog to
   * @param filter the `FileFilter` instance for customizing the files that are displayed -- if this
   *     is null, no filter is used
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  public static File getInputFile(
      Component parent, String titleKey, File directory, FileFilter filter) {
    return getInputFile(parent, titleKey, I18n.tr("Select"), directory, filter);
  }

  /**
   * Same as `getInputFile` that takes no arguments, except this allows the caller to specify the
   * parent component of the chooser.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param approveKey the key for the locale-specific string to use for the approve button text
   * @param directory the directory to open the dialog to
   * @param filter the `FileFilter` instance for customizing the files that are displayed -- if this
   *     is null, no filter is used
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  private static File getInputFile(
      Component parent, String titleKey, String approveKey, File directory, FileFilter filter) {
    List<File> files =
        getInput(
            parent,
            titleKey,
            approveKey,
            directory,
            JFileChooser.FILES_ONLY,
            JFileChooser.APPROVE_OPTION,
            false,
            filter);
    assert (files == null || files.size() <= 1) : "selected more than one folder: " + files;
    if (files != null && files.size() == 1) {
      return files.get(0);
    } else {
      return null;
    }
  }

  /**
   * Opens a dialog asking the user to choose a file which is used for saving to.
   *
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param suggestedFile the suggested file for saving
   * @param filter to use for what's shown.
   * @return the file or <code>null</code> when the user cancelled the dialog
   */
  public static File getSaveAsFile(String titleKey, File suggestedFile, final FileFilter filter) {
    return getSaveAsFile(GUIMediator.getAppFrame(), titleKey, suggestedFile, filter);
  }

  /**
   * Same as {@link #getSaveAsFile(String, File, FileFilter)}, with the dialog owned by {@code
   * owner}.
   */
  public static File getSaveAsFile(
      Frame owner, String titleKey, File suggestedFile, final FileFilter filter) {
    FileDialog dialog = new FileDialog(owner, I18n.tr(titleKey), FileDialog.SAVE);
    dialog.setDirectory(suggestedFile.getParent());
    dialog.setFile(suggestedFile.getName());
    if (filter != null) {
      FilenameFilter f = (dir, name) -> filter.accept(new File(dir, name));
      dialog.setFilenameFilter(f);
    }
    dialog.setVisible(true);
    String dir = dialog.getDirectory();
    String file = dialog.getFile();
    if (dir != null && file != null) {
      if (suggestedFile != null) {
        String suggestedFileExtension = FilenameUtils.getExtension(suggestedFile.getName());
        String newFileExtension = FilenameUtils.getExtension(file);
        if (newFileExtension == null && suggestedFileExtension != null) {
          file = file + "." + suggestedFileExtension;
        }
      }
      File f = new File(dir, file);
      if (filter != null && !filter.accept(f)) {
        return null;
      } else {
        setLastInputDirectory(new File(dir));
        return f;
      }
    } else {
      return null;
    }
  }

  /**
   * Shows a save dialog that picks a directory, starting from the suggested file. Uses a native
   * {@code FileDialog} on macOS and a directories-only {@code JFileChooser} elsewhere, and
   * remembers the choice as the last input directory. Must be called on the EDT because it shows a
   * modal dialog.
   *
   * @param parent the dialog's parent component
   * @param titleKey i18n key of the dialog title
   * @param suggestedFile the file used to preselect the location and name
   * @return the chosen file, or null when the dialog was cancelled
   */
  public static File getSaveAsDir(Component parent, String titleKey, File suggestedFile) {
    return getSaveAsDir(parent, titleKey, suggestedFile, null);
  }

  private static File getSaveAsDir(
      Component parent, String titleKey, File suggestedFile, final FileFilter filter) {
    if (OSUtils.isAnyMac()) {
      FileDialog dialog =
          new FileDialog(GUIMediator.getAppFrame(), I18n.tr(titleKey), FileDialog.SAVE);
      dialog.setDirectory(suggestedFile.getParent());
      dialog.setFile(suggestedFile.getName());
      if (filter != null) {
        FilenameFilter f = (dir, name) -> filter.accept(new File(dir, name));
        dialog.setFilenameFilter(f);
      }
      dialog.setVisible(true);
      String dir = dialog.getDirectory();
      setLastInputDirectory(new File(dir));
      System.setProperty("apple.awt.fileDialogForDirectories", "false");
      if (dir != null) {
        File f = new File(dir);
        if (filter != null && !filter.accept(f)) {
          return null;
        } else {
          return f;
        }
      } else {
        return null;
      }
    } else {
      JFileChooser chooser =
          getDirectoryChooser(titleKey, null, null, JFileChooser.DIRECTORIES_ONLY, filter);
      chooser.setSelectedFile(suggestedFile);
      int ret = chooser.showSaveDialog(parent);
      File file = chooser.getSelectedFile();
      setLastInputDirectory(file);
      return ret != JFileChooser.APPROVE_OPTION ? null : file;
    }
  }

  /**
   * The implementation that the other methods delegate to. This provides the caller with all
   * available options for customizing the `JFileChooser` instance. If a `FileDialog` is displayed
   * instead of a `JFileChooser` (on OS X, for example), most or all of these options have no
   * effect.
   *
   * @param parent the `Component` that should be the dialog's parent
   * @param titleKey the key for the locale-specific string to use for the file dialog title
   * @param approveKey the key for the locale-specific string to use for the approve button text
   * @param directory the directory to open the dialog to
   * @param mode the "mode" to open the `JFileChooser` in from the `JFileChooser` class, such as
   *     `JFileChooser.DIRECTORIES_ONLY`
   * @param option the option to look for in the return code, such as `JFileChooser.APPROVE_OPTION`
   * @param allowMultiSelect true if the chooser allows multiple files to be chosen
   * @param filter the `FileFilter` instance for customizing the files that are displayed -- if this
   *     is null, no filter is used
   * @return the selected `File` instance, or `null` if a file was not selected correctly
   */
  private static List<File> getInput(
      Component parent,
      String titleKey,
      String approveKey,
      File directory,
      final int mode,
      @SuppressWarnings("SameParameterValue") int option,
      @SuppressWarnings("SameParameterValue") boolean allowMultiSelect,
      final FileFilter filter) {
    if (mode == JFileChooser.DIRECTORIES_ONLY && !OSUtils.isAnyMac()) {
      // Windows' own folder dialog, off the EDT: a JFileChooser asks the shell about each folder on
      // the EDT and froze FrostWire on slow drives (frostwire/frostwire#1564). It picks one folder.
      NativeFolderChooser.Choice choice =
          NativeFolderChooser.instance()
              .choose(
                  parent,
                  I18n.tr(titleKey),
                  directory != null ? directory : getLastInputDirectory());
      if (choice != null) {
        if (choice.folder() == null) return null;
        setLastInputDirectory(choice.folder());
        return Collections.singletonList(choice.folder());
      }
      JFileChooser fileChooser = getDirectoryChooser(titleKey, approveKey, directory, mode, filter);
      fileChooser.setMultiSelectionEnabled(allowMultiSelect);
      try {
        if (fileChooser.showOpenDialog(parent) != option) return null;
      } catch (NullPointerException npe) {
        // ignore NPE.  can't do anything with it ...
        return null;
      }
      if (allowMultiSelect) {
        File[] chosen = fileChooser.getSelectedFiles();
        if (chosen.length > 0) setLastInputDirectory(chosen[0]);
        return Arrays.asList(chosen);
      } else {
        File chosen = fileChooser.getSelectedFile();
        setLastInputDirectory(chosen);
        return Collections.singletonList(chosen);
      }
    } else {
      if (mode == JFileChooser.DIRECTORIES_ONLY) {
        System.setProperty("apple.awt.fileDialogForDirectories", "true");
      }
      FileDialog dialog = new FileDialog(GUIMediator.getAppFrame(), "");
      dialog.setTitle(I18n.tr(titleKey));
      if (filter != null) {
        FilenameFilter f =
            (dir, name) -> {
              if (mode == JFileChooser.DIRECTORIES_ONLY) {
                return new File(dir, name).isDirectory();
              }
              return filter.accept(new File(dir, name));
            };
        dialog.setFilenameFilter(f);
      }
      if (directory != null) {
        dialog.setDirectory(directory.getAbsolutePath());
      }
      dialog.setVisible(true);
      String dirStr = dialog.getDirectory();
      String fileStr = dialog.getFile();
      if (mode == JFileChooser.DIRECTORIES_ONLY) {
        // revert
        System.setProperty("apple.awt.fileDialogForDirectories", "false");
      }
      if ((dirStr == null) || (fileStr == null)) return null;
      setLastInputDirectory(new File(dirStr));
      // if the filter didn't work, pretend that the person picked
      // nothing
      File f = new File(dirStr, fileStr);
      if (filter != null && !filter.accept(f)) return null;
      return Collections.singletonList(f);
    }
  }

  /**
   * Returns a new `JFileChooser` instance for selecting directories and with internationalized
   * strings for the caption and the selection button.
   *
   * @param approveKey can be <code>null</code>
   * @param directory can be <code>null</code>
   * @param filter can be <code>null</code>
   * @return a new `JFileChooser` instance for selecting directories.
   */
  private static JFileChooser getDirectoryChooser(
      String titleKey, String approveKey, File directory, int mode, FileFilter filter) {
    JFileChooser chooser;
    if (directory == null) directory = getLastInputDirectory();
    if (directory == null) {
      chooser = new NoDropFileChooser();
    } else {
      try {
        chooser = new NoDropFileChooser(directory);
      } catch (NullPointerException e) {
        // Workaround for JRE bug 4711700. A NullPointer is thrown
        // sometimes on the first construction under XP look and feel,
        // but construction succeeds on successive attempts.
        try {
          chooser = new NoDropFileChooser(directory);
        } catch (NullPointerException npe) {
          // ok, now we use the metal file chooser, takes a long time to load
          // but the user can still use the program
          UIManager.getDefaults().put("FileChooserUI", "javax.swing.plaf.metal.MetalFileChooserUI");
          chooser = new NoDropFileChooser(directory);
        }
      } catch (ArrayIndexOutOfBoundsException ie) {
        // workaround for Windows XP, not sure if second try succeeds
        // then
        chooser = new NoDropFileChooser(directory);
      }
    }
    prepareForWindowEvents(chooser);
    if (filter != null) {
      chooser.setFileFilter(filter);
    } else {
      if (mode == JFileChooser.DIRECTORIES_ONLY) {
        chooser.setFileFilter(
            new FileFilter() {
              public boolean accept(File file) {
                return true;
              }

              public String getDescription() {
                return I18n.tr("All Folders");
              }
            });
      }
    }
    chooser.setFileSelectionMode(mode);
    String title = I18n.tr(titleKey);
    chooser.setDialogTitle(title);
    if (approveKey != null) {
      String approveButtonText = I18n.tr(approveKey);
      chooser.setApproveButtonText(approveButtonText);
    }
    return chooser;
  }

  private static void prepareForWindowEvents(JFileChooser fileChooser) {
    fileChooser.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            onFileChooserResized(
                e.getComponent().getSize().width, e.getComponent().getSize().height);
          }

          @Override
          public void componentMoved(ComponentEvent e) {
            onFileChooserMoved(e.getComponent().getX(), e.getComponent().getY());
          }
        });
    if (ApplicationSettings.FILECHOOSER_X_POS.getValue() == -1) {
      // first time ever. calculate centered x,y offset. (Big-Small)/2.
      Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
      ApplicationSettings.FILECHOOSER_X_POS.setValue(
          (screenSize.width - ApplicationSettings.FILECHOOSER_WIDTH.getValue()) >> 1);
      ApplicationSettings.FILECHOOSER_Y_POS.setValue(
          (screenSize.height - ApplicationSettings.FILECHOOSER_HEIGHT.getValue()) >> 1);
    }
    fileChooser.setLocation(
        ApplicationSettings.FILECHOOSER_X_POS.getValue(),
        ApplicationSettings.FILECHOOSER_Y_POS.getValue());
    fileChooser.setPreferredSize(
        new Dimension(
            ApplicationSettings.FILECHOOSER_WIDTH.getValue(),
            ApplicationSettings.FILECHOOSER_HEIGHT.getValue()));
  }

  private static void onFileChooserResized(int width, int height) {
    ApplicationSettings.FILECHOOSER_WIDTH.setValue(width);
    ApplicationSettings.FILECHOOSER_HEIGHT.setValue(height);
  }

  private static void onFileChooserMoved(int x, int y) {
    ApplicationSettings.FILECHOOSER_X_POS.setValue(x);
    ApplicationSettings.FILECHOOSER_Y_POS.setValue(y);
  }
}
