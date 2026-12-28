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

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.util.FontWarmUps;
import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.*;
import com.limegroup.gnutella.gui.PlainText;
import com.limegroup.gnutella.gui.search.NamedMediaType;
import com.limegroup.gnutella.gui.tables.SizeHolder;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.settings.SharingSettings;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import org.apache.commons.io.FilenameUtils;

/**
 * @author gubatron
 * @author aldenml
 */
class PartialFilesDialog extends JDialog {
  private static final Logger LOG = Logger.getLogger(PartialFilesDialog.class);
  private final Contents contents;
  private final String name;
  private final TorrentTableModel model;
  // getValueAt runs while painting on the EDT; on Windows an uncached file-type icon is a shell COM
  // call that can block for seconds, so those load in the background. Other platforms keep their
  // chooser-based icon views on the EDT.
  private final ExtensionIcons extensionIcons =
      new ExtensionIcons(
          extension -> IconManager.instance().getIconForExtension(extension),
          DesktopParallelExecutor::execute,
          () -> SwingUtilities.invokeLater(this::repaintTable));
  private LabeledTextField filter;
  private RowFilter<Object, Object> textBasedFilter;
  private JPanel panel;
  private JTable table;
  private JButton buttonOK;

  /** Maximum number of strings kept per column to measure on the EDT before showing. */
  static final int MAX_WIDTH_CANDIDATES = 16;

  private static final int TOP_CANDIDATES_PER_METRIC = MAX_WIDTH_CANDIDATES / 2;

  private boolean[] filesSelection;
  private JCheckBox checkBoxToggleAll;

  /** Index of the last clicked row for Shift+Click range selection */
  private int lastClickedRow = -1;

  private File saveFolder;
  private JLabel saveFolderLabel;
  private JButton buttonChangeFolder;
  private JButton buttonResetFolder;
  private final TorrentNetworkChoice.NetworkCombo networkCombo =
      new TorrentNetworkChoice.NetworkCombo();
  private final File defaultSaveFolder = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();

  /**
   * What the dialog shows of a torrent: its title (null if it has none), its files, and bounded
   * sets of candidate strings chosen off the EDT for sizing the File and Type columns.
   */
  record Contents(
      String title,
      TorrentFileInfo[] files,
      String[] fileWidthCandidates,
      String[] typeWidthCandidates) {
    Contents(String title, TorrentFileInfo[] files) {
      this(
          title,
          files,
          PartialFilesDialog.fileWidthCandidates(files),
          PartialFilesDialog.typeWidthCandidates(files));
    }
  }

  /**
   * Reads {@code torrent}'s title and file list through jlibtorrent: a JNI call per file and field.
   * Not on the EDT. Also selects small bounded sets of column-width candidates here so the dialog
   * never scans every row on the EDT when it opens or paints (Icebase #d83c2b866deb, #2a49610a2cfe,
   * frostwire/frostwire#1473, frostwire/frostwire#1738).
   */
  static Contents contentsOf(TorrentInfo torrent) {
    FileStorage fs = torrent.files();
    TorrentFileInfo[] files = new TorrentFileInfo[fs.numFiles()];
    for (int i = 0; i < files.length; i++) {
      files[i] = new TorrentFileInfo(fs.filePath(i), fs.fileSize(i), true);
    }
    Contents contents = new Contents(torrent.name(), files);
    FontWarmUps.warmUpFileNames(TITLE_FONT, contents.title(), contents.fileWidthCandidates());
    return contents;
  }

  static String[] fileWidthCandidates(TorrentFileInfo[] files) {
    TopCandidates byLength = new TopCandidates(TOP_CANDIDATES_PER_METRIC);
    TopCandidates byScore = new TopCandidates(TOP_CANDIDATES_PER_METRIC);
    for (TorrentFileInfo file : files) {
      if (file != null && file.path != null) {
        byLength.offer(file.path, file.path.length());
        byScore.offer(file.path, estimatedWidthScore(file.path));
      }
    }
    return combineCandidates(byLength, byScore);
  }

  static String[] typeWidthCandidates(TorrentFileInfo[] files) {
    Set<String> types = new LinkedHashSet<>();
    for (TorrentFileInfo file : files) {
      if (file != null && file.path != null && types.size() < MAX_WIDTH_CANDIDATES) {
        types.add(guessHumanType(FilenameUtils.getExtension(file.path)));
      }
    }
    return types.toArray(new String[0]);
  }

  private static String[] combineCandidates(TopCandidates byLength, TopCandidates byScore) {
    Set<String> combined = new LinkedHashSet<>(MAX_WIDTH_CANDIDATES);
    byLength.addTo(combined);
    byScore.addTo(combined);
    return combined.toArray(new String[0]);
  }

  /**
   * Rough pixel-width score with no AWT or font calls (safe off the EDT). Keeps shorter strings
   * full of wide Latin or ideographic characters alongside the longest raw strings.
   */
  static int estimatedWidthScore(String text) {
    if (text == null || text.isEmpty()) {
      return 0;
    }
    int score = 0;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isIdeographic(cp)
          || (cp >= 0x3000 && cp <= 0x9FFF)
          || (cp >= 0xAC00 && cp <= 0xD7AF)
          || (cp >= 0xFF01 && cp <= 0xFF60)) {
        score += 4;
      } else if (cp == 'W'
          || cp == 'M'
          || cp == 'w'
          || cp == 'm'
          || cp == '@'
          || cp == '%'
          || cp == '&'
          || Character.isUpperCase(cp)) {
        score += 3;
      } else if (cp == 'i'
          || cp == 'l'
          || cp == 'I'
          || cp == '1'
          || cp == '.'
          || cp == ','
          || cp == ':'
          || cp == ';'
          || cp == '\''
          || cp == '!'
          || cp == '|'
          || cp == ' '
          || cp == '/'
          || cp == '\\') {
        score += 1;
      } else {
        score += 2;
      }
    }
    return score;
  }

  /** Fixed-size tracker for the highest-scoring distinct non-empty strings. */
  private static final class TopCandidates {
    private final String[] values;
    private final int[] scores;
    private int count;

    TopCandidates(int capacity) {
      this.values = new String[capacity];
      this.scores = new int[capacity];
    }

    void offer(String value, int score) {
      if (value == null || value.isEmpty() || values.length == 0) {
        return;
      }
      int minIndex = 0;
      for (int i = 0; i < count; i++) {
        if (values[i].equals(value)) {
          return;
        }
        if (scores[i] < scores[minIndex]) {
          minIndex = i;
        }
      }
      if (count < values.length) {
        values[count] = value;
        scores[count] = score;
        count++;
      } else if (score > scores[minIndex]) {
        values[minIndex] = value;
        scores[minIndex] = score;
      }
    }

    void addTo(Set<String> target) {
      for (int i = 0; i < count && target.size() < MAX_WIDTH_CANDIDATES; i++) {
        target.add(values[i]);
      }
    }
  }

  /**
   * Measures at most {@link #MAX_WIDTH_CANDIDATES} preselected strings and sets the column's
   * preferred width once before the dialog shows. Returns how many strings were measured.
   */
  static int applyPreferredWidth(
      JTable table, int columnIndex, String[] candidates, int maxWidth, int rightPadding) {
    if (candidates == null || candidates.length == 0 || columnIndex >= table.getColumnCount()) {
      return 0;
    }
    FontMetrics fm = table.getFontMetrics(table.getFont());
    int widest = 0;
    int measured = 0;
    for (int i = 0; i < candidates.length && measured < MAX_WIDTH_CANDIDATES; i++) {
      String candidate = candidates[i];
      if (candidate == null) {
        continue;
      }
      widest = Math.max(widest, fm.stringWidth(candidate));
      measured++;
    }
    if (measured > 0) {
      table
          .getColumnModel()
          .getColumn(columnIndex)
          .setPreferredWidth(Math.min(widest, maxWidth) + rightPadding);
    }
    return measured;
  }

  /** {@code contents} are read by the caller, off the EDT ({@link #contentsOf}). */
  PartialFilesDialog(JFrame frame, Contents contents, String name) {
    super(frame, I18n.tr("Select files to download"));
    // Its Change Folder button can open a JFileChooser, which waits on the Windows shell on the EDT
    // (frostwire/frostwire#1411).
    ShellFolderWarmUp.warmUpForDirectoryChooser();
    this.contents = contents;
    this.name = name;
    // The user's default for new torrents is the choice they start from; they can change it here
    networkCombo.setModeQuietly(TorrentNetworkChoice.newTorrentDefault());
    model = new TorrentTableModel(contents.files());
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowOpened(WindowEvent e) {
            GUIMediator.instance().setRemoteDownloadsAllowed(false);
          }

          @Override
          public void windowClosing(WindowEvent e) {
            GUIMediator.instance().setRemoteDownloadsAllowed(true);
          }
        });
    setupUI();
    setLocationRelativeTo(frame);
  }

  private void setupUI() {
    setResizable(true);
    setMinimumSize(new Dimension(400, 300));
    panel = new JPanel(new GridBagLayout());
    // title
    setupTitle();
    // filter
    setupTextFilter();
    setupToggleAllSelectionCheckbox();
    // table
    setupTable();
    // save folder
    setupSaveFolder();
    // ok button
    setupOkButton();
    // cancel button
    setupCancelButton();
    getContentPane().add(panel);
    // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
    DropTargets.removeAll(this);
    pack();
    setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    setModalityType(ModalityType.APPLICATION_MODAL);
    getRootPane().setDefaultButton(buttonOK);
    GUIUtils.addHideAction((JComponent) getContentPane());
  }

  private void setupCancelButton() {
    GridBagConstraints c;
    JButton _buttonCancel = new JButton(I18n.tr("Cancel"));
    _buttonCancel.addActionListener(this::buttonCancel_actionPerformed);
    c = new GridBagConstraints();
    c.insets = new Insets(4, 0, 8, 6);
    c.gridwidth = GridBagConstraints.REMAINDER;
    c.anchor = GridBagConstraints.EAST;
    c.ipadx = 18;
    c.gridy = 5;
    panel.add(_buttonCancel, c);
  }

  private void setupOkButton() {
    GridBagConstraints c;
    buttonOK = new JButton(I18n.tr("Download Selected Files Only"));
    buttonOK.addActionListener(this::buttonOK_actionPerformed);
    c = new GridBagConstraints();
    c.insets = new Insets(4, 100, 8, 4);
    c.fill = GridBagConstraints.NONE;
    c.gridwidth = GridBagConstraints.RELATIVE;
    c.anchor = GridBagConstraints.EAST;
    c.ipadx = 20;
    c.weightx = 1.0;
    c.gridy = 5;
    panel.add(buttonOK, c);
  }

  private void setupSaveFolder() {
    GridBagConstraints c;
    saveFolder = defaultSaveFolder;

    JPanel saveFolderPanel = new JPanel(new GridBagLayout());

    JLabel labelSaveTo = new JLabel(I18n.tr("Save to:"));
    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 0;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(0, 0, 0, 5);
    saveFolderPanel.add(labelSaveTo, c);

    saveFolderLabel = new JLabel(defaultSaveFolder.getAbsolutePath());
    saveFolderLabel.setToolTipText(defaultSaveFolder.getAbsolutePath());
    c = new GridBagConstraints();
    c.gridx = 1;
    c.gridy = 0;
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1.0;
    c.insets = new Insets(0, 0, 0, 5);
    saveFolderPanel.add(saveFolderLabel, c);

    buttonChangeFolder = new JButton(I18n.tr("Change..."));
    buttonChangeFolder.addActionListener(e -> onChangeFolder());
    c = new GridBagConstraints();
    c.gridx = 2;
    c.gridy = 0;
    c.anchor = GridBagConstraints.EAST;
    c.insets = new Insets(0, 0, 0, 3);
    saveFolderPanel.add(buttonChangeFolder, c);

    buttonResetFolder = new JButton(I18n.tr("Reset to Default"));
    buttonResetFolder.addActionListener(e -> onResetFolder());
    buttonResetFolder.setVisible(false);
    c = new GridBagConstraints();
    c.gridx = 3;
    c.gridy = 0;
    c.anchor = GridBagConstraints.EAST;
    saveFolderPanel.add(buttonResetFolder, c);

    // Which networks the torrent may use (frostwire/frostwire#1304); Mixed is what it always was
    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 1;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(5, 0, 0, 5);
    saveFolderPanel.add(new JLabel(I18n.tr("Network") + ":"), c);
    c = new GridBagConstraints();
    c.gridx = 1;
    c.gridy = 1;
    c.anchor = GridBagConstraints.WEST;
    c.insets = new Insets(5, 0, 0, 5);
    saveFolderPanel.add(networkCombo, c);

    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 4;
    c.gridwidth = 2;
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1.0;
    c.insets = new Insets(5, 5, 5, 5);
    panel.add(saveFolderPanel, c);
  }

  private void onChangeFolder() {
    // On Windows, FileChooserHandler shows the native folder dialog off the EDT: a JFileChooser
    // waits on the shell on the EDT (frostwire/frostwire#1564).
    File selected =
        FileChooserHandler.getInputDirectory(
            this, I18n.tr("Select Download Folder"), I18n.tr("Select"), saveFolder, null);
    if (selected != null) {
      saveFolder = selected;
      saveFolderLabel.setText(selected.getAbsolutePath());
      saveFolderLabel.setToolTipText(selected.getAbsolutePath());
      buttonResetFolder.setVisible(!saveFolder.equals(defaultSaveFolder));
    }
  }

  private void onResetFolder() {
    saveFolder = defaultSaveFolder;
    saveFolderLabel.setText(defaultSaveFolder.getAbsolutePath());
    saveFolderLabel.setToolTipText(defaultSaveFolder.getAbsolutePath());
    buttonResetFolder.setVisible(false);
  }

  File getSaveFolder() {
    return saveFolder;
  }

  /** The network mode the user chose; the default for new torrents unless they changed it. */
  TorrentNetworkMode getNetworkMode() {
    return networkCombo.getMode();
  }

  private void setupTable() {
    GridBagConstraints c;
    table = PlainText.table(model);
    table.setPreferredScrollableViewportSize(new Dimension(600, 300));
    table.setRowSelectionAllowed(false);
    table.getColumnModel().getColumn(0).setHeaderValue(""); // checkbox
    table.getColumnModel().getColumn(1).setHeaderValue(""); // icon
    table.getColumnModel().getColumn(2).setHeaderValue(I18n.tr("File"));
    table.getColumnModel().getColumn(3).setHeaderValue(I18n.tr("Type"));
    table.getColumnModel().getColumn(4).setHeaderValue(I18n.tr("Extension"));
    table.getColumnModel().getColumn(5).setHeaderValue(I18n.tr("Size"));
    table.getColumnModel().getColumn(0).setPreferredWidth(30); // checkbox
    table.getColumnModel().getColumn(1).setPreferredWidth(30); // icon
    table.getColumnModel().getColumn(2).setMinWidth(380); // File
    table.getColumnModel().getColumn(3).setPreferredWidth(150);
    table.getColumnModel().getColumn(4).setPreferredWidth(60);
    table.getColumnModel().getColumn(5).setPreferredWidth(60);
    applyPreferredWidth(table, 3, contents.typeWidthCandidates(), 150, 10);
    applyPreferredWidth(table, 2, contents.fileWidthCandidates(), 620, 10);
    JScrollPane _scrollPane =
        new JScrollPane(
            table,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    table.setFillsViewportHeight(true);
    table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);

    // Add mouse listener for Shift+Click range selection
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            handleTableMouseClick(e);
          }
        });
    c = new GridBagConstraints();
    c.insets = new Insets(5, 5, 5, 5);
    c.gridx = 0;
    c.gridy = 3;
    c.gridwidth = 2;
    c.gridheight = 1;
    c.anchor = GridBagConstraints.WEST;
    c.fill = GridBagConstraints.BOTH;
    c.weightx = 1.0;
    c.weighty = 1.0;
    panel.add(_scrollPane, c);
  }

  private void setupToggleAllSelectionCheckbox() {
    GridBagConstraints c;
    checkBoxToggleAll = new JCheckBox(I18n.tr("Select/Unselect all files"), true);
    checkBoxToggleAll.addItemListener(e -> onCheckBoxToggleAll());
    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 2;
    c.gridwidth = 1;
    c.gridheight = 1;
    c.anchor = GridBagConstraints.WEST;
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1.0;
    c.insets = new Insets(5, 5, 5, 5);
    panel.add(checkBoxToggleAll, c);
  }

  private void setupTextFilter() {
    GridBagConstraints c;
    filter = new LabeledTextField("Filter files", 30);
    filter.setMinimumSize(filter.getPreferredSize()); // fix odd behavior
    textBasedFilter = new RowFilterExtension(filter);
    filter.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyReleased(KeyEvent e) {
            if (filter.getText() == null || filter.getText().equals("")) {
              table.setRowSorter(null);
              return;
            }
            checkBoxToggleAll.setSelected(false);
            TableRowSorter<TorrentTableModel> sorter = new TableRowSorter<>(model);
            sorter.setRowFilter(textBasedFilter);
            table.setRowSorter(sorter);
          }
        });
    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 1;
    c.gridwidth = 2;
    c.gridheight = 1;
    c.anchor = GridBagConstraints.WEST;
    c.weightx = 1.0;
    c.insets = new Insets(5, 5, 5, 5);
    panel.add(filter, c);
  }

  private void setupTitle() {
    GridBagConstraints c;
    String title = contents.title();
    if (title == null) {
      title = name.replace("_", " ").replace(".torrent", "").replace("&quot;", "\"");
    }
    JLabel labelTitle = titleLabel(title);
    c = new GridBagConstraints();
    c.gridx = 0;
    c.gridy = 0;
    c.gridwidth = 2;
    c.gridheight = 1;
    c.anchor = GridBagConstraints.WEST;
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1.0;
    c.insets = new Insets(5, 5, 5, 5);
    panel.add(labelTitle, c);
  }

  private static final Font TITLE_FONT = PlatformFonts.dialog(Font.BOLD, 18);

  static JLabel titleLabel(String title) {
    JLabel label = PlainText.only(new JLabel());
    label.setText(title);
    SwingUtilities.invokeLater(() -> label.setFont(TITLE_FONT));
    label.setHorizontalAlignment(SwingConstants.LEFT);
    return label;
  }

  private void onCheckBoxToggleAll() {
    model.setAllSelected(checkBoxToggleAll.isSelected());
    buttonOK.setEnabled(checkBoxToggleAll.isSelected());
    // Reset last clicked row when using toggle all
    lastClickedRow = -1;
  }

  /**
   * Change the value of the checkbox but don't trigger any events. (We probably need something
   * generic for this, this pattern keeps appearing all over)
   */
  private void checkboxToggleAllSetSelectedNoTrigger(boolean allSelected) {
    ItemListener[] itemListeners = checkBoxToggleAll.getItemListeners();
    for (ItemListener l : itemListeners) {
      checkBoxToggleAll.removeItemListener(l);
    }
    checkBoxToggleAll.setSelected(allSelected);
    for (ItemListener l : itemListeners) {
      checkBoxToggleAll.addItemListener(l);
    }
  }

  private void buttonOK_actionPerformed(ActionEvent e) {
    TorrentFileInfo[] fileInfos = model.getFileInfos();
    filesSelection = new boolean[fileInfos.length];
    for (int i = 0; i < filesSelection.length; i++) {
      filesSelection[i] = fileInfos[i].selected;
    }
    GUIUtils.getDisposeAction().actionPerformed(e);
  }

  private void buttonCancel_actionPerformed(ActionEvent e) {
    GUIUtils.getDisposeAction().actionPerformed(e);
  }

  /** Handles mouse clicks on the table to support Shift+Click range selection */
  private void handleTableMouseClick(MouseEvent e) {
    int clickedRow = table.rowAtPoint(e.getPoint());
    int clickedColumn = table.columnAtPoint(e.getPoint());

    // Only handle clicks on the checkbox column (column 0)
    if (clickedColumn != 0 || clickedRow < 0) {
      return;
    }

    // Convert view row index to model row index (important for filtered tables)
    int modelRow =
        table.getRowSorter() != null ? table.convertRowIndexToModel(clickedRow) : clickedRow;
    // Handle Shift+Click for range selection
    if (e.isShiftDown() && lastClickedRow >= 0) {
      handleShiftClick(modelRow);
    } else {
      // Regular click - update last clicked row
      lastClickedRow = modelRow;
    }
  }

  /** Handles Shift+Click range selection between lastClickedRow and clickedRow */
  private void handleShiftClick(int modelClickedRow) {
    // Ensure clicked row is valid
    if (modelClickedRow < 0 || modelClickedRow >= model.getFileInfos().length) {
      return;
    }

    // Look for the nearest selected checkbox above the clicked row
    int selectedRowAbove = -1;
    for (int i = modelClickedRow - 1; i >= 0; i--) {
      if (model.getFileInfos()[i].selected) {
        selectedRowAbove = i;
        break;
      }
    }

    if (selectedRowAbove >= 0) {
      // Found a selected checkbox above - select all unselected checkboxes
      // between that row and the clicked row (inclusive)
      for (int i = selectedRowAbove; i <= modelClickedRow; i++) {
        if (!model.getFileInfos()[i].selected) {
          model.getFileInfos()[i].selected = true;
        }
      }
    } else {
      // No selected checkbox found above - treat current row as starting point
      // Just toggle the current row and set it as the last clicked row for future operations
      model.getFileInfos()[modelClickedRow].selected =
          !model.getFileInfos()[modelClickedRow].selected;
    }

    // Update last clicked row for future shift-click operations
    lastClickedRow = modelClickedRow;

    // Update the table display
    model.fireTableDataChanged();

    // Update the toggle-all checkbox state
    checkboxToggleAllSetSelectedNoTrigger(model.isAllSelected());

    // Update the OK button state
    buttonOK.setEnabled(!model.isNoneSelected());
  }

  boolean[] getFilesSelection() {
    return filesSelection;
  }

  static final class RowFilterExtension extends RowFilter<Object, Object> {
    private final LabeledTextField labelFilter;
    private final int columnIndex;

    RowFilterExtension(LabeledTextField labelFilter) {
      this.labelFilter = labelFilter;
      this.columnIndex = 2;
    }

    @Override
    public boolean include(RowFilter.Entry<?, ?> entry) {
      Object value = entry.getValue(columnIndex);
      String fileName = value instanceof String ? (String) value : "";
      String[] tokens = labelFilter.getText().split(" ");
      for (String t : tokens) {
        if (!fileName.toLowerCase().contains(t.toLowerCase())) {
          return false;
        }
      }
      return true;
    }
  }

  private void repaintTable() {
    if (table != null) {
      table.repaint();
    }
  }

  private static String guessHumanType(String extension) {
    try {
      //noinspection ConstantConditions
      return NamedMediaType.getFromExtension(extension).getMediaType().getDescriptionKey();
    } catch (Throwable t) {
      return I18n.tr("Unknown");
    }
  }

  private final class TorrentTableModel extends AbstractTableModel {
    private final TorrentFileInfo[] _fileInfos;

    TorrentTableModel(TorrentFileInfo[] files) {
      _fileInfos = files;
    }

    @Override
    public int getRowCount() {
      return _fileInfos.length;
    }

    @Override
    public int getColumnCount() {
      return 6;
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
      return columnIndex == 0;
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
      switch (columnIndex) {
        case 0:
          return Boolean.class;
        case 1:
          return Icon.class;
        case 2:
        case 3:
        case 4:
          return String.class;
        case 5:
          return SizeHolder.class;
        default:
          return null;
      }
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      String filePath = _fileInfos[rowIndex].path;
      String extension = FilenameUtils.getExtension(filePath);
      switch (columnIndex) {
        case 0:
          // checkbox
          return _fileInfos[rowIndex].selected;
        case 1:
          // icon
          return OSUtils.isWindows()
              ? extensionIcons.get(extension)
              : IconManager.instance().getIconForExtension(extension);
        case 2:
          // path
          return filePath;
        case 3:
          // human type
          return guessHumanType(extension);
        case 4:
          // extension
          return extension;
        case 5:
          // file size
          return new SizeHolder(_fileInfos[rowIndex].size);
        default:
          return null;
      }
    }

    @Override
    public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
      if (columnIndex == 0) {
        _fileInfos[rowIndex].selected = (Boolean) aValue;
        lastClickedRow = rowIndex; // Update last clicked row for future Shift+Click operations
        fireTableDataChanged();
      }
      checkboxToggleAllSetSelectedNoTrigger(isAllSelected());
      buttonOK.setEnabled(!isNoneSelected());
    }

    boolean isAllSelected() {
      for (TorrentFileInfo _fileInfo : _fileInfos) {
        if (!_fileInfo.selected) {
          return false;
        }
      }
      return true;
    }

    void setAllSelected(boolean selected) {
      for (TorrentFileInfo _fileInfo : _fileInfos) {
        _fileInfo.selected = selected;
      }
      fireTableDataChanged();
    }

    boolean isNoneSelected() {
      for (TorrentFileInfo _fileInfo : _fileInfos) {
        if (_fileInfo.selected) {
          return false;
        }
      }
      return true;
    }

    TorrentFileInfo[] getFileInfos() {
      return _fileInfos;
    }
  }
}
