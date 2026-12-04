/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.gui.theme;

import com.frostwire.util.InMemoryImageIO;
import java.awt.*;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import javax.swing.plaf.nimbus.AbstractRegionPainter;

/**
 * Base class of FrostWire's Nimbus region painters. Nimbus calls {@code paint(...)} of {@code
 * AbstractRegionPainter} for a component region and state, which ends in the subclass's {@code
 * doPaint}; the painters are registered as {@code UIDefaults} entries (keys such as {@code
 * ScrollBar:ScrollBarThumb[Enabled].backgroundPainter}) by {@code
 * ThemeMediator.modifyNimbusDefaults}. This class supplies the shared drawing helpers: vertical
 * gradients, bounds validation, anti-aliasing-free fills and strokes, and loading of the skin PNGs.
 * Painting always happens on the EDT, inside a component's {@code paint}.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractSkinPainter extends AbstractRegionPainter {
  private static final String IMAGES_PATH = "org/limewire/gui/images/skin_";

  /** Builds the rectangles, rounded rectangles and arrows the painters fill and stroke. */
  protected final ShapeGenerator shapeGenerator;

  /** Creates the painter with its own {@link ShapeGenerator}. Subclasses call it implicitly. */
  protected AbstractSkinPainter() {
    this.shapeGenerator = new ShapeGenerator();
  }

  @Override
  protected final PaintContext getPaintContext() {
    return null;
  }

  /**
   * Creates a simple vertical gradient using the shape for bounds and the colors for top and bottom
   * colors.
   *
   * @param s the shape to use for bounds.
   * @param colors the colors to use for the gradient.
   * @return the gradient.
   */
  protected final Paint createVerticalGradient(Shape s, Color[] colors) {
    Rectangle2D bounds = s.getBounds2D();
    float xCenter = (float) bounds.getCenterX();
    float yMin = (float) bounds.getMinY();
    float yMax = (float) bounds.getMaxY();
    return createGradient(xCenter, yMin, xCenter, yMax, new float[] {0f, 1f}, colors);
  }

  /**
   * Given parameters for creating a LinearGradientPaint, this method will create and return a
   * linear gradient paint. One primary purpose for this method is to avoid creating a
   * LinearGradientPaint where the start and end points are equal. In such a case, the end y point
   * is slightly increased to avoid the overlap.
   *
   * @param x1
   * @param y1
   * @param x2
   * @param y2
   * @param midpoints
   * @param colors
   * @return a valid LinearGradientPaint. This method never returns null.
   */
  private LinearGradientPaint createGradient(
      float x1, float y1, float x2, float y2, float[] midpoints, Color[] colors) {
    if (x1 == x2 && y1 == y2) {
      y2 += .00001f;
    }
    return new LinearGradientPaint(x1, y1, x2, y2, midpoints, colors);
  }

  /**
   * Checks that a region is worth painting. Note the arguments are an origin and an <em>end</em>
   * measure, not a rectangle: it tests {@code x >= 0 && y >= 0 && (w - x) > 0 && (h - y) > 0}, so
   * painters pass the size they are about to use for {@code w} and {@code h}.
   *
   * @param x left offset in pixels, must be non-negative
   * @param y top offset in pixels, must be non-negative
   * @param w width to be painted in pixels, must exceed {@code x}
   * @param h height to be painted in pixels, must exceed {@code y}
   * @return {@code true} if the painter can safely build its shape
   */
  protected final boolean testValid(int x, int y, int w, int h) {
    return x >= 0 && y >= 0 && (w - x) > 0 && (h - y) > 0;
  }

  /**
   * Draws a shape with anti-aliasing disabled for performance. This is useful for drawing borders
   * and shapes that don't require smooth rendering.
   */
  protected final void drawShapeNoAA(Graphics2D g, Shape s) {
    Object antiAlias = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    g.draw(s);
    if (antiAlias != null) {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, antiAlias);
    }
  }

  /**
   * Fills a shape with anti-aliasing disabled for performance. This is useful for filling
   * backgrounds and shapes that don't require smooth rendering.
   */
  protected final void fillShapeNoAA(Graphics2D g, Shape s) {
    Object antiAlias = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    g.fill(s);
    if (antiAlias != null) {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, antiAlias);
    }
  }

  final Image getImage(String name) {
    String imagePath = IMAGES_PATH + name + ".png";
    try {
      return InMemoryImageIO.read(ClassLoader.getSystemResource(imagePath));
    } catch (Throwable e) {
      throw new RuntimeException("Error loading skin image: " + imagePath, e);
    }
  }
}
