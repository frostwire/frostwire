/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.frostwire.android.R;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.MenuAction;

/**
 * Context-menu action base class that asks the user to confirm deleting files before anything is
 * removed. Clicking it shows a {@link DeleteFileMenuActionDialog}; only when the user presses the
 * delete button is {@link #onDeleteClicked()} invoked, and an optional click listener is told the
 * outcome (1 for delete, 0 for cancel).
 *
 * @author aldenml
 * @author gubatron
 * @author marcelinkaaa Created on 4/6/18.
 */
public abstract class AbstractDeleteFilesMenuAction extends MenuAction {
  private final AbstractDialog.OnDialogClickListener onDialogClickListener;

  AbstractDeleteFilesMenuAction(
      final Context context,
      final int imageId,
      final int textId,
      AbstractDialog.OnDialogClickListener onDialogClickListener) {
    super(context, imageId, textId, UIUtils.getAppIconPrimaryColor(context));
    this.onDialogClickListener = onDialogClickListener;
  }

  /**
   * Performs the actual deletion. Called from the confirmation dialog's button click handler, that
   * is on the main thread, only after the user confirmed; subclasses should move slow file work off
   * the main thread.
   */
  protected abstract void onDeleteClicked();

  @Override
  public void onClick(Context context) {
    showDeleteFilesDialog();
  }

  private AbstractDialog.OnDialogClickListener getOnDialogClickListener() {
    return onDialogClickListener;
  }

  private void showDeleteFilesDialog() {
    DeleteFileMenuActionDialog.newInstance(this, onDialogClickListener).show(getFragmentManager());
  }

  /**
   * Confirmation dialog ("are you sure you want to delete these files?") shown by {@link
   * AbstractDeleteFilesMenuAction}. It keeps its action in an instance field, so a copy re-created
   * by the FragmentManager after process death has no action and dismisses itself.
   */
  @SuppressWarnings("WeakerAccess")
  public static class DeleteFileMenuActionDialog extends AbstractDialog {
    // Per instance, not static: the FragmentManager re-creates this dialog with the no-arg
    // constructor, and after process death a static is null (frostwire/frostwire#1381).
    private AbstractDeleteFilesMenuAction action;

    /**
     * Creates the confirmation dialog for the given action.
     *
     * @param action the action whose {@code onDeleteClicked()} runs if the user confirms
     * @param onDialogClickListener optional listener notified with 1 (delete) or 0 (cancel) when
     *     the dialog is answered; may be null
     */
    public static DeleteFileMenuActionDialog newInstance(
        AbstractDeleteFilesMenuAction action,
        AbstractDialog.OnDialogClickListener onDialogClickListener) {
      DeleteFileMenuActionDialog deleteFileMenuActionDialog = new DeleteFileMenuActionDialog();
      deleteFileMenuActionDialog.action = action;
      if (onDialogClickListener != null) {
        deleteFileMenuActionDialog.setOnDialogClickListener(onDialogClickListener);
      }
      return deleteFileMenuActionDialog;
    }

    /**
     * Public no-argument constructor required so the FragmentManager can re-create the dialog;
     * instances created this way have no action and dismiss themselves. Use {@link #newInstance}
     * instead.
     */
    public DeleteFileMenuActionDialog() {
      super(R.layout.dialog_default);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      if (action == null) {
        // Re-created from saved state: the files to delete can't be saved, so there is nothing to
        // do.
        setShowsDialog(false);
        dismissAllowingStateLoss();
      }
    }

    @Override
    protected void initComponents(Dialog dlg, Bundle savedInstanceState) {
      TextView title = dlg.findViewById(R.id.dialog_default_title);
      title.setText(R.string.delete_files);
      TextView text = dlg.findViewById(R.id.dialog_default_text);
      text.setText(R.string.are_you_sure_delete_files);
      Button noButton = dlg.findViewById(R.id.dialog_default_button_no);
      noButton.setText(R.string.cancel);
      Button yesButton = dlg.findViewById(R.id.dialog_default_button_yes);
      yesButton.setText(R.string.delete);
      noButton.setOnClickListener(new ButtonOnClickListener(action, dlg, false));
      yesButton.setOnClickListener(new ButtonOnClickListener(action, dlg, true));
    }
  }

  private static final class ButtonOnClickListener implements View.OnClickListener {

    private final AbstractDeleteFilesMenuAction action;
    private final Dialog newDeleteFilesDialog;
    private final boolean delete;

    ButtonOnClickListener(
        AbstractDeleteFilesMenuAction action, Dialog newDeleteFilesDialog, boolean delete) {
      this.action = action;
      this.newDeleteFilesDialog = newDeleteFilesDialog;
      this.delete = delete;
    }

    @Override
    public void onClick(View view) {
      if (delete) {
        action.onDeleteClicked();
      }
      newDeleteFilesDialog.dismiss();
      if (action.getOnDialogClickListener() != null) {
        action.getOnDialogClickListener().onDialogClick(null, delete ? 1 : 0);
      }
    }
  }
}
