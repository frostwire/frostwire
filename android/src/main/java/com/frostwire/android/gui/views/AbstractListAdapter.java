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

package com.frostwire.android.gui.views;

import static com.frostwire.android.util.SystemUtils.ensureUIThreadOrCrash;

import android.content.Context;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnKeyListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.Checkable;
import android.widget.CompoundButton;
import android.widget.CompoundButton.OnCheckedChangeListener;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import com.frostwire.android.R;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Logger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * We extend from ListAdapter to populate our ListViews. This one allows us to click and long click
 * on the elements of our ListViews. Supports checkbox and radio button selection.
 *
 * @param <T>
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractListAdapter<T> extends BaseAdapter implements Filterable {
  private static final Logger LOG = Logger.getLogger(AbstractListAdapter.class);
  // Immutable
  private final Context context;
  private final int viewItemId;
  private final OnClickListener viewOnClickListener;
  private final ViewOnLongClickListener viewOnLongClickListener;
  private final ViewOnKeyListener viewOnKeyListener;
  private final CheckboxOnCheckedChangeListener checkboxOnCheckedChangeListener;
  private int lastSelectedRadioButtonIndex = -1;
  private final RadioButtonOnCheckedChangeListener radioButtonCheckedChangeListener;
  private OnItemCheckedListener<T> onItemCheckedListener;
  private ListAdapterFilter<T> filter;

  /**
   * Monitor guarding structural changes of {@link #visualList}, {@link #fullList} and {@link
   * #checked} made by this class from {@code addList}, {@code addToFullList}, {@code addItem},
   * {@code deleteItem} and {@code clear}.
   */
  protected final Object listLock = new Object();

  /**
   * Items currently shown by the list (after filtering); what {@link #getCount()} and {@link
   * #getItem(int)} read.
   */
  protected final List<T> visualList;

  /** All the items of the adapter, including the ones hidden by the current filter. */
  protected final List<T> fullList;

  /** Items currently checked with the row check boxes, see {@link #getChecked()}. */
  protected final Set<T> checked;

  // Mutable
  private boolean checkboxesVisibility;
  private boolean showMenuOnClick;
  private boolean showMenuOnLongClick;

  private AbstractListAdapter(Context context, int viewItemId, List<T> fullList, Set<T> checked) {
    this.context = context;
    this.viewItemId = viewItemId;
    this.viewOnClickListener = new ViewOnClickListener();
    this.viewOnLongClickListener = new ViewOnLongClickListener();
    this.viewOnKeyListener = new ViewOnKeyListener();
    this.checkboxOnCheckedChangeListener = new CheckboxOnCheckedChangeListener();
    this.radioButtonCheckedChangeListener = new RadioButtonOnCheckedChangeListener();
    this.fullList = new ArrayList<>();
    this.visualList = new ArrayList<>();
    this.checked = new HashSet<>();
    this.visualList.addAll(fullList);
    this.fullList.addAll(fullList);
    this.checked.addAll(checked);
  }

  /**
   * Creates the adapter with an initial set of items, all of them visible and none checked.
   *
   * @param context context used to inflate rows
   * @param viewItemId layout resource of the item, inflated inside the selectable row container
   * @param fullList initial items; the list is copied
   */
  public AbstractListAdapter(Context context, int viewItemId, List<T> fullList) {
    this(context, viewItemId, fullList, new HashSet<>());
  }

  /**
   * Creates an empty adapter.
   *
   * @param context context used to inflate rows
   * @param viewItemId layout resource of the item, inflated inside the selectable row container
   */
  public AbstractListAdapter(Context context, int viewItemId) {
    this(context, viewItemId, new ArrayList<>(), new HashSet<>());
  }

  /** Returns the layout resource of the item given to the constructor. */
  protected int getViewItemId() {
    return viewItemId;
  }

  /** Always true: the item id is its position in the visual list, see {@link #getItemId(int)}. */
  public boolean hasStableIds() {
    return true;
  }

  /** Always true: every row is enabled unless a subclass says otherwise. */
  public boolean areAllItemsEnabled() {
    return true;
  }

  /**
   * Always true: every row is enabled unless a subclass says otherwise.
   *
   * @param position position of the row in the visual list
   */
  public boolean isEnabled(int position) {
    return true;
  }

  /**
   * Always 0: all rows use the same view type unless a subclass overrides it together with {@link
   * #getViewTypeCount()}.
   *
   * @param position position of the row in the visual list
   */
  public int getItemViewType(int position) {
    return 0;
  }

  /** Always 1, see {@link #getItemViewType(int)}. */
  public int getViewTypeCount() {
    return 1;
  }

  /** Returns true when the visual list has no items, that is when {@link #getCount()} is 0. */
  public boolean isEmpty() {
    return getCount() == 0;
  }

  /**
   * Returns the live set of items checked with the row check boxes (not a copy).
   *
   * @return List of items chosen with checkboxes.
   */
  public Set<T> getChecked() {
    return checked;
  }

  /**
   * Returns the item whose radio button was selected last, or null if none is selected.
   *
   * @return The last item selected on a radio button.
   */
  public T getSelectedItem() {
    return getItem(lastSelectedRadioButtonIndex);
  }

  /**
   * Replaces the set of checked items with a copy of {@code newChecked}. Does not refresh the
   * views.
   *
   * @param newChecked items to be checked; must not be null
   */
  public void setChecked(Set<T> newChecked) {
    checked.clear();
    checked.addAll(newChecked);
  }

  /** Returns the number of checked items, 0 if none. */
  public int getCheckedCount() {
    return (checked == null || checked.isEmpty()) ? 0 : checked.size();
  }

  /**
   * Unchecks every item. When something was checked, the refresh of the views is posted to the UI
   * thread with {@code notifyDataSetChanged}, so this can be called from any thread.
   */
  public void clearChecked() {
    if (checked != null && checked.size() > 0) {
      checked.clear();
      SystemUtils.postToUIThread(this::notifyDataSetChanged);
    }
  }

  /**
   * Checks every item of the visual list and refreshes the views. Must be called on the UI thread
   * (enforced with {@code ensureUIThreadOrCrash}).
   */
  public void checkAll() {
    ensureUIThreadOrCrash("AbstractListAdapter::checkAll");
    checked.clear();
    if (visualList != null) {
      checked.addAll(visualList);
    }
    safeNotifyDataSetChanged();
  }

  /** Returns the context given to the constructor. */
  public Context getContext() {
    return context;
  }

  /** This will return the count for the current file type */
  public int getCount() {
    return visualList == null ? 0 : visualList.size();
  }

  /** Should return the total count for all file types. */
  public int getTotalCount() {
    return fullList == null ? 0 : fullList.size();
  }

  /** Returns item from the visual list */
  public T getItem(int position) {
    if (position < visualList.size()) {
      try {
        return visualList.get(position);
      } catch (Throwable ignore) {
      }
    }
    return null;
  }

  /**
   * Returns the position of an item in the visual list, or -1 if it is not shown.
   *
   * @param item item to look for
   */
  public int getItemPosition(T item) {
    int position = -1;
    try {
      position = visualList.indexOf(item);
    } catch (Throwable ignored) {
    }
    return position;
  }

  /**
   * Returns the position in the visual list of the item bound to a row view, found by comparing the
   * view's tag with each item. Returns -1 when the view has no tag or its item is not in the list.
   *
   * @param view a row view (or a child of it) whose tag was set by {@link #initTouchFeedback}
   */
  @SuppressWarnings("unchecked")
  public int getViewPosition(View view) {
    T tag = (T) view.getTag();
    if (tag == null) return -1;
    int result = -1;

    int i = 0;
    for (T t : visualList) {
      if (t.equals(tag)) {
        result = i;
        break;
      }
      i++;
    }
    return result;
  }

  /**
   * Returns the position itself as the item id.
   *
   * @param position position of the row in the visual list
   */
  public long getItemId(int position) {
    return position;
  }

  /**
   * Adds items to both the visual list and the full list, then refreshes the views. Must be called
   * on the UI thread (enforced with {@code ensureUIThreadOrCrash}).
   *
   * @param l items to add
   */
  public void addList(List<T> l) {
    ensureUIThreadOrCrash("AbstractListAdapter::addList");
    synchronized (listLock) {
      visualList.addAll(l);
      fullList.addAll(l);
    }
    safeNotifyDataSetChanged();
  }

  /**
   * Appends items to the full list only, without making them visible and without notifying the
   * views. Synchronized on {@link #listLock}.
   *
   * @param l items to add
   */
  public void addToFullList(List<T> l) {
    synchronized (listLock) {
      fullList.addAll(l);
    }
  }

  /**
   * Adds an item to the full list and to the visual list, then refreshes the views. Must be called
   * on the UI thread.
   *
   * @param item item to add
   */
  public void addItem(T item) {
    addItem(item, true);
  }

  /**
   * Adds an item to the full list and, when {@code visible}, to the visual list, then refreshes the
   * views. Must be called on the UI thread (enforced with {@code ensureUIThreadOrCrash}).
   *
   * @param item item to add
   * @param visible whether the item is shown right away, as opposed to only kept in the full list
   */
  public void addItem(T item, boolean visible) {
    ensureUIThreadOrCrash("AbstractListAdapter::addItem(item,visible)");
    synchronized (listLock) {
      fullList.add(item);
    }
    if (visible) {
      synchronized (listLock) {
        visualList.add(item);
      }
    }
    safeNotifyDataSetChanged();
  }

  /** Note: only calls notifyDataSetChanged if called from the main thread */
  public void deleteItem(T item) {
    ensureUIThreadOrCrash("AbstractListAdapter::deleteItem()");
    synchronized (listLock) {
      visualList.remove(item);
      fullList.remove(item);
      checked.remove(item);
    }
    safeNotifyDataSetChanged();
  }

  /**
   * Removes all the items and all the checked state, then refreshes the views. Structural changes
   * are synchronized on {@link #listLock}; the refresh is deferred to the UI thread if needed, see
   * {@link #safeNotifyDataSetChanged()}.
   */
  public void clear() {
    synchronized (listLock) {
      if (fullList != null) {
        fullList.clear();
      }
      if (visualList != null) {
        visualList.clear();
      }
      if (checked != null) {
        checked.clear();
      }
    }
    safeNotifyDataSetChanged();
  }

  /** Returns the full list, not the visual list */
  public List<T> getFullList() {
    return fullList;
  }

  /**
   * Inflates the view out of the XML.
   *
   * <p>Sets click and long click listeners in case you need them. (Override onItemClicked and
   * onItemLongClicked)
   *
   * <p>Let's the adapter know that the view has been created, in case you need to go deeper and
   * create more advanced click behavior or even add new Views during runtime.
   *
   * <p>It will also bind the data to the view, you can refer to it if you need it by doing a
   * .getTag()
   */
  public View getView(int position, View view, ViewGroup parent) {
    ensureUIThreadOrCrash("AbstractListAdapter::getView");
    T item = getItem(position);
    Context ctx = getContext();
    if (view == null && ctx != null) {
      // every list view item is wrapped in a generic container which has a hidden checkbox on the
      // left hand side.
      view = View.inflate(ctx, R.layout.view_selectable_list_item, null);
      LinearLayout container = findView(view, R.id.view_selectable_list_item_container);
      View.inflate(ctx, viewItemId, container);
    }
    try {
      initTouchFeedback(view, item);
      initCheckBox(view, item);
      initRadioButton(view, item, position);
      populateView(view, item);
    } catch (Throwable e) {
      LOG.error("Fatal error getting view: " + e.getMessage(), e);
    }
    return view;
  }

  /**
   * Returns a new filter that applies the {@link ListAdapterFilter} set with {@link
   * #setAdapterFilter(ListAdapterFilter)} to the full list and publishes the matches as the visual
   * list. Without a {@code ListAdapterFilter} every item matches.
   */
  public Filter getFilter() {
    return new AbstractListAdapterFilter(this, filter);
  }

  /**
   * So that results can be filtered. This discriminator should define which fields of T are the
   * ones eligible for filtering.
   */
  public void setAdapterFilter(ListAdapterFilter<T> filter) {
    this.filter = filter;
  }

  /** Returns whether the row check boxes are shown. */
  public boolean getCheckboxesVisibility() {
    return checkboxesVisibility;
  }

  /**
   * Shows or hides the check box of every row and refreshes the views.
   *
   * @param checkboxesVisibility true to show the check boxes
   */
  public void setCheckboxesVisibility(boolean checkboxesVisibility) {
    this.checkboxesVisibility = checkboxesVisibility;
    safeNotifyDataSetChanged();
  }

  /**
   * Returns whether a click on a row opens its menu instead of calling {@link
   * #onItemClicked(View)}.
   */
  public boolean getShowMenuOnClick() {
    return showMenuOnClick;
  }

  /**
   * Sets whether a click on a row opens its menu (see {@link #getMenuAdapter(View)}) instead of
   * calling {@link #onItemClicked(View)}.
   *
   * @param showMenuOnClick true to open the menu on click
   */
  public void setShowMenuOnClick(boolean showMenuOnClick) {
    this.showMenuOnClick = showMenuOnClick;
  }

  /**
   * Sets whether a long click on a row opens its menu (see {@link #getMenuAdapter(View)}) before
   * falling back to {@link #onItemLongClicked(View)}.
   *
   * @param showMenuOnLongClick true to try the menu on long click
   */
  public void setShowMenuOnLongClick(boolean showMenuOnLongClick) {
    this.showMenuOnLongClick = showMenuOnLongClick;
  }

  /** Implement this method to refresh the UI contents of the List Item with the data. */
  protected abstract void populateView(View view, T data);

  /** Override this method if you want to do something when the overall List Item is clicked. */
  protected void onItemClicked(View v) {}

  /**
   * Override this method if you want to do something when the overall List Item is long clicked.
   */
  protected boolean onItemLongClicked(View v) {
    return false;
  }

  /**
   * Override this method if you want to do something when the DPAD or ENTER key is pressed and
   * released. This is some sort of master click.
   *
   * @return if handled
   */
  private boolean onItemKeyMaster(View v) {
    return false;
  }

  /**
   * Called when the check box or radio button of a row changes. Updates the checked set (or the
   * selected radio button), invalidates the views and notifies the {@link OnItemCheckedListener}.
   *
   * @param v the check box or radio button that changed; its tag holds the item
   * @param isChecked the new state
   */
  @SuppressWarnings("unchecked")
  protected void onItemChecked(View v, boolean isChecked) {
    if (v instanceof RadioButton) {
      onRadioButtonItemChecked((RadioButton) v, isChecked);
    } else if (v instanceof Checkable) {
      onCheckboxItemChecked(v, isChecked);
    }
    notifyDataSetInvalidated();
    if (onItemCheckedListener != null) {
      onItemCheckedListener.onItemChecked(v, (T) v.getTag(), isChecked);
    }
  }

  @SuppressWarnings("unchecked")
  private void onCheckboxItemChecked(View v, boolean isChecked) {
    T item = (T) v.getTag();
    if (item != null) {
      if (isChecked && !checked.contains(item)) {
        checked.add(item);
      } else {
        checked.remove(item);
      }
    }
  }

  private void updateLastRadioButtonChecked(int position) {
    lastSelectedRadioButtonIndex = position;
  }

  @SuppressWarnings("unchecked")
  private void onRadioButtonItemChecked(RadioButton radioButton, boolean isChecked) {
    if (isChecked) {
      T item = (T) radioButton.getTag();
      int position = (item == null) ? 0 : getFullList().indexOf(item);
      updateLastRadioButtonChecked(position);
    }
  }

  /** Helper function. */
  @SuppressWarnings("unchecked")
  protected final <TView extends View> TView findView(View view, int id) {
    return (TView) getView(view, getHolder(view), id);
  }

  @SuppressWarnings("unchecked")
  private SparseArray<View> getHolder(View view) {
    SparseArray<View> h = (SparseArray<View>) view.getTag(R.id.abstract_list_adapter_holder_tag_id);
    if (h == null) {
      h = new SparseArray<>();
      view.setTag(R.id.abstract_list_adapter_holder_tag_id, h);
    }
    return h;
  }

  private View getView(View view, SparseArray<View> h, int id) {
    View v;
    int index = h.indexOfKey(id);
    if (index < 0) {
      v = view.findViewById(id);
      h.put(id, v);
    } else {
      v = h.valueAt(index);
    }
    return v;
  }

  /**
   * If you want to create a menu per item, return here the menu adapter. The menu will be created
   * automatically and the vent long click will be eaten.
   */
  protected MenuAdapter getMenuAdapter(View view) {
    return null;
  }

  /**
   * Sets up the behavior of a possible checkbox to check this item.
   *
   * <p>Takes in consideration: - Only so many views are created and reused by the ListView -
   * Setting the correct checked/unchecked value without triggering the onCheckedChanged event.
   *
   * @see #getChecked()
   */
  protected void initCheckBox(View view, T item) {
    CheckBox checkbox = findView(view, R.id.view_selectable_list_item_checkbox);
    if (checkbox != null) {
      checkbox.setVisibility((checkboxesVisibility) ? View.VISIBLE : View.GONE);
      if (checkbox.getVisibility() == View.VISIBLE) {
        checkbox.setOnCheckedChangeListener(null);
        checkbox.setChecked(checked.contains(item));
        checkbox.setTag(item);
        checkbox.setOnCheckedChangeListener(checkboxOnCheckedChangeListener);
      }
    }
    if (view instanceof Checkable) {
      ((Checkable) view).setChecked(checked.contains(item));
    }
  }

  /**
   * Binds a row to its item with the adapter's own click, long click and key listeners; see {@link
   * #initTouchFeedback(View, Object, OnClickListener, OnLongClickListener, OnKeyListener)}.
   *
   * @param v the row view
   * @param item the item shown in the row
   */
  protected void initTouchFeedback(View v, T item) {
    initTouchFeedback(v, item, viewOnClickListener, viewOnLongClickListener, viewOnKeyListener);
  }

  /**
   * Sets the item as the tag and the given listeners on a view and, recursively, on all its
   * descendants, so that touching any part of the row triggers the row's behavior. Check boxes are
   * skipped. Does nothing when {@code v} is null.
   *
   * @param v the row view
   * @param item the item shown in the row, stored as the tag of every view visited
   * @param clickListener click listener to set
   * @param longClickListener long click listener to set
   * @param keyListener key listener to set
   */
  protected void initTouchFeedback(
      View v,
      T item,
      OnClickListener clickListener,
      OnLongClickListener longClickListener,
      OnKeyListener keyListener) {
    if (v == null || v instanceof CheckBox) {
      return;
    }
    v.setOnClickListener(clickListener);
    v.setOnLongClickListener(longClickListener);
    v.setOnKeyListener(keyListener);
    v.setTag(item);
    if (v instanceof ViewGroup) {
      ViewGroup vg = (ViewGroup) v;
      int count = vg.getChildCount();
      for (int i = 0; i < count; i++) {
        View child = vg.getChildAt(i);
        if (child != null) {
          initTouchFeedback(child, item, clickListener, longClickListener, keyListener);
        }
      }
    }
  }

  /**
   * Checks or unchecks one item of the visual list, without refreshing the views. Does nothing when
   * there is no item at that position.
   *
   * @param checkedOffset position of the item in the visual list
   * @param checked true to check the item, false to uncheck it
   */
  public void setChecked(int checkedOffset, boolean checked) {
    final T item = getItem(checkedOffset);
    if (item != null) {
      if (getChecked().contains(item) && !checked) {
        getChecked().remove(item);
      } else if (!getChecked().contains(item) && checked) {
        getChecked().add(item);
      }
    }
  }

  /**
   * Meant to be overridden. Here you must return a String that shows the sum of all the checked
   * elements and some significant unit. For files, this would be the amount of total bytes if we
   * summed all the selected files. If you had a list of items to purchase, this could be total
   * amount of money and a currency symbol.
   */
  public String getCheckedSum() {
    return null;
  }

  /** Listener notified when the user checks or unchecks a row's check box or radio button. */
  public interface OnItemCheckedListener<T> {
    /**
     * Called when a row's check box or radio button changes.
     *
     * @param v the check box or radio button
     * @param item the item of the row
     * @param checked the new state
     */
    void onItemChecked(View v, T item, boolean checked);
  }

  /**
   * Sets the listener notified when a row is checked or unchecked.
   *
   * @param onItemCheckedListener the listener, or null for none
   */
  public void setOnItemCheckedListener(OnItemCheckedListener<T> onItemCheckedListener) {
    this.onItemCheckedListener = onItemCheckedListener;
  }

  /**
   * Shows the menu of a row in a dialog, if {@link #getMenuAdapter(View)} returns a non-empty menu.
   *
   * @param v the row view the menu is for
   * @return true if a menu was shown, false if the row has none
   */
  public boolean showMenu(View v) {
    MenuAdapter adapter = getMenuAdapter(v);
    if (adapter != null && adapter.getCount() > 0) {
      // trackDialog();
      new MenuBuilder(adapter).show();
      return true;
    }
    return false;
  }

  private final class ViewOnClickListener implements OnClickListener {
    public void onClick(View v) {
      if (showMenuOnClick) {
        showMenu(v);
        return;
      }
      LOG.info("AbstractListAdapter.ViewOnClickListener.onClick()");
      onItemClicked(v);
    }
  }

  private final class ViewOnLongClickListener implements OnLongClickListener {
    public boolean onLongClick(View v) {
      if (showMenuOnLongClick) {
        if (showMenu(v)) {
          return true;
        }
      }
      return onItemLongClicked(v);
    }
  }

  private final class ViewOnKeyListener implements OnKeyListener {
    public boolean onKey(View v, int keyCode, KeyEvent event) {
      switch (keyCode) {
        case KeyEvent.KEYCODE_DPAD_CENTER:
        case KeyEvent.KEYCODE_ENTER:
          if (event.getAction() == KeyEvent.ACTION_UP) {
            return onItemKeyMaster(v);
          }
      }
      return false;
    }
  }

  private final class CheckboxOnCheckedChangeListener implements OnCheckedChangeListener {
    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
      onItemChecked(buttonView, isChecked);
    }
  }

  private final class AbstractListAdapterFilter extends Filter {

    private final AbstractListAdapter<T> adapter;
    private final ListAdapterFilter<T> filter;

    AbstractListAdapterFilter(AbstractListAdapter<T> adapter, ListAdapterFilter<T> filter) {
      this.adapter = adapter;
      this.filter = filter;
    }

    @Override
    protected FilterResults performFiltering(CharSequence constraint) {
      List<T> list = adapter.getFullList();
      FilterResults result = new FilterResults();
      if (filter == null) {
        result.values = list;
        result.count = list.size();
      } else {
        List<T> filtered = new ArrayList<>();
        int size = list.size();
        for (int i = 0; i < size; i++) {
          T obj = list.get(i);
          if (filter.accept(obj, constraint)) {
            filtered.add(obj);
          }
        }
        result.values = filtered;
        result.count = filtered.size();
      }
      return result;
    }

    @Override
    @SuppressWarnings("unchecked")
    protected void publishResults(CharSequence constraint, FilterResults results) {
      if (results == null || results.values == null) {
        return;
      }
      adapter.visualList.clear();
      adapter.visualList.addAll((List<T>) results.values);
      adapter.safeNotifyDataSetChanged();
    }
  }

  private final class RadioButtonOnCheckedChangeListener implements OnCheckedChangeListener {
    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
      onItemChecked(buttonView, isChecked);
    }
  }

  /**
   * Sets which row has its radio button selected. Takes effect the next time the rows are bound.
   *
   * @param index position of the selected row, or -1 for none
   */
  public void setLastSelectedRadioButton(int index) {
    lastSelectedRadioButtonIndex = index;
  }

  /**
   * Binds the row's radio button, if the row layout has one: shows it, tags it with the item and
   * selects it when {@code position} is the last selected index, without triggering the change
   * listener.
   *
   * @param view the row view
   * @param tag the item shown in the row
   * @param position position of the row
   */
  protected void initRadioButton(View view, T tag, int position) {
    final RadioButton radioButton = findView(view, R.id.view_selectable_list_item_radiobutton);
    if (radioButton != null) {
      radioButton.setVisibility(View.VISIBLE);
      radioButton.setTag(tag);
      radioButton.setOnCheckedChangeListener(null);
      radioButton.setChecked(position == lastSelectedRadioButtonIndex);
      radioButton.setOnCheckedChangeListener(radioButtonCheckedChangeListener);
      if (position == lastSelectedRadioButtonIndex) {
        updateLastRadioButtonChecked(position);
      }
    }
  }

  /** Returns the position of the row whose radio button is selected, or -1 when none has been. */
  public int getLastSelectedRadioButtonIndex() {
    return lastSelectedRadioButtonIndex;
  }

  private void deferSafeNotifyDataSetChanged() {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          if (context instanceof android.app.Activity) {
            ((android.app.Activity) context).runOnUiThread(this::safeNotifyDataSetChanged);
          }
        });
  }

  /**
   * Calls {@code notifyDataSetChanged}, and if that throws {@code IllegalStateException} (for
   * example because the list view is computing its layout) retries later on the UI thread of the
   * adapter's context when that is an Activity, via the MISC handler thread. Meant to be called on
   * the UI thread.
   */
  public void safeNotifyDataSetChanged() {
    try {
      notifyDataSetChanged();
    } catch (IllegalStateException e) {
      LOG.warn("RecyclerView computing layout, deferring notifyDataSetChanged: " + e.getMessage());
      deferSafeNotifyDataSetChanged();
    }
  }
}
