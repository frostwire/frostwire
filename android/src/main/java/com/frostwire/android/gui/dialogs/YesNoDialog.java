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

package com.frostwire.android.gui.dialogs;

import android.app.Dialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.android.gui.views.AbstractDialog;

/**
 * Simple confirmation dialog with a title, a message and yes and no buttons. Clicks are reported to
 * the host's dialog click listener with the id given at creation and {@code Dialog.BUTTON_POSITIVE}
 * or {@code BUTTON_NEGATIVE}.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class YesNoDialog extends AbstractDialog {
  /**
   * Flag bit for the {@code dialogFlags} argument: dismiss the dialog before reporting the yes
   * click instead of after, so the handler can start long work with the dialog already gone.
   */
  public static final byte FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK = 0x1;

  private static final String ID_KEY = "id";
  private static final String TITLE_KEY = "title";
  private static final String MESSAGE_ID_KEY = "messageId";
  private static final String MESSAGE_STRING_KEY = "messageStr";
  private static final String YES_NO_DIALOG_FLAGS = "yesnodialog_flags";
  private String id;

  /** Fragment constructor; use {@link #newInstance} to build a usable dialog. */
  public YesNoDialog() {
    super(R.layout.dialog_default);
  }

  /**
   * Builds a dialog whose message is a string resource and that has no flags.
   *
   * @param id reported to the click listener as the dialog tag
   * @param titleId string resource of the title
   * @param messageId string resource of the message
   */
  public static YesNoDialog newInstance(String id, int titleId, int messageId) {
    return newInstance(id, titleId, messageId, (byte) 0x0);
  }

  /**
   * Builds a dialog whose message is a string resource.
   *
   * @param id reported to the click listener as the dialog tag
   * @param titleId string resource of the title
   * @param messageId string resource of the message
   * @param dialogFlags a combination of the {@code FLAG_*} constants
   */
  public static YesNoDialog newInstance(String id, int titleId, int messageId, byte dialogFlags) {
    YesNoDialog f = new YesNoDialog();
    Bundle args = new Bundle();
    args.putString(ID_KEY, id);
    args.putInt(TITLE_KEY, titleId);
    args.putInt(MESSAGE_ID_KEY, messageId);
    args.putString(MESSAGE_STRING_KEY, null);
    args.putByte(YES_NO_DIALOG_FLAGS, dialogFlags);
    f.setArguments(args);
    return f;
  }

  /**
   * Builds a dialog with a literal message.
   *
   * @param id reported to the click listener as the dialog tag
   * @param titleId string resource of the title
   * @param message the message text
   * @param dialogFlags a combination of the {@code FLAG_*} constants
   */
  public static YesNoDialog newInstance(String id, int titleId, String message, byte dialogFlags) {
    YesNoDialog f = new YesNoDialog();
    Bundle args = new Bundle();
    args.putString(ID_KEY, id);
    args.putInt(TITLE_KEY, titleId);
    args.putInt(MESSAGE_ID_KEY, -1);
    args.putString(MESSAGE_STRING_KEY, message);
    args.putByte(YES_NO_DIALOG_FLAGS, dialogFlags);
    f.setArguments(args);
    return f;
  }

  @Override
  @SuppressWarnings(
      "deprecation") // android.R.string.yes/no deprecated API 35; no app-defined equivalent
  protected void initComponents(final Dialog dlg, Bundle savedInstanceState) {
    Bundle args = getArguments();

    id = args.getString(ID_KEY);

    int titleId = args.getInt(TITLE_KEY);
    int messageId = args.getInt(MESSAGE_ID_KEY);
    String messageStr = args.getString(MESSAGE_STRING_KEY);
    final byte flags = args.getByte(YES_NO_DIALOG_FLAGS);

    dlg.setContentView(R.layout.dialog_default);

    TextView defaultDialogTitle = findView(dlg, R.id.dialog_default_title);
    defaultDialogTitle.setText(titleId);

    TextView defaultDialogText = findView(dlg, R.id.dialog_default_text);
    if (messageId != -1 && messageStr == null) {
      defaultDialogText.setText(messageId);
    } else if (messageStr != null && messageId == -1) {
      defaultDialogText.setText(messageStr);
    }

    Button buttonYes = findView(dlg, R.id.dialog_default_button_yes);
    buttonYes.setText(android.R.string.yes);
    buttonYes.setOnClickListener(
        v -> {
          if ((flags & FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK)
              == FLAG_DISMISS_ON_OK_BEFORE_PERFORM_DIALOG_CLICK) {
            dlg.dismiss();
          }
          performDialogClick(id, Dialog.BUTTON_POSITIVE);
        });

    Button buttonNo = findView(dlg, R.id.dialog_default_button_no);
    buttonNo.setText(android.R.string.no);
    buttonNo.setOnClickListener(
        v -> {
          dlg.dismiss();
          performDialogClick(id, Dialog.BUTTON_NEGATIVE);
        });
  }

  @Override
  protected void performDialogClick(String tag, int which) {
    super.performDialogClick(id, which);
  }
}
