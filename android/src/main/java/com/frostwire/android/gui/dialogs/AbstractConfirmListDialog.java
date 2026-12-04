/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Jose Molina (@votaguz), Marcelina Knitter (@marcelinkaaa)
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
import android.content.DialogInterface.OnCancelListener;
import android.os.Bundle;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.fragment.app.FragmentManager;
import com.frostwire.android.R;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.AbstractListAdapter;
import com.frostwire.util.Logger;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * This dialog should evolve to allow us for reuse on a number of situations in which you need a
 * dialog that needs to display a list view control.
 *
 * <p>This would be the simplest version, in the future it will have a text editor to filter the
 * contents of the list, and it will also support different modes of selection.
 *
 * <p>For now it just uses an adapter to display the contents of the model data.
 *
 * <p>It's up to the user to implement the adapter (hmm, perhaps that's where the selection mode
 * logic should be)
 *
 * @author aldenml
 * @author gubatron
 * @author votaguz
 * @author marcelinkaaa
 */
public abstract class AbstractConfirmListDialog<T> extends AbstractDialog
    implements AbstractListAdapter.OnItemCheckedListener<T> {

  private static final Logger LOG = Logger.getLogger(AbstractConfirmListDialog.class);

  static final String BUNDLE_KEY_CHECKED_OFFSETS = "checkedOffsets";
  static final String BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX = "lastSelectedRadioButtonIndex";

  private static final String BUNDLE_KEY_DIALOG_TITLE = "title";
  private static final String BUNDLE_KEY_DIALOG_TEXT = "dialogText";
  private static final String BUNDLE_KEY_LIST_DATA = "listData";
  private static final String BUNDLE_KEY_LIST_DATA_CACHE_KEY = "listDataCacheKey";
  private static final String BUNDLE_KEY_SELECTION_MODE = "selectionMode";

  // Static cache to store large JSON data outside of bundles to prevent
  // TransactionTooLargeException
  private static final Map<String, String> LIST_DATA_CACHE =
      Collections.synchronizedMap(new HashMap<>());

  /** TODOS: 1. Add an optional text filter control that will be connected to the adapter. */
  private CompoundButton.OnCheckedChangeListener selectAllCheckboxOnCheckedChangeListener;

  /** How the user picks items in the list; also decides the layout of each row. */
  public enum SelectionMode {
    /** No selection controls: every item is taken as accepted when the user confirms. */
    NO_SELECTION,
    /** One item at a time, picked with radio buttons. */
    SINGLE_SELECTION,
    /** Any number of items, picked with checkboxes, with a select-all checkbox. */
    MULTIPLE_SELECTION;

    /**
     * Converts an enum ordinal, as stored in the dialog arguments, back to the mode.
     *
     * @param n a {@code SelectionMode} ordinal
     * @return the matching mode, {@code NO_SELECTION} for any other value
     */
    public static SelectionMode fromInt(int n) {
      SelectionMode selectionMode = SelectionMode.NO_SELECTION;
      if (n == SelectionMode.MULTIPLE_SELECTION.ordinal()) {
        selectionMode = SelectionMode.MULTIPLE_SELECTION;
      } else if (n == SelectionMode.SINGLE_SELECTION.ordinal()) {
        selectionMode = SelectionMode.SINGLE_SELECTION;
      }
      return selectionMode;
    }
  }

  /** Fragment tag used when showing a confirm-list dialog. */
  protected static final String TAG = "confirm_list_dialog";

  private SelectionMode selectionMode;
  private Dialog dlg;
  private OnCancelListener onCancelListener;

  /**
   * Listener of the positive button, created by {@link #createOnYesListener()} when the dialog is
   * initialized or set with {@code setOnYesListener}.
   */
  protected OnClickListener onYesListener;

  private ConfirmListDialogDefaultAdapter<T> adapter;

  /**
   * Creates the listener of the positive (yes) button. It is called while the dialog's components
   * are initialized, and the button is only wired if the result is not null.
   *
   * @return the click listener, or null to leave the button without an action
   */
  protected abstract OnClickListener createOnYesListener();

  /** rebuilds list of objects from json and does listView.setAdapter(YourAdapter(theObjectList)) */
  public abstract List<T> deserializeData(String listDataInJSON);

  /**
   * Creates the dialog bound to the {@code dialog_confirm_list} layout. As with every fragment,
   * subclasses need a public no-argument constructor; their data goes in through {@link
   * #prepareArguments}.
   */
  public AbstractConfirmListDialog() {
    super(R.layout.dialog_confirm_list);
  }

  /**
   * Shows the dialog, catching and logging the failure that Android throws when the activity's
   * state was already saved ({@code IllegalStateException}), so the caller never crashes.
   *
   * @param manager the fragment manager of the host activity
   */
  public void show(FragmentManager manager) {
    try {
      super.show(manager);
    } catch (Throwable e) {
      // java.lang.IllegalStateException: Can not perform this action after onSaveInstanceState
      // TODO: this needs a refactor
      LOG.error("Error in show, review your logic", e);
    }
  }

  SelectionMode getSelectionMode() {
    return selectionMode;
  }

  void prepareArguments(
      int dialogIcon,
      String dialogTitle,
      String dialogText,
      String listDataInJSON,
      SelectionMode selectionMode) {
    Bundle bundle = new Bundle();
    bundle.putString(BUNDLE_KEY_DIALOG_TITLE, dialogTitle);
    bundle.putString(BUNDLE_KEY_DIALOG_TEXT, dialogText);

    // Store large JSON data in static cache instead of bundle to prevent
    // TransactionTooLargeException
    if (listDataInJSON != null) {
      String cacheKey = UUID.randomUUID().toString();
      LIST_DATA_CACHE.put(cacheKey, listDataInJSON);
      bundle.putString(BUNDLE_KEY_LIST_DATA_CACHE_KEY, cacheKey);
    }
    bundle.putInt(BUNDLE_KEY_SELECTION_MODE, selectionMode.ordinal());
    this.selectionMode = selectionMode;

    if (selectionMode == SelectionMode.SINGLE_SELECTION) {
      bundle.putInt(BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX, 0);
    }

    setArguments(bundle);
  }

  @Override
  protected void initComponents(Dialog dlg, Bundle savedInstanceState) {
    this.dlg = dlg;
    Bundle bundle = getArguments();
    String title = bundle.getString(BUNDLE_KEY_DIALOG_TITLE);
    String text = bundle.getString(BUNDLE_KEY_DIALOG_TEXT);

    TextView dialogTitle = findView(dlg, R.id.dialog_confirm_list_title);
    dialogTitle.setText(title);
    TextView dialogText = findView(dlg, R.id.dialog_confirm_list_text);
    dialogText.setText(text);

    initListViewAndAdapter(bundle);
    initSelectAllCheckbox();
    initButtonListeners();
  }

  private void initButtonListeners() {
    final Dialog dialog = dlg;
    Button noButton = findView(dialog, R.id.dialog_confirm_list_button_no);
    noButton.setOnClickListener(
        v -> {
          if (onCancelListener != null) {
            onCancelListener.onCancel(dialog);
          }
          dialog.dismiss();
        });

    onYesListener = createOnYesListener();
    if (onYesListener != null) {
      Button yesButton = findView(dialog, R.id.dialog_confirm_list_button_yes);
      yesButton.setOnClickListener(onYesListener);
    }
  }

  private void initSelectAllCheckbox() {
    final CheckBox selectAllCheckbox = findView(dlg, R.id.dialog_confirm_list_select_all_checkbox);

    if (selectionMode != SelectionMode.MULTIPLE_SELECTION) {
      selectAllCheckbox.setVisibility(View.GONE);
      return;
    }

    selectAllCheckboxOnCheckedChangeListener =
        (buttonView, isChecked) -> {
          if (adapter != null) {
            if (buttonView.isChecked()) {
              adapter.checkAll();
            } else {
              adapter.clearChecked();
            }
            updateSelectedCount();
            updateSelectedInBundle();
          }
        };

    selectAllCheckbox.setVisibility(View.VISIBLE);
    selectAllCheckbox.setOnCheckedChangeListener(selectAllCheckboxOnCheckedChangeListener);
  }

  /**
   * Returns the title passed to {@code prepareArguments}, or null if the arguments are not set yet.
   */
  public String getDialogTitle() {
    Bundle bundle = getArguments();
    if (bundle != null) {
      return bundle.getString(BUNDLE_KEY_DIALOG_TITLE);
    }
    return null;
  }

  /**
   * Creates the adapter that renders the deserialized items.
   *
   * @param context the hosting activity
   * @param listData the items rebuilt by {@link #deserializeData}
   * @param selectionMode how the user may select items
   * @param bundle the dialog arguments, including any restored selection state
   * @return the adapter that the list view will use
   */
  public abstract ConfirmListDialogDefaultAdapter<T> createAdapter(
      Context context, List<T> listData, SelectionMode selectionMode, Bundle bundle);

  private void initListViewAndAdapter(Bundle bundle) {
    ListView listView = findView(dlg, R.id.dialog_confirm_list_listview);

    // Retrieve JSON from cache using the cache key
    String listDataString = null;
    String cacheKey = bundle.getString(BUNDLE_KEY_LIST_DATA_CACHE_KEY);
    if (cacheKey != null) {
      listDataString = LIST_DATA_CACHE.get(cacheKey);
    } else {
      // Fallback for old bundles that stored data directly (backwards compatibility)
      listDataString = bundle.getString(BUNDLE_KEY_LIST_DATA);
    }
    List<T> listData = deserializeData(listDataString);

    if (selectionMode == null) {
      selectionMode = SelectionMode.fromInt(bundle.getInt(BUNDLE_KEY_SELECTION_MODE));
    }

    if (adapter == null && listData != null && !listData.isEmpty()) {
      adapter = createAdapter(getActivity(), listData, selectionMode, bundle);
    } else if (adapter != null && adapter.getTotalCount() == 0 && !listData.isEmpty()) {
      adapter.addList(listData);
    }

    if (selectionMode == SelectionMode.MULTIPLE_SELECTION) {
      updateAdapterChecked(bundle);
    } else if (selectionMode == SelectionMode.SINGLE_SELECTION) {
      updateAdapterLastSelected(bundle);
      scrollToSelectedRadioButton();
    }

    if (adapter != null) {
      listView.setAdapter(adapter);
      updateSelectedCount();
      adapter.setOnItemCheckedListener(this);
    }
  }

  private void updateAdapterLastSelected(Bundle bundle) {
    if (adapter != null && bundle.containsKey(BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX)) {
      int index = bundle.getInt(BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX);
      adapter.setLastSelectedRadioButton(index);
      adapter.safeNotifyDataSetChanged();
    }
  }

  private void updateAdapterChecked(Bundle bundle) {
    if (adapter == null) {
      return;
    }
    if (bundle.containsKey(BUNDLE_KEY_CHECKED_OFFSETS)) {
      final boolean[] checkedOffsets = bundle.getBooleanArray(BUNDLE_KEY_CHECKED_OFFSETS);
      if (checkedOffsets == null) {
        return;
      }
      for (int i = 0; i < checkedOffsets.length; i++) {
        adapter.setChecked(i, checkedOffsets[i]);
      }
    }
  }

  @Override
  public void onSaveInstanceState(Bundle outState) {
    if (adapter != null) {
      if (selectionMode == SelectionMode.MULTIPLE_SELECTION) {
        final Set<T> checked = adapter.getChecked();
        if (outState != null && checked != null && !checked.isEmpty()) {
          outState.putBooleanArray(BUNDLE_KEY_CHECKED_OFFSETS, getSelected());
        }
      } else if (selectionMode == SelectionMode.SINGLE_SELECTION) {
        outState.putInt(
            BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX, adapter.getLastSelectedRadioButtonIndex());
      }
    }
    super.onSaveInstanceState(outState);
  }

  @Override
  public void onDestroy() {
    // Clean up cache entry for this dialog to prevent memory leaks
    Bundle bundle = getArguments();
    if (bundle != null) {
      String cacheKey = bundle.getString(BUNDLE_KEY_LIST_DATA_CACHE_KEY);
      if (cacheKey != null) {
        LIST_DATA_CACHE.remove(cacheKey);
      }
    }
    super.onDestroy();
  }

  void setOnYesListener(OnClickListener listener) {
    onYesListener = listener;
  }

  /** In case we want to do something before dismissing the dialog. (Unused at the moment) */
  @SuppressWarnings("unused")
  void setOnCancelListener(OnCancelListener l) {
    onCancelListener = l;
  }

  /**
   * Returns the items the user chose, according to the selection mode: the checked items for
   * multiple selection, the one selected item for single selection, and all the items for no
   * selection. Empty when the adapter has not been created yet.
   *
   * @return a new set the caller can modify
   */
  public Set<T> getChecked() {
    Set<T> result = new HashSet<>();
    if (adapter != null) {
      if (selectionMode == SelectionMode.MULTIPLE_SELECTION) {
        result = adapter.getChecked();
      } else if (selectionMode == SelectionMode.SINGLE_SELECTION) {
        result.add(adapter.getSelectedItem());
      } else if (selectionMode == SelectionMode.NO_SELECTION) {
        result.addAll(adapter.getFullList());
      }
    }
    return result;
  }

  /**
   * Returns every item shown, in the adapter's order, or an empty list when the adapter has not
   * been created yet.
   */
  @SuppressWarnings("unchecked")
  public List<T> getList() {
    List<T> result = (List<T>) Collections.EMPTY_LIST;
    if (adapter != null) {
      result = adapter.getFullList();
    }
    return result;
  }

  /**
   * Returns which items are checked, as one flag per adapter item in list order. The result is
   * empty when nothing is checked or the adapter is missing. Checked items must implement {@code
   * equals} and {@code hashCode}, otherwise they are logged and left out.
   */
  public boolean[] getSelected() {
    boolean[] result = new boolean[0];
    if (adapter != null) {
      Set<T> checked = adapter.getChecked();
      if (checked == null || checked.isEmpty()) {
        return result;
      }
      result = new boolean[adapter.getCount()];
      List<T> all = adapter.getFullList();
      for (T item : checked) {
        int i = all.indexOf(item);
        if (i >= 0) {
          result[i] = true;
        } else {
          LOG.warn(
              "getSelected() is not finding the checked items on the list. Verify that ["
                  + item.getClass().getSimpleName()
                  + "] implements equals() and hashCode()");
        }
      }
    }
    return result;
  }

  /**
   * Returns the item picked in single-selection mode, or null when the adapter does not exist or
   * nothing is selected.
   */
  public T getSelectedItem() {
    if (adapter == null) {
      return null;
    }
    return adapter.getSelectedItem();
  }

  private int getLastSelectedIndex() {
    return adapter.getLastSelectedRadioButtonIndex();
  }

  private void updateSelectedInBundle() {
    final Bundle arguments = getArguments();
    if (arguments != null) {
      if (selectionMode == SelectionMode.MULTIPLE_SELECTION) {
        arguments.putBooleanArray(BUNDLE_KEY_CHECKED_OFFSETS, getSelected());
      } else if (selectionMode == SelectionMode.SINGLE_SELECTION) {
        arguments.putInt(BUNDLE_KEY_LAST_SELECTED_RADIO_BUTTON_INDEX, getLastSelectedIndex());
      }
    }
  }

  /** If the selection mode is single selection mode it will hide the summary layout. */
  private void updateSelectedCount() {
    if (adapter == null || selectionMode == SelectionMode.SINGLE_SELECTION) {
      final LinearLayout summaryLayout = findView(dlg, R.id.dialog_confirm_list_selection_summary);
      summaryLayout.setVisibility(View.GONE);
      return;
    }

    int selected = adapter.getCheckedCount();
    String selectedSum = adapter.getCheckedSum();
    updatedSelectedCount(selected, selectedSum);
    autoToggleSelectAllCheckbox(selected);
  }

  private void updatedSelectedCount(int selected, String selectedSum) {
    final LinearLayout summaryLayout = findView(dlg, R.id.dialog_confirm_list_selection_summary);
    final TextView numCheckedTextView =
        findView(dlg, R.id.dialog_confirm_list_num_checked_textview);

    boolean summaryVisible =
        selected > 0
            && selectionMode == SelectionMode.MULTIPLE_SELECTION
            && summaryLayout != null
            && numCheckedTextView != null;

    if (summaryLayout != null) {
      summaryLayout.setVisibility(summaryVisible ? View.VISIBLE : View.GONE);
      numCheckedTextView.setText(selected + " " + getString(R.string.selected));
      numCheckedTextView.setVisibility(View.VISIBLE);

      final TextView sumCheckedTextView =
          findView(dlg, R.id.dialog_confirm_list_sum_checked_textview);
      if (sumCheckedTextView != null) {
        sumCheckedTextView.setVisibility(
            selectedSum != null && !selectedSum.equals("") ? View.VISIBLE : View.GONE);
        if (selectedSum != null && !selectedSum.equals("")) {
          sumCheckedTextView.setText(selectedSum);
        }
      }
    }
  }

  private void autoToggleSelectAllCheckbox(int selected) {
    // Change the state of the "Select All" checkbox only when necessary.
    final CheckBox selectAllCheckbox = findView(dlg, R.id.dialog_confirm_list_select_all_checkbox);
    selectAllCheckbox.setOnCheckedChangeListener(null);
    boolean wasChecked = selectAllCheckbox.isChecked();
    int total = adapter.getTotalCount();
    if (wasChecked && selected < total) {
      selectAllCheckbox.setChecked(false);
    } else if (!wasChecked && selected == total) {
      selectAllCheckbox.setChecked(true);
    }
    selectAllCheckbox.setOnCheckedChangeListener(selectAllCheckboxOnCheckedChangeListener);
  }

  // AbstractListAdapter.OnItemCheckedListener.onItemChecked(View v, boolean checked)
  @Override
  public void onItemChecked(View v, T item, boolean checked) {
    if (selectionMode == SelectionMode.MULTIPLE_SELECTION) {
      updateSelectedCount();
    }
    updateSelectedInBundle();
  }

  /**
   * Returns the adapter backing the list, or null before the dialog's components are initialized or
   * when there were no items to show.
   */
  public ConfirmListDialogDefaultAdapter<T> getAdapter() {
    return adapter;
  }

  private void scrollToSelectedRadioButton() {
    if (dlg != null && selectionMode == SelectionMode.SINGLE_SELECTION) {
      ListView listView = findView(dlg, R.id.dialog_confirm_list_listview);
      if (listView == null) {
        return;
      }

      // TODO: Fix for dialog rotation, as it won't scroll if the element selected
      //       has't been painted yet. Works fine if the element would be painted from the get go
      //       then it can scroll as getChildAt() does return a view.
      // I've tried:
      // - Calculating the offset by multiplying the first visible element's height x
      // lastSelectedIndex.
      //   it does scroll, but it doesn't populate the views, so you see blank unless you then
      //   manually scroll up and down.
      // - Populating the views with adapter.getView(), but I ended up in an infinite loop and this
      // dialog has taken too long now.
      //   this is probably the path to fixing it. maybe you gotta turn off some listener that ends
      // up calling
      //   this method again.

      if (listView.getAdapter() != null && listView.getChildCount() > 0) {
        View selectedView = listView.getChildAt(adapter.getLastSelectedRadioButtonIndex());

        if (selectedView == null) {
          selectedView = adapter.getView(getLastSelectedIndex(), null, listView);
        }

        if (selectedView != null) {
          listView.scrollTo(
              0, Math.max(0, (int) selectedView.getY() - (selectedView.getHeight() / 2)));
        }
      }
    }
  }
}
