/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.adapters.menu;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.android.core.FWFileDescriptor;
import com.frostwire.android.gui.Librarian;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.MenuAction;
import org.apache.commons.io.FilenameUtils;

/**
 * Menu action that renames a library file through a text input dialog. Names containing any of the
 * characters {@code | \ ? * < " : >} are rejected with a message. On success the descriptor's path
 * and title are updated after {@code Librarian} renames the file.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class RenameFileMenuAction extends MenuAction {
  private final FWFileDescriptor fd;

  private final AbstractDialog.OnDialogClickListener dialogClickListener;

  /**
   * Creates the action without a result listener.
   *
   * @param context context used for the menu entry
   * @param fd the file to rename; its path and title are updated in place on success
   */
  public RenameFileMenuAction(Context context, FWFileDescriptor fd) {
    this(context, fd, null);
  }

  /**
   * Creates the action.
   *
   * @param context context used for the menu entry
   * @param fd the file to rename; its path and title are updated in place on success
   * @param clickListener optional listener told the new name and 1 (OK) or 0 (cancel) when the
   *     dialog is answered; may be null
   */
  public RenameFileMenuAction(
      Context context, FWFileDescriptor fd, AbstractDialog.OnDialogClickListener clickListener) {
    super(
        context,
        R.drawable.contextmenu_icon_rename,
        R.string.rename,
        UIUtils.getAppIconPrimaryColor(context));
    this.fd = fd;
    this.dialogClickListener = clickListener;
  }

  @Override
  public void onClick(Context context) {
    showRenameFileDialog();
  }

  private void showRenameFileDialog() {
    RenameFileMenuActionDialog.renameAction = this;
    RenameFileMenuActionDialog.newInstance(getFilePath(), dialogClickListener)
        .show(getFragmentManager());
  }

  private boolean isValidFileName(String newFileName) {
    final String[] reservedChars = {"|", "\\", "?", "*", "<", "\"", ":", ">"};
    for (String c : reservedChars) {
      if (newFileName.contains(c)) {
        return false;
      }
    }
    return true;
  }

  private void renameFile(String newFileName) {
    Context context = getContext();
    if (context == null) {
      return;
    }
    if (isValidFileName(newFileName)) {
      fd.filePath = Librarian.instance().renameFile(context, fd, newFileName);
      fd.title = FilenameUtils.getBaseName(newFileName);
    } else {
      UIUtils.showLongMessage(context, R.string.invalid_filename);
    }
  }

  /** Returns the descriptor's current file path, which changes after a successful rename. */
  public String getFilePath() {
    return fd.filePath;
  }

  /**
   * Dialog with a text input pre-filled with the file's base name. The action that renders it is
   * kept in a static field, so a dialog re-created after process death can no longer rename (it
   * dismisses without effect).
   */
  @SuppressWarnings("WeakerAccess")
  public static class RenameFileMenuActionDialog extends AbstractDialog {
    private static RenameFileMenuAction renameAction;
    private String filePath;

    /**
     * Creates the dialog.
     *
     * @param filePath path of the file being renamed, used to pre-fill the base name
     * @param onDialogClickListener optional listener notified when the dialog is answered; may be
     *     null
     */
    public static RenameFileMenuActionDialog newInstance(
        String filePath, AbstractDialog.OnDialogClickListener onDialogClickListener) {
      RenameFileMenuActionDialog dlg = new RenameFileMenuActionDialog();
      if (onDialogClickListener != null) {
        dlg.setOnDialogClickListener(onDialogClickListener);
      }
      dlg.filePath = filePath; // bad design having non empty constructors
      // no time to refactor now
      return dlg;
    }

    /**
     * Public no-argument constructor required by the FragmentManager; use {@link #newInstance} to
     * supply the path.
     */
    public RenameFileMenuActionDialog() {
      super(R.layout.dialog_default_input);
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
      if (filePath != null) {
        outState.putString("filePath", filePath);
      }
      super.onSaveInstanceState(outState);
    }

    @Override
    protected void initComponents(Dialog dlg, Bundle savedInstanceState) {
      if (savedInstanceState == null && filePath != null) {
        savedInstanceState = new Bundle();
        savedInstanceState.putString("filePath", filePath);
      } else if (savedInstanceState != null && filePath == null) {
        filePath = savedInstanceState.getString("filePath");
      }
      TextView title = findView(dlg, R.id.dialog_default_input_title);
      title.setText(R.string.rename);
      String name = FilenameUtils.getBaseName(filePath);
      EditText input = findView(dlg, R.id.dialog_default_input_text);
      input.setText(name);
      input.selectAll();
      Button yesButton = findView(dlg, R.id.dialog_default_input_button_yes);
      yesButton.setText(android.R.string.ok);
      Button noButton = findView(dlg, R.id.dialog_default_input_button_no);
      noButton.setText(R.string.cancel);
      yesButton.setOnClickListener(new ButtonOnClickListener(this, true));
      noButton.setOnClickListener(new ButtonOnClickListener(this, false));
    }

    /**
     * Takes the text typed by the user, asks the owning action to rename the file with it, and
     * dismisses the dialog. Main thread (button handler).
     *
     * @return the name the user typed, possibly invalid or unchanged
     */
    public String rename() {
      EditText input = findView(getDialog(), R.id.dialog_default_input_text);
      String newFileName = input.getText().toString();
      if (RenameFileMenuActionDialog.renameAction != null) {
        RenameFileMenuActionDialog.renameAction.renameFile(newFileName);
      }
      dismiss();
      return newFileName;
    }
  }

  private static class ButtonOnClickListener implements View.OnClickListener {
    private final RenameFileMenuActionDialog newRenameFileDialog;
    private final boolean rename;

    ButtonOnClickListener(RenameFileMenuActionDialog newRenameFileDialog, boolean rename) {
      this.newRenameFileDialog = newRenameFileDialog;
      this.rename = rename;
    }

    @Override
    public void onClick(View view) {
      String newFileName = null;
      if (!rename) {
        newRenameFileDialog.dismiss();
      } else {
        newFileName = newRenameFileDialog.rename();
      }
      if (newRenameFileDialog.getOnDialogClickListener() != null) {
        newRenameFileDialog.getOnDialogClickListener().onDialogClick(newFileName, rename ? 1 : 0);
      }
    }
  }
}
