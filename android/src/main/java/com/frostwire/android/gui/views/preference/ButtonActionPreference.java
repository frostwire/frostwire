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

package com.frostwire.android.gui.views.preference;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View.OnClickListener;
import android.widget.Button;
import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;
import com.frostwire.android.R;

/**
 * Preference row that shows a button, labeled with the {@code button_text} XML attribute, whose
 * click is handled by a listener instead of opening a screen or storing a value. The button is
 * bound each time the row is (re)bound on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public final class ButtonActionPreference extends Preference {

  private final CharSequence buttonText;

  private Button button;

  private OnClickListener listener;

  /**
   * Constructor used by the preference inflater; reads the {@code button_text} attribute.
   *
   * @param context the context
   * @param attrs attributes from the preferences XML
   */
  public ButtonActionPreference(Context context, AttributeSet attrs) {
    super(context, attrs);

    setLayoutResource(R.layout.view_preference_button_action);

    TypedArray attributes =
        context.obtainStyledAttributes(attrs, R.styleable.ButtonActionPreference);
    buttonText = attributes.getString(R.styleable.ButtonActionPreference_button_text);
    attributes.recycle();
  }

  /**
   * Sets the listener of the row's button; applied right away if the row is already bound and again
   * on every rebind.
   *
   * @param listener the click listener
   */
  public void setOnActionListener(OnClickListener listener) {
    this.listener = listener;
    if (button != null) {
      button.setOnClickListener(listener);
    }
  }

  @Override
  public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
    super.onBindViewHolder(holder);

    button = (Button) holder.findViewById(R.id.view_preference_button_action_button);
    button.setText(buttonText);
    if (listener != null) {
      button.setOnClickListener(listener);
    }
  }
}
