/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.transfers.speed.TransferSpeedHistory;
import com.limegroup.gnutella.gui.I18n;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/**
 * {@link SpeedGraph} with its zoom buttons above it: 1h, 6h, 24h and 7d spans and "Now", which goes
 * back to the live edge. The button of the current span is selected; zooming with the wheel to
 * another span unselects them all, and "Now" is enabled only while the view is parked in the past.
 * EDT only.
 */
final class SpeedGraphPanel extends JPanel {
  private static final long HOUR = 60 * 60_000L;

  /** The preset spans, in button order. */
  static final long[] SPANS = {HOUR, 6 * HOUR, 24 * HOUR, 7 * 24 * HOUR};

  private final SpeedGraph graph = new SpeedGraph();
  private final JToggleButton[] spanButtons = new JToggleButton[SPANS.length];
  private final JButton nowButton;

  SpeedGraphPanel() {
    super(new BorderLayout(0, 2));
    setOpaque(false);
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0));
    buttons.setOpaque(false);
    String[] labels = {I18n.tr("1h"), I18n.tr("6h"), I18n.tr("24h"), I18n.tr("7d")};
    for (int i = 0; i < SPANS.length; i++) {
      long span = SPANS[i];
      JToggleButton b = new JToggleButton(labels[i]);
      compact(b);
      b.addActionListener(e -> graph.showSpan(span));
      spanButtons[i] = b;
      buttons.add(b);
    }
    nowButton = new JButton(I18n.tr("Now"));
    compact(nowButton);
    nowButton.addActionListener(e -> graph.goLive());
    buttons.add(nowButton);
    graph.setViewListener(this::syncButtons);
    add(buttons, BorderLayout.NORTH);
    add(graph, BorderLayout.CENTER);
    syncButtons();
  }

  private static void compact(AbstractButton b) {
    b.setMargin(new Insets(1, 6, 1, 6));
    b.setFocusable(false);
    Font f = b.getFont();
    if (f != null) {
      b.setFont(f.deriveFont(Math.max(9f, f.getSize2D() - 1f)));
    }
  }

  /** Selects the button of the current span and enables "Now" only when parked. */
  void syncButtons() {
    long span = graph.viewport().spanMillis();
    for (int i = 0; i < SPANS.length; i++) {
      spanButtons[i].setSelected(SPANS[i] == span);
    }
    nowButton.setEnabled(!graph.viewport().isLive());
  }

  SpeedGraph graph() {
    return graph;
  }

  JToggleButton spanButton(int i) {
    return spanButtons[i];
  }

  JButton nowButton() {
    return nowButton;
  }

  /** Where the graph reads the history of the transfer shown. */
  void setSource(Supplier<TransferSpeedHistory> source) {
    graph.setSource(source);
  }

  /** The torrent's speed limits in bytes per second, 0 or less for none. */
  void setLimits(long downLimit, long upLimit) {
    graph.setLimits(downLimit, upLimit);
  }
}
