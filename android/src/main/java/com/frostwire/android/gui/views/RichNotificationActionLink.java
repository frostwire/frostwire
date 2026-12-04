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
import android.text.SpannableString;
import android.text.style.UnderlineSpan;
import android.text.util.Linkify;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;

/**
 * Description of a link-styled action shown at the bottom of a {@link RichNotification}: a text and
 * the {@link ClickAdapter} that handles the click. The context is held weakly.
 *
 * @author gubatron
 * @author aldenml
 */
public class RichNotificationActionLink {
  private final String text;
  private final ClickAdapter<?> clickAdapter;
  private final WeakReference<Context> contextReference;

  /**
   * Creates the action link.
   *
   * @param context context used to build the view; held weakly
   * @param text text of the link
   * @param clickAdapter handler of the click on the link
   */
  public RichNotificationActionLink(Context context, String text, ClickAdapter<?> clickAdapter) {
    this.contextReference = Ref.weak(context);
    this.text = text;
    this.clickAdapter = clickAdapter;
  }

  /** Returns the text of the link. */
  public String getText() {
    return text;
  }

  /** Returns the handler that is set as the click listener of the link's view. */
  public ClickAdapter<?> getClickAdapter() {
    return this.clickAdapter;
  }

  /**
   * Builds a new underlined, clickable 15sp {@code TextView} for this link. Each call creates a new
   * view.
   *
   * @return the view, or null if the context has been garbage collected
   */
  public View getView() {
    View result = null;
    if (Ref.alive(contextReference)) {
      TextView tv = new TextView(contextReference.get());
      tv.setClickable(true);
      tv.setLinksClickable(true);
      tv.setAutoLinkMask(Linkify.WEB_URLS);
      SpannableString text = new SpannableString(getText());
      text.setSpan(new UnderlineSpan(), 0, text.length(), 0);
      tv.setText(text);
      tv.setTextColor(
          androidx.core.content.ContextCompat.getColor(
              contextReference.get(), R.color.basic_color));
      tv.setOnClickListener(getClickAdapter());
      tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.0f);
      result = tv;
    }

    return result;
  }
}
