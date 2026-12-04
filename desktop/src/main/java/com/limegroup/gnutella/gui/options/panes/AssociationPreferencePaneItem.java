package com.limegroup.gnutella.gui.options.panes;

import com.limegroup.gnutella.gui.DialogOption;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.shell.FrostAssociations;
import com.limegroup.gnutella.gui.shell.LimeAssociationOption;
import com.limegroup.gnutella.gui.shell.ShellAssociationManager;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.QuestionsHandler;
import java.awt.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;

/**
 * This class defines the panel in the options window that allows the user to choose if FrostWire
 * should open magnet: links and .torrent files.
 */
public final class AssociationPreferencePaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Links and File Types");
  private static final String LABEL =
      I18n.tr(
          "You can use FrostWire to open certain filetypes and protocols. You can also instruct FrostWire to always regain these associations if another program takes them.");

  /**
   * Whether each association was ours when last read or applied; compared with the check boxes
   * instead of reading the registry on the EDT. Empty until the first read arrives.
   */
  private Map<LimeAssociationOption, Boolean> registered = Map.of();

  private final Map<JCheckBox, LimeAssociationOption> associations = new HashMap<>();

  /** Check box to check associations on startup. */
  private final JRadioButton always;

  private final JRadioButton never;
  private final JRadioButton ask;

  /** The constructor constructs all of the elements of this `AbstractPaneItem`. */
  public AssociationPreferencePaneItem() {
    super(TITLE, LABEL);
    Iterable<LimeAssociationOption> options = FrostAssociations.getSupportedAssociations();
    JPanel panel = new JPanel(new GridBagLayout());
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.anchor = GridBagConstraints.NORTHWEST;
    gbc.fill = GridBagConstraints.NONE;
    gbc.gridwidth = GridBagConstraints.REMAINDER;
    gbc.insets = new Insets(5, 0, 2, 0);
    panel.add(new JLabel(I18n.tr("Use FrostWire for...")), gbc);
    gbc.insets = new Insets(1, 4, 1, 0);
    for (LimeAssociationOption option : options) {
      JCheckBox box = new JCheckBox(option.getDescription());
      associations.put(box, option);
      panel.add(box, gbc);
    }
    gbc.insets = new Insets(9, 0, 2, 0);
    panel.add(
        new JLabel(I18n.tr("What should FrostWire do with the selected associations on startup?")),
        gbc);
    int value = QuestionsHandler.GRAB_ASSOCIATIONS.getValue();
    always =
        new JRadioButton(
            I18n.tr("Always take the selected associations."), value == DialogOption.YES.toInt());
    never =
        new JRadioButton(
            I18n.tr("Ignore all missing associations."), value == DialogOption.NO.toInt());
    ask =
        new JRadioButton(
            I18n.tr("Ask me what to do when an association is missing."),
            DialogOption.parseInt(value) != DialogOption.YES
                && DialogOption.parseInt(value) != DialogOption.NO);
    ButtonGroup grabGroup = new ButtonGroup();
    grabGroup.add(always);
    grabGroup.add(ask);
    grabGroup.add(never);
    gbc.insets = new Insets(1, 4, 1, 0);
    panel.add(always, gbc);
    panel.add(ask, gbc);
    panel.add(never, gbc);
    gbc.weightx = 1;
    gbc.weighty = 1;
    gbc.fill = GridBagConstraints.BOTH;
    gbc.insets = new Insets(0, 0, 0, 0);
    gbc.gridheight = GridBagConstraints.REMAINDER;
    panel.add(Box.createGlue(), gbc);
    add(panel);
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>Sets the options for the fields in this `PaneItem` when the window is shown.
   */
  public void initOptions() {
    // Whether each association is ours is a registry read: snapshot it off the EDT and show it when
    // it arrives (frostwire/frostwire#1378).
    List<LimeAssociationOption> options = new ArrayList<>(associations.values());
    BackgroundQueuedExecutorService.schedule(
        () -> {
          Map<LimeAssociationOption, Boolean> states =
              ShellAssociationManager.registeredStates(options);
          GUIMediator.safeInvokeLater(
              () -> {
                registered = states;
                for (Map.Entry<JCheckBox, LimeAssociationOption> entry : associations.entrySet()) {
                  Boolean ours = states.get(entry.getValue());
                  if (ours != null) entry.getKey().setSelected(ours);
                }
              });
        });
    DialogOption choice = DialogOption.parseInt(QuestionsHandler.GRAB_ASSOCIATIONS.getValue());
    switch (choice) {
      case YES:
        always.setSelected(true);
        break;
      case NO:
        never.setSelected(true);
        break;
      default:
        ask.setSelected(true);
    }
  }

  /**
   * Defines the abstract method in `AbstractPaneItem`.
   *
   * <p>Applies the options currently set in this window, displaying an error message to the user if
   * a setting could not be applied.
   */
  public boolean applyOptions() {
    Map<LimeAssociationOption, Boolean> choices = new HashMap<>();
    for (Map.Entry<JCheckBox, LimeAssociationOption> entry : associations.entrySet()) {
      choices.put(entry.getValue(), entry.getKey().isSelected());
    }
    ShellAssociationManager.applyChoices(choices, BackgroundQueuedExecutorService::schedule);
    registered = choices;
    DialogOption value = DialogOption.INVALID;
    if (always.isSelected()) value = DialogOption.YES;
    else if (never.isSelected()) value = DialogOption.NO;
    QuestionsHandler.GRAB_ASSOCIATIONS.setValue(value.toInt());
    return false;
  }

  /**
   * Returns whether a file-association checkbox differs from what the operating system currently
   * reports as registered to FrostWire, or the always/ask/never choice differs from the saved
   * {@code GRAB_ASSOCIATIONS} answer.
   *
   * <p>Associations whose registered state has not been read back yet (see {@link #initOptions()})
   * are ignored.
   */
  public boolean isDirty() {
    for (Map.Entry<JCheckBox, LimeAssociationOption> option : associations.entrySet()) {
      Boolean ours = registered.get(option.getValue());
      if (ours != null && option.getKey().isSelected() != ours) return true;
    }
    switch (DialogOption.parseInt(QuestionsHandler.GRAB_ASSOCIATIONS.getValue())) {
      case YES:
        return !always.isSelected();
      case NO:
        return !never.isSelected();
      default:
        return !ask.isSelected();
    }
  }
}
