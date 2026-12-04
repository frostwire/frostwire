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

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import static com.frostwire.gui.theme.ThemeMediator.fixKeyStrokes;

import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.gui.DropTargets;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.options.panes.IPFilterPaneItem;
import java.awt.*;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;

/**
 * Modal dialog, owned by the Options window, to add or edit one IP range of the filter: a
 * description plus a starting and an ending address (IPv4 or IPv6). Leaving the end blank, or
 * repeating the start, blocks a single address.
 *
 * <p>On confirmation it disposes itself and reports through {@link
 * IPFilterPaneItem#onRangeManuallyAdded(IPRange)} or {@link IPFilterPaneItem#onRangeEdited(IPRange,
 * IPRange)}. Swing code: create and show it on the EDT.
 */
public class AddRangeManuallyDialog extends JDialog {
  private static final Logger LOG = Logger.getLogger(AddRangeManuallyDialog.class);
  private static final Pattern IPV4_PATTERN =
      Pattern.compile(
          "(([01]?\\d\\d?|2[0-4]\\d|25[0-5])\\.){3}([01]?\\d\\d?|2[0-4]\\d|25[0-5])",
          java.util.regex.Pattern.CASE_INSENSITIVE);
  private static final Pattern IPV6_PATTERN =
      Pattern.compile(
          "([0-9a-f]{1,4}\\:{1,2}){4,7}([0-9a-f]){1,4}", java.util.regex.Pattern.CASE_INSENSITIVE);
  private final IPFilterPaneItem dialogListener;
  private final JTextField descriptionTextField;
  private final JTextField rangeStartTextField;
  private final JTextField rangeEndTextField;
  private final IPRange editOldRange;

  /**
   * Creates the dialog in "add" mode with empty fields.
   *
   * @param dialogListener the pane that receives the new range and whose window owns this dialog
   */
  public AddRangeManuallyDialog(IPFilterPaneItem dialogListener) {
    this(dialogListener, null);
  }

  /**
   * Creates the dialog in "edit" mode when {@code existingRange} is not null, pre-filling the
   * fields with it.
   *
   * @param dialogListener the pane that receives the result and whose window owns this dialog
   * @param existingRange the range being edited, or null to add a new one
   */
  public AddRangeManuallyDialog(IPFilterPaneItem dialogListener, IPRange existingRange) {
    super(getParentDialog(dialogListener), true);
    this.editOldRange = existingRange;
    final boolean isEdit = existingRange != null;
    final String title = isEdit ? I18n.tr("Edit IP Range") : I18n.tr("Add IP Range Manually");
    setTitle(title);
    this.dialogListener = dialogListener;
    JPanel panel = new JPanel(new MigLayout("fillx, ins 0, insets, nogrid"));
    panel.add(new JLabel(I18n.tr("Description")), "wrap");
    descriptionTextField = new JTextField();
    panel.add(descriptionTextField, "growx, wrap");
    panel.add(
        new JLabel("<html><strong>" + I18n.tr("Starting IP address") + "</strong></html>"), "wrap");
    rangeStartTextField = new JTextField();
    panel.add(rangeStartTextField, "w 250px, wrap");
    panel.add(
        new JLabel(
            "<html><strong>"
                + I18n.tr("Ending IP address")
                + "</strong><br/><i>"
                + I18n.tr("Leave blank or repeat 'Starting IP address' to block a single one")
                + "</i></html>"),
        "growx ,wrap");
    rangeEndTextField = new JTextField();
    panel.add(rangeEndTextField, "w 250px, gapbottom 10px, wrap");
    if (isEdit) {
      descriptionTextField.setText(existingRange.description());
      rangeStartTextField.setText(existingRange.startAddress());
      rangeEndTextField.setText(existingRange.endAddress());
    }
    fixKeyStrokes(descriptionTextField);
    fixKeyStrokes(rangeStartTextField);
    fixKeyStrokes(rangeEndTextField);
    JButton addRangeButton = new JButton(isEdit ? I18n.tr("Update") : title);
    panel.add(addRangeButton, "growx");
    addRangeButton.addActionListener((e) -> onButtonClicked());
    JButton cancelButton = new JButton(I18n.tr("Cancel"));
    cancelButton.addActionListener((e) -> dispose());
    panel.add(cancelButton, "growx");
    setContentPane(panel);
    setResizable(false);
    setLocationRelativeTo(getParent());
    // Takes no drops: no drag-and-drop registration with the OS when realized (#1471).
    DropTargets.removeAll(this);
    pack();
  }

  private static JDialog getParentDialog(IPFilterPaneItem paneItem) {
    Component result = paneItem.getContainer();
    do {
      result = result.getParent();
      LOG.info("getParentDialog: getContainer -> " + result.getClass().getName());
    } while (!(result instanceof JDialog));
    return (JDialog) result;
  }

  private void onButtonClicked() {
    if (!validateInput()) {
      return;
    }
    dispose();
    IPRange newRange =
        new IPRange(
            descriptionTextField.getText(),
            rangeStartTextField.getText(),
            rangeEndTextField.getText());
    if (editOldRange != null) {
      dialogListener.onRangeEdited(editOldRange, newRange);
    } else {
      dialogListener.onRangeManuallyAdded(newRange);
    }
  }

  private boolean validateInput() {
    String rangeStart = rangeStartTextField.getText().trim();
    String rangeEnd = rangeEndTextField.getText().trim();
    if (isInvalidIPAddress(rangeStart, IPAddressFormat.IPV4)
        && isInvalidIPAddress(rangeStart, IPAddressFormat.IPV6)) {
      rangeStartTextField.selectAll();
      rangeStartTextField.requestFocus();
      return false;
    }
    if (!rangeEnd.isEmpty()
        && isInvalidIPAddress(rangeEnd, IPAddressFormat.IPV4)
        && isInvalidIPAddress(rangeEnd, IPAddressFormat.IPV6)) {
      rangeEndTextField.selectAll();
      rangeEndTextField.requestFocus();
      return false;
    }
    String description = descriptionTextField.getText().trim();
    if (description.isEmpty()) {
      description = I18n.tr("Not available");
    }
    try {
      new IPRange(description, rangeStart, rangeEnd);
    } catch (IllegalArgumentException e) {
      return false;
    }
    return true;
  }

  private boolean isInvalidIPAddress(String potentialIPAddress, IPAddressFormat format) {
    if (potentialIPAddress == null || potentialIPAddress.isEmpty()) {
      return true;
    }
    Pattern pattern = format == IPAddressFormat.IPV4 ? IPV4_PATTERN : IPV6_PATTERN;
    return !pattern.matcher(potentialIPAddress).find();
  }

  private enum IPAddressFormat {
    IPV4,
    IPV6
  }
}
