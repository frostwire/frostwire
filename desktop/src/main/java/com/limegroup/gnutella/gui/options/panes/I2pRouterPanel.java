/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.i2p.I2pRouterLink;
import com.frostwire.i2p.I2pRouterSwitch;
import com.frostwire.i2p.I2pRouterView;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.FlowLayout;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * The "Built-in I2P router" controls of Options > I2P: the router's state and one Start/Stop
 * button. They act at once, like the status bar's menu, and have nothing to do with the Apply/OK
 * flow or the external router checkbox. The panel listens to the router while it is on screen
 * (added to a window) and stops when it is removed or its window is disposed.
 */
final class I2pRouterPanel extends JPanel {
  private final JLabel status = new JLabel();
  private final JButton button = new JButton();
  private final I2pRouterLink link;
  private boolean allowed = true;
  private I2pRouterView shown = I2pRouterView.off();

  I2pRouterPanel() {
    this(I2pRouterSwitch::builtin, BackgroundQueuedExecutorService::schedule);
  }

  I2pRouterPanel(Supplier<I2pRouterSwitch> router, Consumer<Runnable> background) {
    super(new FlowLayout(FlowLayout.LEFT, 0, 0));
    link = new I2pRouterLink(router, background, this::show);
    setOpaque(false);
    button.addActionListener(e -> link.toggle());
    add(button);
    add(javax.swing.Box.createHorizontalStrut(10));
    add(status);
    show(I2pRouterView.off());
  }

  /** Shows a view of the router. EDT. */
  void show(I2pRouterView view) {
    shown = view;
    status.setText(view.statusText());
    button.setText(view.buttonText());
    button.setEnabled(allowed && view.buttonEnabled());
  }

  /**
   * Whether the Start/Stop button may be used: not while the user chose an external router, which
   * excludes the built-in one. A running router can always be stopped.
   */
  void setAllowed(boolean allowed) {
    this.allowed = allowed;
    show(shown);
  }

  String statusText() {
    return status.getText();
  }

  JButton button() {
    return button;
  }

  boolean isListening() {
    return link.isAttached();
  }

  /** Stops listening to the router; called when the panel leaves its window. */
  void dispose() {
    link.detach();
  }

  @Override
  public void addNotify() {
    super.addNotify();
    link.attach();
  }

  @Override
  public void removeNotify() {
    dispose();
    super.removeNotify();
  }
}
