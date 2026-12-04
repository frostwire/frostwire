package com.limegroup.gnutella.gui;

import com.frostwire.service.MessageCallback;
import com.frostwire.service.Switch;
import javax.swing.*;

/** Displays messages to the user using the standard LimeWire messaging service classes. */
public class MessageHandler implements MessageCallback {
  /** Creats a new `MessageHandler` for displaying messages to the user. */
  public MessageHandler() {}

  // Inherit doc comment.
  /**
   * Shows an error dialog. Safe from any thread: the dialog is created later on the EDT with {@code
   * SwingUtilities.invokeLater}.
   *
   * @param messageKey i18n key (the English text) of the message, translated with {@code I18n.tr}
   */
  public void showError(final String messageKey) {
    SwingUtilities.invokeLater(() -> GUIMediator.showError(I18n.tr(messageKey)));
  }

  // Inherit doc comment.
  /**
   * Shows an error dialog that can be silenced. Safe from any thread: the dialog is created later
   * on the EDT.
   *
   * @param messageKey i18n key (the English text) of the message
   * @param ignore the switch that records and consults whether the user asked not to be shown this
   *     message again
   */
  public void showError(final String messageKey, final Switch ignore) {
    SwingUtilities.invokeLater(() -> GUIMediator.showError(I18n.tr(messageKey), ignore));
  }

  // Inherit doc comment.
  /**
   * Shows an informational dialog. Safe from any thread: the dialog is created later on the EDT.
   *
   * @param messageKey i18n key (the English text) of the message
   */
  public void showMessage(final String messageKey) {
    SwingUtilities.invokeLater(() -> GUIMediator.showMessage(I18n.tr(messageKey)));
  }

  // Inherit doc comment.
  /**
   * Shows an informational dialog that can be silenced. Safe from any thread: the dialog is created
   * later on the EDT.
   *
   * @param messageKey i18n key (the English text) of the message
   * @param ignore the switch that records and consults whether the user asked not to be shown this
   *     message again
   */
  public void showMessage(final String messageKey, final Switch ignore) {
    SwingUtilities.invokeLater(() -> GUIMediator.showMessage(I18n.tr(messageKey), ignore));
  }

  /**
   * Shows an error dialog whose message is a translated format string. Safe from any thread: the
   * dialog is created later on the EDT.
   *
   * @param errorKey i18n key (the English text) of the message, with {@code {0}}-style placeholders
   * @param args values substituted into the placeholders
   */
  public void showFormattedError(final String errorKey, final Object... args) {
    SwingUtilities.invokeLater(() -> GUIMediator.showError(I18n.tr(errorKey, args)));
  }

  /**
   * Shows a silenceable error dialog whose message is a translated format string. Safe from any
   * thread: the dialog is created later on the EDT.
   *
   * @param errorKey i18n key (the English text) of the message, with {@code {0}}-style placeholders
   * @param ignore the switch that records and consults whether the user asked not to be shown this
   *     message again
   * @param args values substituted into the placeholders
   */
  public void showFormattedError(final String errorKey, final Switch ignore, final Object... args) {
    SwingUtilities.invokeLater(() -> GUIMediator.showError(I18n.tr(errorKey, args), ignore));
  }

  /**
   * Shows an informational dialog whose message is a translated format string. Safe from any
   * thread: the dialog is created later on the EDT.
   *
   * @param messageKey i18n key (the English text) of the message, with {@code {0}}-style
   *     placeholders
   * @param args values substituted into the placeholders
   */
  public void showFormattedMessage(final String messageKey, final Object... args) {
    SwingUtilities.invokeLater(() -> GUIMediator.showMessage(I18n.tr(messageKey, args)));
  }

  /**
   * Shows a silenceable informational dialog whose message is a translated format string. Safe from
   * any thread: the dialog is created later on the EDT.
   *
   * @param messageKey i18n key (the English text) of the message, with {@code {0}}-style
   *     placeholders
   * @param ignore the switch that records and consults whether the user asked not to be shown this
   *     message again
   * @param args values substituted into the placeholders
   */
  public void showFormattedMessage(
      final String messageKey, final Switch ignore, final Object... args) {
    SwingUtilities.invokeLater(() -> GUIMediator.showMessage(I18n.tr(messageKey, args), ignore));
  }
}
