/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.transfers.speed.NiceScale;
import com.frostwire.transfers.speed.SpeedEvent;
import com.frostwire.transfers.speed.SpeedMarker;
import com.frostwire.transfers.speed.SpeedTimeAxis;
import com.frostwire.transfers.speed.SpeedUnits;
import com.frostwire.transfers.speed.SpeedViewport;
import com.frostwire.transfers.speed.SpeedWindow;
import com.frostwire.transfers.speed.TransferSpeedHistory;
import com.frostwire.transfers.speed.TransferStatusCategory;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * The speed graph of the General card: download (blue) and upload (green) speed over time from a
 * {@link TransferSpeedHistory}, drawn with Java2D. Filled areas under antialiased lines, a faint
 * band up to each sample's peak, a round Y scale in human units, time labels, event markers, dashed
 * lines at the speed limits, a legend with the average, peak and total of the visible window, and a
 * hover readout with a crosshair.
 *
 * <p>The mouse wheel zooms, a drag pans, a double click goes back to live. While live the view
 * follows new data; after a drag it stays put. It repaints itself once a second while showing,
 * reading the history on the EDT (a synchronized copy of at most one point per pixel column). EDT
 * only.
 */
final class SpeedGraph extends JComponent {
  private static final int Y_TICKS = 4;
  private static final int PAD = 6;
  private static final float LINE_WIDTH = 1.6f;

  private final SpeedViewport viewport = new SpeedViewport();
  private final Timer repaintTimer;
  private Supplier<TransferSpeedHistory> source = () -> null;
  private LongSupplier clock = System::currentTimeMillis;
  private TimeZone zone = TimeZone.getDefault();
  private SpeedUnits units = TransferDetailFormat.units();
  private Runnable viewListener = () -> {};
  private long downLimit;
  private long upLimit;
  private Point hover;
  private int dragLastX = -1;
  private SpeedGraphGeometry lastGeometry;

  SpeedGraph() {
    setOpaque(false);
    setPreferredSize(new Dimension(520, 220));
    setMinimumSize(new Dimension(280, 160));
    setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
    repaintTimer = new Timer(1000, e -> repaint());
    // CardLayout keeps hidden cards displayable. Stop waking the EDT until this card is shown.
    addHierarchyListener(
        e -> {
          if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
            if (isShowing()) repaintTimer.start();
            else repaintTimer.stop();
          }
        });
    MouseAdapter mouse = new GraphMouse();
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
    addMouseWheelListener(mouse);
  }

  /**
   * Where the history comes from; it is read on every repaint, so a new selection shows at once.
   */
  void setSource(Supplier<TransferSpeedHistory> source) {
    this.source = source == null ? () -> null : source;
    repaint();
  }

  /** The torrent's speed limits in bytes per second, 0 or less for none; drawn as dashed lines. */
  void setLimits(long downLimit, long upLimit) {
    if (downLimit != this.downLimit || upLimit != this.upLimit) {
      this.downLimit = downLimit;
      this.upLimit = upLimit;
      repaint();
    }
  }

  /** Called after zooming or panning, so the buttons can show the current span. */
  void setViewListener(Runnable listener) {
    this.viewListener = listener == null ? () -> {} : listener;
  }

  /** For tests and offscreen renders: a fixed clock, time zone and units. */
  void setClock(LongSupplier clock, TimeZone zone, SpeedUnits units) {
    this.clock = clock;
    this.zone = zone;
    this.units = units;
  }

  /** For tests and offscreen renders: shows the hover readout at a point, or hides it (null). */
  void setHover(Point p) {
    hover = p;
    repaint();
  }

  SpeedViewport viewport() {
    return viewport;
  }

  /** Shows the last {@code spanMillis}, keeping the right edge. */
  void showSpan(long spanMillis) {
    viewport.setSpan(spanMillis, clock.getAsLong(), oldestMillis());
    viewChanged();
  }

  /** Back to the live edge ("Now"). */
  void goLive() {
    viewport.goLive();
    viewChanged();
  }

  private void viewChanged() {
    repaint();
    viewListener.run();
  }

  private long oldestMillis() {
    TransferSpeedHistory history = source.get();
    return history == null ? -1 : history.oldestMillis();
  }

  boolean isRefreshRunning() {
    return repaintTimer.isRunning();
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      paintGraph(g2);
    } finally {
      g2.dispose();
    }
  }

  private void paintGraph(Graphics2D g2) {
    Palette palette = Palette.of(backgroundColor(), foregroundColor());
    Font font = getFont() != null ? getFont() : UIManager.getFont("Label.font");
    if (font == null) {
      font = PlatformFonts.dialog(Font.PLAIN, 12);
    }
    Font small = font.deriveFont(Math.max(9f, font.getSize2D() - 2f));
    g2.setFont(small);
    FontMetrics fm = g2.getFontMetrics();
    long now = clock.getAsLong();
    long start = viewport.startMillis(now);
    long end = viewport.endMillis(now);
    TransferSpeedHistory history = source.get();

    int legendHeight = 2 * fm.getHeight() + 4;
    int top = PAD + legendHeight;
    int bottom = getHeight() - PAD - fm.getHeight() - 2;
    int roughWidth = Math.max(1, getWidth() - 2 * PAD - 60);
    SpeedWindow window =
        history == null ? null : history.window(start, end, Math.max(1, roughWidth / 2));
    double dataMax = window == null ? 0 : window.maxValue();
    NiceScale scale =
        NiceScale.of(SpeedGraphGeometry.scaleMax(dataMax, downLimit, upLimit), Y_TICKS);
    int labelWidth = 0;
    for (int i = 0; i <= scale.intervals(); i++) {
      labelWidth = Math.max(labelWidth, fm.stringWidth(scale.label(i, units)));
    }
    Rectangle plot =
        new Rectangle(
            PAD + labelWidth + 6,
            top,
            Math.max(1, getWidth() - 2 * PAD - labelWidth - 6),
            Math.max(1, bottom - top));
    SpeedGraphGeometry geo = new SpeedGraphGeometry(plot, start, end, scale.max());
    lastGeometry = geo;

    paintFrame(g2, geo, scale, palette, fm);
    paintTimeAxis(g2, geo, palette, fm);
    if (window == null || window.isEmpty()) {
      paintLegend(g2, null, palette, fm);
      String empty = I18n.tr("Collecting speed data…");
      g2.setColor(palette.muted);
      g2.drawString(
          empty,
          plot.x + (plot.width - fm.stringWidth(empty)) / 2,
          plot.y + (plot.height + fm.getAscent()) / 2);
      paintLimits(g2, geo, palette, fm);
      return;
    }
    Shapes shapes = new Shapes(g2, plot);
    shapes.fill(geo.peakBands(window, true), palette.down, 0.10f);
    shapes.fill(geo.peakBands(window, false), palette.up, 0.10f);
    shapes.fill(geo.areas(window, true), palette.down, 0.20f);
    shapes.fill(geo.areas(window, false), palette.up, 0.20f);
    shapes.stroke(geo.lines(window, false, false), palette.up);
    shapes.stroke(geo.lines(window, true, false), palette.down);
    shapes.done();
    paintMarkers(g2, geo, window.markers(), palette);
    paintLimits(g2, geo, palette, fm);
    paintLegend(g2, window, palette, fm);
    if (hover != null && plot.contains(hover)) {
      paintHover(g2, geo, window, palette, fm, now);
    }
  }

  /** Clips to the plot and draws filled and stroked paths. */
  private static final class Shapes {
    private final Graphics2D g2;
    private final java.awt.Shape oldClip;

    Shapes(Graphics2D g2, Rectangle plot) {
      this.g2 = g2;
      this.oldClip = g2.getClip();
      g2.clipRect(plot.x, plot.y - 2, plot.width + 1, plot.height + 3);
    }

    void fill(List<Path2D> paths, Color color, float alpha) {
      Composite old = g2.getComposite();
      g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
      g2.setColor(color);
      for (Path2D p : paths) {
        g2.fill(p);
      }
      g2.setComposite(old);
    }

    void stroke(List<Path2D> paths, Color color) {
      Stroke old = g2.getStroke();
      g2.setStroke(new BasicStroke(LINE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(color);
      for (Path2D p : paths) {
        g2.draw(p);
      }
      g2.setStroke(old);
    }

    void done() {
      g2.setClip(oldClip);
    }
  }

  private void paintFrame(
      Graphics2D g2, SpeedGraphGeometry geo, NiceScale scale, Palette palette, FontMetrics fm) {
    Rectangle plot = geo.plot();
    g2.setColor(palette.plotBackground);
    g2.fillRect(plot.x, plot.y, plot.width, plot.height);
    for (int i = 0; i <= scale.intervals(); i++) {
      int y = (int) Math.round(geo.y(scale.tick(i)));
      g2.setColor(i == 0 ? palette.axis : palette.grid);
      g2.drawLine(plot.x, y, plot.x + plot.width, y);
      String label = scale.label(i, units);
      g2.setColor(palette.muted);
      g2.drawString(label, plot.x - 6 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
    }
  }

  private void paintTimeAxis(
      Graphics2D g2, SpeedGraphGeometry geo, Palette palette, FontMetrics fm) {
    Rectangle plot = geo.plot();
    long span = geo.endMillis() - geo.startMillis();
    int maxTicks = Math.max(1, plot.width / Math.max(60, fm.stringWidth("00:00:00") + 24));
    long step = SpeedTimeAxis.step(span, maxTicks);
    DateFormat format = timeFormat(step);
    int baseline = plot.y + plot.height + fm.getAscent() + 2;
    for (long t = SpeedTimeAxis.firstTick(geo.startMillis(), step, zone);
        t <= geo.endMillis();
        t += step) {
      int x = (int) Math.round(geo.x(t));
      g2.setColor(palette.grid);
      g2.drawLine(x, plot.y, x, plot.y + plot.height);
      String label = format.format(new Date(t));
      int lx = x - fm.stringWidth(label) / 2;
      if (lx < plot.x - 4 || lx + fm.stringWidth(label) > plot.x + plot.width + 4) {
        continue;
      }
      g2.setColor(palette.muted);
      g2.drawString(label, lx, baseline);
    }
  }

  private DateFormat timeFormat(long step) {
    Locale locale = GUIMediator.getLocale();
    DateFormat format;
    if (SpeedTimeAxis.needsDate(step)) {
      format = new SimpleDateFormat("EEE d", locale);
    } else if (SpeedTimeAxis.needsSeconds(step)) {
      format = DateFormat.getTimeInstance(DateFormat.MEDIUM, locale);
    } else {
      format = DateFormat.getTimeInstance(DateFormat.SHORT, locale);
    }
    format.setTimeZone(zone);
    return format;
  }

  private void paintMarkers(
      Graphics2D g2, SpeedGraphGeometry geo, List<SpeedMarker> markers, Palette palette) {
    Rectangle plot = geo.plot();
    Stroke old = g2.getStroke();
    g2.setStroke(
        new BasicStroke(
            1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] {2f, 3f}, 0f));
    for (SpeedMarker m : markers) {
      double x = geo.x(m.timeMillis());
      Color c = markerColor(m.event());
      g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 150));
      g2.draw(new Line2D.Double(x, plot.y, x, plot.y + plot.height));
      g2.setColor(c);
      g2.fill(new Ellipse2D.Double(x - 3.5, plot.y - 3.5, 7, 7));
    }
    g2.setStroke(old);
  }

  /** The color of a marker: the badge color of the state the event leads to. */
  static Color markerColor(SpeedEvent event) {
    switch (event) {
      case PAUSED:
        return StatusPill.background(TransferStatusCategory.PAUSED);
      case RESUMED:
        return StatusPill.background(TransferStatusCategory.DOWNLOADING);
      case FINISHED:
        return StatusPill.background(TransferStatusCategory.SEEDING);
      case WAITING_FOR_I2P:
        return StatusPill.background(TransferStatusCategory.WAITING_FOR_I2P);
      case ERROR:
      default:
        return StatusPill.background(TransferStatusCategory.ERROR);
    }
  }

  /** The words of a marker, as the transfers list says the state. */
  static String markerText(SpeedEvent event) {
    switch (event) {
      case PAUSED:
        return I18n.tr("Paused");
      case RESUMED:
        return I18n.tr("Resumed");
      case FINISHED:
        return I18n.tr("Finished");
      case WAITING_FOR_I2P:
        return I18n.tr("Waiting for I2P");
      case ERROR:
      default:
        return I18n.tr("Error");
    }
  }

  private void paintLimits(Graphics2D g2, SpeedGraphGeometry geo, Palette palette, FontMetrics fm) {
    Rectangle plot = geo.plot();
    Stroke old = g2.getStroke();
    g2.setStroke(
        new BasicStroke(
            1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] {6f, 4f}, 0f));
    long[] limits = {downLimit, upLimit};
    Color[] colors = {palette.down, palette.up};
    String[] arrows = {"↓", "↑"};
    for (int i = 0; i < 2; i++) {
      if (limits[i] <= 0 || limits[i] > geo.maxValue()) {
        continue;
      }
      double y = geo.y(limits[i]);
      g2.setColor(colors[i]);
      g2.draw(new Line2D.Double(plot.x, y, plot.x + plot.width, y));
      String label = arrows[i] + " " + TransferDetailFormat.limit(limits[i]);
      g2.drawString(label, plot.x + plot.width - fm.stringWidth(label) - 4, (float) y - 3);
    }
    g2.setStroke(old);
  }

  private void paintLegend(Graphics2D g2, SpeedWindow window, Palette palette, FontMetrics fm) {
    int x = PAD;
    int y = PAD + fm.getAscent();
    String[] rows = legendRows(window, units);
    Color[] colors = {palette.down, palette.up};
    for (int i = 0; i < rows.length; i++) {
      g2.setColor(colors[i]);
      g2.fillRoundRect(x, y - fm.getAscent() + 3, 10, fm.getAscent() - 4, 3, 3);
      g2.setColor(palette.text);
      g2.drawString(rows[i], x + 16, y);
      y += fm.getHeight();
    }
  }

  /** The two legend lines: download then upload, with the window's average, peak and total. */
  static String[] legendRows(SpeedWindow window, SpeedUnits units) {
    String avg = I18n.tr("Average");
    String peak = I18n.tr("Peak");
    String total = I18n.tr("Total");
    double[] averages = {0, 0};
    double[] peaks = {0, 0};
    double[] totals = {0, 0};
    if (window != null && !window.isEmpty()) {
      averages = new double[] {window.averageDown(), window.averageUp()};
      peaks = new double[] {window.maxPeakDown(), window.maxPeakUp()};
      totals = new double[] {window.totalDown(), window.totalUp()};
    }
    String[] arrows = {"↓", "↑"};
    String[] rows = new String[2];
    for (int i = 0; i < 2; i++) {
      rows[i] =
          arrows[i]
              + "  "
              + avg
              + " "
              + units.formatRate(averages[i])
              + "   "
              + peak
              + " "
              + units.formatRate(peaks[i])
              + "   "
              + total
              + " "
              + units.formatBytes(totals[i]);
    }
    return rows;
  }

  private void paintHover(
      Graphics2D g2,
      SpeedGraphGeometry geo,
      SpeedWindow window,
      Palette palette,
      FontMetrics fm,
      long now) {
    int index = window.indexAt(geo.timeAt(hover.x));
    if (index < 0) {
      return;
    }
    Rectangle plot = geo.plot();
    long t = SpeedGraphGeometry.pointTime(window, index);
    double x = geo.x(t);
    g2.setColor(palette.crosshair);
    g2.draw(new Line2D.Double(x, plot.y, x, plot.y + plot.height));
    double yd = geo.y(window.down(index));
    double yu = geo.y(window.up(index));
    g2.setColor(palette.up);
    g2.fill(new Ellipse2D.Double(x - 4, yu - 4, 8, 8));
    g2.setColor(palette.down);
    g2.fill(new Ellipse2D.Double(x - 4, yd - 4, 8, 8));

    List<String> lines = new ArrayList<>();
    List<Color> colors = new ArrayList<>();
    lines.add(hoverTime(t, now));
    colors.add(palette.text);
    lines.add("↓ " + units.formatRate(window.down(index)));
    colors.add(palette.down);
    lines.add("↑ " + units.formatRate(window.up(index)));
    colors.add(palette.up);
    long half = Math.max(window.pointMillis() / 2, geo.timeAt(plot.x + 4) - geo.timeAt(plot.x));
    for (SpeedMarker m : window.markers()) {
      if (Math.abs(m.timeMillis() - t) <= half) {
        lines.add("● " + markerText(m.event()));
        colors.add(markerColor(m.event()));
      }
    }
    int boxW = 0;
    for (String s : lines) {
      boxW = Math.max(boxW, fm.stringWidth(s));
    }
    boxW += 16;
    int boxH = lines.size() * fm.getHeight() + 10;
    int bx = SpeedGraphGeometry.hoverBoxX(hover.x, boxW, plot);
    int by = Math.max(plot.y + 2, Math.min(hover.y - boxH / 2, plot.y + plot.height - boxH - 2));
    g2.setColor(palette.hoverBackground);
    g2.fillRoundRect(bx, by, boxW, boxH, 8, 8);
    g2.setColor(palette.grid);
    g2.drawRoundRect(bx, by, boxW, boxH, 8, 8);
    int ly = by + 5 + fm.getAscent();
    for (int i = 0; i < lines.size(); i++) {
      g2.setColor(colors.get(i));
      g2.drawString(lines.get(i), bx + 8, ly);
      ly += fm.getHeight();
    }
  }

  /** "14:32:30 · 12 min ago", with the day in front when it is not today. */
  private String hoverTime(long t, long now) {
    Locale locale = GUIMediator.getLocale();
    DateFormat time = DateFormat.getTimeInstance(DateFormat.MEDIUM, locale);
    time.setTimeZone(zone);
    SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
    day.setTimeZone(zone);
    String text = time.format(new Date(t));
    if (!day.format(new Date(t)).equals(day.format(new Date(now)))) {
      SimpleDateFormat weekday = new SimpleDateFormat("EEE d", locale);
      weekday.setTimeZone(zone);
      text = weekday.format(new Date(t)) + " " + text;
    }
    return text + " · " + SpeedGraphGeometry.ago(now - t);
  }

  private Color backgroundColor() {
    for (java.awt.Container c = getParent(); c != null; c = c.getParent()) {
      if (c.isOpaque() && c.getBackground() != null) {
        return c.getBackground();
      }
    }
    Color bg = UIManager.getColor("Panel.background");
    return bg != null ? bg : Color.WHITE;
  }

  private Color foregroundColor() {
    Color fg = UIManager.getColor("Label.foreground");
    return fg != null ? fg : Color.BLACK;
  }

  /** The graph's colors for a light or a dark background. */
  static final class Palette {
    final Color down;
    final Color up;
    final Color text;
    final Color muted;
    final Color grid;
    final Color axis;
    final Color crosshair;
    final Color plotBackground;
    final Color hoverBackground;

    private Palette(boolean dark, Color background, Color foreground) {
      down = dark ? new Color(0x64B5F6) : new Color(0x1E88E5);
      up = dark ? new Color(0x81C784) : new Color(0x43A047);
      text = foreground;
      muted = blend(foreground, background, 0.40);
      grid = blend(foreground, background, 0.86);
      axis = blend(foreground, background, 0.60);
      crosshair = blend(foreground, background, 0.45);
      plotBackground = blend(foreground, background, dark ? 0.96 : 0.975);
      hoverBackground = dark ? blend(background, Color.WHITE, 0.88) : new Color(255, 255, 255, 240);
    }

    static Palette of(Color background, Color foreground) {
      boolean dark = SpeedGraphGeometry.isDark(background);
      Color fg = foreground;
      if (dark == SpeedGraphGeometry.isDark(fg)) {
        // The look and feel's label color would not show on this background.
        fg = dark ? new Color(0xE0E0E0) : new Color(0x212121);
      }
      return new Palette(dark, background, fg);
    }

    /** {@code a} moved {@code towardB} of the way to {@code b}. */
    static Color blend(Color a, Color b, double towardB) {
      double t = Math.max(0, Math.min(1, towardB));
      return new Color(
          (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
          (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
          (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
  }

  private final class GraphMouse extends MouseAdapter {
    @Override
    public void mouseMoved(MouseEvent e) {
      hover = e.getPoint();
      repaint();
    }

    @Override
    public void mouseExited(MouseEvent e) {
      hover = null;
      repaint();
    }

    @Override
    public void mousePressed(MouseEvent e) {
      dragLastX = e.getX();
    }

    @Override
    public void mouseReleased(MouseEvent e) {
      dragLastX = -1;
      setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
    }

    @Override
    public void mouseDragged(MouseEvent e) {
      hover = e.getPoint();
      SpeedGraphGeometry geo = lastGeometry;
      if (dragLastX >= 0 && geo != null) {
        int dx = e.getX() - dragLastX;
        dragLastX = e.getX();
        if (dx != 0) {
          setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
          long delta = viewport.dragToMillis(dx, geo.plot().width);
          viewport.pan(delta, clock.getAsLong(), oldestMillis());
          viewChanged();
          return;
        }
      }
      repaint();
    }

    @Override
    public void mouseClicked(MouseEvent e) {
      if (e.getClickCount() == 2) {
        goLive();
      }
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
      SpeedGraphGeometry geo = lastGeometry;
      double rotation = e.getPreciseWheelRotation();
      if (geo == null || rotation == 0) {
        return;
      }
      double factor = Math.pow(1.2, rotation);
      viewport.zoom(factor, geo.fractionAt(e.getX()), clock.getAsLong(), oldestMillis());
      viewChanged();
    }
  }
}
