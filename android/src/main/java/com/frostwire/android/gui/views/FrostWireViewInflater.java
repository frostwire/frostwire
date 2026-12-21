/*
 *     Created by Angel Leon (@gubatron)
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
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatViewInflater;
import androidx.appcompat.widget.AppCompatButton;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * The view inflater of the app's theme ({@code viewInflaterClass} in {@code Theme.FrostWire}): it
 * inflates {@code TextView}, {@code Button} and {@code EditText} as AppCompat views that answer an
 * accessibility service's request for the screen position of their characters with nothing while
 * they have no text layout.
 *
 * <p>Android 12's TextView reads the text layout for that request without checking it exists
 * ({@code populateCharacterBounds}) and crashes the app with a NullPointerException in {@code
 * TextView.addExtraDataToAccessibilityNodeInfo} when the request arrives between a text change and
 * the next layout pass of a view whose height is limited in pixels (frostwire/frostwire#1708). A
 * view without a layout has no character positions to report, and the service asks again once the
 * view is laid out. Every other request is answered as before.
 *
 * <p>AppCompat instantiates this class by name, so it keeps a public no-argument constructor.
 */
public class FrostWireViewInflater extends AppCompatViewInflater {

  /** Creates the inflater; AppCompat calls it by reflection. */
  public FrostWireViewInflater() {
    super();
  }

  /**
   * Tells whether {@code view} must leave {@code extraDataKey} unanswered: it is the character
   * location request and the view has no text layout yet.
   *
   * @param view the text view asked for extra accessibility data
   * @param extraDataKey the key of the requested data
   * @return true when the request must be left unanswered
   */
  static boolean hasNoCharacterLocations(TextView view, String extraDataKey) {
    return view.getLayout() == null
        && AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY.equals(extraDataKey);
  }

  @NonNull
  @Override
  protected AppCompatTextView createTextView(Context context, AttributeSet attrs) {
    return new LayoutCheckingTextView(context, attrs);
  }

  @NonNull
  @Override
  protected AppCompatButton createButton(Context context, AttributeSet attrs) {
    return new LayoutCheckingButton(context, attrs);
  }

  @NonNull
  @Override
  protected AppCompatEditText createEditText(Context context, AttributeSet attrs) {
    return new LayoutCheckingEditText(context, attrs);
  }

  /** An AppCompatTextView that reports no character locations while it has no layout. */
  static final class LayoutCheckingTextView extends AppCompatTextView {
    LayoutCheckingTextView(Context context, AttributeSet attrs) {
      super(context, attrs);
    }

    @Override
    public void addExtraDataToAccessibilityNodeInfo(
        @NonNull AccessibilityNodeInfo info,
        @NonNull String extraDataKey,
        @Nullable Bundle arguments) {
      if (!hasNoCharacterLocations(this, extraDataKey)) {
        super.addExtraDataToAccessibilityNodeInfo(info, extraDataKey, arguments);
      }
    }
  }

  /** An AppCompatButton that reports no character locations while it has no layout. */
  static final class LayoutCheckingButton extends AppCompatButton {
    LayoutCheckingButton(Context context, AttributeSet attrs) {
      super(context, attrs);
    }

    @Override
    public void addExtraDataToAccessibilityNodeInfo(
        @NonNull AccessibilityNodeInfo info,
        @NonNull String extraDataKey,
        @Nullable Bundle arguments) {
      if (!hasNoCharacterLocations(this, extraDataKey)) {
        super.addExtraDataToAccessibilityNodeInfo(info, extraDataKey, arguments);
      }
    }
  }

  /** An AppCompatEditText that reports no character locations while it has no layout. */
  static final class LayoutCheckingEditText extends AppCompatEditText {
    LayoutCheckingEditText(Context context, AttributeSet attrs) {
      super(context, attrs);
    }

    @Override
    public void addExtraDataToAccessibilityNodeInfo(
        @NonNull AccessibilityNodeInfo info,
        @NonNull String extraDataKey,
        @Nullable Bundle arguments) {
      if (!hasNoCharacterLocations(this, extraDataKey)) {
        super.addExtraDataToAccessibilityNodeInfo(info, extraDataKey, arguments);
      }
    }
  }
}
