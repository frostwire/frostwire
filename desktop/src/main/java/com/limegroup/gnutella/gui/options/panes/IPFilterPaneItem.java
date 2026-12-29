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

package com.limegroup.gnutella.gui.options.panes;

import static com.frostwire.gui.theme.ThemeMediator.fixKeyStrokes;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;
import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.JdkHttpClient;
import com.limegroup.gnutella.gui.FileChooserHandler;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.IconButton;
import com.limegroup.gnutella.gui.ShellFolderWarmUp;
import com.limegroup.gnutella.gui.options.panes.ipfilter.AddRangeManuallyDialog;
import com.limegroup.gnutella.gui.options.panes.ipfilter.BlockListFile;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPFilterFormat;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPFilterHttpListener;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileFilter;
import net.miginfocom.swing.MigLayout;
import org.limewire.util.CommonUtils;

/**
 * Options page for the IP filter: a table of blocked ranges, manual add, edit and remove, bulk
 * import of a block list from a local file or an HTTP(S) URL, and a clear button. Imported lists
 * may be plain text or compressed as gzip or zip, in P2P, DAT, CIDR or hosts format.
 *
 * <p>The ranges are kept in {@code ip_filter.db} in the user settings directory and are applied to
 * the BitTorrent engine's IP filter as blocked rules. Applying and dirty checking are no-ops,
 * because every change is saved as soon as it is made. The controls are built lazily by {@link
 * #initOptions()}.
 */
public class IPFilterPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("IP Filter");
  private static final String LABEL =
      I18n.tr(
          "You can manually enter IP addresses ranges to filter out, you can also import bulk addresses from an IP block list file or URL (.p2p, .dat, .cidr, .hosts — compressed as .gz or .zip)");
  private static final Pattern P2P_LINE_PATTERN =
      Pattern.compile("(.*)\\:(.*)\\-(.*)$", java.util.regex.Pattern.COMMENTS);
  private static final Pattern EMULE_DAT_LINE_PATTERN =
      Pattern.compile(
          "(?m)^\\s*\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\s*-\\s*\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\s*,");
  private static final Logger LOG = Logger.getLogger(IPFilterPaneItem.class);
  private final String decompressingString = I18n.tr("Decompressing");
  private final ExecutorService httpExecutor;

  /** Changes to the saved filter, in the order they were made. */
  private final ExecutorService saveExecutor;

  private IPFilterTableMediator ipFilterTable;
  private JTextField fileUrlTextField;
  private JProgressBar progressBar;
  private JButton importButton;
  private JButton clearFilterButton;
  private JButton addRangeManuallyButton;
  private IconButton fileChooserIcon;
  private int lastPercentage = -1;
  private long lastPercentageUpdateTimestamp;

  IPFilterPaneItem() {
    super(TITLE, LABEL);
    ipFilterTable = null;
    httpExecutor = ExecutorsHelper.newProcessingQueue("IPFilterPanelItem-http");
    saveExecutor = ExecutorsHelper.newProcessingQueue("IPFilterPaneItem-save");
    // Importing a filter file opens a JFileChooser, which waits on the Windows shell on the EDT
    // (frostwire/frostwire#1411).
    ShellFolderWarmUp.warmUpForDirectoryChooser();
  }

  @Override
  public void initOptions() {
    if (ipFilterTable != null) {
      return;
    }
    // Only the engine's existence matters here. Asking the session for its filter was a
    // synchronous call into libtorrent that nothing used, and froze the window while the
    // session thread was busy (frostwire/frostwire#1529).
    if (BTEngine.getInstance() == null) {
      throw new RuntimeException("Check your logic. No BTEngine instance available");
    }
    JPanel panel = new JPanel(new MigLayout("fillx, ins 0, insets, nogrid", "[][][][][][][][]"));
    try {
      ipFilterTable = IPFilterTableMediator.getInstance();
    } catch (Exception e) {
      LOG.error("Failed to initialize IPFilterTableMediator", e);
      return;
    }
    ipFilterTable.setPaneItem(this);
    saveExecutor.execute(IPFilterTableMediator::showSavedRanges);
    panel.add(ipFilterTable.getComponent(), "span, pad 0 0 0 0, grow, wrap");
    panel.add(
        new JLabel(
            I18n.tr(
                "Enter the URL or local file path of an IP block list (P2P, DAT, CIDR, or Hosts format)")),
        "pad 0 5px, span, wrap");
    fileUrlTextField = new JTextField();
    fixKeyStrokes(fileUrlTextField);
    fileUrlTextField
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(DocumentEvent e) {
                updateImportButtonState();
              }

              @Override
              public void removeUpdate(DocumentEvent e) {
                updateImportButtonState();
              }

              @Override
              public void changedUpdate(DocumentEvent e) {
                updateImportButtonState();
              }
            });
    panel.add(fileUrlTextField, "span 6, growx");
    fileChooserIcon = new IconButton("OPEN_IP_FILTER_FILE", 24, 24);
    panel.add(fileChooserIcon, "span 1");
    importButton = new JButton(I18n.tr("Import"));
    importButton.setEnabled(false);
    panel.add(importButton, "span 1, wrap");
    progressBar = new JProgressBar(0, 100);
    progressBar.setStringPainted(true);
    progressBar.setVisible(false);
    panel.add(progressBar, "growx, wrap");
    addRangeManuallyButton = new JButton(I18n.tr("Add IP Range Manually"));
    addRangeManuallyButton.addActionListener((e) -> onAddRangeManuallyAction());
    panel.add(addRangeManuallyButton);
    clearFilterButton = new JButton(I18n.tr("Clear IP Block List"));
    clearFilterButton.addActionListener((e) -> onClearFilterAction());
    panel.add(clearFilterButton, "wrap");
    JLabel linksLabel =
        new JLabel(
            "<html><p style='color: #666; margin-top: 8px;'>"
                + I18n.tr("Find free IP block lists at:")
                + "</p>"
                + "<p style='margin-left: 12px;'>"
                + "<a href='https://www.iblocklist.com/lists'>iblocklist.com</a> - "
                + I18n.tr("Community-maintained P2P, DAT, CIDR lists")
                + "</p></html>");
    linksLabel.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
    linksLabel.addMouseListener(
        new java.awt.event.MouseAdapter() {
          @Override
          public void mouseClicked(java.awt.event.MouseEvent e) {
            GUIMediator.openURL("https://www.iblocklist.com/lists");
          }
        });
    panel.add(linksLabel, "span, wrap");
    add(panel);
    fileChooserIcon.addActionListener((e) -> onFileChooserIconAction());
    importButton.addActionListener((e) -> onImportButtonAction());
  }

  private void onImportButtonAction() {
    enableImportControls(false);
    String filterDataPath = fileUrlTextField.getText().trim();
    if (null == filterDataPath || "".equals(filterDataPath)) {
      enableImportControls(true);
      return;
    }
    if (filterDataPath.toLowerCase().startsWith("http")) {
      // download file
      LOG.info("onImportButtonAction() trying URL");
      try {
        URI uri = URI.create(filterDataPath);
        HttpClient http = new JdkHttpClient();
        http.setListener(new IPFilterHttpListener(this));
        File downloaded = new File(CommonUtils.getUserSettingsDir(), "downloaded_blocklist.temp");
        httpExecutor.execute(
            () -> {
              try {
                LOG.info("Downloading the block list " + uri);
                http.save(uri.toURL().toString(), downloaded);
                importFromIPBlockFileAsync(downloaded, true);
              } catch (IOException | RuntimeException e) {
                downloaded.delete();
                LOG.error("Failed to download block list from " + uri, e);
                String errorMsg = e.getMessage();
                if (errorMsg == null || errorMsg.isEmpty()) {
                  errorMsg = e.getClass().getSimpleName();
                }
                final String finalMsg = errorMsg;
                GUIMediator.safeInvokeLater(
                    () -> {
                      errorReporter.accept(I18n.tr("Failed to download block list: {0}", finalMsg));
                      enableImportControls(true);
                      fileUrlTextField.selectAll();
                    });
              }
            });
      } catch (Throwable t) {
        LOG.error(t.getMessage(), t);
        errorReporter.accept(I18n.tr("Invalid URI or file path"));
        enableImportControls(true);
        fileUrlTextField.selectAll();
        return;
      }
      return; // the import starts when the download is done
    }
    importFromIPBlockFileAsync(new File(filterDataPath), false);
  }

  private void onClearFilterAction() {
    enableImportControls(false);
    save(SavedIPFilter::clear);
    saveExecutor.execute(() -> enableImportControls(true));
  }

  /** A change to the saved filter. */
  private interface Change {
    void save() throws IOException;
  }

  /**
   * Saves a change on a background thread, and then shows what is saved in the table. If saving
   * fails it tells the person.
   */
  private void save(Change change) {
    saveExecutor.execute(
        () -> {
          try {
            change.save();
          } catch (IOException | RuntimeException e) {
            LOG.error("Could not save the IP filter", e);
            showSaveFailed();
          }
          IPFilterTableMediator.showSavedRanges();
        });
  }

  private static void showSaveFailed() {
    GUIMediator.safeInvokeLater(() -> errorReporter.accept(TITLE + ": " + I18n.tr("Save failed")));
  }

  /**
   * Imports a block-list file on a background thread: decompresses it when it is a gzip or zip
   * file, detects its format, and adds its ranges to the saved ones, to the engine's IP filter as
   * blocked and to the table. Ranges that are saved already are not added again. Progress and the
   * re-enabling of the import controls are posted to the EDT, and errors are reported to the user.
   *
   * @param blockList the downloaded or user-chosen file, plain or gzip or zip compressed
   * @param removeInputFileWhenDone true to delete {@code blockList} once it was read, used for the
   *     temporary file of a URL download
   */
  public void importFromIPBlockFileAsync(final File blockList, boolean removeInputFileWhenDone) {
    enableImportControls(false);
    saveExecutor.execute(
        () -> {
          try {
            List<IPRange> ranges = read(blockList);
            SavedIPFilter.add(ranges);
            IPFilterTableMediator.showSavedRanges();
            GUIMediator.safeInvokeLater(
                () -> {
                  updateProgressBar(100, "");
                  fileUrlTextField.setText("");
                });
          } catch (IllegalArgumentException e) {
            LOG.error("Not a block list: " + blockList, e);
            GUIMediator.safeInvokeLater(
                () ->
                    errorReporter.accept(
                        I18n.tr(
                            "Invalid IP Filter file format. Supported: P2P, DAT, CIDR, Hosts")));
          } catch (IOException | RuntimeException e) {
            LOG.error("Could not import " + blockList, e);
            showSaveFailed();
          } finally {
            if (removeInputFileWhenDone) {
              blockList.delete();
            }
            enableImportControls(true);
          }
        });
  }

  /**
   * The ranges of a block list.
   *
   * @throws IllegalArgumentException if it is damaged or in no format that we know
   */
  private List<IPRange> read(File blockList) {
    File plain = blockList;
    try {
      plain =
          BlockListFile.decompress(
              blockList,
              CommonUtils.getUserSettingsDir(),
              percentage -> updateProgressBar(percentage, decompressingString));
      IPFilterFormat format = getIPFilterFileFormat(plain);
      if (format == null) {
        throw new IllegalArgumentException("Unknown format");
      }
      String importing = I18n.tr("Importing");
      return BlockListFile.read(
          plain, format, percentage -> updateProgressBar(percentage, importing));
    } catch (IOException e) {
      throw new IllegalArgumentException("Damaged or not there", e);
    } finally {
      if (plain != blockList) {
        plain.delete();
      }
    }
  }

  /**
   * Guesses the block-list format of a decompressed file from its first 4096 bytes, trying in order
   * P2P, CIDR, eMule DAT and hosts. P2P needs three matching lines and the other formats at least
   * three matching lines each; DAT is tried before hosts because the hosts pattern also matches the
   * leading address of a DAT line.
   *
   * @param decompressedFile the plain-text block list
   * @return the detected format, or null if none matched or the file could not be read
   */
  public static IPFilterFormat getIPFilterFileFormat(File decompressedFile) {
    byte[] sample = new byte[4096];
    try (FileInputStream fis = new FileInputStream(decompressedFile)) {
      fis.read(sample);
    } catch (IOException e) {
      return null;
    }
    String sampleStr = new String(sample, StandardCharsets.UTF_8);

    // Try P2P/DAT detection first (pattern: name:low-high)
    Matcher matcher = P2P_LINE_PATTERN.matcher(sampleStr);
    if (matcher.find() && matcher.find() && matcher.find()) {
      return IPFilterFormat.P2P;
    }

    // Try CIDR detection (pattern: ip/prefix)
    Pattern cidrPattern =
        Pattern.compile("(?m)^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}/\\d{1,2}");
    Matcher cidrMatcher = cidrPattern.matcher(sampleStr);
    int cidrMatches = 0;
    while (cidrMatcher.find() && cidrMatches < 3) {
      cidrMatches++;
    }
    if (cidrMatches >= 3) {
      return IPFilterFormat.CIDR;
    }

    // Try eMule DAT detection (pattern: low - high , level , description). Must come before HOSTS,
    // whose regex matches the leading address of these lines.
    Matcher datMatcher = EMULE_DAT_LINE_PATTERN.matcher(sampleStr);
    int datMatches = 0;
    while (datMatches < 3 && datMatcher.find()) {
      datMatches++;
    }
    if (datMatches >= 3) {
      return IPFilterFormat.DAT;
    }

    // Try HOSTS detection (pattern: 0.0.0.0 domain or 127.0.0.1 domain)
    Pattern hostsPattern =
        Pattern.compile(
            "(?m)^(0\\.0\\.0\\.0|127\\.0\\.0\\.1|\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})\\s+\\S+");
    Matcher hostsMatcher = hostsPattern.matcher(sampleStr);
    int hostsMatches = 0;
    while (hostsMatcher.find() && hostsMatches < 3) {
      hostsMatches++;
    }
    if (hostsMatches >= 3) {
      return IPFilterFormat.HOSTS;
    }

    return null;
  }

  private void onAddRangeManuallyAction() {
    new AddRangeManuallyDialog(this).setVisible(true);
  }

  private void onFileChooserIconAction() {
    final File selectedFile =
        FileChooserHandler.getInputFile(
            getContainer(),
            I18n.tr("Select the IP filter file (P2P, DAT, CIDR, or Hosts format)"),
            FileChooserHandler.getLastInputDirectory(),
            new FileFilter() {
              @Override
              public boolean accept(File f) {
                return f.isFile();
              }

              @Override
              public String getDescription() {
                return null;
              }
            });
    if (selectedFile != null) {
      fileUrlTextField.setText(selectedFile.getAbsolutePath());
    }
  }

  /**
   * Updates the import progress bar. Calls are dropped when the percentage did not change, or when
   * the last update was less than a second ago unless the progress is already 99% or more. The
   * Swing update itself is posted to the EDT, so any thread may call it.
   *
   * @param percentage the progress from 0 to 100
   * @param status the text shown before the ellipsis, such as "Importing"
   */
  public void updateProgressBar(int percentage, String status) {
    if (percentage == lastPercentage) {
      return;
    }
    long timeSinceLastUpdate = System.currentTimeMillis() - lastPercentageUpdateTimestamp;
    if (lastPercentage < 99 && timeSinceLastUpdate < 1000) {
      return;
    }
    lastPercentage = percentage;
    GUIMediator.safeInvokeLater(
        () -> {
          progressBar.setString(status + "...");
          progressBar.setValue(lastPercentage);
          progressBar.repaint();
          lastPercentageUpdateTimestamp = System.currentTimeMillis();
        });
  }

  /**
   * Enables or disables the URL field, file chooser, import, clear and add-range controls, and
   * shows the progress bar while disabled. While disabled the import button reads "Importing...".
   * The change is posted to the EDT, so any thread may call it.
   *
   * @param enable true when no import is running
   */
  public void enableImportControls(boolean enable) {
    GUIMediator.safeInvokeLater(
        () -> {
          fileUrlTextField.setEnabled(enable);
          fileChooserIcon.setEnabled(enable);
          importButton.setText(enable ? I18n.tr("Import") : I18n.tr("Importing..."));
          if (enable) {
            updateImportButtonState();
          } else {
            importButton.setEnabled(false);
          }
          clearFilterButton.setEnabled(enable);
          addRangeManuallyButton.setEnabled(enable);
          lastPercentageUpdateTimestamp = -1;
          lastPercentage = -1;
          progressBar.setVisible(!enable);
          if (enable) {
            fileUrlTextField.requestFocus();
            fileUrlTextField.selectAll();
            updateProgressBar(0, "");
          }
        });
  }

  private void updateImportButtonState() {
    if (fileUrlTextField == null || importButton == null) {
      return;
    }
    boolean hasText = !fileUrlTextField.getText().trim().isEmpty();
    importButton.setEnabled(hasText);
  }

  @Override
  public boolean applyOptions() {
    return false;
  }

  @Override
  public boolean isDirty() {
    return false;
  }

  /**
   * Saves, blocks and shows a range created in {@link
   * com.limegroup.gnutella.gui.options.panes.ipfilter.AddRangeManuallyDialog}, in the background.
   *
   * @param ipRange the new range
   */
  public void onRangeManuallyAdded(IPRange ipRange) {
    save(() -> SavedIPFilter.add(List.of(ipRange)));
  }

  /**
   * Replaces an edited range in the saved filter and the table, in the background. If the old range
   * is no longer saved the new one is added.
   *
   * @param oldRange the range as it was before the edit
   * @param newRange the range after the edit
   */
  public void onRangeEdited(IPRange oldRange, IPRange newRange) {
    save(() -> SavedIPFilter.edit(oldRange, newRange));
  }

  /**
   * Removes a range from the saved filter and the table (the table popup's Remove action), in the
   * background.
   *
   * @param range the range to remove
   */
  public void onRangeRemoved(IPRange range) {
    save(() -> SavedIPFilter.remove(range));
  }
}
