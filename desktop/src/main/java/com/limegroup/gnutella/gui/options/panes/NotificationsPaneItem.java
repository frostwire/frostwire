package com.limegroup.gnutella.gui.options.panes;

import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LabeledComponent;
import com.limegroup.gnutella.settings.UISettings;
import javax.swing.*;

/**
 * This class defines the panel in the options window that allows the user to enable or disable
 * notifications.
 */
// 2345678|012345678|012345678|012345678|012345678|012345678|012345678|012345678|
public final class NotificationsPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Notifications");
  private static final String LABEL =
      I18n.tr(
          "FrostWire can display popups to notify you when certain things happen, such as a download completing.");
  private final JCheckBox SHOW_NOTIFICATIONS_CHECK_BOX = new JCheckBox();

  /**
   * Builds the page with the checkbox for {@code UISettings.SHOW_NOTIFICATIONS}, the popups for
   * events such as a completed download.
   */
  public NotificationsPaneItem() {
    super(TITLE, LABEL);
    String SHOW_NOTIFICATIONS_LABEL = I18n.tr("Show Notifications:");
    LabeledComponent comp =
        new LabeledComponent(
            SHOW_NOTIFICATIONS_LABEL,
            SHOW_NOTIFICATIONS_CHECK_BOX,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    add(comp.getComponent());
  }

  @Override
  public void initOptions() {
    SHOW_NOTIFICATIONS_CHECK_BOX.setSelected(UISettings.SHOW_NOTIFICATIONS.getValue());
  }

  /** Saves the checkbox to {@code UISettings.SHOW_NOTIFICATIONS}. Always returns false. */
  public boolean applyOptions() {
    UISettings.SHOW_NOTIFICATIONS.setValue(SHOW_NOTIFICATIONS_CHECK_BOX.isSelected());
    return false;
  }

  @Override
  public boolean isDirty() {
    return SHOW_NOTIFICATIONS_CHECK_BOX.isSelected() != UISettings.SHOW_NOTIFICATIONS.getValue();
  }
}
