/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.activities.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** The navigation menu has Send Feedback, which opens a new post to @frostwire on X. */
public class NavigationMenuFeedbackTest {

  @Test
  public void sendFeedbackIsTheOnlyItemThatOpensX() {
    assertTrue(NavigationMenu.opensFeedbackOnX(R.id.menu_main_feedback));
    assertFalse(NavigationMenu.opensFeedbackOnX(R.id.menu_main_settings));
    assertFalse(NavigationMenu.opensFeedbackOnX(R.id.menu_main_search));
  }

  @Test
  public void feedbackUrlStartsANewPostToFrostWire() throws Exception {
    URI uri = URI.create(Constants.SOCIAL_URL_X_FEEDBACK);
    assertEquals("https", uri.getScheme());
    assertEquals("x.com", uri.getHost());
    assertEquals("/intent/post", uri.getPath());
    String text =
        URLDecoder.decode(
            uri.getRawQuery().substring("text=".length()), StandardCharsets.UTF_8.name());
    assertEquals("@frostwire ", text);
  }

  @Test
  public void menuShowsSendFeedbackWithTheXIconBeforeSettings() throws Exception {
    String menu = Files.readString(Path.of("res/menu/nav_view_menu.xml"));
    int feedback = menu.indexOf("@+id/menu_main_feedback");
    int settings = menu.indexOf("@+id/menu_main_settings");
    assertTrue("Send Feedback must be in the menu", feedback > 0);
    assertTrue("Send Feedback comes right before Settings", feedback < settings);
    String item = menu.substring(feedback, settings);
    assertTrue(item.contains("@drawable/menu_icon_x"));
    assertTrue(item.contains("@string/send_feedback"));
  }
}
