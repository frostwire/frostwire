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

package com.frostwire.android.gui.views;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;

/**
 * Draws the round play or stop badge that is laid over a media thumbnail: a translucent white disc
 * with a dark outline and, inside, a play triangle or a stop square depending on the state. The
 * paints are static and shared by all instances, so the stroke width set by one painter applies to
 * all of them. Drawing is done with the canvas given by the caller (the UI thread, in a view's
 * {@code onDraw}).
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class MediaPlaybackOverlayPainter {
  /** What the overlay shows. */
  public enum MediaPlaybackState {
    /** Nothing is drawn. */
    NONE,
    /** A play triangle in a disc: the media can be played. */
    PLAY,
    /**
     * A play triangle in a disc, like {@link #PLAY}: the media is a preview (drawn the same way).
     */
    PREVIEW,
    /** A stop square in a disc: the media is playing and can be stopped. */
    STOP
  }

  private static final Paint paintCircleFill = new Paint();
  private static final Paint paintCircleStroke = new Paint();
  private static final Paint paintShapeFill = new Paint();
  private MediaPlaybackState state;

  static {
    paintCircleFill.setColor(Color.parseColor("#b0ffffff"));
    paintCircleFill.setStyle(Paint.Style.FILL);
    paintCircleFill.setAntiAlias(true);
    paintCircleStroke.setColor(Color.parseColor("#ff3b3b3b"));
    paintCircleStroke.setStrokeWidth(5);
    paintCircleStroke.setStyle(Paint.Style.STROKE);
    paintCircleStroke.setAntiAlias(true);
    paintShapeFill.setColor(Color.parseColor("#ff3b3b3b"));
    paintShapeFill.setStyle(Paint.Style.FILL);
    paintShapeFill.setAntiAlias(true);
  }

  /** Creates a painter in the {@link MediaPlaybackState#NONE} state. */
  public MediaPlaybackOverlayPainter() {
    this.state = MediaPlaybackState.NONE;
  }

  /**
   * Sets what the next {@link #drawOverlay} draws.
   *
   * @param state the state to show
   */
  public void setOverlayState(MediaPlaybackState state) {
    this.state = state;
  }

  /**
   * Sets the stroke width of the disc's outline, shared by every painter.
   *
   * @param circleStrokeWidth width in pixels
   */
  public void setCircleStrokeWidth(int circleStrokeWidth) {
    paintCircleStroke.setStrokeWidth(circleStrokeWidth);
  }

  /**
   * Draws the badge centered in an area of the given size, according to the current state: nothing
   * for {@code NONE}, a disc with a triangle for {@code PLAY} and {@code PREVIEW}, a disc with a
   * square for {@code STOP}.
   *
   * @param canvas canvas to draw on
   * @param width width of the area, in pixels
   * @param height height of the area, in pixels; the disc's diameter is derived from it
   */
  public void drawOverlay(Canvas canvas, int width, int height) {
    if (state != MediaPlaybackState.NONE) {
      drawCircle(canvas, width, height);
      if (state == MediaPlaybackState.PLAY || state == MediaPlaybackState.PREVIEW) {
        drawTriangle(canvas, width, height);
      } else if (state == MediaPlaybackState.STOP) {
        drawSquare(canvas, width, height);
      }
    }
  }

  private void drawCircle(Canvas canvas, int width, int height) {
    if (canvas == null) {
      return;
    }
    float x = width / 2.0f;
    int h = height;
    h -= 2;
    float y = h / 2.0f;
    float r = h / 2;
    r -= 2 + paintCircleStroke.getStrokeWidth();
    canvas.drawCircle(x, y, r, paintCircleFill);
    canvas.drawCircle(x, y, r, paintCircleStroke);
  }

  private void drawTriangle(Canvas canvas, int width, int height) {
    int x = width / 2;
    int y = height / 2;
    int w = height / 3;
    Path path = getTriangle(new Point(x - w / 2 + 3, y - w / 2), w);
    canvas.drawPath(path, paintShapeFill);
  }

  private void drawSquare(Canvas canvas, int width, int height) {
    float x = width / 2.0f;
    float y = height / 2.0f;
    int w = height / 3;
    canvas.drawRect(x - w / 2, y - w / 2, x + w / 2, y + w / 2, paintShapeFill);
  }

  private Path getTriangle(Point p1, int width) {
    Point p2 = new Point(p1.x, p1.y + width);
    Point p3 = new Point(p1.x + width, p1.y + (width / 2));
    Path path = new Path();
    path.moveTo(p1.x, p1.y);
    path.lineTo(p2.x, p2.y);
    path.lineTo(p3.x, p3.y);
    return path;
  }
}
