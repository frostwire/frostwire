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

package com.frostwire.android.gui.views;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.IdRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import com.frostwire.android.R;

/** AbstractDialog updated for AndroidX compatibility. */
public abstract class AbstractDialog extends DialogFragment {

  /**
   * Fragment tag this dialog is shown with, computed once from the class name by {@link
   * #getSuggestedTAG(Class)}.
   */
  protected final String tag;

  private final int layoutResId;

  private OnDialogClickListener onDialogClickListener;

  /**
   * Creates the dialog fragment. Its tag is derived from the subclass name with {@link
   * #getSuggestedTAG(Class)} and the default dialog theme is applied.
   *
   * @param layoutResId layout resource set as the dialog's content view in {@code onCreateDialog}
   */
  public AbstractDialog(@LayoutRes int layoutResId) {
    this.tag = getSuggestedTAG(getClass());
    this.layoutResId = layoutResId;
    setStyle(DialogFragment.STYLE_NORMAL, R.style.DefaultDialogTheme);
  }

  @Override
  public void onAttach(@NonNull Context context) {
    super.onAttach(context);
    if (context instanceof OnDialogClickListener && onDialogClickListener == null) {
      onDialogClickListener = (OnDialogClickListener) context;
    }
  }

  @NonNull
  @Override
  public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
    Dialog dialog = super.onCreateDialog(savedInstanceState);
    dialog.requestWindowFeature(DialogFragment.STYLE_NORMAL);
    dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    dialog
        .getWindow()
        .setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    dialog.setContentView(layoutResId);
    initComponents(dialog, savedInstanceState);
    return dialog;
  }

  /**
   * Shows the dialog using {@link #tag} as its fragment tag. Must be called on the main thread.
   *
   * @param manager fragment manager that hosts the dialog
   */
  public void show(FragmentManager manager) {
    super.show(manager, tag);
  }

  /**
   * Called from {@code onCreateDialog} after the layout has been set as the content view;
   * subclasses find and set up their views here.
   *
   * @param dialog the dialog just created
   * @param savedInstanceState the saved state passed to {@code onCreateDialog}, or null
   */
  protected abstract void initComponents(Dialog dialog, Bundle savedInstanceState);

  /**
   * Looks up a view of the dialog's content by id.
   *
   * @param dialog the dialog to search
   * @param id id of the view
   * @return the view, or null if the dialog has no such view
   */
  protected final <T extends View> T findView(Dialog dialog, @IdRes int id) {
    return dialog.findViewById(id);
  }

  /**
   * Reports a click to the {@link OnDialogClickListener}, if there is one. The listener is the one
   * set with {@link #setOnDialogClickListener}, or else the host that implements it when the dialog
   * was attached.
   *
   * @param tag tag identifying the dialog
   * @param which identifier of the clicked button, defined by the subclass
   */
  protected void performDialogClick(String tag, int which) {
    if (onDialogClickListener != null) {
      onDialogClickListener.onDialogClick(tag, which);
    }
  }

  /**
   * Receives the clicks reported by {@link AbstractDialog#performDialogClick(String, int)}. An
   * activity that implements it is picked up automatically when the dialog is attached.
   */
  public interface OnDialogClickListener {
    /**
     * Called when a button of a dialog is clicked.
     *
     * @param tag tag of the dialog that reported the click
     * @param which identifier of the clicked button, as defined by the dialog
     */
    void onDialogClick(String tag, int which);
  }

  private void dispatchDialogClickSafe(Object obj, String tag, int which) {
    if (obj instanceof OnDialogClickListener) {
      ((OnDialogClickListener) obj).onDialogClick(tag, which);
    }
  }

  /**
   * Sets the listener that receives the dialog's clicks, replacing the one inherited from the
   * attached host.
   *
   * @param onDialogClickListener the listener, or null to drop it
   */
  public void setOnDialogClickListener(OnDialogClickListener onDialogClickListener) {
    this.onDialogClickListener = onDialogClickListener;
  }

  /** Returns the listener that receives the dialog's clicks, or null if there is none. */
  public OnDialogClickListener getOnDialogClickListener() {
    return this.onDialogClickListener;
  }

  /**
   * Builds a fragment tag from a class name: the simple name in upper case with an underscore
   * before every upper-case letter but the first, for example {@code EditTextDialog} becomes {@code
   * EDIT_TEXT_DIALOG}.
   *
   * @param clazz class to derive the tag from
   * @return the tag
   */
  public static String getSuggestedTAG(Class<?> clazz) {
    StringBuilder sb = new StringBuilder();
    char[] className = clazz.getSimpleName().toCharArray();
    for (int i = 0; i < className.length; i++) {
      char c = className[i];
      if (i > 0 && Character.isUpperCase(c)) {
        sb.append('_');
        sb.append(Character.toUpperCase(c));
      } else {
        sb.append(Character.toUpperCase(c));
      }
    }
    return sb.toString();
  }
}
