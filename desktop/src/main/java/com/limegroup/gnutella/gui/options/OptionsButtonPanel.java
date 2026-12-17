package com.limegroup.gnutella.gui.options;

import com.limegroup.gnutella.gui.ButtonRow;
import com.limegroup.gnutella.gui.I18n;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import javax.swing.*;

/** This class contains the `ButtonRow` instance for the options window. */
final class OptionsButtonPanel {
  /** Handle to the enclosed `ButtonRow` instance. */
  private final ButtonRow _buttonRow;

  /** Handle to the other button row. */
  private final ButtonRow _revertRow;

  /** The constructor creates the `ButtonRow`. */
  OptionsButtonPanel() {
    String[] buttonLabelKeys = {I18n.tr("OK"), I18n.tr("Cancel"), I18n.tr("Apply")};
    String[] toolTipKeys = {
      I18n.tr("Apply Operation"), I18n.tr("Cancel Operation"), I18n.tr("Apply Operation"),
    };
    ActionListener[] listeners = {new OKListener(), new CancelListener(), new ApplyListener()};
    _buttonRow =
        new ButtonRow(
            buttonLabelKeys, toolTipKeys, listeners, ButtonRow.X_AXIS, ButtonRow.LEFT_GLUE);
    buttonLabelKeys = new String[] {I18n.tr("Restore Defaults")};
    toolTipKeys = new String[] {I18n.tr("Revert All Settings to the Factory Defaults")};
    listeners = new ActionListener[] {new RevertListener()};
    _revertRow =
        new ButtonRow(
            buttonLabelKeys, toolTipKeys, listeners, ButtonRow.X_AXIS, ButtonRow.LEFT_GLUE);
  }

  /** Returns the `Component` that contains the `ButtonRow`. */
  Component getComponent() {
    JPanel box = new JPanel(new BorderLayout(12, 0));
    box.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, OptionsConstructor.DIVIDER),
            BorderFactory.createEmptyBorder(12, 14, 12, 14)));
    box.add(_revertRow, BorderLayout.LINE_START);
    box.add(_buttonRow, BorderLayout.LINE_END);
    return box;
  }

  /** Listener for the revert to default option. Reverts all options to their factory defaults. */
  private class RevertListener implements ActionListener {
    public void actionPerformed(ActionEvent e) {
      OptionsMediator.instance().revertOptions();
      OptionsMediator.instance().setOptionsVisible(false);
    }
  }

  /**
   * The listener for the ok button. Applies the current options and makes the window not visible.
   */
  private class OKListener implements ActionListener {
    public void actionPerformed(ActionEvent e) {
      // close the window only if the new settings
      // work correctly, as the user may need to
      // change the settings before closing.
      try {
        OptionsMediator.instance().applyOptions();
        OptionsMediator.instance().setOptionsVisible(false);
      } catch (IOException ioe) {
        // nothing we should do here.  a message should
        // have been displayed to the user with more information
      }
    }
  }

  /** The listener for the cancel button. */
  private class CancelListener implements ActionListener {
    public void actionPerformed(ActionEvent e) {
      OptionsMediator.instance().setOptionsVisible(false);
    }
  }

  /** The listener for the apply button. Applies the current settings. */
  private class ApplyListener implements ActionListener {
    public void actionPerformed(ActionEvent e) {
      try {
        OptionsMediator.instance().applyOptions();
      } catch (IOException ioe) {
        // nothing we should do here.  a message should
        // have been displayed to the user with more information
      }
    }
  }
}
