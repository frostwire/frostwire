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

package com.frostwire.android.gui.services;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ApplicationProvider;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Android starts the whole app, and with it the torrent engine, to tell it that the phone started.
 * From Android 12 {@link Engine} starts the transfer service only while the app is on the screen,
 * so the app doesn't ask to be told.
 */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class StartAtBootTest {

  @Test
  @Config(sdk = 31)
  public void theAppDoesNotStartWithThePhoneWhereItsServiceCannot() {
    assertEquals(List.of(), startedAtBoot());
  }

  @Test
  @Config(sdk = 30)
  public void theAppStillStartsWithThePhoneOnAndroid11() {
    assertEquals(List.of(EngineBroadcastReceiver.class.getName()), startedAtBoot());
  }

  private static List<String> startedAtBoot() {
    Context context = ApplicationProvider.getApplicationContext();
    Intent boot = new Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(context.getPackageName());
    return context.getPackageManager().queryBroadcastReceivers(boot, 0).stream()
        .map(found -> found.activityInfo.name)
        .collect(Collectors.toList());
  }
}
