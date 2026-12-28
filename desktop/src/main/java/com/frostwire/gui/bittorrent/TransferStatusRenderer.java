package com.frostwire.gui.bittorrent;

import com.frostwire.transfers.TransferState;
import com.frostwire.transfers.speed.TransferStatusCategory;
import com.limegroup.gnutella.gui.PlainText;
import java.awt.*;
import java.util.HashMap;
import java.util.Map;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;

/** A single reusable renderer. The column keeps its localized strings for sorting and filtering. */
public final class TransferStatusRenderer extends DefaultTableCellRenderer {
  private record Palette(Color fill, Color ink) {}

  private enum Tone {
    BLUE(0xDCEFFC, 0x135985, 0x193C56, 0x89D5FF),
    GREEN(0xD9F3E9, 0x08674C, 0x163E35, 0x7BE5BB),
    GRAY(0xE6EBF0, 0x435867, 0x35424F, 0xD3E1EA),
    AMBER(0xFFF0D1, 0x81510A, 0x4C371A, 0xFFD582),
    PURPLE(0xEEE3FF, 0x623C98, 0x392956, 0xD9BAFF),
    RED(0xFCE3E5, 0x9C2A3B, 0x502734, 0xFFABB7);

    final Palette light;
    final Palette dark;

    Tone(int bg, int fg, int nightBg, int nightFg) {
      light = new Palette(new Color(bg), new Color(fg));
      dark = new Palette(new Color(nightBg), new Color(nightFg));
    }

    static Tone of(TransferState state) {
      return switch (TransferStatusCategory.of(state)) {
        case DOWNLOADING -> BLUE;
        case SEEDING -> GREEN;
        case PAUSED -> GRAY;
        case PENDING -> AMBER;
        case WAITING_FOR_I2P -> PURPLE;
        case ERROR -> RED;
      };
    }
  }

  private final Map<String, Tone> tones = new HashMap<>();
  private Palette palette;

  /**
   * Use the same badges for localized tracker states without converting them to transfer states.
   */
  public static TransferStatusRenderer forTrackers(String active, String inactive) {
    TransferStatusRenderer renderer = new TransferStatusRenderer(Map.of());
    renderer.tones.put(active, Tone.GREEN);
    renderer.tones.put(inactive, Tone.GRAY);
    return renderer;
  }

  TransferStatusRenderer(Map<TransferState, String> labels) {
    setHorizontalAlignment(CENTER);
    PlainText.only(this);
    // In case two states share a translation, use a neutral badge for an ambiguous label.
    labels.forEach(
        (state, label) -> tones.merge(label, Tone.of(state), (a, b) -> a == b ? a : Tone.GRAY));
  }

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean selected, boolean focused, int row, int column) {
    super.getTableCellRendererComponent(table, value, selected, focused, row, column);
    if (getComponentOrientation() != table.getComponentOrientation()) {
      setComponentOrientation(table.getComponentOrientation());
    }
    Tone tone = tones.getOrDefault(value, Tone.GRAY);
    palette = table.getBackground().getGreen() < 128 ? tone.dark : tone.light;
    setForeground(palette.ink());
    return this;
  }

  @Override
  protected void paintComponent(Graphics g) {
    int w = getWidth(), h = getHeight();
    g.setColor(getBackground());
    g.fillRect(0, 0, w, h);
    if (palette == null || getText().isEmpty()) return;
    g.setColor(palette.fill());
    int inset = w < 90 ? 1 : 5;
    int pad = h >= 26 ? 4 : 1;
    // A pair of solid spans avoids a shape rasterization per row on every scroll.
    g.fillRect(inset, pad + 2, w - 2 * inset, h - 2 * pad - 4);
    g.fillRect(inset + 2, pad, w - 2 * inset - 4, h - 2 * pad);
    FontMetrics fm = g.getFontMetrics();
    int width = fm.stringWidth(getText());
    if (width + 2 * inset + 4 > w || !getComponentOrientation().isLeftToRight()) {
      // Let the look and feel clip long translations and handle right-to-left text.
      getUI().paint(g, this);
      return;
    }
    g.setColor(palette.ink());
    g.drawString(getText(), (w - width) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
  }
}
