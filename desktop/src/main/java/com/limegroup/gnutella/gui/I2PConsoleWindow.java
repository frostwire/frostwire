/*
 *     Created by Angel Leon (@gubatron)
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

import com.frostwire.i2p.BuiltinI2pRouter;
import com.frostwire.i2p.I2pDiagnostics;
import com.frostwire.i2p.I2pEventLog;
import com.frostwire.util.TrafficMeter;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.BorderLayout;
import java.awt.Dialog.ModalExclusionType;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;

/**
 * Live view of {@link I2pEventLog}: what FrostWire's built-in router, the external router the user
 * runs and the torrent engine are doing about I2P, so a user can tell whether it works or breaks.
 * The text is plain and selectable, and two buttons put it on the clipboard (the log, or a full
 * report with versions and settings) ready to paste to someone, or to an AI assistant, for help.
 *
 * <p>Lines arrive from any thread, are queued and added on the EDT in one coalesced flush; the
 * router state in the header is read on a background worker, never on the EDT. Construct and use on
 * the EDT only.
 */
public final class I2PConsoleWindow {
  private static final int MAX_CHARS = 400_000;
  private static final int REPORT_LINES = 300;

  private static I2PConsoleWindow instance;

  private final JFrame frame = new JFrame(I18n.tr("I2P Console"));
  private final JLabel header = new JLabel(" ");
  private final JTextArea text = new JTextArea();
  private final ConcurrentLinkedQueue<I2pEventLog.Entry> pending = new ConcurrentLinkedQueue<>();
  private final Consumer<I2pEventLog.Entry> listener = this::enqueue;
  private final Timer headerTimer;
  private final TrafficBar trafficBar =
      new TrafficBar(
          I18n.tr("I2P router traffic, averaged over the last few seconds"),
          I18n.tr(
              "I2P router traffic since the built-in router started, tunnels for others included"));
  private final TrafficMeter trafficMeter = new TrafficMeter();
  private ScheduledExecutorService trafficPoller;
  private boolean flushScheduled;
  private boolean watching;

  private I2PConsoleWindow() {
    text.setEditable(false);
    text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    text.setLineWrap(true);
    text.setWrapStyleWord(false);

    JButton copyLog = new JButton(I18n.tr("Copy log"));
    copyLog.addActionListener(e -> copyLog());
    JButton copyReport = new JButton(I18n.tr("Copy report for support"));
    copyReport.addActionListener(e -> copyReport());
    JButton testNow = new JButton(I18n.tr("Test now"));
    testNow.addActionListener(e -> testNow());
    JButton clear = new JButton(I18n.tr("Clear"));
    clear.addActionListener(
        e -> {
          I2pEventLog.instance().clear();
          text.setText("");
        });

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
    buttons.add(copyLog);
    buttons.add(copyReport);
    buttons.add(testNow);
    buttons.add(clear);

    JPanel top = new JPanel(new BorderLayout());
    header.setBorder(BorderFactory.createEmptyBorder(6, 8, 0, 8));
    top.add(header, BorderLayout.NORTH);
    top.add(buttons, BorderLayout.SOUTH);

    frame.getContentPane().setLayout(new BorderLayout());
    frame.getContentPane().add(top, BorderLayout.NORTH);
    frame.getContentPane().add(new JScrollPane(text), BorderLayout.CENTER);
    frame.getContentPane().add(trafficBar, BorderLayout.SOUTH);
    frame.setPreferredSize(new Dimension(900, 520));
    // Options is modal on Windows and Linux, but the diagnostics console remains interactive.
    frame.setModalExclusionType(ModalExclusionType.APPLICATION_EXCLUDE);
    frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    frame.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            stopWatching();
          }
        });
    headerTimer = new Timer(2000, e -> refreshHeader());
    // A window nobody drops files on: no drop target, nothing native to register for it
    DropTargets.removeAll(frame);
    frame.pack();
    frame.setLocationRelativeTo(GUIMediator.getAppFrame());
  }

  /** Opens the console, or brings it to the front. EDT. */
  public static void showConsole() {
    if (instance == null) {
      instance = new I2PConsoleWindow();
    }
    instance.open();
  }

  private void open() {
    if (!watching) {
      watching = true;
      text.setText("");
      List<I2pEventLog.Entry> seed = I2pEventLog.instance().snapshot();
      for (I2pEventLog.Entry e : seed) {
        append(e);
      }
      I2pEventLog.instance().addListener(listener);
      headerTimer.start();
      refreshHeader();
      startTrafficPoller();
      // Probing and following the router's own log only while someone looks
      BackgroundQueuedExecutorService.schedule(() -> I2pDiagnostics.instance().watch());
    }
    frame.setVisible(true);
    frame.toFront();
  }

  private void stopWatching() {
    if (!watching) {
      return;
    }
    watching = false;
    headerTimer.stop();
    if (trafficPoller != null) {
      trafficPoller.shutdownNow();
      trafficPoller = null;
    }
    I2pEventLog.instance().removeListener(listener);
    BackgroundQueuedExecutorService.schedule(() -> I2pDiagnostics.instance().unwatch());
    instance = null;
  }

  /**
   * Reads the built-in router's byte counters once a second while the console is open, off the EDT
   * (the router is created on first use). Only this thread touches the meter. An external router
   * has no counters FrostWire can read, so only the built-in router is graphed.
   */
  private void startTrafficPoller() {
    trafficPoller =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "i2p-console-traffic");
              t.setDaemon(true);
              return t;
            });
    trafficPoller.scheduleWithFixedDelay(this::pollTraffic, 0, 1, TimeUnit.SECONDS);
  }

  private void pollTraffic() {
    long[] bytes = BuiltinI2pRouter.instance().trafficBytes();
    if (bytes == null) {
      SwingUtilities.invokeLater(
          () -> trafficBar.showMessage(I18n.tr("The built-in I2P router is not running")));
      return;
    }
    trafficMeter.sample(bytes[0], bytes[1], System.nanoTime());
    double in = trafficMeter.bytesInPerSecond();
    double out = trafficMeter.bytesOutPerSecond();
    long totalIn = trafficMeter.totalBytesIn();
    long totalOut = trafficMeter.totalBytesOut();
    double[] receivedHistory = trafficMeter.receiveHistory();
    double[] sentHistory = trafficMeter.sendHistory();
    SwingUtilities.invokeLater(
        () -> trafficBar.update(in, out, totalIn, totalOut, receivedHistory, sentHistory));
  }

  private void enqueue(I2pEventLog.Entry entry) {
    pending.add(entry);
    synchronized (this) {
      if (flushScheduled) {
        return;
      }
      flushScheduled = true;
    }
    SwingUtilities.invokeLater(this::flush);
  }

  private void flush() {
    synchronized (this) {
      flushScheduled = false;
    }
    I2pEventLog.Entry e;
    while ((e = pending.poll()) != null) {
      append(e);
    }
  }

  private void append(I2pEventLog.Entry e) {
    prepend(text, e, MAX_CHARS);
  }

  /**
   * Puts a line at the top of the console, so the newest news is what you see without scrolling,
   * and drops the oldest lines (at the bottom) beyond {@code maxChars}.
   */
  static void prepend(JTextArea area, I2pEventLog.Entry e, int maxChars) {
    area.insert(e.format() + "\n", 0);
    int over = area.getDocument().getLength() - maxChars;
    if (over > 0) {
      try {
        area.getDocument().remove(maxChars, over);
      } catch (javax.swing.text.BadLocationException ignored) {
        // the text changed under us; the next line trims again
      }
    }
    area.setCaretPosition(0);
  }

  private void refreshHeader() {
    BackgroundQueuedExecutorService.schedule(
        () -> {
          Map<String, Object> s = I2pDiagnostics.instance().snapshot();
          String line =
              "router in use: "
                  + s.get("mode")
                  + "   built-in: "
                  + s.get("builtInState")
                  + "   SAM bridge: "
                  + s.get("samTarget")
                  + "   last check: "
                  + s.get("lastProbeOutcome")
                  + (s.get("lastProbeAgoSeconds") == null
                      ? ""
                      : " (" + s.get("lastProbeAgoSeconds") + " s ago)");
          SwingUtilities.invokeLater(() -> header.setText(line));
        });
  }

  private void testNow() {
    BackgroundQueuedExecutorService.schedule(
        () -> {
          if (I2pDiagnostics.instance().probeNow() == null) {
            I2pEventLog.instance()
                .info(I2pEventLog.Source.ENGINE, "I2P is off: there is no router to test.");
          }
        });
  }

  private void copyLog() {
    StringBuilder sb = new StringBuilder();
    for (I2pEventLog.Entry e : I2pEventLog.instance().snapshot()) {
      sb.append(e.format()).append('\n');
    }
    GUIMediator.setClipboardContent(sb.toString());
  }

  private void copyReport() {
    BackgroundQueuedExecutorService.schedule(
        () ->
            GUIMediator.setClipboardContent(I2pDiagnostics.instance().supportReport(REPORT_LINES)));
  }
}
