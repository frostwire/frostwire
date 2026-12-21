/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.views;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatTextView;
import com.frostwire.android.R;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Android 12's TextView throws a NullPointerException when an accessibility service asks for the
 * screen position of characters while the view has no text layout (frostwire/frostwire#1708,
 * Crashlytics 1ae69df8e612269dda61620cddf6b4a6): {@code populateCharacterBounds} calls {@code
 * mLayout.getLineForOffset} without a null check. A text view whose height is limited in lines (the
 * default) builds its layout just before that call, so the crash needs a height limit in pixels
 * ({@code setMaxHeight}, {@code setHeight}, {@code android:maxHeight}) and a request between a text
 * change and the next layout pass. The text views the app inflates must leave that request
 * unanswered while they have no layout, and answer it as before once they have one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, application = Application.class)
public class TextAccessibilityExtraDataTest {
  private static final String CHARACTER_LOCATIONS =
      AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY;

  private AppCompatActivity activity;
  private FrameLayout content;

  @Before
  public void setUp() {
    ActivityController<AppCompatActivity> controller =
        Robolectric.buildActivity(AppCompatActivity.class);
    controller.get().setTheme(R.style.Theme_FrostWire);
    activity = controller.setup().get();
    content = new FrameLayout(activity);
    activity.setContentView(content);
    shadowOf(Looper.getMainLooper()).idle();
  }

  /**
   * Puts {@code text} in the window with its height limited in pixels; its first layout waits for
   * the next traversal.
   */
  private <T extends TextView> T attached(T text) {
    text.setText("FrostWire");
    text.setMaxHeight(400);
    content.addView(text);
    return text;
  }

  private static Bundle firstThreeCharacters() {
    Bundle arguments = new Bundle();
    arguments.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, 0);
    arguments.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 3);
    return arguments;
  }

  private TextView inflated(String tag) {
    View view = activity.getDelegate().createView(null, tag, activity, null);
    assertNotNull(tag + " is inflated by AppCompat", view);
    return attached((TextView) view);
  }

  private static AccessibilityNodeInfo characterLocationsOf(TextView text) {
    AccessibilityNodeInfo info = new AccessibilityNodeInfo();
    text.addExtraDataToAccessibilityNodeInfo(info, CHARACTER_LOCATIONS, firstThreeCharacters());
    return info;
  }

  private static void layOut(TextView text) {
    shadowOf(Looper.getMainLooper()).idle();
    assertNotNull(text.getLayout());
  }

  @Test
  public void android12sTextViewThrowsWithoutALayout() {
    TextView plain = attached(new AppCompatTextView(activity));
    assertNull(plain.getLayout());

    assertThrows(NullPointerException.class, () -> characterLocationsOf(plain));
  }

  @Test
  public void inflatedTextViewsAnswerNothingBeforeTheirFirstLayout() {
    for (String tag : new String[] {"TextView", "Button", "EditText"}) {
      TextView text = inflated(tag);
      assertNull(tag + " has no layout yet", text.getLayout());

      AccessibilityNodeInfo info = characterLocationsOf(text);

      assertTrue(tag + " reports no locations", info.getExtras().isEmpty());
    }
  }

  @Test
  public void inflatedTextViewsStillAnswerOnceLaidOut() {
    for (String tag : new String[] {"TextView", "Button", "EditText"}) {
      TextView text = inflated(tag);
      layOut(text);

      AccessibilityNodeInfo info = characterLocationsOf(text);

      assertTrue(tag + " reports locations", info.getExtras().containsKey(CHARACTER_LOCATIONS));
    }
  }

  @Test
  public void theSearchFieldAnswersNothingBeforeItsFirstLayout() {
    FWAutoCompleteTextView field = attached(new FWAutoCompleteTextView(activity));
    assertNull(field.getLayout());

    assertTrue(characterLocationsOf(field).getExtras().isEmpty());

    layOut(field);
    assertTrue(characterLocationsOf(field).getExtras().containsKey(CHARACTER_LOCATIONS));
  }
}
