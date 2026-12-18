/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * In a short Transfer Detail pane the General tab scrolled its title (name, status, percent and
 * progress bar) out of view along with the values below it. The title must stay above the scroll
 * pane and only the body may scroll.
 */
class TransferDetailGeneralFixedTitleTest {

  @Test
  void titleStaysFixedWhileTheBodyScrolls() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var panel = new TransferDetailGeneral();
          // Short enough for the body to need a vertical scrollbar.
          panel.setSize(900, 180);
          layoutTree(panel);

          var layout = (BorderLayout) panel.getLayout();
          var scrollPane =
              assertInstanceOf(JScrollPane.class, layout.getLayoutComponent(BorderLayout.CENTER));
          JViewport viewport = scrollPane.getViewport();
          Component title = layout.getLayoutComponent(BorderLayout.NORTH);
          assertNotNull(title, "the title band is not fixed above the scroll pane");

          StatusPill pill = find(panel, StatusPill.class);
          JProgressBar progress = find((Container) title, JProgressBar.class);
          assertNotNull(pill);
          assertNotNull(progress, "the progress bar is not in the fixed title band");
          assertFalse(isInside(pill, viewport), "the status pill scrolls with the body");
          assertFalse(isInside(progress, viewport), "the progress bar scrolls with the body");
          assertTrue(isInside(find(panel, SpeedGraph.class), viewport), "the body is not scrolled");

          int maxY = viewport.getViewSize().height - viewport.getExtentSize().height;
          assertTrue(maxY > 0, "the body does not overflow; the test pane is too tall");
          Point before = SwingUtilities.convertPoint(pill, 0, 0, panel);
          viewport.setViewPosition(new Point(0, maxY));
          layoutTree(panel);
          assertEquals(before, SwingUtilities.convertPoint(pill, 0, 0, panel));
        });
  }

  private static boolean isInside(Component c, Container ancestor) {
    return c != null && SwingUtilities.isDescendingFrom(c, ancestor);
  }

  private static <T extends Component> T find(Container parent, Class<T> type) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child)) return type.cast(child);
      if (child instanceof Container container) {
        T found = find(container, type);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void layoutTree(Container parent) {
    parent.doLayout();
    for (Component child : parent.getComponents()) {
      if (child instanceof Container container) layoutTree(container);
    }
  }
}
