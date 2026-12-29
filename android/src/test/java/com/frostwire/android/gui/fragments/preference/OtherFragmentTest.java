/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import androidx.preference.CheckBoxPreference;
import androidx.preference.SwitchPreference;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.fragments.FragmentTestHost;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class OtherFragmentTest {
  private MockedStatic<ConfigurationRepository> repository;

  @Before
  public void setUp() {
    repository = mockStatic(ConfigurationRepository.class);
  }

  @After
  public void tearDown() {
    repository.close();
  }

  @Test
  public void icebaseSwitchDefaultsOnAndSavesOptOut() {
    String key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
    repository.when(() -> ConfigurationRepository.getBoolean(key, true)).thenReturn(true);
    OtherFragment fragment = new OtherFragment();
    FragmentTestHost.launch(fragment);
    SwitchPreference icebase = fragment.findPreference(key);
    assertTrue(icebase.isChecked());
    assertEquals(fragment.getString(R.string.icebase_title), icebase.getTitle());
    assertEquals(fragment.getString(R.string.icebase_summary), icebase.getSummary());

    icebase.performClick();
    assertFalse(icebase.isChecked());
    repository.verify(() -> ConfigurationRepository.setBoolean(key, false));
  }

  @Test
  public void thereIsNoButtonForTheSearchCacheThatNoSearchUsed() {
    OtherFragment fragment = new OtherFragment();
    FragmentTestHost.launch(fragment);
    assertNull(fragment.findPreference("frostwire.prefs.internal.clear_index"));
  }

  @Test
  public void turningOffThePermanentNotificationCancelsTheStatusNotification() {
    OtherFragment fragment = new OtherFragment();
    FragmentTestHost.launch(fragment);
    Context app = ApplicationProvider.getApplicationContext();
    NotificationManager manager =
        (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
    manager.notify(Constants.NOTIFICATION_FROSTWIRE_STATUS, new Notification());
    assertEquals(1, shadowOf(manager).size());

    CheckBoxPreference permanent =
        fragment.findPreference(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION);
    assertTrue(PreferenceTestSupport.change(permanent, true));
    assertEquals(1, shadowOf(manager).size());
    assertTrue(PreferenceTestSupport.change(permanent, false));
    assertEquals(0, shadowOf(manager).size());
  }
}
