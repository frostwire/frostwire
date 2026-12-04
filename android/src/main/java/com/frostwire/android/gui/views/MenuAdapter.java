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

package com.frostwire.android.gui.views;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Adapter that shows a list of {@link MenuAction}s as rows (icon on the left, label) in the dialog
 * built by {@link MenuBuilder}. It holds its context weakly and does not copy the list it is given.
 *
 * @author gubatron
 * @author aldenml
 */
public class MenuAdapter extends BaseAdapter {

  private final LayoutInflater inflater;
  private final WeakReference<Context> contextRef;
  private final String title;
  private final List<MenuAction> items;

  /**
   * Creates the adapter.
   *
   * @param context context used to inflate rows; held weakly
   * @param title title of the menu
   * @param items the entries, shown in order; the list is used as is
   */
  public MenuAdapter(Context context, String title, List<MenuAction> items) {
    this.contextRef = new WeakReference<>(context);
    this.inflater = LayoutInflater.from(context);
    this.title = title;
    this.items = items;
  }

  /**
   * Creates the adapter with a title taken from a string resource.
   *
   * @param context context used to inflate rows and to read the title; held weakly
   * @param titleId string resource of the title
   * @param items the entries, shown in order; the list is used as is
   */
  public MenuAdapter(Context context, int titleId, List<MenuAction> items) {
    this(context, context.getResources().getString(titleId), items);
  }

  /** Returns the context given to the constructor, or null if it has been garbage collected. */
  public Context getContext() {
    Context result = null;
    if (Ref.alive(contextRef)) {
      result = contextRef.get();
    }
    return result;
  }

  /**
   * Returns the row of an entry: the recycled or inflated text view, tagged with the {@link
   * MenuAction} and showing its label and icon.
   *
   * @param position position of the entry
   * @param convertView a row to reuse, or null
   * @param parent the list the row is for
   */
  public View getView(int position, View convertView, ViewGroup parent) {
    MenuAction item = getItem(position);

    if (convertView == null) {
      convertView = inflater.inflate(R.layout.view_menu_list_item, parent, false);
    }

    TextView textView = (TextView) convertView;

    textView.setTag(item);
    textView.setText(item.getText());

    textView.setCompoundDrawablesWithIntrinsicBounds(item.getImage(), null, null, null);

    return convertView;
  }

  /** Returns the number of entries. */
  public int getCount() {
    return items.size();
  }

  /**
   * Returns the entry at a position.
   *
   * @param position position of the entry
   * @throws IndexOutOfBoundsException if there is no such entry
   */
  public MenuAction getItem(int position) {
    return items.get(position);
  }

  /**
   * Returns the position itself as the item id.
   *
   * @param position position of the entry
   */
  public long getItemId(int position) {
    return position;
  }

  /** Returns the title of the menu. */
  public String getTitle() {
    return title;
  }
}
