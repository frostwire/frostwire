package com.frostwire.gui.theme;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JButton;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.plaf.ColorUIResource;
import org.junit.jupiter.api.Test;

class SkinButtonPainterTest {
  @Test
  void preservesButtonStatesAndCustomSurfaces() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JButton button = new JButton();
          button.setBackground(new ColorUIResource(Color.WHITE));
          JRootPane root = new JRootPane();
          root.getContentPane().add(button);
          int normal = center(button);
          root.setDefaultButton(button);
          assertNotEquals(normal, center(button));
          button.getModel().setRollover(true);
          int hover = center(button);
          assertNotEquals(normal, hover);
          button.getModel().setArmed(true);
          button.getModel().setPressed(true);
          assertNotEquals(hover, center(button));
          button.setEnabled(false);
          assertNotEquals(normal, center(button));
          button.setEnabled(true);
          button.setBackground(Color.ORANGE);
          assertEquals(Color.ORANGE.getRGB(), center(button));
          button.setContentAreaFilled(false);
          assertEquals(0, center(button));
        });
  }

  private static int center(JButton button) {
    BufferedImage image = new BufferedImage(80, 28, BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = image.createGraphics();
    try {
      new SkinButtonPainter().paint(graphics, button, 80, 28);
      return image.getRGB(40, 14);
    } finally {
      graphics.dispose();
    }
  }
}
