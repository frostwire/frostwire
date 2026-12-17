package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.*;

import com.frostwire.transfers.TransferState;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Map;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class TransferStatusRendererTest {
  @Test
  void reusesOnlyDisplayValuesAndHandlesNarrowLocalizedCells() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JTable table = new JTable(1, 1);
          String busy = "Téléchargement des métadonnées";
          var renderer =
              new TransferStatusRenderer(
                  Map.of(TransferState.DOWNLOADING_METADATA, busy, TransferState.ERROR, "Erreur"));
          for (Color background : new Color[] {Color.WHITE, Color.DARK_GRAY}) {
            table.setBackground(background);
            for (ComponentOrientation orientation :
                new ComponentOrientation[] {
                  ComponentOrientation.LEFT_TO_RIGHT, ComponentOrientation.RIGHT_TO_LEFT
                }) {
              table.setComponentOrientation(orientation);
              assertSame(
                  renderer, renderer.getTableCellRendererComponent(table, busy, true, false, 0, 0));
              assertEquals(busy, renderer.getText());
              assertEquals(table.getSelectionBackground(), renderer.getBackground());
              Color downloading = renderer.getForeground();
              paint(renderer, 48);
              renderer.getTableCellRendererComponent(table, "Erreur", false, false, 0, 0);
              assertNotEquals(downloading, renderer.getForeground());
              assertEquals("Erreur", renderer.getText());
              paint(renderer, 124);
              renderer.getTableCellRendererComponent(table, null, false, false, 0, 0);
              assertEquals("", renderer.getText());
              paint(renderer, 16);
            }
          }
        });
  }

  private static void paint(JComponent component, int width) {
    component.setSize(width, 30);
    var graphics = new BufferedImage(width, 30, BufferedImage.TYPE_INT_RGB).createGraphics();
    try {
      component.paint(graphics);
    } finally {
      graphics.dispose();
    }
  }
}
