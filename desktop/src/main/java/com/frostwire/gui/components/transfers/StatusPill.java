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
import com.frostwire.util.FontWarmUps;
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
 * A rounded, colored badge with a transfer's state, a dot and "Seeding", in the General card's
 * header. Its color says the state's {@link TransferStatusCategory}: green seeding, blue
 * downloading, gray paused, amber pending, purple waiting for I2P, red error. EDT only.
 */
final class StatusPill extends JComponent {
  private static final int PAD_X = 8;
  private static final int PAD_Y = 2;

  private TransferState state;
  private String text = "";

  StatusPill() {
    setOpaque(false);
    Font font = UIManager.getFont("Label.font");
    if (font != null) {
      setFont(FontWarmUps.boldLabelFont(font));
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

  /**
   * The text the badge draws: the state alone. The dot before it is painted as a circle, never as
   * "\u25CF": Windows UI fonts have no such character, so measuring it loaded a fallback font file
   * on the EDT (Icebase aa4a9e3d8a4d, frostwire/frostwire#1695).
   */
  String drawnText() {
    return text;
  }

  /** The dot's diameter for {@code fm}: about the height of a lowercase letter. */
  private static int dotSize(FontMetrics fm) {
    return Math.max(4, fm.getAscent() / 2);
  }

  /** The space between the dot and the text for {@code fm}. */
  private static int dotGap(FontMetrics fm) {
    return Math.max(3, fm.getAscent() / 3);
  }

  @Override
  public Dimension getPreferredSize() {
    if (isPreferredSizeSet()) {
      return super.getPreferredSize();
    }
    FontMetrics fm = getFontMetrics(getFont());
    int w = text.isEmpty() ? 0 : dotSize(fm) + dotGap(fm) + fm.stringWidth(drawnText()) + 2 * PAD_X;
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
      int dot = dotSize(fm);
      g2.fillOval(PAD_X, (h - dot) / 2, dot, dot);
      g2.drawString(drawnText(), PAD_X + dot + dotGap(fm), y);
    } finally {
      g2.dispose();
    }
  }
}
