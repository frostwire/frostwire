/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.searchfield;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import org.limewire.util.LCS;

/**
 * Renders auto-complete entries with the part matching the typed query in bold, without HTML.
 *
 * <p>Suggestions used to be {@code <html>...<b>...</b></html>} strings, so the default renderer
 * built an HTML document view for every entry on every size pass and repaint; on slow machines that
 * stalled the EDT for seconds. This renderer wraps the look-and-feel's renderer, copies its colors,
 * font and border, and paints the plain text with matched runs in bold.
 *
 * <p>Drawing an attributed string builds a new {@link TextLayout}, which shapes the whole entry, so
 * the layouts of the visible entries are kept and reused until the text, the bold runs, the font or
 * the font render context change.
 */
final class MatchHighlightingCellRenderer extends JComponent implements ListCellRenderer<String> {
  private static final Object DESKTOP_TEXT_HINTS =
      Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");

  private final ListCellRenderer<? super String> delegate;
  private final Supplier<String> query;
  private String text = "";
  private boolean[] bold;
  private Dimension preferredSize = new Dimension();
  private Font boldFontBase;
  private Font boldFont;
  private final Map<LayoutKey, TextLayout> layouts =
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<LayoutKey, TextLayout> eldest) {
          return size() > MAX_CACHED_LAYOUTS;
        }
      };
  private int layoutsBuilt;

  private static final int MAX_CACHED_LAYOUTS = 64;

  /**
   * The cache key of one laid-out line. equals and hashCode are written out because a record's are
   * linked on first use through invokedynamic (ObjectMethods), which defined a hidden class on the
   * EDT while the first suggestion painted (Icebase #83d7ce9e0dc4, #d5f23e9abcc5).
   */
  private record LayoutKey(String text, BitSet bold, Font font, FontRenderContext frc) {
    @Override
    public boolean equals(Object other) {
      return other instanceof LayoutKey key
          && java.util.Objects.equals(text, key.text)
          && java.util.Objects.equals(bold, key.bold)
          && java.util.Objects.equals(font, key.font)
          && java.util.Objects.equals(frc, key.frc);
    }

    @Override
    public int hashCode() {
      return java.util.Objects.hash(text, bold, font, frc);
    }
  }

  static void installOn(JList<String> list, Supplier<String> query) {
    list.setCellRenderer(new MatchHighlightingCellRenderer(list.getCellRenderer(), query));
    // The viewport supplies the width and every suggestion is one line. Without both fixed
    // dimensions, even getCellBounds(0, 0) makes BasicListUI measure the entire history on the EDT.
    String prototype = "Ag";
    list.setPrototypeCellValue(prototype);
    list.addPropertyChangeListener(
        "font",
        event -> {
          // JList recomputes the prototype size on renderer changes, but not on font changes.
          list.setPrototypeCellValue(null);
          list.setPrototypeCellValue(prototype);
        });
  }

  MatchHighlightingCellRenderer(ListCellRenderer<? super String> delegate, Supplier<String> query) {
    this.delegate = delegate;
    this.query = query;
  }

  @Override
  public Component getListCellRendererComponent(
      JList<? extends String> list,
      String value,
      int index,
      boolean isSelected,
      boolean cellHasFocus) {
    Component component =
        delegate.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
    text = value == null ? "" : value;
    bold = highlightMask(query.get(), text);
    if (bold == null) {
      return component;
    }
    setFont(component.getFont());
    setForeground(component.getForeground());
    setBackground(component.getBackground());
    setOpaque(component.isOpaque());
    setBorder(component instanceof JComponent jc ? jc.getBorder() : null);
    preferredSize = widenForBold(component.getPreferredSize());
    return this;
  }

  /** Returns the characters to bold, or {@code null} when nothing in {@code text} matches. */
  static boolean[] highlightMask(String query, String text) {
    if (query == null || query.isBlank() || text.isEmpty()) {
      return null;
    }
    boolean[] mask = LCS.matchMask(query.trim(), text);
    for (boolean matched : mask) {
      if (matched) {
        return mask;
      }
    }
    return null;
  }

  private Dimension widenForBold(Dimension plain) {
    Font font = getFont();
    if (font == null) {
      return plain;
    }
    StringBuilder boldChars = new StringBuilder();
    for (int i = 0; i < bold.length; i++) {
      if (bold[i]) {
        boldChars.append(text.charAt(i));
      }
    }
    String matched = boldChars.toString();
    int extra =
        getFontMetrics(boldFontOf(font)).stringWidth(matched)
            - getFontMetrics(font).stringWidth(matched);
    return new Dimension(plain.width + Math.max(0, extra), plain.height);
  }

  @Override
  public Dimension getPreferredSize() {
    return preferredSize;
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      if (isOpaque()) {
        g2.setColor(getBackground());
        g2.fillRect(0, 0, getWidth(), getHeight());
      }
      if (DESKTOP_TEXT_HINTS instanceof Map<?, ?> hints) {
        g2.addRenderingHints(hints);
      } else {
        g2.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      }
      Font font = getFont();
      TextLayout layout = layoutFor(font, g2.getFontRenderContext());
      Insets insets = getInsets();
      FontMetrics metrics = g2.getFontMetrics(font);
      int innerHeight = getHeight() - insets.top - insets.bottom;
      int baseline = insets.top + (innerHeight - metrics.getHeight()) / 2 + metrics.getAscent();
      g2.setColor(getForeground());
      // What Graphics2D.drawString(AttributedCharacterIterator, x, y) does, minus the shaping.
      layout.draw(g2, insets.left, baseline);
    } finally {
      g2.dispose();
    }
  }

  private Font boldFontOf(Font font) {
    if (!font.equals(boldFontBase)) {
      boldFontBase = font;
      boldFont = font.deriveFont(Font.BOLD);
    }
    return boldFont;
  }

  private TextLayout layoutFor(Font font, FontRenderContext frc) {
    BitSet boldRuns = new BitSet(bold.length);
    for (int i = 0; i < bold.length; i++) {
      if (bold[i]) {
        boldRuns.set(i);
      }
    }
    LayoutKey key = new LayoutKey(text, boldRuns, font, frc);
    TextLayout layout = layouts.get(key);
    if (layout == null) {
      layout = new TextLayout(styledText(font).getIterator(), frc);
      layouts.put(key, layout);
      layoutsBuilt++;
    }
    return layout;
  }

  private AttributedString styledText(Font font) {
    AttributedString styled = new AttributedString(text);
    styled.addAttribute(TextAttribute.FONT, font);
    Font boldFont = boldFontOf(font);
    for (int i = 0; i < bold.length; i++) {
      if (bold[i]) {
        int end = i;
        while (end < bold.length && bold[end]) {
          end++;
        }
        styled.addAttribute(TextAttribute.FONT, boldFont, i, end);
        i = end - 1;
      }
    }
    return styled;
  }

  /** How many text layouts this renderer has shaped, for tests. */
  int layoutsBuilt() {
    return layoutsBuilt;
  }

  // Renderer stamps never need layout, repaint or change notifications (as
  // DefaultListCellRenderer).

  @Override
  public void validate() {}

  @Override
  public void invalidate() {}

  @Override
  public void revalidate() {}

  @Override
  public void repaint(long tm, int x, int y, int width, int height) {}

  @Override
  protected void firePropertyChange(String propertyName, Object oldValue, Object newValue) {}
}
