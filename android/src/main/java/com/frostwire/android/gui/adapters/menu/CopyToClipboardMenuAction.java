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

package com.frostwire.android.gui.adapters.menu;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.MenuAction;
import com.frostwire.android.gui.views.TimerObserver;
import com.frostwire.util.Logger;

/**
 * Menu action that puts the text of an object on the system clipboard and shows a confirmation
 * message. Subclasses can override {@link #getData()} to compute the value at click time.
 *
 * @author gubatron
 * @author aldenml
 * @author votaguz
 * @author marcelinkaaa
 */
public class CopyToClipboardMenuAction extends MenuAction {

  private final int messageId;
  private final Object data;

  private static final Logger LOG = Logger.getLogger(CopyToClipboardMenuAction.class);

  /**
   * Creates the action.
   *
   * @param context context used for the menu entry
   * @param drawable icon resource id
   * @param actionNameId string resource id of the menu label
   * @param messageId string resource id of the message shown after copying
   * @param data object whose {@code toString()} is copied; may be null if a subclass overrides
   *     {@link #getData()}
   */
  public CopyToClipboardMenuAction(
      Context context, int drawable, int actionNameId, int messageId, Object data) {
    super(context, drawable, actionNameId, UIUtils.getAppIconPrimaryColor(context));
    this.messageId = messageId;
    this.data = data;
  }

  @Override
  public void onClick(Context context) {
    ClipboardManager clipboard =
        (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    Object data = getData();

    if (clipboard != null && data != null) {
      try {
        ClipData clip = ClipData.newPlainText("data", data.toString());
        clipboard.setPrimaryClip(clip);
        UIUtils.showLongMessage(context, messageId);
      } catch (SecurityException e) {
        LOG.error("Error copying to clipboard", e);
      }
    }
    if (context instanceof TimerObserver) {
      ((TimerObserver) context).onTime();
    }
  }

  /**
   * Returns the object whose {@code toString()} is copied when the action is clicked; null means
   * nothing is copied. Called on the main thread from {@code onClick}, so overrides must be quick.
   */
  protected Object getData() {
    return data;
  }
}
