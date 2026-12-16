/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import com.frostwire.gui.theme.PlatformFonts;
import com.frostwire.gui.theme.SkinMenuItem;
import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.i2p.I2pRouterLink;
import com.frostwire.i2p.I2pRouterSwitch;
import com.frostwire.i2p.I2pRouterView;
import com.limegroup.gnutella.gui.options.OptionsConstructor;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;

/**
 * The status bar's "I2P" badge for FrostWire's own I2P router. Its colour is the router's state:
 * grey off (the default), amber starting or stopping, green running, red when the last start
 * failed. A click (left or right) never changes the router: it opens a menu with the state, Start,
 * Stop and I2P options. The router is only touched in the background, never on the EDT, and it
 * never starts by itself.
 */
public final class I2PStatusButton extends JPanel {

  /** The word the badge shows; I2P is a name and is not translated. */
  static final String LABEL = "I2P";

  private static final Color GREY = new Color(0x8A8F98);
  private static final Color GREEN = new Color(0x2EA44F);
  private static final Color AMBER = new Color(0xE3A008);
  private static final Color RED = new Color(0xD13438);

  /** The badge: a button that paints its own word, so it scales with the font and the screen. */
  static final class Badge extends JButton {
    private I2pRouterView view = I2pRouterView.off();
    private Font baseFont;
    private Font labelFont;

    Badge() {
      super(LABEL);
      setBorder(null);
      setMargin(new Insets(0, 0, 0, 0));
      setContentAreaFilled(false);
      setBorderPainted(false);
      setOpaque(false);
      setFocusPainted(true);
      setFocusable(true);
    }

    void setView(I2pRouterView view) {
      this.view = view;
      setToolTipText(view.statusText());
      getAccessibleContext().setAccessibleName(view.statusText());
      repaint();
    }

    I2pRouterView view() {
      return view;
    }

    private Font badgeFont() {
      // Deriving a bold composite font can rebuild its fallback list. Share it across
      // measurement, layout and paint until the look and feel supplies a different font.
      Font current = getFont();
      if (labelFont == null || current != baseFont) {
        Font base = current == null ? PlatformFonts.dialog(Font.PLAIN, 12) : current;
        labelFont = base.deriveFont(Font.BOLD, Math.max(9f, base.getSize2D() - 2f));
        baseFont = current;
      }
      return labelFont;
    }

    @Override
    public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(badgeFont());
      return new Dimension(fm.stringWidth(LABEL) + 10, Math.max(16, fm.getHeight() + 4));
    }

    @Override
    public Dimension getMinimumSize() {
      return getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
      return getPreferredSize();
    }

    static Color colorFor(I2pRouterView view) {
      switch (view.state()) {
        case STARTED:
          return GREEN;
        case STARTING:
        case STOPPING:
          return AMBER;
        default:
          return view.error() != null ? RED : GREY;
      }
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
        Color fill = colorFor(view);
        g2.setColor(fill);
        g2.fillRoundRect(0, 0, w, h, h / 2, h / 2);
        g2.setFont(badgeFont());
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(fill == AMBER ? new Color(0x1B1B1B) : Color.WHITE);
        g2.drawString(
            LABEL, (w - fm.stringWidth(LABEL)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
      } finally {
        g2.dispose();
      }
    }
  }

  final Badge badge = new Badge();
  private final I2pRouterLink link;
  private final Runnable openOptions;

  I2PStatusButton() {
    this(
        I2pRouterSwitch::builtin,
        BackgroundQueuedExecutorService::schedule,
        () -> GUIMediator.instance().setOptionsVisible(true, OptionsConstructor.I2P_KEY));
  }

  I2PStatusButton(
      Supplier<I2pRouterSwitch> router, Consumer<Runnable> background, Runnable openOptions) {
    super(new FlowLayout(FlowLayout.CENTER, 0, 0));
    this.openOptions = openOptions;
    setOpaque(false);
    link = new I2pRouterLink(router, background, this::show);
    badge.addActionListener(e -> showMenu());
    badge.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            popupIfTrigger(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            popupIfTrigger(e);
          }
        });
    add(badge);
    show(I2pRouterView.off());
    // Listens to the router (created, not started) so the badge follows Start and Stop done in
    // Options too. Looked up in the background.
    link.attach();
  }

  private void popupIfTrigger(MouseEvent e) {
    if (e.isPopupTrigger()) {
      showMenu();
    }
  }

  /** The state the badge shows. */
  State shownState() {
    return badge.view().state();
  }

  private void show(I2pRouterView view) {
    badge.setView(view);
    Dimension size = badge.getPreferredSize();
    setMinimumSize(size);
    setPreferredSize(size);
    setMaximumSize(size);
    revalidate();
  }

  /** Opens the menu above the badge (the status bar is at the bottom of the window). */
  private void showMenu() {
    JPopupMenu menu = buildMenu();
    if (badge.isShowing()) {
      menu.show(badge, 0, -menu.getPreferredSize().height);
    }
  }

  /** Builds the menu from the state already known: no router call, no I/O. EDT. */
  JPopupMenu buildMenu() {
    I2pRouterView view = link.view();
    JPopupMenu menu = new SkinPopupMenu();
    JMenuItem header = new SkinMenuItem(view.statusText());
    header.setEnabled(false);
    menu.add(header);
    JMenuItem start = new SkinMenuItem(I18n.tr("Start I2P router"));
    start.setEnabled(view.canStart());
    start.addActionListener(e -> link.start());
    menu.add(start);
    JMenuItem stop = new SkinMenuItem(I18n.tr("Stop I2P router"));
    stop.setEnabled(view.canStop());
    stop.addActionListener(e -> link.stop());
    menu.add(stop);
    menu.addSeparator();
    JMenuItem options = new SkinMenuItem(I18n.tr("I2P options..."));
    options.addActionListener(e -> openOptions.run());
    menu.add(options);
    JMenuItem console = new SkinMenuItem(I18n.tr("I2P console..."));
    console.addActionListener(e -> I2PConsoleWindow.showConsole());
    menu.add(console);
    return menu;
  }
}
