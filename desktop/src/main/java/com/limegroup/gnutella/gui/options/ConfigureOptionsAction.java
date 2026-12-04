package com.limegroup.gnutella.gui.options;

import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.actions.AbstractAction;
import com.limegroup.gnutella.gui.actions.LimeAction;
import java.awt.event.ActionEvent;

/**
 * Swing action that opens the Options window with one pane already selected, for menu items and
 * buttons elsewhere in the UI (for example the library popup menu).
 *
 * <p>It only forwards to {@code GUIMediator.setOptionsVisible(true, paneKey)} when fired, so it
 * runs on the EDT like any Swing action.
 */
public class ConfigureOptionsAction extends AbstractAction {
  /** Resource key to go to in the options window */
  private final String paneTitle;

  /**
   * Creates an action with no name or icon that opens the Options window on the given pane.
   *
   * @param pane the options tree node key to select, one of the {@code *_KEY} constants of {@link
   *     OptionsConstructor}
   */
  public ConfigureOptionsAction(String pane) {
    paneTitle = pane;
  }

  /**
   * Creates a labelled action that opens the Options window on the given pane.
   *
   * <p>Besides the label and tooltip it sets the {@code LIBRARY_SHARING_OPTIONS} icon name.
   *
   * @param pane the options tree node key to select, one of the {@code *_KEY} constants of {@link
   *     OptionsConstructor}
   * @param name the text shown on the menu item or button
   * @param tooltip the tooltip, stored as {@code SHORT_DESCRIPTION}
   */
  public ConfigureOptionsAction(String pane, String name, String tooltip) {
    this(pane);
    putValue(NAME, name);
    putValue(SHORT_DESCRIPTION, tooltip);
    putValue(LimeAction.ICON_NAME, "LIBRARY_SHARING_OPTIONS");
  }

  /** Launches LimeWire's options with the given options pane selected. */
  public void actionPerformed(ActionEvent e) {
    GUIMediator.instance().setOptionsVisible(true, paneTitle);
  }
}
