/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.limegroup.gnutella.gui.menu;

import static org.junit.jupiter.api.Assertions.*;

import com.limegroup.gnutella.gui.GUIConstants;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Help &gt; Send Feedback used to post a form to a server that no longer answers, so feedback was
 * lost. It now opens a new post to @frostwire on X, and the status bar shows only X and Facebook.
 */
class SendFeedbackOnXTest {

  private static final Path SRC = Path.of("src/main/java/com/limegroup/gnutella/gui");
  private static final Path IMAGES = Path.of("resources/org/limewire/gui/images");

  @Test
  void sendFeedbackOpensANewPostToFrostWireOnX() {
    List<String> opened = new ArrayList<>();
    new HelpMenu.SendFeedbackOnXAction(opened::add).actionPerformed(null);
    assertEquals(List.of(GUIConstants.X_FEEDBACK_URL), opened);

    URI uri = URI.create(opened.get(0));
    assertEquals("https", uri.getScheme());
    assertEquals("x.com", uri.getHost());
    assertEquals("/intent/post", uri.getPath());
    String text =
        URLDecoder.decode(uri.getRawQuery().substring("text=".length()), StandardCharsets.UTF_8);
    assertEquals("@frostwire ", text);
  }

  @Test
  void theOldFeedbackFormIsGone() throws Exception {
    assertFalse(Files.exists(SRC.resolve("SendFeedbackDialog.java")));
    try (var files = Files.walk(Path.of("src/main/java"))) {
      for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
        assertFalse(
            Files.readString(f).contains("feedback.php"), f + " still posts to feedback.php");
      }
    }
  }

  @Test
  void statusBarShowsXFirstThenFacebookAndNoOtherNetworks() throws Exception {
    String statusLine = Files.readString(SRC.resolve("StatusLine.java"));
    for (String gone : List.of("discord", "instagram", "twitter")) {
      assertFalse(statusLine.toLowerCase().contains(gone), "StatusLine still mentions " + gone);
    }
    int x = statusLine.indexOf("BAR.add(xButton");
    int facebook = statusLine.indexOf("BAR.add(facebookButton");
    assertTrue(x > 0 && facebook > x, "X must come first, then Facebook");
  }

  @Test
  void theXIconsExistWithTheirHoverVariantsAndTheOldOnesAreGone() {
    for (String icon : List.of("x", "x_over", "x_under", "social_wizard_x", "facebook")) {
      assertTrue(Files.exists(IMAGES.resolve(icon + ".png")), icon + ".png is missing");
    }
    for (String icon :
        List.of("twitter", "twitter_over", "twitter_under", "discord", "instagram")) {
      assertFalse(Files.exists(IMAGES.resolve(icon + ".png")), icon + ".png should be gone");
    }
  }
}
