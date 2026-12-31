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

package com.frostwire.android.gui.views;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.frostwire.android.R;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.PiecePriorities;
import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import com.frostwire.util.Logger;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * Draws a honeycomb of hexagonal cubes, one per piece of a torrent: downloaded pieces are filled
 * with the "full" color, the others with the "empty" color, or red or orange when they are set to
 * skip or to high priority. The grid is sized to fit all the pieces in the view's padded area. The
 * hive is rendered in the background when its pieces or size change. The selected piece is drawn
 * directly over it. Colors come from the {@code hexhive_*} XML attributes.
 *
 * @param <T> type of the data the {@link HexDataAdapter} is refreshed with
 * @author aldenml
 * @author gubatron
 * @author marcelinkaaa Created on 11/23/17.
 */
public class HexHiveView<T> extends View {
  private static final Logger LOG = Logger.getLogger(HexHiveView.class);
  private static final ExecutorService RENDER_EXECUTOR =
      ExecutorsHelper.newFixedSizeThreadPool(2, "HexHiveView-Renderer");

  private CompletableFuture<Void> render = CompletableFuture.completedFuture(null);
  private long nextRenderTime;

  static final int SKIPPED_COLOR = 0xffe53935;
  static final int HIGH_PRIORITY_COLOR = 0xffffb74d;

  /** The tapped piece is drawn like desktop's hovered one: an orange cube, a darker outline. */
  static final int SELECTED_COLOR = 0xffff9800;

  private static final int SELECTED_BORDER_COLOR = 0xffb35c00;

  /** Told which piece was tapped, on the UI thread. */
  public interface OnPieceTapListener {
    /**
     * Called when the user taps the hive.
     *
     * @param piece the tapped piece, now the selected one, or -1 for a tap off the pieces, which
     *     clears the selection
     * @param piece the tapped piece, now the selected one, or -1 for a tap off the pieces, which
     *     clears the selection
     */
    void onPieceTapped(int piece);
  }

  private OnPieceTapListener pieceTapListener;
  private int selectedPiece = -1;

  /** The selected piece is drawn on the UI thread, these are its own shapes and paints. */
  private final Shapes selectionShapes = new Shapes();

  private final Paint selectedFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint selectedBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

  /**
   * The selected cube is drawn at least this big, in pixels: a big torrent's cubes are a few pixels
   * wide, too small to see which one a finger picked.
   */
  private final float minSelectedSideLength;

  private final int touchSlop;
  private float downX;
  private float downY;

  /** Whether the touch going on can still be a tap, no drag or scroll moved it too far. */
  private boolean tapPending;

  /** Where the last tap ended, NaN once it was handled. */
  private float tapX = Float.NaN;

  private float tapY = Float.NaN;

  private Paint bitmapPaint;
  private Paint hexagonBorderPaint;
  private static final byte EMPTY = 0;
  private static final byte FULL = 1;
  private static final byte SKIPPED = 2;
  private static final byte HIGH_PRIORITY = 3;
  private final CubePaint[] paints = new CubePaint[4];
  private DrawingProperties DP;
  private volatile RenderedHive hive;

  private static final class RenderedHive {
    final Bitmap bitmap;
    final byte[] kinds;
    final DrawingProperties layout;

    RenderedHive(Bitmap bitmap, byte[] kinds, DrawingProperties layout) {
      this.bitmap = bitmap;
      this.kinds = kinds;
      this.layout = layout;
    }
  }

  Future<Void> lastRender() {
    return render;
  }

  Bitmap renderedBitmap() {
    RenderedHive current = hive;
    return current == null ? null : current.bitmap;
  }

  private static float getHexWidth(float sideLength) {
    return (float) (Math.sqrt(3) * sideLength);
  }

  private static float getHexHeight(float sideLength) {
    return 2 * sideLength;
  }

  /**
   * Computes the side length of the hexagons so that a given number of them fill most of an area:
   * the area is divided by the area of a regular hexagon of side s (3/2 * sqrt(3) * s squared), and
   * the result is scaled down to leave room for gaps, to 90% normally, 85% under 50 hexagons and
   * 80% under 15.
   *
   * @param width width of the drawing area, in pixels
   * @param height height of the drawing area, in pixels
   * @param numHexagons number of hexagons to fit, must be positive
   * @return the side length in pixels
   */
  public static float getHexagonSideLength(
      final int width, final int height, final int numHexagons) {
    final float THREE_HALVES_SQRT_OF_THREE = 2.59807621135f;
    final int fullArea = width * height;
    // fullArea             numHexagons                     fullArea
    // --------         =                => s = sqrt(-----------------------)
    // 3/2*sqrt(3)*s^2                               3/2*sqrt(3)*numHexagons
    final float preliminarySideLength =
        (float) Math.sqrt(fullArea / (THREE_HALVES_SQRT_OF_THREE * numHexagons));

    float spaceToUse = 0.9f;

    if (numHexagons < 50) {
      spaceToUse = 0.85f;
    }

    if (numHexagons < 15) {
      spaceToUse = 0.8f;
    }

    return preliminarySideLength * spaceToUse;
  }

  /**
   * Constructor used by the layout inflater. Reads the {@code hexhive_hexBorderColor}, {@code
   * hexhive_emptyColor} and {@code hexhive_fullColor} attributes (with defaults) and enables a
   * hardware layer for the view.
   *
   * @param context the context
   * @param attrs attributes from the layout XML, may be null
   */
  public HexHiveView(Context context, @Nullable AttributeSet attrs) {
    super(context, attrs);
    setLayerType(LAYER_TYPE_HARDWARE, null);
    Resources r = getResources();
    TypedArray typedArray = getContext().obtainStyledAttributes(attrs, R.styleable.HexHiveView);
    Resources.Theme theme = getContext().getTheme();
    int borderColor =
        typedArray.getColor(
            R.styleable.HexHiveView_hexhive_hexBorderColor, r.getColor(R.color.white, theme));
    int emptyColor =
        typedArray.getColor(
            R.styleable.HexHiveView_hexhive_emptyColor, r.getColor(R.color.basic_gray_dark, theme));
    int fullColor =
        typedArray.getColor(
            R.styleable.HexHiveView_hexhive_fullColor,
            r.getColor(R.color.basic_blue_highlight, theme));
    typedArray.recycle();
    initPaints(borderColor, emptyColor, fullColor);
    selectedFillPaint.setStyle(Paint.Style.FILL);
    selectedFillPaint.setColor(SELECTED_COLOR);
    selectedBorderPaint.setStyle(Paint.Style.STROKE);
    selectedBorderPaint.setColor(SELECTED_BORDER_COLOR);
    selectedBorderPaint.setStrokeWidth(
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2, r.getDisplayMetrics()));
    minSelectedSideLength =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8, r.getDisplayMetrics());
    touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
  }

  /** Who to tell when a piece is tapped, null for nobody (then the hive takes no touches). */
  public void setOnPieceTapListener(OnPieceTapListener listener) {
    pieceTapListener = listener;
  }

  /** The piece drawn as selected, -1 for none. */
  public int getSelectedPiece() {
    return selectedPiece;
  }

  /** Draws {@code piece} as selected, -1 for none. */
  public void setSelectedPiece(int piece) {
    if (piece != selectedPiece) {
      selectedPiece = piece;
      invalidate();
    }
  }

  /**
   * Finds the piece drawn at a point.
   *
   * @param x horizontal coordinate in view pixels
   * @param y vertical coordinate in view pixels
   * @return the piece index (0-based), or -1 if the point is on no piece: in the padding, past the
   *     last cube of a row, below the last row, or before any layout exists
   * @return the piece whose cube is at ({@code x}, {@code y}) in view coordinates, or -1 for none
   *     (padding, past a row's last cube, below the last row, or no layout yet)
   */
  public int pieceAt(float x, float y) {
    RenderedHive current = hive;
    return current != null ? current.layout.pieceAt(x, y) : -1;
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    if (pieceTapListener == null || !isEnabled()) {
      return super.onTouchEvent(event);
    }
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = event.getX();
        downY = event.getY();
        tapPending = true;
        return true;
      case MotionEvent.ACTION_MOVE:
        if (Math.abs(event.getX() - downX) > touchSlop
            || Math.abs(event.getY() - downY) > touchSlop) {
          tapPending = false;
        }
        return true;
      case MotionEvent.ACTION_UP:
        if (tapPending) {
          tapPending = false;
          tapX = event.getX();
          tapY = event.getY();
          performClick();
        }
        return true;
      case MotionEvent.ACTION_CANCEL:
        tapPending = false;
        return true;
      default:
        return true;
    }
  }

  /** A tap selects the piece under it and tells the listener. */
  @Override
  public boolean performClick() {
    boolean handled = super.performClick();
    // an accessibility click has no spot on the hive, it picks no piece
    if (pieceTapListener == null || Float.isNaN(tapX)) {
      return handled;
    }
    int piece = pieceAt(tapX, tapY);
    tapX = Float.NaN;
    tapY = Float.NaN;
    setSelectedPiece(piece);
    pieceTapListener.onPieceTapped(piece);
    return true;
  }

  /**
   * Returns whether the hive has computed its layout and finished rendering its first bitmap, so
   * that {@link #pieceAt} and {@link #pieceCenter} give meaningful answers.
   */
  public boolean ready() {
    return hive != null;
  }

  /**
   * Sets {@code out} to the center of {@code piece}'s cube in view coordinates.
   *
   * @return false, leaving {@code out} alone, when there's no layout yet or no such piece
   */
  public boolean pieceCenter(int piece, Point out) {
    RenderedHive current = hive;
    if (current == null || piece < 0 || piece >= current.layout.numHexs) {
      return false;
    }
    current.layout.centerOf(piece, out);
    return true;
  }

  private void initPaints(int borderColor, int emptyColor, int fullColor) {
    bitmapPaint = new Paint();
    hexagonBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    hexagonBorderPaint.setStyle(Paint.Style.STROKE);
    hexagonBorderPaint.setColor(borderColor);
    hexagonBorderPaint.setStrokeWidth(0);
    paints[EMPTY] = new CubePaint(emptyColor, 10);
    paints[FULL] = new CubePaint(fullColor, 20);
    paints[SKIPPED] = new CubePaint(SKIPPED_COLOR, 20);
    paints[HIGH_PRIORITY] = new CubePaint(HIGH_PRIORITY_COLOR, 20);
  }

  @Override
  protected void onDraw(@NonNull Canvas canvas) {
    RenderedHive current = hive;
    if (current != null) {
      canvas.drawBitmap(current.bitmap, 0, 0, bitmapPaint);
      drawSelectedPiece(canvas, current.layout);
    }
  }

  /** Drawn over the rendered hive, so selecting a piece needs no new render. */
  private void drawSelectedPiece(Canvas canvas, DrawingProperties dp) {
    if (selectedPiece < 0 || selectedPiece >= dp.numHexs) {
      return;
    }
    dp.centerOf(selectedPiece, selectionShapes.center);
    float sideLength = Math.max(dp.hexSideLength, minSelectedSideLength);
    Path path = selectionShapes.path;
    path.reset();
    for (int i = 0; i < 7; i++) {
      getHexCorner(selectionShapes.corner, selectionShapes.center, i, sideLength);
      if (i == 0) {
        path.moveTo(selectionShapes.corner.x, selectionShapes.corner.y);
      } else {
        path.lineTo(selectionShapes.corner.x, selectionShapes.corner.y);
      }
    }
    canvas.drawPath(path, selectedFillPaint);
    canvas.drawPath(path, selectedBorderPaint);
  }

  /**
   * Checks the pieces on a background thread at most once every 100 ms. Redraws only when the piece
   * colors or view size change. Call on the UI thread.
   *
   * @param hexDataAdapter the pieces to draw, ignored if null or the view has no size
   */
  public void updateData(HexDataAdapter<T> hexDataAdapter) {
    int width = getWidth();
    int height = getHeight();
    if (width <= 0 || height <= 0 || hexDataAdapter == null) {
      return;
    }
    int count = hexDataAdapter.getTotalHexagonsCount();
    if (DP == null
        || DP.numHexs != count
        || DP.end.x != width - getPaddingRight()
        || DP.end.y != height - getPaddingBottom()) {
      DP =
          new DrawingProperties(
              count,
              hexagonBorderPaint.getStrokeWidth(),
              getPaddingLeft(),
              getPaddingTop(),
              width - getPaddingRight(),
              height - getPaddingBottom());
    }
    long now = SystemClock.uptimeMillis();
    if (now < nextRenderTime || hexDataAdapter.getFullHexagonsCount() < 0) {
      return;
    }
    nextRenderTime = now + 100;
    DrawingProperties layout = DP;
    // Chain this view's renders in submission order, even after a failed render.
    render =
        render
            .<Void>handleAsync(
                (ignored, failure) -> {
                  asyncDraw(width, height, layout, hexDataAdapter);
                  return null;
                },
                RENDER_EXECUTOR)
            .whenComplete(
                (ignored, failure) -> {
                  if (failure != null) {
                    LOG.error("HexHiveView render failed", failure);
                  }
                });
  }

  /**
   * Supplies the state of the pieces to a {@link HexHiveView}. Its methods are read from the render
   * thread as well as the UI thread, so implementations must tolerate that.
   *
   * @param <T> type of the data the adapter is refreshed with
   */
  public interface HexDataAdapter<T> {
    /**
     * Replaces the adapter's data with a new snapshot of the pieces.
     *
     * @param data the new state
     */
    void updateData(T data);

    /** Returns the number of pieces, that is the number of hexagons to draw. */
    int getTotalHexagonsCount();

    /**
     * Returns the number of pieces already downloaded; a negative value makes the hive skip the
     * render.
     */
    int getFullHexagonsCount();

    /**
     * Returns whether a piece is downloaded.
     *
     * @param hexOffset index of the piece, 0-based
     */
    boolean isFull(int hexOffset);

    /**
     * How a piece that isn't full is marked, one of the {@code PiecePriorities.MARK_*} values; read
     * on the render thread.
     */
    default int priorityMark(int hexOffset) {
      return PiecePriorities.MARK_NONE;
    }
  }

  /** The base color of a cube and its darker left and lighter top faces. */
  private static final class CubePaint {
    final Paint base;
    final Paint dark;
    final Paint light;

    CubePaint(int color, int shades) {
      base = fill(color);
      dark = fill(shade(color, -shades));
      light = fill(shade(color, shades));
    }

    private static Paint fill(int color) {
      Paint paint = new Paint();
      paint.setColor(color);
      paint.setStyle(Paint.Style.FILL);
      return paint;
    }

    /** {@code color} with {@code delta} added to each of its red, green and blue components. */
    private static int shade(int color, int delta) {
      int a = (color >>> 24) & 0xff;
      int r = Math.max(0, Math.min(0xff, ((color >> 16) & 0xff) + delta));
      int g = Math.max(0, Math.min(0xff, ((color >> 8) & 0xff) + delta));
      int b = Math.max(0, Math.min(0xff, (color & 0xff) + delta));
      return a << 24 | r << 16 | g << 8 | b;
    }
  }

  /** The render thread and the selection overlay each reuse their own shapes. */
  private static final class Shapes {
    final Point center = new Point(-1, -1);
    final Point corner = new Point(-1, -1);
    final Path path = new Path();
  }

  private static final class DrawingProperties {
    // Painting Area Configuration
    /** Drawing area top-left */
    Point origin;

    /** Drawing area center */
    Point center;

    /** Drawing are bottom-right cornerBuffer */
    Point end;

    /** Drawing area dimensions */
    Rect dimensions;

    // Hexagon Geometry Helpers
    /** Number of hexagons to draw */
    private final int numHexs;

    /** Side length of each hexagon */
    private final float hexSideLength;

    /** Height of each hexagon */
    private final float hexHeight;

    /** Width of each hexagon */
    private final float hexWidth;

    private final Point evenRowOrigin;

    private final Point oddRowOrigin;

    /** Distance between the centers of two cubes next to each other in a row. */
    private final int columnStep;

    /** Distance between the centers of two rows. */
    private final int rowStep;

    /** Cubes in an even row (the first is row 0) and in an odd one, which starts further right. */
    private final int evenRowCount;

    private final int oddRowCount;

    DrawingProperties(int count, float hexBorderWidth, int left, int top, int right, int bottom) {
      // The canvas can paint the entire view, if padding has been defined,
      // we won't draw outside the padded area.
      /*
       Hexagon border stroke width, has to be converted to pixels depending on screen density
      */
      dimensions = new Rect(left, top, right, bottom);
      origin = new Point(dimensions.left, dimensions.top);
      center = new Point(dimensions.centerX(), dimensions.centerY());
      end = new Point(dimensions.right, dimensions.bottom);
      /*
       Drawing area width
      */
      int width = dimensions.width();
      /*
       Drawing area height
      */
      int height = dimensions.height();
      numHexs = count;
      hexSideLength = getHexagonSideLength(width, height, numHexs);
      hexHeight = getHexHeight(hexSideLength) + 2 * hexBorderWidth;
      hexWidth = getHexWidth(hexSideLength) + (2 * hexBorderWidth);
      evenRowOrigin =
          new Point((int) (origin.x + (hexWidth / 2)), (int) (origin.y + (hexHeight / 2)));
      // calculate number of hexagons in an even row
      oddRowOrigin =
          new Point((int) (evenRowOrigin.x + (hexWidth / 2)), (int) (evenRowOrigin.y + hexHeight));
      columnStep = Math.max(1, (int) (hexWidth + (hexBorderWidth * 4)));
      rowStep = Math.max(1, (int) ((hexHeight / 4) * 3));
      evenRowCount = rowCount(evenRowOrigin.x, hexBorderWidth);
      oddRowCount = rowCount(oddRowOrigin.x, hexBorderWidth);
    }

    /** How many cubes fit in a row starting at {@code firstX}, at least one. */
    private int rowCount(int firstX, float hexBorderWidth) {
      int count = 1;
      // a cube goes on the row while the right side of the next one stays inside the drawing area
      while (firstX + (count * columnStep) + (hexWidth / 2) + (hexBorderWidth * 3) < end.x) {
        count++;
      }
      return count;
    }

    /**
     * The piece whose center is nearest to ({@code x}, {@code y}) and no farther than a cube's
     * corners, -1 for none. The nearest center is the cube the point is in: cubes tile the hive.
     */
    int pieceAt(float x, float y) {
      if (numHexs <= 0) {
        return -1;
      }
      Point candidate = new Point();
      int nearest = -1;
      float nearestDistance = Float.MAX_VALUE;
      int firstRow = numHexs == 1 ? 0 : Math.round((y - evenRowOrigin.y) / rowStep) - 1;
      for (int row = Math.max(0, firstRow); row <= firstRow + 2; row++) {
        boolean evenRow = row % 2 == 0;
        int rowLength = evenRow ? evenRowCount : oddRowCount;
        int firstX = evenRow ? evenRowOrigin.x : oddRowOrigin.x;
        int firstColumn = numHexs == 1 ? 0 : Math.round((x - firstX) / columnStep) - 1;
        for (int column = Math.max(0, firstColumn);
            column <= firstColumn + 2 && column < rowLength;
            column++) {
          int piece =
              (row / 2) * (evenRowCount + oddRowCount) + (evenRow ? 0 : evenRowCount) + column;
          if (piece >= numHexs) {
            break;
          }
          centerOf(piece, candidate);
          float dx = x - candidate.x;
          float dy = y - candidate.y;
          float distance = dx * dx + dy * dy;
          if (distance < nearestDistance) {
            nearestDistance = distance;
            nearest = piece;
          }
        }
      }
      return nearestDistance <= hexSideLength * hexSideLength ? nearest : -1;
    }

    /** Sets {@code out} to the center of {@code piece}'s cube. */
    void centerOf(int piece, Point out) {
      if (numHexs == 1) {
        out.set(center.x, center.y);
        return;
      }
      int rowPair = piece / (evenRowCount + oddRowCount);
      int inPair = piece % (evenRowCount + oddRowCount);
      boolean evenRow = inPair < evenRowCount;
      int row = rowPair * 2 + (evenRow ? 0 : 1);
      int column = evenRow ? inPair : inPair - evenRowCount;
      out.set(
          (evenRow ? evenRowOrigin.x : oddRowOrigin.x) + column * columnStep,
          evenRowOrigin.y + row * rowStep);
    }
  }

  private void asyncDraw(
      int width, int height, DrawingProperties layout, HexDataAdapter<T> adapter) {
    byte[] kinds = new byte[layout.numHexs];
    for (int piece = 0; piece < kinds.length; piece++) {
      kinds[piece] = kindFor(adapter, piece);
    }
    RenderedHive current = hive;
    if (current != null
        && current.bitmap.getWidth() == width
        && current.bitmap.getHeight() == height
        && Arrays.equals(current.kinds, kinds)) {
      return;
    }

    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    Shapes shapes = new Shapes();
    boolean drawCubes = kinds.length <= 600;
    for (int piece = 0; piece < kinds.length; piece++) {
      layout.centerOf(piece, shapes.center);
      drawHexagon(layout, shapes, canvas, hexagonBorderPaint, paints[kinds[piece]], drawCubes);
    }
    hive = new RenderedHive(bitmap, kinds, layout);
    SystemUtils.postToUIThread(this::invalidate);
  }

  /** A downloaded piece is full whatever its priority, the others are tinted by it. */
  private static byte kindFor(HexDataAdapter<?> adapter, int piece) {
    if (adapter.isFull(piece)) {
      return FULL;
    }
    switch (adapter.priorityMark(piece)) {
      case PiecePriorities.MARK_SKIP:
        return SKIPPED;
      case PiecePriorities.MARK_HIGH:
        return HIGH_PRIORITY;
      default:
        return EMPTY;
    }
  }

  // Drawing/Geometry functions

  /**
   * @param outCorner - a re-usable Point buffer to output the
   * @param inCenter - a reusable Point buffer representing the center coordinates of a hexagon
   * @param sideLength - length of hexagon side
   * @param cornerNumber - from 0 to 6 (we count 7 because we have to get back to the origin)
   */
  private static void getHexCorner(
      final Point outCorner, final Point inCenter, int cornerNumber, float sideLength) {
    double angle_rad = Math.toRadians((60 * cornerNumber) + 30);
    outCorner.set(
        (int) (inCenter.x + sideLength * Math.cos(angle_rad)),
        (int) (inCenter.y + sideLength * Math.sin(angle_rad)));
  }

  private static void drawHexagon(
      final DrawingProperties DP,
      final Shapes shapes,
      final Canvas canvas,
      final Paint borderPaint,
      final CubePaint fillPaint,
      final boolean drawCube) {
    shapes.path.reset();
    for (int i = 0; i < 7; i++) {
      getHexCorner(shapes.corner, shapes.center, i, DP.hexSideLength);
      if (i == 0) {
        shapes.path.moveTo(shapes.corner.x, shapes.corner.y);
      } else {
        shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      }
    }
    canvas.drawPath(shapes.path, fillPaint.base);
    canvas.drawPath(shapes.path, borderPaint);
    shapes.path.reset();
    if (drawCube) {
      // LEFT FACE
      // bottom corner - 90 degrees points straight below (zero at horizon on the right side)
      // angles move clockwise. 0 is below right horizon, 1 right below the center...

      // make left face path
      shapes.path.moveTo(shapes.center.x, shapes.center.y);
      getHexCorner(shapes.corner, shapes.center, 1, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      getHexCorner(shapes.corner, shapes.center, 2, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      getHexCorner(shapes.corner, shapes.center, 3, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      shapes.path.lineTo(shapes.center.x, shapes.center.y);
      // fill left face path
      canvas.drawPath(shapes.path, fillPaint.dark);

      // TOP FACE
      // make top face path
      shapes.path.reset();
      shapes.path.moveTo(shapes.center.x, shapes.center.y);
      getHexCorner(shapes.corner, shapes.center, 3, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      getHexCorner(shapes.corner, shapes.center, 4, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      getHexCorner(shapes.corner, shapes.center, 5, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      shapes.path.lineTo(shapes.center.x, shapes.center.y);
      canvas.drawPath(shapes.path, fillPaint.light);

      // Now draw 3 lines from the center to corners 1,3 and 5
      shapes.path.reset();
      shapes.path.moveTo(shapes.center.x, shapes.center.y);
      getHexCorner(shapes.corner, shapes.center, 1, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      shapes.path.moveTo(shapes.center.x, shapes.center.y);
      getHexCorner(shapes.corner, shapes.center, 3, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      shapes.path.moveTo(shapes.center.x, shapes.center.y);
      getHexCorner(shapes.corner, shapes.center, 5, DP.hexSideLength);
      shapes.path.lineTo(shapes.corner.x, shapes.corner.y);
      canvas.drawPath(shapes.path, borderPaint);

      shapes.path.reset();
    }
  }
}
