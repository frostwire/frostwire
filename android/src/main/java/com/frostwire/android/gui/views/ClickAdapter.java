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

import android.content.DialogInterface;
import android.view.KeyEvent;
import android.view.View;
import android.widget.CompoundButton;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * One listener for the click-like callbacks of views and dialogs (click, long click, key, dialog
 * button, checked change) that holds its owner through a weak reference. The final framework
 * callbacks resolve the owner and, if it is still alive, forward to the overloads that receive it,
 * so the listener never keeps an Activity or Fragment from being garbage collected and subclasses
 * do not need a static nested class. When the owner is gone the callback does nothing (the boolean
 * callbacks return false). Callbacks run on the thread of the event, normally the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class ClickAdapter<T>
    implements View.OnClickListener,
        View.OnLongClickListener,
        View.OnKeyListener,
        DialogInterface.OnClickListener,
        CompoundButton.OnCheckedChangeListener {

  /** Weak reference to the owner given to the constructor. */
  protected final WeakReference<T> ownerRef;

  /**
   * Creates the listener.
   *
   * @param owner object the callbacks are forwarded to; only weakly referenced
   */
  public ClickAdapter(T owner) {
    this.ownerRef = Ref.weak(owner);
  }

  @Override
  public final void onClick(View v) {
    T owner = Ref.get(ownerRef);
    if (owner != null) {
      onClick(owner, v);
    }
  }

  @Override
  public final boolean onLongClick(View v) {
    T owner = Ref.get(ownerRef);
    return owner != null && onLongClick(owner, v);
  }

  @Override
  public final boolean onKey(View v, int keyCode, KeyEvent event) {
    T owner = Ref.get(ownerRef);
    return owner != null && onKey(owner, v, keyCode, event);
  }

  @Override
  public final void onClick(DialogInterface dialog, int which) {
    T owner = Ref.get(ownerRef);
    if (owner != null) {
      onClick(owner, dialog, which);
    }
  }

  @Override
  public final void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
    T owner = Ref.get(ownerRef);
    if (owner != null) {
      onCheckedChanged(owner, buttonView, isChecked);
    }
  }

  /**
   * Called when a view is clicked and the owner is still alive. Does nothing by default.
   *
   * @param owner the owner
   * @param v the clicked view
   */
  public void onClick(T owner, View v) {}

  /**
   * Called when a view is long clicked and the owner is still alive.
   *
   * @param owner the owner
   * @param v the long clicked view
   * @return true if the event was consumed; false by default
   */
  @SuppressWarnings("unused")
  public boolean onLongClick(T owner, View v) {
    return false;
  }

  /**
   * Called when a hardware key event reaches the view and the owner is still alive.
   *
   * @param owner the owner
   * @param v the view that has focus
   * @param keyCode the key code
   * @param event the key event
   * @return true if the event was consumed; false by default
   */
  public boolean onKey(T owner, View v, int keyCode, KeyEvent event) {
    return false;
  }

  /**
   * Called when a dialog button or list item is clicked and the owner is still alive. Does nothing
   * by default.
   *
   * @param owner the owner
   * @param dialog the dialog that received the click
   * @param which the button that was clicked ({@code DialogInterface.BUTTON_*}) or the position of
   *     the clicked item
   */
  @SuppressWarnings("unused")
  public void onClick(T owner, DialogInterface dialog, int which) {}

  /**
   * Called when a compound button changes state and the owner is still alive. Does nothing by
   * default.
   *
   * @param owner the owner
   * @param buttonView the button that changed
   * @param isChecked the new state
   */
  public void onCheckedChanged(T owner, CompoundButton buttonView, boolean isChecked) {}
}
