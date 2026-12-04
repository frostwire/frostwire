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

package com.frostwire.android.gui.dialogs;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.ClickAdapter;
import com.frostwire.search.FileSearchResult;
import com.frostwire.util.Ref;
import java.io.Serializable;
import java.lang.ref.WeakReference;

/**
 * Asks the user to confirm starting a download, showing the result's name and size, with a checkbox
 * that controls the {@code PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG} preference. Pressing yes reports
 * {@code BUTTON_POSITIVE} to the dialog click listener under {@link #TAG}.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class NewTransferDialog extends AbstractDialog {

  /** Fragment tag, also the tag reported to the click listener. */
  public static final String TAG = getSuggestedTAG(NewTransferDialog.class);

  private static final String SEARCH_RESULT_DATA_KEY = "search_result_data";
  private static final String HIDE_CHECK_SHOW_KEY = "hide_check_show";

  /** Fragment constructor; use {@link #newInstance} to build a usable dialog. */
  public NewTransferDialog() {
    super(R.layout.dialog_default_checkbox);
  }

  /**
   * Weak reference to the search result being confirmed, set by {@link #newInstance} so the click
   * handler can retrieve it. May be cleared by the garbage collector.
   */
  public static WeakReference<FileSearchResult> srRef;

  /**
   * Builds the dialog.
   *
   * @param sr the result about to be downloaded; its name and size are copied into the arguments
   * @param hideCheckShow true to hide the "show this dialog" checkbox
   * @param dialogClickListener receives the yes click
   */
  public static NewTransferDialog newInstance(
      FileSearchResult sr, boolean hideCheckShow, OnDialogClickListener dialogClickListener) {
    NewTransferDialog f = new NewTransferDialog();
    f.setOnDialogClickListener(dialogClickListener);

    Bundle args = new Bundle();
    srRef = Ref.weak(sr);
    args.putSerializable(SEARCH_RESULT_DATA_KEY, new SearchResultData(sr));
    args.putBoolean(HIDE_CHECK_SHOW_KEY, hideCheckShow);
    f.setArguments(args);

    return f;
  }

  @Override
  @SuppressWarnings(
      "deprecation") // android.R.string.yes/no deprecated API 35; no app-defined equivalent
  protected void initComponents(Dialog dlg, Bundle savedInstanceState) {

    Bundle args = getArguments();

    SearchResultData data = (SearchResultData) args.getSerializable(SEARCH_RESULT_DATA_KEY);
    boolean hideCheckShow = args.getBoolean(HIDE_CHECK_SHOW_KEY);

    dlg.setContentView(R.layout.dialog_default_checkbox);

    TextView dialogTitle = findView(dlg, R.id.dialog_default_checkbox_title);
    dialogTitle.setText(R.string.confirm_download);

    TextView dialogText = findView(dlg, R.id.dialog_default_checkbox_text);
    dialogText.setText(R.string.dialog_new_transfer_text_text);

    Context ctx = dlg.getContext();

    String sizeStr =
        data.getSize() > 0
            ? UIUtils.getBytesInHuman(data.getSize())
            : ctx.getString(R.string.size_unknown);

    TextView textQuestion = findView(dlg, R.id.dialog_default_checkbox_text);
    textQuestion.setText(
        dlg.getContext()
            .getString(R.string.dialog_new_transfer_text_text, data.getDisplayName(), sizeStr));

    DialogListener yes = new DialogListener(this, true);
    DialogListener no = new DialogListener(this, false);

    Button buttonYes = findView(dlg, R.id.dialog_default_checkbox_button_yes);
    buttonYes.setText(android.R.string.yes);
    buttonYes.setOnClickListener(yes);

    Button buttonNo = findView(dlg, R.id.dialog_default_checkbox_button_no);
    buttonNo.setText(android.R.string.no);
    buttonNo.setOnClickListener(no);

    CheckBox checkShow = findView(dlg, R.id.dialog_default_checkbox_show);
    checkShow.setChecked(
        ConfigurationManager.instance()
            .getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG));
    checkShow.setOnCheckedChangeListener(yes);

    if (hideCheckShow) {
      checkShow.setVisibility(View.GONE);
    }
  }

  private static final class DialogListener extends ClickAdapter<NewTransferDialog> {

    private final boolean positive;

    public DialogListener(NewTransferDialog owner, boolean positive) {
      super(owner);
      this.positive = positive;
    }

    @Override
    public void onClick(NewTransferDialog owner, View v) {
      if (positive) {
        // see SearchFragment::OnDialogClickListener::onDialogClick(tag,which)
        owner.performDialogClick(NewTransferDialog.TAG, Dialog.BUTTON_POSITIVE);
      }
      try {
        owner.dismiss();
      } catch (Throwable t) {
        // ignore possible IllegalStateException at
        // android.app.FragmentManagerImpl.checkStateLoss(FragmentManager.java:1411)
        // see https://github.com/frostwire/frostwire/issues/536 for related stacktrace
      }
    }

    @Override
    public void onCheckedChanged(
        NewTransferDialog owner, CompoundButton buttonView, boolean isChecked) {
      ConfigurationManager.instance()
          .setBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG, isChecked);
    }
  }

  private static final class SearchResultData implements Serializable {

    private final String displayName;
    private final long size;

    public SearchResultData(FileSearchResult sr) {
      this.displayName = sr.getDisplayName();
      this.size = sr.getSize();
    }

    public String getDisplayName() {
      return displayName;
    }

    public long getSize() {
      return size;
    }
  }
}
