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
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.frostwire.android.R;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.adapters.TransferListAdapter;
import com.frostwire.android.gui.fragments.TransfersFragment;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.MenuAction;
import com.frostwire.android.gui.views.TimerObserver;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.HttpDownload;
import com.frostwire.transfers.Transfer;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;

/**
 * Context-menu action that cancels (or clears, when complete) a transfer after a confirmation
 * dialog. On confirmation the transfer is removed from the list adapter immediately on the main
 * thread for instant feedback, then paused and removed from the transfer manager on the MISC
 * handler thread, optionally deleting its data and torrent file.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public final class CancelMenuAction extends MenuAction {
  private static final Logger LOG = Logger.getLogger(CancelMenuAction.class);

  private final Transfer transfer;
  private final boolean deleteData;
  private final boolean deleteTorrent;

  /**
   * Creates a cancel action for any transfer. The label is "clear" for a completed transfer,
   * otherwise "cancel", or "cancel and delete" when {@code deleteData} is set.
   *
   * @param context context used for the menu entry and dialog
   * @param transfer the transfer to cancel
   * @param deleteData true to also delete the downloaded data; the torrent file is deleted too in
   *     that case
   */
  public CancelMenuAction(Context context, Transfer transfer, boolean deleteData) {
    super(
        context,
        deleteData ? R.drawable.contextmenu_icon_trash : R.drawable.contextmenu_icon_stop_transfer,
        deleteData
            ? R.string.cancel_delete_menu_action
            : (transfer.isComplete()) ? R.string.clear_complete : R.string.cancel_menu_action,
        UIUtils.getAppIconPrimaryColor(context));
    this.transfer = transfer;
    this.deleteData = deleteData;
    this.deleteTorrent = deleteData;
  }

  /**
   * Creates a "remove torrent and data" action for a BitTorrent download, with independent control
   * over what is deleted.
   *
   * @param context context used for the menu entry and dialog
   * @param transfer the torrent download to remove
   * @param deleteTorrent true to also delete the {@code .torrent} file
   * @param deleteData true to also delete the downloaded data
   */
  public CancelMenuAction(
      Context context, BittorrentDownload transfer, boolean deleteTorrent, boolean deleteData) {
    super(
        context,
        deleteData ? R.drawable.contextmenu_icon_trash : R.drawable.contextmenu_icon_stop_transfer,
        R.string.remove_torrent_and_data,
        UIUtils.getAppIconPrimaryColor(context));
    this.transfer = transfer;
    this.deleteTorrent = deleteTorrent;
    this.deleteData = deleteData;
  }

  @Override
  public void onClick(final Context context) {
    CancelMenuActionDialog.newInstance(transfer, deleteData, deleteTorrent, this)
        . // Pass 'this' to access FragmentManager and Activity
        show(getFragmentManager());
  }

  private static void removeTransfer(
      Context context,
      Transfer transfer,
      boolean deleteTorrent,
      boolean deleteData,
      TimerObserver timerObserver) {
    // Pause the transfer FIRST to provide immediate visual feedback that we're working on it
    // This makes the UI show a state change (to PAUSED) before removal, better UX
    if (transfer instanceof UIBittorrentDownload) {
      UIBittorrentDownload bt = ((UIBittorrentDownload) transfer);
      if (!bt.isPaused()) {
        bt.pause();
      }
    }

    // CRITICAL: Remove from manager SYNCHRONOUSLY (quick operation, ~1-10ms)
    // This prevents onTime() from seeing it in TransferManager and adding it back to adapter
    // The adapter removal already happened in onClick() for instant visual feedback
    if (transfer instanceof UIBittorrentDownload) {
      ((UIBittorrentDownload) transfer).remove(Ref.weak(context), deleteTorrent, deleteData);
    } else {
      transfer.remove(deleteData);
    }
  }

  /**
   * Confirmation dialog shown by {@link CancelMenuAction}. State is kept in instance fields; a copy
   * re-created after process death has no transfer and dismisses itself.
   */
  public static class CancelMenuActionDialog extends AbstractDialog {
    // Per instance, not static: the FragmentManager re-creates this dialog with the no-arg
    // constructor, and after process death statics are null (frostwire/frostwire#1381).
    private Transfer transfer;
    private boolean deleteData;
    private boolean deleteTorrent;
    private MenuAction menuAction;

    /**
     * Creates the confirmation dialog.
     *
     * @param t the transfer to cancel
     * @param delete_data true to delete the downloaded data on confirmation
     * @param delete_torrent true to delete the torrent file on confirmation
     * @param action the owning menu action, used to reach the activity and fragment manager
     */
    public static CancelMenuActionDialog newInstance(
        Transfer t, boolean delete_data, boolean delete_torrent, MenuAction action) {
      CancelMenuActionDialog dialog = new CancelMenuActionDialog();
      dialog.transfer = t;
      dialog.deleteData = delete_data;
      dialog.deleteTorrent = delete_torrent;
      dialog.menuAction = action;
      return dialog;
    }

    /**
     * Public no-argument constructor required by the FragmentManager; a dialog created this way has
     * no transfer and dismisses itself. Use {@link #newInstance} instead.
     */
    public CancelMenuActionDialog() {
      super(R.layout.dialog_default);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      if (transfer == null) {
        // Re-created from saved state: a Transfer can't be saved, so there is nothing to cancel.
        setShowsDialog(false);
        dismissAllowingStateLoss();
      }
    }

    @Override
    protected void initComponents(Dialog dlg, Bundle savedInstanceState) {

      int yes_no_cancel_transfer_id = R.string.yes_no_cancel_transfer_question;
      if (transfer instanceof HttpDownload) {
        yes_no_cancel_transfer_id = R.string.yes_no_cancel_transfer_question_cloud;
      }

      TextView dialogTitle = findView(dlg, R.id.dialog_default_title);
      dialogTitle.setText(R.string.cancel_transfer);

      TextView dialogText = findView(dlg, R.id.dialog_default_text);
      dialogText.setText(
          (deleteData)
              ? R.string.yes_no_cancel_delete_transfer_question
              : yes_no_cancel_transfer_id);

      // Set the save button action
      Button noButton = findView(dlg, R.id.dialog_default_button_no);
      noButton.setText(R.string.cancel);
      Button yesButton = findView(dlg, R.id.dialog_default_button_yes);
      yesButton.setText(android.R.string.ok);

      noButton.setOnClickListener(new NegativeButtonOnClickListener(dlg));
      yesButton.setOnClickListener(
          new PositiveButtonOnClickListener(transfer, deleteTorrent, deleteData, dlg, menuAction));
    }
  }

  private static class NegativeButtonOnClickListener implements View.OnClickListener {
    private final Dialog dlg;

    NegativeButtonOnClickListener(Dialog newCancelMenuActionDialog) {
      dlg = newCancelMenuActionDialog;
    }

    @Override
    public void onClick(View view) {
      dlg.cancel();
      if (dlg.getContext() instanceof TimerObserver) {
        ((TimerObserver) dlg.getContext()).onTime();
      }
    }
  }

  private static class PositiveButtonOnClickListener implements View.OnClickListener {
    private final Transfer transfer;
    private final boolean deleteTorrent;
    private final boolean deleteData;
    private final Dialog dlg;
    private final MenuAction menuAction;

    PositiveButtonOnClickListener(
        Transfer transfer,
        boolean deleteTorrent,
        boolean deleteData,
        Dialog dialog,
        MenuAction action) {
      this.transfer = transfer;
      this.deleteTorrent = deleteTorrent;
      this.deleteData = deleteData;
      this.dlg = dialog;
      this.menuAction = action;
    }

    @Override
    public void onClick(View view) {
      // Get TransfersFragment reference on UI thread (where it's safe)
      TimerObserver timerObserver = null;
      if (menuAction != null && menuAction.getAppCompatActivity() instanceof MainActivity) {
        MainActivity activity = (MainActivity) menuAction.getAppCompatActivity();
        if (activity != null) {
          // Access the activity's direct reference to TransfersFragment
          try {
            // Try to get the transfers field directly from MainActivity
            // This is the safest way to access the fragment from the UI thread
            java.lang.reflect.Field transfersField =
                MainActivity.class.getDeclaredField("transfers");
            transfersField.setAccessible(true);
            Object transfersObj = transfersField.get(activity);
            if (transfersObj instanceof TransfersFragment) {
              timerObserver = (TransfersFragment) transfersObj;
            }
          } catch (Throwable ignored) {
            // Fallback: try finding by fragment ID
            try {
              Object fragmentObj =
                  activity
                      .getSupportFragmentManager()
                      .findFragmentById(R.id.activity_main_fragment_transfers);
              if (fragmentObj instanceof TransfersFragment) {
                timerObserver = (TransfersFragment) fragmentObj;
              }
            } catch (Throwable ignored2) {
            }
          }
        }
      }

      // CRITICAL: Remove from adapter IMMEDIATELY on UI thread for instant visual feedback
      // This happens before background removal, so user sees it disappear right away
      try {
        if (menuAction != null && menuAction.getAppCompatActivity() instanceof MainActivity) {
          MainActivity activity = (MainActivity) menuAction.getAppCompatActivity();
          if (activity != null) {
            java.lang.reflect.Field transfersField =
                MainActivity.class.getDeclaredField("transfers");
            transfersField.setAccessible(true);
            Object transfersObj = transfersField.get(activity);
            if (transfersObj instanceof TransfersFragment) {
              java.lang.reflect.Field adapterField =
                  TransfersFragment.class.getDeclaredField("adapter");
              adapterField.setAccessible(true);
              Object adapterObj = adapterField.get(transfersObj);
              if (adapterObj instanceof TransferListAdapter) {
                TransferListAdapter adapter = (TransferListAdapter) adapterObj;
                adapter.removeTransferItem(transfer);
              }
            }
          }
        }
      } catch (Throwable e) {
        LOG.error("Failed to remove transfer from adapter", e);
      }

      // Now remove from manager on background thread (synchronous, fast operation)
      // This must happen quickly before onTime() checks for the transfer
      TimerObserver finalTimerObserver = timerObserver;
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () ->
              removeTransfer(
                  dlg.getContext(), transfer, deleteTorrent, deleteData, finalTimerObserver));
      dlg.dismiss();
    }
  }
}
