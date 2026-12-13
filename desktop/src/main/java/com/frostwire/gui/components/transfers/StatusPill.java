/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.gui.bittorrent.BTDownloadDataLine;
import com.frostwire.transfers.TransferState;
import com.frostwire.transfers.speed.TransferStatusCategory;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JComponent;
import javax.swing.UIManager;

/**
 * A rounded, colored badge with a transfer's state, "● Seeding", in the General card's header. Its
 * color says the state's {@link TransferStatusCategory}: green seeding, blue downloading, gray
 * paused, amber pending, purple waiting for I2P, red error. EDT only.
 */
final class StatusPill extends JComponent {
  private static final int PAD_X = 8;
  private static final int PAD_Y = 2;
  private static final String DOT = "●";

  private TransferState state;
  private String text = "";

  StatusPill() {
    setOpaque(false);
    Font font = UIManager.getFont("Label.font");
    if (font != null) {
      setFont(font.deriveFont(Font.BOLD));
    }
  }

  /** Shows a state; null clears the badge. Only a change of state repaints or re-lays out. */
  void setState(TransferState newState) {
    if (newState == state) {
      return;
    }
    String newText = newState == null ? "" : text(newState);
    boolean resize = !newText.equals(text);
    state = newState;
    text = newText;
    setToolTipText(newText.isEmpty() ? null : newText);
    if (resize) {
      revalidate();
    }
    repaint();
  }

  TransferState state() {
    return state;
  }

  String text() {
    return text;
  }

  /** The badge text of a state, as the transfers list words it. */
  static String text(TransferState state) {
    String s = BTDownloadDataLine.TRANSFER_STATE_STRING_MAP.get(state);
    if (s == null || s.isEmpty()) {
      s = state.name().toLowerCase().replace('_', ' ');
    }
    return s;
  }

  /** Background color of a category's badge. */
  static Color background(TransferStatusCategory category) {
    switch (category) {
      case SEEDING:
        return new Color(0x2E7D32);
      case DOWNLOADING:
        return new Color(0x1565C0);
      case PAUSED:
        return new Color(0x757575);
      case PENDING:
        return new Color(0xF9A825);
      case WAITING_FOR_I2P:
        return new Color(0x7B1FA2);
      case ERROR:
      default:
        return new Color(0xC62828);
    }
  }

  /** Text color on a category's badge: dark on amber, white elsewhere, for contrast. */
  static Color foreground(TransferStatusCategory category) {
    return category == TransferStatusCategory.PENDING ? new Color(0x212121) : Color.WHITE;
  }

  private String label() {
    return text.isEmpty() ? "" : DOT + " " + text;
  }

  @Override
  public Dimension getPreferredSize() {
    if (isPreferredSizeSet()) {
      return super.getPreferredSize();
    }
    FontMetrics fm = getFontMetrics(getFont());
    String label = label();
    int w = label.isEmpty() ? 0 : fm.stringWidth(label) + 2 * PAD_X;
    return new Dimension(w, fm.getHeight() + 2 * PAD_Y);
  }

  @Override
  public Dimension getMinimumSize() {
    return getPreferredSize();
  }

  @Override
  protected void paintComponent(Graphics g) {
    if (state == null || text.isEmpty()) {
      return;
    }
    TransferStatusCategory category = TransferStatusCategory.of(state);
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int h = getHeight();
      int w = getWidth();
      g2.setColor(background(category));
      g2.fillRoundRect(0, 0, w - 1, h - 1, h, h);
      g2.setColor(foreground(category));
      g2.setFont(getFont());
      FontMetrics fm = g2.getFontMetrics();
      int y = (h - fm.getHeight()) / 2 + fm.getAscent();
      g2.drawString(label(), PAD_X, y);
    } finally {
      g2.dispose();
    }
  }
}
