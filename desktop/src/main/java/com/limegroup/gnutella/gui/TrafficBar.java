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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;

/**
 * The traffic strip at the bottom of a console window: the current received and sent rates on the
 * left after arrows in the graph's colors, the last five minutes graphed across the free width in
 * the middle, the totals on the right. Shared by the IceBridge and I2P consoles; each feeds it from
 * its own {@code TrafficMeter}.
 *
 * <p>EDT only.
 */
public final class TrafficBar extends JPanel {
  private final JLabel receivedArrow = arrow("\u2193", TrafficGraph.RECEIVED);
  private final JLabel receivedRate = new JLabel(" ");
  private final JLabel sentArrow = arrow("\u2191", TrafficGraph.SENT);
  private final JLabel sentRate = new JLabel(" ");
  private final JLabel totals = new JLabel(" ");
  private final TrafficGraph graph = new TrafficGraph();

  /**
   * Builds the strip.
   *
   * @param ratesTip tooltip of the rates
   * @param totalsTip tooltip of the totals
   */
  public TrafficBar(String ratesTip, String totalsTip) {
    super(new BorderLayout());
    setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
            BorderFactory.createEmptyBorder(3, 8, 3, 8)));
    JPanel rates = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    rates.setOpaque(false);
    rates.add(receivedArrow);
    rates.add(receivedRate);
    rates.add(Box.createHorizontalStrut(16));
    rates.add(sentArrow);
    rates.add(sentRate);
    for (JComponent c :
        new JComponent[] {rates, receivedArrow, receivedRate, sentArrow, sentRate}) {
      c.setToolTipText(ratesTip);
    }
    totals.setToolTipText(totalsTip);
    graph.setToolTipText(I18n.tr("Last 5 minutes: blue is received, red is sent"));
    graph.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
    add(rates, BorderLayout.WEST);
    add(graph, BorderLayout.CENTER);
    add(totals, BorderLayout.EAST);
  }

  private static JLabel arrow(String text, Color color) {
    JLabel arrow = new JLabel(text + " ");
    arrow.setForeground(color);
    return arrow;
  }

  /** Shows a message instead of rates (for example that the router is not running). */
  public void showMessage(String message) {
    receivedArrow.setVisible(false);
    sentArrow.setVisible(false);
    receivedRate.setText(message);
    sentRate.setText("");
    totals.setText(" ");
  }

  /**
   * Shows the rates, the graph and the totals.
   *
   * @param in received bytes per second
   * @param out sent bytes per second
   * @param totalIn bytes received since the counters started
   * @param totalOut bytes sent since the counters started
   * @param receivedHistory received rates for the graph, oldest first
   * @param sentHistory sent rates for the graph, oldest first
   */
  public void update(
      double in,
      double out,
      long totalIn,
      long totalOut,
      double[] receivedHistory,
      double[] sentHistory) {
    graph.setHistory(receivedHistory, sentHistory);
    receivedArrow.setVisible(true);
    sentArrow.setVisible(true);
    receivedRate.setText(speed(in));
    sentRate.setText(speed(out));
    totals.setText(
        I18n.tr("Received")
            + ": "
            + GUIUtils.getBytesInHuman(totalIn)
            + "    "
            + I18n.tr("Sent")
            + ": "
            + GUIUtils.getBytesInHuman(totalOut)
            + "    "
            + I18n.tr("Total")
            + ": "
            + GUIUtils.getBytesInHuman(totalIn + totalOut));
  }

  /** A rate in KB/s, MB/s or GB/s, whichever reads best, like sizes elsewhere in the app. */
  static String speed(double bytesPerSecond) {
    return GUIUtils.getBytesInHuman(bytesPerSecond) + "/s";
  }

  /** The text shown beside the first arrow: the received rate or the message. */
  String receivedText() {
    return receivedRate.getText();
  }

  /** The text of the totals. */
  String totalsText() {
    return totals.getText();
  }
}
