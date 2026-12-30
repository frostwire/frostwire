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

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.gui.theme.SkinMenu;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.util.Logger;
import com.frostwire.util.StringUtils;
import com.limegroup.gnutella.gui.DropTargets;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.MultiLineLabel;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

final class BTDownloadMediatorAdvancedMenuFactory {
  private static final Logger LOG = Logger.getLogger(BTDownloadMediatorAdvancedMenuFactory.class);

  /**
   * Rate limits read off the EDT. The libtorrent getters are synchronous calls into the session
   * thread and can block for seconds when it is busy, so the popup menu never calls them itself.
   */
  record SpeedLimits(com.frostwire.bittorrent.BTDownload dm, SpeedMenu down, SpeedMenu up) {
    SpeedLimits(
        com.frostwire.bittorrent.BTDownload dm,
        int download,
        int upload,
        long globalDownload,
        long globalUpload) {
      this(dm, speedMenu(download, globalDownload, true), speedMenu(upload, globalUpload, false));
    }
  }

  private static final int SPEED_PRESETS = 22;

  private record SpeedOption(int limit, String label) {}

  private record SpeedMenu(int current, String label, List<SpeedOption> options) {}

  // Only one torrent can be selected. Keep the existing direction-specific preset ranges.
  // Build every numeric label here: even after warm-up DecimalFormat can reload locale data
  // while the popup is opening (Icebase #a144e829f419).
  private static SpeedMenu speedMenu(int current, long global, boolean download) {
    long maximum = global;
    long scaled = 4L * (current / 1024) * 1024;
    if (download) {
      if (global == 0) {
        maximum = current > 0 ? scaled : 1024 * 1024;
      }
    } else if (global == 0) {
      maximum = 1024 * 1024;
    } else {
      maximum = current > 0 ? scaled : 200 * 1024;
    }
    DecimalFormat format = new DecimalFormat();
    format.setGroupingUsed(false);
    List<SpeedOption> options = new ArrayList<>(SPEED_PRESETS);
    for (int step = SPEED_PRESETS; step > 0; step--) {
      int limit = (int) (maximum / 10 * step);
      options.add(new SpeedOption(limit, formatByteCountToKiBEtcPerSec(limit, format)));
    }
    String label = current > 0 ? formatByteCountToKiBEtcPerSec(current, format) : "";
    return new SpeedMenu(current, label, List.copyOf(options));
  }

  private static volatile SpeedLimits speedLimits;

  /** Says no to the same key again within a second. Not thread safe. */
  static final class OncePerSecond {
    private Object last;
    private long at;

    boolean isDue(Object key, long nowNanos) {
      if (key.equals(last) && nowNanos - at < 1_000_000_000L) {
        return false;
      }
      last = key;
      at = nowNanos;
      return true;
    }
  }

  private static final OncePerSecond SELECTED = new OncePerSecond();

  /**
   * Reads the rate limits of the single selected torrent for the next popup. The table also calls
   * this for each row that is added while a torrent is selected, which at the start is every
   * torrent there is (frostwire/frostwire#1760). EDT only.
   */
  static void selectionChanged() {
    com.frostwire.bittorrent.BTDownload[] dms = getSingleSelectedDownloadManagers();
    if (dms != null && SELECTED.isDue(dms[0], System.nanoTime())) {
      prefetchSpeedLimits();
    }
  }

  /** Refreshes the cached rate limits of the single selected torrent in the background. */
  private static void prefetchSpeedLimits() {
    final com.frostwire.bittorrent.BTDownload[] dms = getSingleSelectedDownloadManagers();
    if (dms == null) {
      return;
    }
    final com.frostwire.bittorrent.BTDownload dm = dms[0];
    BackgroundQueuedExecutorService.schedule(
        () -> {
          try {
            BTEngine engine = BTEngine.getInstance();
            speedLimits =
                new SpeedLimits(
                    dm,
                    dm.getDownloadRateLimit(),
                    dm.getUploadRateLimit(),
                    engine.downloadRateLimit(),
                    engine.uploadRateLimit());
          } catch (Throwable t) {
            LOG.error("Unable to read torrent speed limits", t);
          }
        });
  }

  // Units and precision for formatting byte counts
  private static final String[] UNITS_RATE = {"B/s", "kB/s", "MB/s", "GB/s", "TB/s"};
  private static final int[] UNITS_PRECISION = {0, 1, 2, 2, 3};
  private static final int UNITS_STOP_AT = 4; // TB

  // Format byte count to human-readable string (e.g., "123.45 kB/s")
  private static String formatByteCountToKiBEtcPerSec(long n, DecimalFormat df) {
    double value = n;
    int unitIndex = 0;
    while (value >= 1000 && unitIndex < UNITS_STOP_AT) {
      value /= 1000;
      unitIndex++;
    }
    int precision = UNITS_PRECISION[unitIndex];
    df.setMinimumFractionDigits(precision);
    df.setMaximumFractionDigits(precision);
    return df.format(value) + " " + UNITS_RATE[unitIndex];
  }

  static SkinMenu createAdvancedSubMenu() {
    final com.frostwire.bittorrent.BTDownload[] dms = getSingleSelectedDownloadManagers();
    if (dms == null) {
      return null;
    }
    final SkinMenu menuAdvanced = new SkinMenu(I18n.tr("Advanced"));
    SpeedLimits limits = speedLimits;
    if (limits != null && limits.dm() == dms[0]) {
      addSpeedMenus(menuAdvanced, limits, speedAdapter(limits.dm()));
    }
    // Keep the cache fresh for the next popup (limits may have changed since the selection).
    prefetchSpeedLimits();
    SkinMenu menuTracker = createTrackerMenu();
    if (menuTracker != null) {
      menuAdvanced.add(menuTracker);
    }

    // Add Check Local Data action to Advanced menu
    menuAdvanced.add(new SkinMenuItem(new CheckLocalDataAction(dms[0])));

    return menuAdvanced;
  }

  private static SpeedAdapter speedAdapter(com.frostwire.bittorrent.BTDownload dm) {
    return new SpeedAdapter() {
      public void setDownSpeed(final int speed) {
        changeSpeed(
            () -> dm.setDownloadRateLimit(speed),
            BTDownloadMediatorAdvancedMenuFactory::prefetchSpeedLimits);
      }

      public void setUpSpeed(final int speed) {
        changeSpeed(
            () -> dm.setUploadRateLimit(speed),
            BTDownloadMediatorAdvancedMenuFactory::prefetchSpeedLimits);
      }
    };
  }

  /** Prefetch reads the selection on the EDT and queues its native read behind the write. */
  static void changeSpeed(Runnable write, Runnable prefetch) {
    BackgroundQueuedExecutorService.schedule(write);
    prefetch.run();
  }

  static void addSpeedMenus(SkinMenu menuAdvanced, SpeedLimits limits, SpeedAdapter adapter) {
    addSpeedMenu(menuAdvanced, limits.down(), true, adapter);
    addSpeedMenu(menuAdvanced, limits.up(), false, adapter);
  }

  private static SkinMenu createTrackerMenu() {
    com.frostwire.bittorrent.BTDownload[] dms = getSingleSelectedDownloadManagers();
    if (dms == null) {
      return null;
    }
    SkinMenu menu = new SkinMenu(I18n.tr("Trackers"));
    menu.add(new SkinMenuItem(new AddTrackerAction(dms[0])));
    menu.add(new SkinMenuItem(new EditTrackersAction(dms[0])));
    menu.add(new SkinMenuItem(new UpdateTrackerAction(dms[0])));
    menu.add(new SkinMenuItem(new ScrapeTrackerAction(dms[0])));
    return menu;
  }

  private static com.frostwire.bittorrent.BTDownload[] getSingleSelectedDownloadManagers() {
    BTDownload[] downloaders = BTDownloadMediator.instance().getSelectedDownloaders();
    if (downloaders.length != 1) {
      return null;
    }
    ArrayList<com.frostwire.bittorrent.BTDownload> list = new ArrayList<>(downloaders.length);
    for (BTDownload downloader : downloaders) {
      if (downloader instanceof BittorrentDownload) {
        com.frostwire.bittorrent.BTDownload dm = ((BittorrentDownload) downloader).getDl();
        if (dm != null) {
          list.add(dm);
        }
      }
    }
    if (list.isEmpty()) {
      return null;
    }
    return list.toArray(new com.frostwire.bittorrent.BTDownload[0]);
  }

  private static void addSpeedMenu(
      SkinMenu parent, SpeedMenu speeds, boolean download, SpeedAdapter adapter) {
    SkinMenu menu = new SkinMenu(download ? I18n.tr("Set Down Speed") : I18n.tr("Set Up Speed"));
    parent.add(menu);
    SkinMenuItem current = new SkinMenuItem();
    current.setEnabled(false);
    current.setText(
        switch (speeds.current()) {
          case -1 -> I18n.tr("Disabled");
          case 0 -> I18n.tr("Unlimited");
          default -> speeds.label();
        });
    menu.add(current);
    menu.addSeparator();
    String key = download ? "maxdl" : "maxul";
    ActionListener listener = new SpeedItemListener(adapter, download);
    SkinMenuItem unlimited = new SkinMenuItem(I18n.tr("No limit"));
    unlimited.putClientProperty(key, 0);
    unlimited.addActionListener(listener);
    menu.add(unlimited);
    for (SpeedOption option : speeds.options()) {
      SkinMenuItem item = new SkinMenuItem(option.label());
      item.putClientProperty(key, option.limit());
      item.addActionListener(listener);
      menu.add(item);
    }
  }

  interface SpeedAdapter {
    void setUpSpeed(int val);

    void setDownSpeed(int val);
  }

  /**
   * A speed item's click: applies the limit stored in the item's client property ({@code maxdl} or
   * {@code maxul}, none meaning no limit).
   *
   * <p>A named class, not a lambda: the first lambda a JVM links spins up a hidden class, which on
   * a slow computer froze the window for seconds the first time the Advanced menu was built on the
   * EDT (Icebase #bd07755e8c59 and #60b2f574c3ee, both in the lambda metafactory).
   */
  static final class SpeedItemListener implements ActionListener {
    private final SpeedAdapter adapter;
    private final boolean download;

    SpeedItemListener(SpeedAdapter adapter, boolean download) {
      this.adapter = adapter;
      this.download = download;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      if (!(e.getSource() instanceof JMenuItem item)) {
        return;
      }
      Object limit = item.getClientProperty(download ? "maxdl" : "maxul");
      int speed = limit instanceof Integer value ? value : 0;
      if (download) {
        adapter.setDownSpeed(speed);
      } else {
        adapter.setUpSpeed(speed);
      }
    }
  }

  static class AddTrackerAction extends AbstractAction {
    private final com.frostwire.bittorrent.BTDownload dm;

    AddTrackerAction(com.frostwire.bittorrent.BTDownload dm) {
      this.dm = dm;
      putValue(Action.NAME, I18n.tr("Add Tracker"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      new AddTrackerDialog(GUIMediator.getAppFrame(), dm).setVisible(true);
    }
  }

  private static final class AddTrackerDialog extends JDialog {
    private final com.frostwire.bittorrent.BTDownload dm;

    AddTrackerDialog(JFrame frame, com.frostwire.bittorrent.BTDownload dm) {
      super(frame);
      this.dm = dm;
      setupUI();
      // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
      DropTargets.removeAll(this);
      pack();
      setLocationRelativeTo(frame);
    }

    void setupUI() {
      setTitle(I18n.tr("Add tracker"));
      setMinimumSize(new Dimension(420, 140));
      setResizable(false);
      setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
      setModalityType(ModalityType.MODELESS);
      GUIUtils.addHideAction((JComponent) getContentPane());
      JPanel panel = new JPanel();
      panel.setLayout(new MigLayout("", "[grow]", "[][][]"));
      JLabel labelTitle = new JLabel(I18n.tr("Tracker announce URL (http, https or udp)"));
      panel.add(labelTitle, "cell 0 0");
      final JTextField textTracker = new JTextField();
      ThemeMediator.fixKeyStrokes(textTracker);
      panel.add(textTracker, "cell 0 1, growx");
      final JLabel errorLabel = new JLabel(" ");
      errorLabel.setForeground(Color.RED);
      panel.add(errorLabel, "cell 0 2");
      JButton buttonAdd = new JButton(I18n.tr("Add"));
      buttonAdd.addActionListener(e -> addTracker(textTracker.getText(), errorLabel, buttonAdd));
      panel.add(buttonAdd, "cell 0 3, split 2, right");
      JButton buttonCancel = new JButton(I18n.tr("Cancel"));
      buttonCancel.addActionListener(e -> AddTrackerDialog.this.dispose());
      panel.add(buttonCancel);
      setContentPane(panel);
      getRootPane().setDefaultButton(buttonAdd);
    }

    private void addTracker(String text, JLabel errorLabel, JButton buttonAdd) {
      String url = text == null ? "" : text.trim();
      if (!TrackerUrlValidator.isValidTrackerUrl(url)) {
        errorLabel.setText(
            I18n.tr("Invalid tracker URL. Use http(s)://host/announce or udp://host:port."));
        return;
      }
      buttonAdd.setEnabled(false);
      BTDownloadMediatorAdvancedMenuFactory.addTracker(
          url,
          dm::trackers,
          dm::trackers,
          this::dispose,
          () -> {
            errorLabel.setText(I18n.tr("That tracker is already on the list."));
            buttonAdd.setEnabled(true);
          },
          BackgroundQueuedExecutorService::schedule);
    }
  }

  /**
   * Adds {@code url} to a torrent's trackers. Reading and writing them waits for libtorrent's
   * session thread, which can take seconds, so both run on {@code background}; {@code added} or
   * {@code duplicate} then runs on the EDT.
   */
  static void addTracker(
      String url,
      Supplier<Set<String>> read,
      Consumer<Set<String>> write,
      Runnable added,
      Runnable duplicate,
      Executor background) {
    background.execute(
        () -> {
          Set<String> urls = new HashSet<>(read.get());
          boolean isNew = urls.add(url);
          if (isNew) {
            write.accept(urls);
          }
          SwingUtilities.invokeLater(isNew ? added : duplicate);
        });
  }

  /**
   * Fills {@code text} with a torrent's trackers, read on {@code background}. Until they arrive
   * nothing can be typed or accepted: accepting an empty list would replace the real one.
   */
  static void loadTrackers(
      Supplier<Set<String>> read, JTextArea text, JButton accept, Executor background) {
    text.setEnabled(false);
    accept.setEnabled(false);
    background.execute(
        () -> {
          StringBuilder lines = new StringBuilder();
          for (String tracker : read.get()) {
            if (!StringUtils.isNullOrEmpty(tracker, true)) {
              lines.append(tracker.trim()).append(System.lineSeparator());
            }
          }
          SwingUtilities.invokeLater(
              () -> {
                text.setText(lines.toString());
                text.setEnabled(true);
                accept.setEnabled(true);
              });
        });
  }

  static class EditTrackersAction extends AbstractAction {
    private final com.frostwire.bittorrent.BTDownload dm;

    EditTrackersAction(com.frostwire.bittorrent.BTDownload dm) {
      this.dm = dm;
      putValue(Action.NAME, I18n.tr("Edit Trackers"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      new EditTrackerDialog(GUIMediator.getAppFrame(), dm).setVisible(true);
    }
  }

  static class UpdateTrackerAction extends AbstractAction {
    private final com.frostwire.bittorrent.BTDownload dm;

    UpdateTrackerAction(com.frostwire.bittorrent.BTDownload dm) {
      this.dm = dm;
      putValue(Action.NAME, I18n.tr("Update Tracker"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      BackgroundQueuedExecutorService.schedule(dm::requestTrackerAnnounce);
    }
  }

  static class ScrapeTrackerAction extends AbstractAction {
    private final com.frostwire.bittorrent.BTDownload dm;

    ScrapeTrackerAction(com.frostwire.bittorrent.BTDownload dm) {
      this.dm = dm;
      putValue(Action.NAME, I18n.tr("Scrape Tracker"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      DesktopParallelExecutor.execute(dm::requestTrackerScrape);
    }
  }

  static class CheckLocalDataAction extends AbstractAction {
    private final com.frostwire.bittorrent.BTDownload dm;

    CheckLocalDataAction(com.frostwire.bittorrent.BTDownload dm) {
      this.dm = dm;
      putValue(Action.NAME, I18n.tr("Check Local Data"));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      DesktopParallelExecutor.execute(dm::forceRecheck);
    }
  }

  private static final class EditTrackerDialog extends JDialog {
    private final com.frostwire.bittorrent.BTDownload dm;

    EditTrackerDialog(JFrame frame, com.frostwire.bittorrent.BTDownload dm) {
      super(frame);
      this.dm = dm;
      setupUI();
      // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
      DropTargets.removeAll(this);
      pack();
      setLocationRelativeTo(frame);
    }

    void setupUI() {
      setTitle(I18n.tr("Edit trackers"));
      Dimension dim = new Dimension(512, 400);
      setSize(dim);
      setMinimumSize(dim);
      setPreferredSize(dim);
      setResizable(false);
      setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
      setModalityType(ModalityType.MODELESS);
      GUIUtils.addHideAction((JComponent) getContentPane());
      JPanel panel = new JPanel();
      panel.setLayout(
          new MigLayout(
              "",
              "[grow]", // columns
              "[top][center, grow][bottom]")); // rows
      JLabel labelTitle = new JLabel(I18n.tr("Edit trackers, one by line"));
      panel.add(labelTitle, "cell 0 0");
      final JTextArea textTrackers = new JTextArea();
      ThemeMediator.fixKeyStrokes(textTrackers);
      JScrollPane scrollPane = new JScrollPane(textTrackers);
      scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
      panel.add(scrollPane, "cell 0 1, growx, growy");
      JButton buttonAccept = new JButton(I18n.tr("Accept"));
      buttonAccept.addActionListener(e -> changeTrackers(textTrackers.getText()));
      loadTrackers(
          dm::trackers, textTrackers, buttonAccept, BackgroundQueuedExecutorService::schedule);
      panel.add(buttonAccept, "cell 0 2, split 2, right");
      JButton buttonCancel = new JButton(I18n.tr("Cancel"));
      buttonCancel.addActionListener(e -> EditTrackerDialog.this.dispose());
      panel.add(buttonCancel);
      setContentPane(panel);
    }

    private void changeTrackers(String text) {
      List<String> urls = cleanedTrackerUrls(text);
      String invalid = firstInvalidTrackerUrl(urls);
      if (invalid != null) {
        JOptionPane.showMessageDialog(
            this,
            new MultiLineLabel(I18n.tr("Invalid tracker URL:") + "\n" + invalid, 400),
            I18n.tr("Invalid Tracker URL"),
            JOptionPane.ERROR_MESSAGE);
      } else if (urls.isEmpty()) {
        JOptionPane.showMessageDialog(
            this,
            I18n.tr("Enter at least one tracker URL."),
            I18n.tr("Invalid Tracker URL"),
            JOptionPane.ERROR_MESSAGE);
      } else {
        setTrackersUrls(urls);
        dispose();
      }
    }

    private static List<String> cleanedTrackerUrls(String text) {
      List<String> urls = new ArrayList<>();
      if (text == null) {
        return urls;
      }
      for (String line : text.split(System.lineSeparator())) {
        String url = line.trim();
        if (!url.isEmpty() && !urls.contains(url)) {
          urls.add(url);
        }
      }
      return urls;
    }

    private static String firstInvalidTrackerUrl(List<String> urls) {
      for (String url : urls) {
        if (!TrackerUrlValidator.isValidTrackerUrl(url)) {
          return url;
        }
      }
      return null;
    }

    private void setTrackersUrls(List<String> urls) {
      Set<String> updated = new HashSet<>(urls);
      BackgroundQueuedExecutorService.schedule(() -> dm.trackers(updated));
    }
  }
}
