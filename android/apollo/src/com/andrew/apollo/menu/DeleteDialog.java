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

package com.andrew.apollo.menu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.fragment.app.DialogFragment;
import com.andrew.apollo.Config;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;

/**
 * Alert dialog used to delete tracks.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public final class DeleteDialog extends DialogFragment {

  /**
   * Notified after the tracks were deleted. The host activity is called when it implements this
   * interface, then the callback set with {@link DeleteDialog#setOnDeleteCallback}.
   */
  public interface DeleteDialogCallback {
    /**
     * Called once the tracks were deleted.
     *
     * @param id the MediaStore ids of the deleted tracks
     */
    void onDelete(long[] id);
  }

  /**
   * Callback that runs on the main thread once the deletion is certain (on Android 11 and later,
   * after the user allows Android's own delete request), before the files and their playlist,
   * recent and favorite entries are cleaned up. Lets the caller drop the rows right away.
   */
  public interface DeleteDialogPreDeleteCallback {
    /**
     * Called once the deletion is certain, before the files are cleaned up.
     *
     * @param id the MediaStore ids about to be deleted
     */
    void onDeleteConfirmed(long[] id);
  }

  /** The item(s) to delete */
  private long[] mItemList;

  private DeleteDialogCallback onDeleteCallback;
  private DeleteDialogPreDeleteCallback preDeleteCallback;

  /**
   * Empty constructor required by the fragment framework; use {@link #newInstance(String, long[],
   * String)}.
   */
  public DeleteDialog() {}

  /**
   * Creates a confirmation dialog for deleting audio files.
   *
   * @param title name of the artist, album or song being deleted, stored under {@code Config.NAME}
   * @param items MediaStore ids of the tracks to delete
   * @param key cache key stored with the arguments, used to remove the items from the image cache
   * @return a new dialog with its arguments set
   */
  public static DeleteDialog newInstance(final String title, final long[] items, final String key) {
    final DeleteDialog frag = new DeleteDialog();
    final Bundle args = new Bundle();
    args.putString(Config.NAME, title);
    args.putLongArray("items", items);
    args.putString("cachekey", key);
    frag.setArguments(args);
    return frag;
  }

  /**
   * Sets the callback run on the main thread after the tracks were deleted.
   *
   * @param callback the callback, may be null
   * @return this dialog, for chaining
   */
  public DeleteDialog setOnDeleteCallback(DeleteDialogCallback callback) {
    onDeleteCallback = callback;
    return this;
  }

  /**
   * Sets the callback run on the main thread once the deletion is confirmed, so a screen can drop
   * the rows early; a cancelled system request never calls it.
   *
   * @param callback the callback, may be null
   * @return this dialog, for chaining
   */
  public DeleteDialog setOnDeleteConfirmedCallback(DeleteDialogPreDeleteCallback callback) {
    preDeleteCallback = callback;
    return this;
  }

  @Override
  public Dialog onCreateDialog(final Bundle savedInstanceState) {

    final Bundle arguments = getArguments();
    // Get the track(s) to delete
    mItemList = arguments.getLongArray("items");

    final AlertDialog.Builder apolloDeleteFilesDialog = new AlertDialog.Builder(getActivity());
    LayoutInflater inflater = LayoutInflater.from(getActivity());
    final View inflater2 = inflater.inflate(R.layout.dialog_default, null);
    apolloDeleteFilesDialog.setView(inflater2);

    final TextView dialogTitle = inflater2.findViewById(R.id.dialog_default_title);
    dialogTitle.setText(R.string.delete_files_title);

    TextView text = inflater2.findViewById(R.id.dialog_default_text);
    text.setText(R.string.are_you_sure_delete_files_text);

    Button noButton = inflater2.findViewById(R.id.dialog_default_button_no);
    noButton.setText(R.string.cancel);

    Button yesButton = inflater2.findViewById(R.id.dialog_default_button_yes);
    yesButton.setText(R.string.delete);

    noButton.setOnClickListener(new NegativeButtonOnClickListener());
    yesButton.setOnClickListener(new PositiveButtonOnClickListener());

    return apolloDeleteFilesDialog.create();
  }

  private class NegativeButtonOnClickListener implements View.OnClickListener {
    @Override
    public void onClick(View view) {
      dismiss();
    }
  }

  private class PositiveButtonOnClickListener implements View.OnClickListener {

    private final Bundle arguments;
    private final String key;

    PositiveButtonOnClickListener() {
      arguments = getArguments();
      key = arguments.getString("cachekey");
    }

    @Override
    public void onClick(View view) {
      final Activity activityRef = getActivity();
      final long[] deletedIds = mItemList;
      final DeleteDialogPreDeleteCallback confirmedCallback = preDeleteCallback;
      // Runs once the delete is certain, after Android's own confirmation on 11+, so a cancelled
      // delete leaves the rows in place.
      final Runnable onConfirmed =
          confirmedCallback != null ? () -> confirmedCallback.onDeleteConfirmed(deletedIds) : null;
      final DeleteDialogCallback deletedCallback = onDeleteCallback;
      final Runnable onDeleted =
          () -> {
            if (activityRef instanceof DeleteDialogCallback) {
              ((DeleteDialogCallback) activityRef).onDelete(deletedIds);
            }
            if (deletedCallback != null) {
              deletedCallback.onDelete(deletedIds);
            }
          };
      if (activityRef != null) {
        MusicUtils.deleteTracks(activityRef, deletedIds, false, onConfirmed, onDeleted);
      } else {
        MusicUtils.deleteTracks(getContext(), deletedIds);
      }

      dismiss();
    }
  }
}
