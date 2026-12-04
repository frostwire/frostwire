/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter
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

import android.content.Context;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.ArrayAdapter;
import androidx.annotation.NonNull;

/**
 * {@link ArrayAdapter} that inflates one layout for every row and lets subclasses fill it in {@link
 * #setupView}. The views looked up through {@link #findView} are cached in the row view's tag, so
 * they are not searched again when the row is recycled. Used by the framework on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractAdapter<T> extends ArrayAdapter<T> {

  private final int layoutResId;

  /**
   * Creates the adapter with no items.
   *
   * @param context context used to inflate the rows
   * @param layoutResId layout resource inflated for every row
   */
  public AbstractAdapter(Context context, int layoutResId) {
    super(context, 0);
    this.layoutResId = layoutResId;
  }

  @NonNull
  @Override
  public View getView(int position, View convertView, @NonNull ViewGroup parent) {
    T item = getItem(position);
    if (convertView == null) {
      convertView = View.inflate(getContext(), layoutResId, null);
    }
    setupView(convertView, parent, item);
    return convertView;
  }

  /**
   * Returns the child of a row view with the given id, caching the lookup in the row's tag so the
   * next call for the same row and id does not walk the view tree again. Overwrites the row's tag.
   *
   * @param view the row view
   * @param id id of the child view
   * @return the child view, or null if the row has no such view
   */
  @SuppressWarnings("unchecked")
  protected final <V extends View> V findView(View view, int id) {
    return (V) getView(view, getHolder(view), id);
  }

  /**
   * Fills a row view with the data of one item. Called from {@link #getView} for every bind, with
   * either a freshly inflated row or a recycled one, so it must set every field it shows.
   *
   * @param view the row view to fill
   * @param parent the list the row belongs to
   * @param item the item shown in this row
   */
  protected abstract void setupView(View view, ViewGroup parent, T item);

  private SparseArray<View> getHolder(View view) {
    @SuppressWarnings("unchecked")
    SparseArray<View> h = (SparseArray<View>) view.getTag();
    if (h == null) {
      h = new SparseArray<>();
      view.setTag(h);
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
   * {@link OnItemClickListener} that hands the clicked item's adapter, already cast to {@link
   * AbstractAdapter}, to {@link #onItemClick(AdapterView, View, AbstractAdapter, int, long)}. A
   * click on a list whose adapter is not an {@code AbstractAdapter} is silently ignored.
   */
  public abstract static class OnItemClickAdapter<T> implements OnItemClickListener {

    @Override
    public final void onItemClick(AdapterView<?> parent, View view, int position, long id) {
      try {
        @SuppressWarnings("unchecked")
        AbstractAdapter<T> adapter = (AbstractAdapter<T>) parent.getAdapter();
        onItemClick(parent, view, adapter, position, id);
      } catch (ClassCastException e) {
        // ignore
      }
    }

    /**
     * Called when an item is clicked, with the adapter of the clicked list.
     *
     * @param parent the list that received the click
     * @param view the clicked row view
     * @param adapter the list's adapter
     * @param position position of the row in the adapter
     * @param id row id as reported by the list
     */
    public abstract void onItemClick(
        AdapterView<?> parent, View view, AbstractAdapter<T> adapter, int position, long id);
  }
}
