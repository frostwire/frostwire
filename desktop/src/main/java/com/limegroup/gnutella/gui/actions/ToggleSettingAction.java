package com.limegroup.gnutella.gui.actions;

import java.awt.event.ActionEvent;
import javax.swing.*;
import org.limewire.setting.BooleanSetting;

/**
 * Toggles a boolean setting.
 *
 * <p>Note, does not update the button state if the setting is changed elsewhere. Also, button has
 * to be initialized with the correct value.
 *
 * <p>Setting is interpreted positively, if button is selected, setting is set to true.
 */
public class ToggleSettingAction extends AbstractAction {
  /** */
  private final BooleanSetting setting;

  /**
   * Creates an action with no description that controls a boolean setting.
   *
   * @param setting the setting to change
   * @param name the action name
   */
  protected ToggleSettingAction(BooleanSetting setting, String name) {
    this(setting, name, null);
  }

  /**
   * Creates an action that controls a boolean setting.
   *
   * @param setting the setting to change
   * @param name the action name
   * @param description the long description; may be null
   */
  protected ToggleSettingAction(BooleanSetting setting, String name, String description) {
    super(name);
    putValue(LONG_DESCRIPTION, description);
    this.setting = setting;
  }

  /** Returns the setting this action changes. */
  public BooleanSetting getSetting() {
    return setting;
  }

  /**
   * Stores the selected state of the source button as the new value of the setting.
   *
   * @param e the event; its source must be an {@code AbstractButton}, such as a checkbox or check
   *     menu item
   * @throws IllegalArgumentException if the source is not an {@code AbstractButton}
   */
  public void actionPerformed(ActionEvent e) {
    if (e.getSource() instanceof AbstractButton) {
      boolean selected = ((AbstractButton) e.getSource()).isSelected();
      setting.setValue(selected);
    } else {
      throw new IllegalArgumentException("toggle action can only used with abstract buttons");
    }
  }
}
