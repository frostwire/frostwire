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

package com.frostwire.gui.theme;

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.PlainText;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import java.awt.*;
import java.awt.event.*;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.ExecutorService;
import javax.accessibility.AccessibleContext;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ListSelectionListener;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileSystemView;
import javax.swing.plaf.ActionMapUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicDirectoryModel;
import javax.swing.plaf.basic.BasicFileChooserUI;

/**
 * Metal L&amp;F implementation of a FileChooser.
 *
 * @author Jeff Dinkins
 */
public class BaseFileChooserUI extends BasicFileChooserUI {
  /**
   * Looks up the directory combo box's display names and icons, off the EDT. The EDT feeds it
   * whenever the chooser changes folder, so its worker never times out and feeding it never starts
   * a thread.
   */
  private static final ExecutorService DIRECTORY_DISPLAY_LOADER =
      WarmExecutors.serialQueue("FileChooserDirectoryDisplayLoader");

  private static final int space = 10;
  private static final Dimension hstrut5 = new Dimension(5, 1);

  private static final Dimension vstrut5 = new Dimension(1, 5);
  private static final Insets shrinkwrap = new Insets(0, 0, 0, 0);
  // Preferred and Minimum sizes for the dialog box
  private static final int PREF_WIDTH = 500;
  private static final int PREF_HEIGHT = 326;
  private static final Dimension PREF_SIZE = new Dimension(PREF_WIDTH, PREF_HEIGHT);
  private static final int MIN_WIDTH = 500;
  private static final int MIN_HEIGHT = 326;
  private static final Dimension MIN_SIZE = new Dimension(MIN_WIDTH, MIN_HEIGHT);
  private static final int LIST_PREF_WIDTH = 405;
  private static final int LIST_PREF_HEIGHT = 135;
  private static final Dimension LIST_PREF_SIZE = new Dimension(LIST_PREF_WIDTH, LIST_PREF_HEIGHT);
  // Much of the Metal UI for JFilechooser is just a copy of
  // the windows' implementation, but using Metal themed buttons, lists,
  // icons, etc. We are planning a complete rewrite, and hence we've
  // made most things in this class private.
  private JLabel lookInLabel;
  private JComboBox<Object> directoryComboBox;
  private DirectoryComboBoxModel directoryComboBoxModel;
  private final Action directoryComboBoxAction = new DirectoryComboBoxAction();
  private FilterComboBoxModel filterComboBoxModel;
  private JTextField fileNameTextField;
  private FilePaneEx filePane;
  private JToggleButton listViewButton;
  private JToggleButton detailsViewButton;
  private boolean useShellFolder;
  private JButton approveButton;
  private JButton cancelButton;
  private JPanel buttonPanel;
  private JPanel bottomPanel;
  // Labels, mnemonics, and tooltips (oh my!)
  private int lookInLabelMnemonic = 0;
  private String lookInLabelText = null;
  private String saveInLabelText = null;
  private int fileNameLabelMnemonic = 0;
  private String fileNameLabelText = null;
  private int folderNameLabelMnemonic = 0;
  private String folderNameLabelText = null;
  private int filesOfTypeLabelMnemonic = 0;
  private String filesOfTypeLabelText = null;
  private String upFolderToolTipText = null;
  private String upFolderAccessibleName = null;
  private String homeFolderToolTipText = null;
  private String homeFolderAccessibleName = null;
  private String newFolderToolTipText = null;
  private String newFolderAccessibleName = null;
  private String listViewButtonToolTipText = null;
  private String listViewButtonAccessibleName = null;
  private String detailsViewButtonToolTipText = null;
  private String detailsViewButtonAccessibleName = null;
  private AlignedLabel fileNameLabel;

  BaseFileChooserUI(JFileChooser filechooser) {
    super(filechooser);
  }

  //
  // ComponentUI Interface Implementation methods
  //
  /**
   * Creates the UI delegate for a file chooser. Not called directly: {@code UIManager} (through
   * {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * FileChooserUI} key. Fails with a UI-threading violation exception unless called on the EDT, see
   * {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param c the {@code JFileChooser}, cast to it
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent c) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new BaseFileChooserUI((JFileChooser) c);
  }

  private static void groupLabels(AlignedLabel[] group) {
    for (AlignedLabel alignedLabel : group) {
      alignedLabel.group = group;
    }
  }

  private void populateFileNameLabel() {
    if (getFileChooser().getFileSelectionMode() == JFileChooser.DIRECTORIES_ONLY) {
      fileNameLabel.setText(folderNameLabelText);
      fileNameLabel.setDisplayedMnemonic(folderNameLabelMnemonic);
    } else {
      fileNameLabel.setText(fileNameLabelText);
      fileNameLabel.setDisplayedMnemonic(fileNameLabelMnemonic);
    }
  }

  /**
   * Installs the delegate on the chooser; all work is done by {@code BasicFileChooserUI}, which
   * calls back {@link #installComponents(JFileChooser)}, {@link #installStrings(JFileChooser)} and
   * {@link #installListeners(JFileChooser)}.
   *
   * @param c the file chooser
   */
  public void installUI(JComponent c) {
    super.installUI(c);
  }

  /**
   * Removes every child component from the chooser and drops the references to the bottom and
   * button panels.
   *
   * @param fc the chooser being uninstalled
   */
  public void uninstallComponents(JFileChooser fc) {
    fc.removeAll();
    bottomPanel = null;
    buttonPanel = null;
  }

  /**
   * Builds the chooser's content: the details/list {@link FilePaneEx}, the directory combo box with
   * its up, home and new-folder buttons and the list and details view toggles, the file name field
   * and the filter combo box, the approve and cancel buttons. It also registers the file pane as a
   * property change listener of the chooser. A copy of the JDK's Metal chooser layout.
   *
   * @param fc the chooser to populate
   */
  public void installComponents(JFileChooser fc) {
    FileSystemView fsv = fc.getFileSystemView();
    fc.setBorder(new EmptyBorder(12, 12, 11, 11));
    fc.setLayout(new BorderLayout(0, 11));
    filePane = new FilePaneEx(new MetalFileChooserUIAccessor());
    fc.addPropertyChangeListener(filePane);
    updateUseShellFolder();
    // ********************************* //
    // **** Construct the top panel **** //
    // ********************************* //
    // Directory manipulation buttons
    JPanel topPanel = new JPanel(new BorderLayout(11, 0));
    JPanel topButtonPanel = new JPanel();
    topButtonPanel.setLayout(new BoxLayout(topButtonPanel, BoxLayout.LINE_AXIS));
    topPanel.add(topButtonPanel, BorderLayout.AFTER_LINE_ENDS);
    // Add the top panel to the fileChooser
    fc.add(topPanel, BorderLayout.NORTH);
    // ComboBox Label
    lookInLabel = new JLabel(lookInLabelText);
    lookInLabel.setDisplayedMnemonic(lookInLabelMnemonic);
    topPanel.add(lookInLabel, BorderLayout.BEFORE_LINE_BEGINS);
    // CurrentDir ComboBox
    directoryComboBox =
        new JComboBox<>() {
          public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            // Must be small enough to not affect total width.
            d.width = 150;
            return d;
          }
        };
    directoryComboBox.putClientProperty(
        AccessibleContext.ACCESSIBLE_DESCRIPTION_PROPERTY, lookInLabelText);
    directoryComboBox.putClientProperty("JComboBox.isTableCellEditor", Boolean.TRUE);
    lookInLabel.setLabelFor(directoryComboBox);
    directoryComboBoxModel = createDirectoryComboBoxModel();
    directoryComboBox.setModel(directoryComboBoxModel);
    directoryComboBox.addActionListener(directoryComboBoxAction);
    directoryComboBox.setRenderer(createDirectoryComboBoxRenderer());
    directoryComboBox.setAlignmentX(JComponent.LEFT_ALIGNMENT);
    directoryComboBox.setAlignmentY(JComponent.TOP_ALIGNMENT);
    directoryComboBox.setMaximumRowCount(8);
    topPanel.add(directoryComboBox, BorderLayout.CENTER);
    // Up Button
    JButton upFolderButton = new JButton(getChangeToParentDirectoryAction());
    setupButton(upFolderButton, upFolderIcon, upFolderToolTipText, upFolderAccessibleName);
    topButtonPanel.add(upFolderButton);
    topButtonPanel.add(Box.createRigidArea(hstrut5));
    // Home Button
    File homeDir = fsv.getHomeDirectory();
    String toolTipText = homeFolderToolTipText;
    if (fsv.isRoot(homeDir)) {
      toolTipText = getFileView(fc).getName(homeDir); // Probably "Desktop".
    }
    JButton b = new JButton(homeFolderIcon);
    b.setToolTipText(toolTipText);
    b.putClientProperty(AccessibleContext.ACCESSIBLE_NAME_PROPERTY, homeFolderAccessibleName);
    b.setAlignmentX(JComponent.LEFT_ALIGNMENT);
    b.setAlignmentY(JComponent.CENTER_ALIGNMENT);
    b.setMargin(shrinkwrap);
    b.addActionListener(getGoHomeAction());
    topButtonPanel.add(b);
    topButtonPanel.add(Box.createRigidArea(hstrut5));
    // New Directory Button
    if (!UIManager.getBoolean("FileChooser.readOnly")) {
      b = new JButton(filePane.getNewFolderAction());
      setupButton(b, newFolderIcon, newFolderToolTipText, newFolderAccessibleName);
    }
    topButtonPanel.add(b);
    topButtonPanel.add(Box.createRigidArea(hstrut5));
    // View button group
    ButtonGroup viewButtonGroup = new ButtonGroup();
    // List Button
    listViewButton = new JToggleButton(listViewIcon);
    listViewButton.setToolTipText(listViewButtonToolTipText);
    listViewButton.putClientProperty(
        AccessibleContext.ACCESSIBLE_NAME_PROPERTY, listViewButtonAccessibleName);
    listViewButton.setSelected(true);
    listViewButton.setAlignmentX(JComponent.LEFT_ALIGNMENT);
    listViewButton.setAlignmentY(JComponent.CENTER_ALIGNMENT);
    listViewButton.setMargin(shrinkwrap);
    listViewButton.addActionListener(filePane.getViewTypeAction(FilePane.VIEWTYPE_LIST));
    topButtonPanel.add(listViewButton);
    viewButtonGroup.add(listViewButton);
    // Details Button
    detailsViewButton = new JToggleButton(detailsViewIcon);
    detailsViewButton.setToolTipText(detailsViewButtonToolTipText);
    detailsViewButton.putClientProperty(
        AccessibleContext.ACCESSIBLE_NAME_PROPERTY, detailsViewButtonAccessibleName);
    detailsViewButton.setAlignmentX(JComponent.LEFT_ALIGNMENT);
    detailsViewButton.setAlignmentY(JComponent.CENTER_ALIGNMENT);
    detailsViewButton.setMargin(shrinkwrap);
    detailsViewButton.addActionListener(filePane.getViewTypeAction(FilePane.VIEWTYPE_DETAILS));
    topButtonPanel.add(detailsViewButton);
    viewButtonGroup.add(detailsViewButton);
    filePane.addPropertyChangeListener(
        e -> {
          if ("viewType".equals(e.getPropertyName())) {
            int viewType = filePane.getViewType();
            switch (viewType) {
              case FilePane.VIEWTYPE_LIST -> listViewButton.setSelected(true);
              case FilePane.VIEWTYPE_DETAILS -> detailsViewButton.setSelected(true);
            }
          }
        });
    // ************************************** //
    // ******* Add the directory pane ******* //
    // ************************************** //
    fc.add(getAccessoryPanel(), BorderLayout.AFTER_LINE_ENDS);
    JComponent accessory = fc.getAccessory();
    if (accessory != null) {
      getAccessoryPanel().add(accessory);
    }
    filePane.setPreferredSize(LIST_PREF_SIZE);
    fc.add(filePane, BorderLayout.CENTER);
    // ********************************** //
    // **** Construct the bottom panel ** //
    // ********************************** //
    JPanel bottomPanel = getBottomPanel();
    bottomPanel.setLayout(new BoxLayout(bottomPanel, BoxLayout.Y_AXIS));
    fc.add(bottomPanel, BorderLayout.SOUTH);
    // FileName label and textfield
    JPanel fileNamePanel = new JPanel();
    fileNamePanel.setLayout(new BoxLayout(fileNamePanel, BoxLayout.LINE_AXIS));
    bottomPanel.add(fileNamePanel);
    bottomPanel.add(Box.createRigidArea(vstrut5));
    fileNameLabel = new AlignedLabel();
    populateFileNameLabel();
    fileNamePanel.add(fileNameLabel);
    fileNameTextField =
        new JTextField(35) {
          /** */
          public Dimension getMaximumSize() {
            return new Dimension(Short.MAX_VALUE, super.getPreferredSize().height);
          }
        };
    fileNamePanel.add(fileNameTextField);
    fileNameLabel.setLabelFor(fileNameTextField);
    fileNameTextField.addFocusListener(
        new FocusAdapter() {
          public void focusGained(FocusEvent e) {
            if (!getFileChooser().isMultiSelectionEnabled()) {
              filePane.clearSelection();
            }
          }
        });
    if (fc.isMultiSelectionEnabled()) {
      setFileName(fileNameString(fc.getSelectedFiles()));
    } else {
      setFileName(fileNameString(fc.getSelectedFile()));
    }
    // Filetype label and combobox
    JPanel filesOfTypePanel = new JPanel();
    filesOfTypePanel.setLayout(new BoxLayout(filesOfTypePanel, BoxLayout.LINE_AXIS));
    bottomPanel.add(filesOfTypePanel);
    AlignedLabel filesOfTypeLabel = new AlignedLabel(filesOfTypeLabelText);
    filesOfTypeLabel.setDisplayedMnemonic(filesOfTypeLabelMnemonic);
    filesOfTypePanel.add(filesOfTypeLabel);
    filterComboBoxModel = createFilterComboBoxModel();
    fc.addPropertyChangeListener(filterComboBoxModel);
    JComboBox<Object> filterComboBox = new JComboBox<>(filterComboBoxModel);
    filterComboBox.putClientProperty(
        AccessibleContext.ACCESSIBLE_DESCRIPTION_PROPERTY, filesOfTypeLabelText);
    filesOfTypeLabel.setLabelFor(filterComboBox);
    filterComboBox.setRenderer(createFilterComboBoxRenderer());
    filesOfTypePanel.add(filterComboBox);
    // buttons
    getButtonPanel().setLayout(new ButtonAreaLayout());
    approveButton = new JButton(getApproveButtonText(fc));
    // Note: Metal does not use mnemonics for approve and cancel
    approveButton.addActionListener(getApproveSelectionAction());
    approveButton.setToolTipText(getApproveButtonToolTipText(fc));
    getButtonPanel().add(approveButton);
    cancelButton = new JButton(cancelButtonText);
    cancelButton.setToolTipText(cancelButtonToolTipText);
    cancelButton.addActionListener(getCancelSelectionAction());
    getButtonPanel().add(cancelButton);
    if (fc.getControlButtonsAreShown()) {
      addControlButtons();
    }
    groupLabels(new AlignedLabel[] {fileNameLabel, filesOfTypeLabel});
  }

  private void setupButton(
      JButton upFolderButton,
      Icon upFolderIcon,
      String upFolderToolTipText,
      String upFolderAccessibleName) {
    upFolderButton.setText(null);
    upFolderButton.setIcon(upFolderIcon);
    upFolderButton.setToolTipText(upFolderToolTipText);
    upFolderButton.putClientProperty(
        AccessibleContext.ACCESSIBLE_NAME_PROPERTY, upFolderAccessibleName);
    upFolderButton.setAlignmentX(JComponent.LEFT_ALIGNMENT);
    upFolderButton.setAlignmentY(JComponent.CENTER_ALIGNMENT);
    upFolderButton.setMargin(shrinkwrap);
  }

  private void updateUseShellFolder() {
    // Decide whether to use the ShellFolder class to populate shortcut
    // panel and combobox.
    JFileChooser fc = getFileChooser();
    Boolean prop = (Boolean) fc.getClientProperty("FileChooser.useShellFolder");
    useShellFolder =
        Objects.requireNonNullElseGet(
            prop, () -> fc.getFileSystemView().equals(FileSystemView.getFileSystemView()));
  }

  private JPanel getButtonPanel() {
    if (buttonPanel == null) {
      buttonPanel = new JPanel();
    }
    return buttonPanel;
  }

  private JPanel getBottomPanel() {
    if (bottomPanel == null) {
      bottomPanel = new JPanel();
    }
    return bottomPanel;
  }

  /**
   * Reads the chooser's localized labels, mnemonics and tool tips from the {@code FileChooser.*}
   * {@code UIManager} entries for the chooser's locale.
   *
   * @param fc the chooser, whose locale selects the strings
   */
  protected void installStrings(JFileChooser fc) {
    super.installStrings(fc);
    Locale l = fc.getLocale();
    lookInLabelMnemonic = UIManager.getInt("FileChooser.lookInLabelMnemonic");
    lookInLabelText = UIManager.getString("FileChooser.lookInLabelText", l);
    saveInLabelText = UIManager.getString("FileChooser.saveInLabelText", l);
    fileNameLabelMnemonic = UIManager.getInt("FileChooser.fileNameLabelMnemonic");
    fileNameLabelText = UIManager.getString("FileChooser.fileNameLabelText", l);
    folderNameLabelMnemonic = UIManager.getInt("FileChooser.folderNameLabelMnemonic");
    folderNameLabelText = UIManager.getString("FileChooser.folderNameLabelText", l);
    filesOfTypeLabelMnemonic = UIManager.getInt("FileChooser.filesOfTypeLabelMnemonic");
    filesOfTypeLabelText = UIManager.getString("FileChooser.filesOfTypeLabelText", l);
    upFolderToolTipText = UIManager.getString("FileChooser.upFolderToolTipText", l);
    upFolderAccessibleName = UIManager.getString("FileChooser.upFolderAccessibleName", l);
    homeFolderToolTipText = UIManager.getString("FileChooser.homeFolderToolTipText", l);
    homeFolderAccessibleName = UIManager.getString("FileChooser.homeFolderAccessibleName", l);
    newFolderToolTipText = UIManager.getString("FileChooser.newFolderToolTipText", l);
    newFolderAccessibleName = UIManager.getString("FileChooser.newFolderAccessibleName", l);
    listViewButtonToolTipText = UIManager.getString("FileChooser.listViewButtonToolTipText", l);
    listViewButtonAccessibleName =
        UIManager.getString("FileChooser.listViewButtonAccessibleName", l);
    detailsViewButtonToolTipText =
        UIManager.getString("FileChooser.detailsViewButtonToolTipText", l);
    detailsViewButtonAccessibleName =
        UIManager.getString("FileChooser.detailsViewButtonAccessibleName", l);
  }

  /**
   * Installs the listeners of the base class and replaces the chooser's UI action map with the file
   * pane's actions (refresh, new folder, view switching and so on).
   *
   * @param fc the chooser
   */
  protected void installListeners(JFileChooser fc) {
    super.installListeners(fc);
    ActionMap actionMap = getActionMap2();
    SwingUtilities.replaceUIActionMap(fc, actionMap);
  }

  private ActionMap getActionMap2() {
    return createActionMap2();
  }

  private ActionMap createActionMap2() {
    ActionMap map = new ActionMapUIResource();
    FilePane.addActionsToMap(map, filePane.getActions());
    return map;
  }

  private JPanel createList() {
    return filePane.createList();
  }

  private JPanel createDetailsView() {
    return filePane.createDetailsView();
  }

  /**
   * Creates a selection listener for the list of files and directories.
   *
   * @param fc a <code>JFileChooser</code>
   * @return a <code>ListSelectionListener</code>
   */
  public ListSelectionListener createListSelectionListener(JFileChooser fc) {
    return super.createListSelectionListener(fc);
  }

  /**
   * Removes the property listeners and button action listeners this UI added and uninstalls the
   * file pane.
   *
   * @param c the chooser
   */
  public void uninstallUI(JComponent c) {
    // Remove listeners
    c.removePropertyChangeListener(filterComboBoxModel);
    c.removePropertyChangeListener(filePane);
    cancelButton.removeActionListener(getCancelSelectionAction());
    approveButton.removeActionListener(getApproveSelectionAction());
    fileNameTextField.removeActionListener(getApproveSelectionAction());
    if (filePane != null) {
      filePane.uninstallUI();
      filePane = null;
    }
    super.uninstallUI(c);
  }

  /**
   * Returns the preferred size of the specified <code>JFileChooser</code>. The preferred size is at
   * least as large, in both height and width, as the preferred size recommended by the file
   * chooser's layout manager.
   *
   * @param c a <code>JFileChooser</code>
   * @return a <code>Dimension</code> specifying the preferred width and height of the file chooser
   */
  public Dimension getPreferredSize(JComponent c) {
    int prefWidth = PREF_SIZE.width;
    Dimension d = c.getLayout().preferredLayoutSize(c);
    if (d != null) {
      return new Dimension(Math.max(d.width, prefWidth), Math.max(d.height, PREF_SIZE.height));
    } else {
      return new Dimension(prefWidth, PREF_SIZE.height);
    }
  }

  /**
   * Returns the minimum size of the <code>JFileChooser</code>.
   *
   * @param c a <code>JFileChooser</code>
   * @return a <code>Dimension</code> specifying the minimum width and height of the file chooser
   */
  public Dimension getMinimumSize(JComponent c) {
    return MIN_SIZE;
  }

  /**
   * Returns the maximum size of the <code>JFileChooser</code>.
   *
   * @param c a <code>JFileChooser</code>
   * @return a <code>Dimension</code> specifying the maximum width and height of the file chooser
   */
  public Dimension getMaximumSize(JComponent c) {
    return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
  }

  private String fileNameString(File file) {
    if (file == null) {
      return null;
    } else {
      JFileChooser fc = getFileChooser();
      if ((fc.isDirectorySelectionEnabled() && !fc.isFileSelectionEnabled())
          || (fc.isDirectorySelectionEnabled()
              && fc.isFileSelectionEnabled()
              && fc.getFileSystemView().isFileSystemRoot(file))) {
        return file.getPath();
      } else {
        return file.getName();
      }
    }
  }

  private String fileNameString(File[] files) {
    StringBuilder buf = new StringBuilder();
    for (int i = 0; files != null && i < files.length; i++) {
      if (i > 0) {
        buf.append(" ");
      }
      if (files.length > 1) {
        buf.append("\"");
      }
      buf.append(fileNameString(files[i]));
      if (files.length > 1) {
        buf.append("\"");
      }
    }
    return buf.toString();
  }

  private void doSelectedFileChanged(PropertyChangeEvent e) {
    File f = (File) e.getNewValue();
    JFileChooser fc = getFileChooser();
    if (f != null
        && ((fc.isFileSelectionEnabled() && !f.isDirectory())
            || (f.isDirectory() && fc.isDirectorySelectionEnabled()))) {
      setFileName(fileNameString(f));
    }
  }

  /* The following methods are used by the PropertyChange Listener */

  private void doSelectedFilesChanged(PropertyChangeEvent e) {
    File[] files = (File[]) e.getNewValue();
    JFileChooser fc = getFileChooser();
    if (files != null
        && files.length > 0
        && (files.length > 1 || fc.isDirectorySelectionEnabled() || !files[0].isDirectory())) {
      setFileName(fileNameString(files));
    }
  }

  private void doDirectoryChanged() {
    JFileChooser fc = getFileChooser();
    FileSystemView fsv = fc.getFileSystemView();
    clearIconCache();
    File currentDirectory = fc.getCurrentDirectory();
    if (currentDirectory != null) {
      directoryComboBoxModel.addItem(currentDirectory);
      if (fc.isDirectorySelectionEnabled() && !fc.isFileSelectionEnabled()) {
        if (fsv.isFileSystem(currentDirectory)) {
          setFileName(currentDirectory.getPath());
        } else {
          setFileName(null);
        }
      }
    }
  }

  private void doFilterChanged() {
    clearIconCache();
  }

  private void doFileSelectionModeChanged() {
    if (fileNameLabel != null) {
      populateFileNameLabel();
    }
    clearIconCache();
    JFileChooser fc = getFileChooser();
    File currentDirectory = fc.getCurrentDirectory();
    if (currentDirectory != null
        && fc.isDirectorySelectionEnabled()
        && !fc.isFileSelectionEnabled()
        && fc.getFileSystemView().isFileSystem(currentDirectory)) {
      setFileName(currentDirectory.getPath());
    } else {
      setFileName(null);
    }
  }

  private void doAccessoryChanged(PropertyChangeEvent e) {
    if (getAccessoryPanel() != null) {
      if (e.getOldValue() != null) {
        getAccessoryPanel().remove((JComponent) e.getOldValue());
      }
      JComponent accessory = (JComponent) e.getNewValue();
      if (accessory != null) {
        getAccessoryPanel().add(accessory, BorderLayout.CENTER);
      }
    }
  }

  private void doApproveButtonTextChanged() {
    JFileChooser chooser = getFileChooser();
    approveButton.setText(getApproveButtonText(chooser));
    approveButton.setToolTipText(getApproveButtonToolTipText(chooser));
  }

  private void doDialogTypeChanged() {
    JFileChooser chooser = getFileChooser();
    approveButton.setText(getApproveButtonText(chooser));
    approveButton.setToolTipText(getApproveButtonToolTipText(chooser));
    if (chooser.getDialogType() == JFileChooser.SAVE_DIALOG) {
      lookInLabel.setText(saveInLabelText);
    } else {
      lookInLabel.setText(lookInLabelText);
    }
  }

  private void doApproveButtonMnemonicChanged() {
    // Note: Metal does not use mnemonics for approve and cancel
  }

  private void doControlButtonsChanged() {
    if (getFileChooser().getControlButtonsAreShown()) {
      addControlButtons();
    } else {
      removeControlButtons();
    }
  }

  /**
   * Creates the listener that keeps the UI in step with the chooser's bean properties: selected
   * file(s), directory, filter, selection mode, accessory, approve button text and mnemonic, dialog
   * type, control button visibility, component orientation, the {@code FileChooser.useShellFolder}
   * property and the ancestor (which focuses the file name field when the chooser is first shown).
   * Property events arrive on the EDT.
   *
   * @param fc the chooser
   * @return the listener
   */
  /*
   * Listen for filechooser property changes, such as
   * the selected file changing, or the type of the dialog changing.
   */
  public PropertyChangeListener createPropertyChangeListener(JFileChooser fc) {
    return e -> {
      String s = e.getPropertyName();
      switch (s) {
        case JFileChooser.SELECTED_FILE_CHANGED_PROPERTY:
          doSelectedFileChanged(e);
          break;
        case JFileChooser.SELECTED_FILES_CHANGED_PROPERTY:
          doSelectedFilesChanged(e);
          break;
        case JFileChooser.DIRECTORY_CHANGED_PROPERTY:
          doDirectoryChanged();
          break;
        case JFileChooser.FILE_FILTER_CHANGED_PROPERTY:
          doFilterChanged();
          break;
        case JFileChooser.FILE_SELECTION_MODE_CHANGED_PROPERTY:
          doFileSelectionModeChanged();
          break;
        case JFileChooser.ACCESSORY_CHANGED_PROPERTY:
          doAccessoryChanged(e);
          break;
        case JFileChooser.APPROVE_BUTTON_TEXT_CHANGED_PROPERTY:
        case JFileChooser.APPROVE_BUTTON_TOOL_TIP_TEXT_CHANGED_PROPERTY:
          doApproveButtonTextChanged();
          break;
        case JFileChooser.DIALOG_TYPE_CHANGED_PROPERTY:
          doDialogTypeChanged();
          break;
        case JFileChooser.APPROVE_BUTTON_MNEMONIC_CHANGED_PROPERTY:
          doApproveButtonMnemonicChanged();
          break;
        case JFileChooser.CONTROL_BUTTONS_ARE_SHOWN_CHANGED_PROPERTY:
          doControlButtonsChanged();
          break;
        case "componentOrientation":
          ComponentOrientation o = (ComponentOrientation) e.getNewValue();
          JFileChooser cc = (JFileChooser) e.getSource();
          if (o != e.getOldValue()) {
            cc.applyComponentOrientation(o);
          }
          break;
        case "FileChooser.useShellFolder":
          updateUseShellFolder();
          doDirectoryChanged();
          break;
        case "ancestor":
          if (e.getOldValue() == null && e.getNewValue() != null) {
            // Ancestor was added, set initial focus
            fileNameTextField.selectAll();
            fileNameTextField.requestFocus();
          }
          break;
      }
    };
  }

  private void removeControlButtons() {
    getBottomPanel().remove(getButtonPanel());
  }

  private void addControlButtons() {
    getBottomPanel().add(getButtonPanel());
  }

  /**
   * Scrolls the file list and details table so the file's row is visible, if it is in the current
   * directory.
   *
   * @param fc the chooser (unused)
   * @param f the file to reveal
   */
  public void ensureFileIsVisible(JFileChooser fc, File f) {
    filePane.ensureFileIsVisible(f);
  }

  /**
   * Reloads the current directory's listing in the file pane.
   *
   * @param fc the chooser (unused)
   */
  public void rescanCurrentDirectory(JFileChooser fc) {
    filePane.rescanCurrentDirectory();
  }

  /**
   * Returns the text of the file name field.
   *
   * @return the typed or selected name, or null before the components are installed
   */
  public String getFileName() {
    if (fileNameTextField != null) {
      return fileNameTextField.getText();
    } else {
      return null;
    }
  }

  /**
   * Puts text in the file name field; ignored before the components are installed.
   *
   * @param filename the text to show, may be null to clear
   */
  public void setFileName(String filename) {
    if (fileNameTextField != null) {
      fileNameTextField.setText(filename);
    }
  }

  /**
   * Property to remember whether a directory is currently selected in the UI. This is normally
   * called by the UI on a selection event.
   *
   * @param directorySelected if a directory is currently selected.
   * @since 1.4
   */
  protected void setDirectorySelected(boolean directorySelected) {
    super.setDirectorySelected(directorySelected);
    JFileChooser chooser = getFileChooser();
    if (directorySelected) {
      if (approveButton != null) {
        approveButton.setText(directoryOpenButtonText);
        approveButton.setToolTipText(directoryOpenButtonToolTipText);
      }
    } else {
      if (approveButton != null) {
        approveButton.setText(getApproveButtonText(chooser));
        approveButton.setToolTipText(getApproveButtonToolTipText(chooser));
      }
    }
  }

  /**
   * Not implemented: always returns null (the source keeps the original JDK's PENDING note).
   *
   * @return null
   */
  public String getDirectoryName() {
    // PENDING(jeff) - get the name from the directory combobox
    return null;
  }

  /**
   * Not implemented: does nothing.
   *
   * @param dirname ignored
   */
  public void setDirectoryName(String dirname) {
    // PENDING(jeff) - set the name in the directory combobox
  }

  private DirectoryComboBoxRenderer createDirectoryComboBoxRenderer() {
    return new DirectoryComboBoxRenderer();
  }

  //
  // DataModel for DirectoryCombobox
  //
  private DirectoryComboBoxModel createDirectoryComboBoxModel() {
    return new DirectoryComboBoxModel();
  }

  //
  // Renderer for Types ComboBox
  //
  private FilterComboBoxRenderer createFilterComboBoxRenderer() {
    return new FilterComboBoxRenderer();
  }

  //
  // DataModel for Types combobox
  //
  private FilterComboBoxModel createFilterComboBoxModel() {
    return new FilterComboBoxModel();
  }

  /**
   * Returns the approve (Open/Save) button.
   *
   * @param fc the chooser (unused)
   * @return the button, null before {@code installComponents}
   */
  protected JButton getApproveButton(JFileChooser fc) {
    return approveButton;
  }

  /**
   * <code>ButtonAreaLayout</code> behaves in a similar manner to <code>FlowLayout</code>. It lays
   * out all components from left to right, flushed right. The widths of all components will be set
   * to the largest preferred size width.
   */
  private static class ButtonAreaLayout implements LayoutManager {
    private final int hGap = 5;
    private final int topMargin = 17;

    public void addLayoutComponent(String string, Component comp) {}

    public void layoutContainer(Container container) {
      Component[] children = container.getComponents();
      if (children != null && children.length > 0) {
        int numChildren = children.length;
        Dimension[] sizes = new Dimension[numChildren];
        Insets insets = container.getInsets();
        int yLocation = insets.top + topMargin;
        int maxWidth = 0;
        for (int counter = 0; counter < numChildren; counter++) {
          sizes[counter] = children[counter].getPreferredSize();
          maxWidth = Math.max(maxWidth, sizes[counter].width);
        }
        int xLocation, xOffset;
        if (container.getComponentOrientation().isLeftToRight()) {
          xLocation = container.getSize().width - insets.left - maxWidth;
          xOffset = hGap + maxWidth;
        } else {
          xLocation = insets.left;
          xOffset = -(hGap + maxWidth);
        }
        for (int counter = numChildren - 1; counter >= 0; counter--) {
          children[counter].setBounds(xLocation, yLocation, maxWidth, sizes[counter].height);
          xLocation -= xOffset;
        }
      }
    }

    public Dimension minimumLayoutSize(Container c) {
      if (c != null) {
        Component[] children = c.getComponents();
        if (children != null && children.length > 0) {
          int numChildren = children.length;
          int height = 0;
          Insets cInsets = c.getInsets();
          int extraHeight = topMargin + cInsets.top + cInsets.bottom;
          int extraWidth = cInsets.left + cInsets.right;
          int maxWidth = 0;
          for (Component child : children) {
            Dimension aSize = child.getPreferredSize();
            height = Math.max(height, aSize.height);
            maxWidth = Math.max(maxWidth, aSize.width);
          }
          return new Dimension(
              extraWidth + numChildren * maxWidth + (numChildren - 1) * hGap, extraHeight + height);
        }
      }
      return new Dimension(0, 0);
    }

    public Dimension preferredLayoutSize(Container c) {
      return minimumLayoutSize(c);
    }

    public void removeLayoutComponent(Component c) {}
  }

  private class MetalFileChooserUIAccessor implements FilePane.FileChooserUIAccessor {
    public JFileChooser getFileChooser() {
      return BaseFileChooserUI.this.getFileChooser();
    }

    public BasicDirectoryModel getModel() {
      return BaseFileChooserUI.this.getModel();
    }

    public JPanel createList() {
      return BaseFileChooserUI.this.createList();
    }

    public JPanel createDetailsView() {
      return BaseFileChooserUI.this.createDetailsView();
    }

    public boolean isDirectorySelected() {
      return BaseFileChooserUI.this.isDirectorySelected();
    }

    public File getDirectory() {
      return BaseFileChooserUI.this.getDirectory();
    }

    public Action getChangeToParentDirectoryAction() {
      return BaseFileChooserUI.this.getChangeToParentDirectoryAction();
    }

    public Action getApproveSelectionAction() {
      return BaseFileChooserUI.this.getApproveSelectionAction();
    }

    public Action getNewFolderAction() {
      return BaseFileChooserUI.this.getNewFolderAction();
    }

    public MouseListener createDoubleClickListener(JList<Object> list) {
      return BaseFileChooserUI.this.createDoubleClickListener(getFileChooser(), list);
    }

    public ListSelectionListener createListSelectionListener() {
      return BaseFileChooserUI.this.createListSelectionListener(getFileChooser());
    }

    public boolean usesShellFolder() {
      return useShellFolder;
    }
  }

  //
  // Renderer for DirectoryComboBox
  //
  class DirectoryComboBoxRenderer extends DefaultListCellRenderer {
    final IndentIcon ii = new IndentIcon();

    DirectoryComboBoxRenderer() {
      PlainText.only(this);
    }

    public Component getListCellRendererComponent(
        JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
      super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
      if (value == null) {
        setText("");
        return this;
      }
      // Only cached values here: a directory's display name and icon can touch the disk
      // (File.exists on Windows), and this runs on the EDT for every row on every layout pass.
      File directory = (File) value;
      setText(directoryComboBoxModel.getDisplayName(directory));
      ii.icon = directoryComboBoxModel.getDisplayIcon(directory);
      ii.depth = directoryComboBoxModel.getDepth(index);
      setIcon(ii);
      return this;
    }
  }

  private record DirectoryDisplay(String name, Icon icon) {}

  static class IndentIcon implements Icon {
    Icon icon = null;
    int depth = 0;

    public void paintIcon(Component c, Graphics g, int x, int y) {
      if (c.getComponentOrientation().isLeftToRight()) {
        icon.paintIcon(c, g, x + depth * space, y);
      } else {
        icon.paintIcon(c, g, x, y);
      }
    }

    public int getIconWidth() {
      return icon.getIconWidth() + depth * space;
    }

    public int getIconHeight() {
      return icon.getIconHeight();
    }
  }

  /** Data model for a type-face selection combo-box. */
  protected class DirectoryComboBoxModel extends AbstractListModel<Object>
      implements ComboBoxModel<Object> {
    final Vector<File> directories = new Vector<>();
    int[] depths = null;
    File selectedDirectory = null;
    final JFileChooser chooser = getFileChooser();
    final FileSystemView fsv = chooser.getFileSystemView();
    // EDT-confined: display names and icons of the directories shown, filled off the EDT.
    private final Map<File, DirectoryDisplay> displays = new HashMap<>();
    private final Set<File> displaysRequested = new HashSet<>();

    DirectoryComboBoxModel() {
      // Add the current directory to the model, and make it the
      // selectedDirectory
      File dir = getFileChooser().getCurrentDirectory();
      if (dir != null) {
        addItem(dir);
      }
    }

    /**
     * Adds the directory to the model and sets it to be selected, additionally clears out the
     * previous selected directory and the paths leading up to it, if any.
     */
    private void addItem(File directory) {
      if (directory == null) {
        return;
      }
      directories.clear();
      File[] baseFolders;
      if (useShellFolder) {
        baseFolders = (File[]) ShellFolder.get("fileChooserComboBoxFolders");
      } else {
        baseFolders = fsv.getRoots();
      }
      // If on Mac, we'll add the volumes.
      if (OSUtils.isMacOSX()) {
        File volumes = new File("/Volumes");
        for (File f : Objects.requireNonNull(volumes.listFiles())) {
          if (f.isDirectory() && f.canRead()) {
            directories.add(f);
          }
        }
      }
      directories.addAll(Arrays.asList(baseFolders));
      // Get the canonical (full) path. This has the side
      // benefit of removing extraneous chars from the path,
      // for example /foo/bar/ becomes /foo/bar
      File canonical;
      try {
        canonical = ShellFolder.getNormalizedFile(directory);
      } catch (IOException e) {
        // Maybe drive is not ready. Can't abort here.
        canonical = directory;
      }
      // create File instances of each directory leading up to the top
      try {
        File sf = useShellFolder ? ShellFolder.getShellFolder(canonical) : canonical;
        File f = sf;
        Vector<File> path = new Vector<>(10);
        do {
          path.addElement(f);
        } while ((f = f.getParentFile()) != null);
        int pathCount = path.size();
        // Insert chain at appropriate place in vector
        for (int i = 0; i < pathCount; i++) {
          f = path.get(i);
          if (directories.contains(f)) {
            int topIndex = directories.indexOf(f);
            for (int j = i - 1; j >= 0; j--) {
              directories.insertElementAt(path.get(j), topIndex + i - j);
            }
            break;
          }
        }
        calculateDepths();
        loadDisplays();
        setSelectedItem(sf);
      } catch (FileNotFoundException ex) {
        calculateDepths();
        loadDisplays();
      }
    }

    /**
     * Looks up, once per directory, the display name and icon of each directory in the combo box.
     * On Windows each lookup is a File.exists plus a shell call, slow on network or removable
     * drives, so it runs off the EDT and the rows repaint when it is done.
     */
    private void loadDisplays() {
      List<File> pending = new ArrayList<>();
      for (File dir : directories) {
        if (displaysRequested.add(dir)) {
          pending.add(dir);
        }
      }
      if (pending.isEmpty()) {
        return;
      }
      if (chooser.getFileView() != null) {
        // An application-supplied FileView may not be thread safe; still ask it only once.
        for (File dir : pending) {
          displays.put(dir, new DirectoryDisplay(chooser.getName(dir), chooser.getIcon(dir)));
        }
        return;
      }
      DIRECTORY_DISPLAY_LOADER.execute(
          () -> {
            Map<File, DirectoryDisplay> loaded = new HashMap<>();
            for (File dir : pending) {
              loaded.put(dir, new DirectoryDisplay(systemDisplayName(dir), systemIcon(dir)));
            }
            SwingUtilities.invokeLater(
                () -> {
                  displays.putAll(loaded);
                  // With no selection JComboBox would treat this event as a selection change and
                  // fire its action, which would reset the chooser's current directory.
                  if (selectedDirectory != null && !directories.isEmpty()) {
                    fireContentsChanged(this, 0, directories.size() - 1);
                  }
                });
          });
    }

    private String systemDisplayName(File dir) {
      try {
        return fsv.getSystemDisplayName(dir);
      } catch (RuntimeException e) {
        return null;
      }
    }

    private Icon systemIcon(File dir) {
      try {
        return fsv.getSystemIcon(dir);
      } catch (RuntimeException e) {
        return null;
      }
    }

    /** The cached display name, or the bare file name until the lookup finishes. */
    String getDisplayName(File dir) {
      DirectoryDisplay display = displays.get(dir);
      if (display != null && display.name() != null && !display.name().isEmpty()) {
        return display.name();
      }
      String name = dir.getName();
      return name.isEmpty() ? dir.getPath() : name;
    }

    /** The cached icon, or the look and feel's folder icon until the lookup finishes. */
    Icon getDisplayIcon(File dir) {
      DirectoryDisplay display = displays.get(dir);
      if (display != null && display.icon() != null) {
        return display.icon();
      }
      return UIManager.getIcon("FileView.directoryIcon");
    }

    private void calculateDepths() {
      depths = new int[directories.size()];
      for (int i = 0; i < depths.length; i++) {
        File dir = directories.get(i);
        File parent = dir.getParentFile();
        depths[i] = 0;
        if (parent != null) {
          for (int j = i - 1; j >= 0; j--) {
            if (parent.equals(directories.get(j))) {
              depths[i] = depths[j] + 1;
              break;
            }
          }
        }
      }
    }

    int getDepth(int i) {
      return (depths != null && i >= 0 && i < depths.length) ? depths[i] : 0;
    }

    /**
     * Returns the directory shown as selected in the combo box.
     *
     * @return the selected {@code File}, or null
     */
    public Object getSelectedItem() {
      return selectedDirectory;
    }

    /**
     * Selects a directory in the combo box and notifies listeners.
     *
     * @param selectedDirectory a {@code File}, or null
     */
    public void setSelectedItem(Object selectedDirectory) {
      this.selectedDirectory = (File) selectedDirectory;
      fireContentsChanged(this, -1, -1);
    }

    /**
     * Returns the number of entries: roots, the path to the current directory and its volumes.
     *
     * @return the entry count
     */
    public int getSize() {
      return directories.size();
    }

    /**
     * Returns the directory at a position.
     *
     * @param index 0-based position
     * @return the {@code File} there
     */
    public Object getElementAt(int index) {
      return directories.elementAt(index);
    }
  }

  /** Render different type sizes and styles. */
  public static class FilterComboBoxRenderer extends DefaultListCellRenderer {

    /**
     * Renders the file filter's description as the item text.
     *
     * @param list the combo box's list
     * @param value the item, usually a {@code FileFilter}
     * @param index the row, -1 for the combo box itself
     * @param isSelected whether the row is selected
     * @param cellHasFocus whether the row has focus
     * @return this renderer
     */
    public Component getListCellRendererComponent(
        JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
      super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
      if (value instanceof FileFilter) {
        setText(((FileFilter) value).getDescription());
      }
      return this;
    }
  }

  /** Data model for a type-face selection combo-box. */
  protected class FilterComboBoxModel extends AbstractListModel<Object>
      implements ComboBoxModel<Object>, PropertyChangeListener {
    FileFilter[] filters;

    FilterComboBoxModel() {
      super();
      filters = getFileChooser().getChoosableFileFilters();
    }

    /**
     * Refreshes the combo box when the chooser's choosable filters or its current filter change.
     *
     * @param e the chooser property change
     */
    public void propertyChange(PropertyChangeEvent e) {
      String prop = e.getPropertyName();
      if (Objects.equals(prop, JFileChooser.CHOOSABLE_FILE_FILTER_CHANGED_PROPERTY)) {
        filters = (FileFilter[]) e.getNewValue();
        fireContentsChanged(this, -1, -1);
      } else if (Objects.equals(prop, JFileChooser.FILE_FILTER_CHANGED_PROPERTY)) {
        fireContentsChanged(this, -1, -1);
      }
    }

    /**
     * Returns the chooser's current file filter, first adding it to the choosable filters if
     * missing.
     *
     * @return the current {@code FileFilter}, may be null
     */
    public Object getSelectedItem() {
      // Ensure that the current filter is in the list.
      // NOTE: we shouldn't have to do this, since JFileChooser adds
      // the filter to the choose-able filters list when the filter
      // is set. Let's be paranoid just in case someone overrides
      // setFileFilter in JFileChooser.
      FileFilter currentFilter = getFileChooser().getFileFilter();
      boolean found = false;
      if (currentFilter != null) {
        for (FileFilter filter : filters) {
          if (filter == currentFilter) {
            found = true;
            break;
          }
        }
        if (!found) {
          getFileChooser().addChoosableFileFilter(currentFilter);
        }
      }
      return getFileChooser().getFileFilter();
    }

    /**
     * Makes the filter the chooser's current filter and notifies listeners; null is ignored.
     *
     * @param filter a {@code FileFilter}
     */
    public void setSelectedItem(Object filter) {
      if (filter != null) {
        getFileChooser().setFileFilter((FileFilter) filter);
        fireContentsChanged(this, -1, -1);
      }
    }

    /**
     * Returns the number of choosable filters.
     *
     * @return the filter count, 0 if none
     */
    public int getSize() {
      if (filters != null) {
        return filters.length;
      } else {
        return 0;
      }
    }

    /**
     * Returns the filter at a position; an out-of-range index falls back to the current filter.
     *
     * @param index 0-based position
     * @return the {@code FileFilter}
     */
    public Object getElementAt(int index) {
      if (index > getSize() - 1) {
        // This shouldn't happen. Try to recover gracefully.
        return getFileChooser().getFileFilter();
      }
      if (filters != null) {
        return filters[index];
      } else {
        return null;
      }
    }
  }

  /** Acts when DirectoryComboBox has changed the selected item. */
  class DirectoryComboBoxAction extends AbstractAction {
    DirectoryComboBoxAction() {
      super("DirectoryComboBoxAction");
    }

    public void actionPerformed(ActionEvent e) {
      directoryComboBox.hidePopup();
      File f = (File) directoryComboBox.getSelectedItem();
      if (!getFileChooser().getCurrentDirectory().equals(f)) {
        getFileChooser().setCurrentDirectory(f);
      }
    }
  }

  private static class AlignedLabel extends JLabel {
    private AlignedLabel[] group;
    private int maxWidth = 0;

    AlignedLabel() {
      super();
      setAlignmentX(JComponent.LEFT_ALIGNMENT);
    }

    AlignedLabel(String text) {
      super(text);
      setAlignmentX(JComponent.LEFT_ALIGNMENT);
    }

    public Dimension getPreferredSize() {
      Dimension d = super.getPreferredSize();
      // Align the width with all other labels in group.
      return new Dimension(getMaxWidth() + 11, d.height);
    }

    private int getMaxWidth() {
      if (maxWidth == 0 && group != null) {
        int max = 0;
        for (AlignedLabel label : group) {
          max = Math.max(label.getSuperPreferredWidth(), max);
        }
        for (AlignedLabel alignedLabel : group) {
          alignedLabel.maxWidth = max;
        }
      }
      return maxWidth;
    }

    private int getSuperPreferredWidth() {
      return super.getPreferredSize().width;
    }
  }
}
