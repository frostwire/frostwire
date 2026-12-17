/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * SearchResultDisplayer.addQueryResult retitles the search tab, "query (N results)", once per
 * result. The tab header needs the theme images to be built, which a headless test can't load, so
 * these check the source: the title label must be a SizeStableLabel (see SizeStableLabelTest), or
 * each result re-lays out the whole window (frostwire/frostwire#1342); the close button must stay
 * reachable from the keyboard; and a theme switch must restyle the close icons of open tabs.
 */
class SearchTabbedPaneTitleTest {

  @Test
  void searchTabTitleIsASizeStableLabel() throws Exception {
    String source = source("SearchTabbedPane.java");
    assertTrue(
        source.contains("labelText=newSizeStableLabel()"),
        "the per-result search tab title must be a SizeStableLabel");
  }

  @Test
  void theCloseButtonIsReachableFromTheKeyboardButAClickKeepsTheFocus() throws Exception {
    String source = source("SearchTabbedPane.java");
    assertFalse(
        source.contains("buttonClose.setFocusable(false)"),
        "keyboard users must be able to Tab to Close Tab");
    assertTrue(
        source.contains("buttonClose.setRequestFocusEnabled(false)"),
        "clicking Close Tab must not take the focus from the search box or the results");
    assertTrue(source.contains("I18n.tr(\"CloseTab\")"), "Close Tab has a translated label");
    assertTrue(
        source.contains("buttonClose.getAccessibleContext().setAccessibleName(closeLabel)"),
        "screen readers announce Close Tab");
    assertTrue(
        source.contains("buttonClose.setToolTipText(closeLabel)"), "Close Tab has a tooltip");
  }

  @Test
  void theFocusedCloseButtonShowsTheHighlightedIcon() throws Exception {
    String source = source("SearchTabbedPane.java");
    int gained = source.indexOf("publicvoidfocusGained(FocusEvente)");
    int lost = source.indexOf("publicvoidfocusLost(FocusEvente)");
    assertTrue(gained >= 0 && lost > gained, "the close button listens to its focus");
    assertTrue(
        source.substring(gained, lost).contains("buttonClose.setIcon(selectedIcon)"),
        "with no focus ring painted, focus shows as the highlighted icon");
    assertTrue(
        source.substring(lost).contains("buttonClose.setIcon(plainIcon)"),
        "losing the focus restores the plain icon");
  }

  @Test
  void aThemeSwitchRestylesTheCloseIconsOfOpenTabsOnce() throws Exception {
    String pane = source("SearchTabbedPane.java");
    int updateUi = pane.indexOf("publicvoidupdateUI(){");
    assertTrue(updateUi >= 0, "SearchTabbedPane hears the look and feel change");
    assertTrue(
        pane.indexOf("CancelSearchIconProxy.refreshIfThemeChanged();", updateUi) > updateUi,
        "the tabbed pane rebuilds the shared close icons for the new theme");

    String proxy = source("CancelSearchIconProxy.java");
    assertFalse(
        proxy.contains("_cancelIcon"),
        "a proxy must paint the shared icon, not a copy taken when its tab opened");
    assertTrue(
        proxy.contains("iconsTheme!=null&&iconsTheme!=ThemeMediator.getCurrentTheme()"),
        "icons are rebuilt only after the first load and only for a different theme");
    // The startup preload list (ResourceManager.SEARCH_TAB_THEME_IMAGES) still covers them.
    assertTrue(proxy.contains("getThemeImage(\"kill\")"));
    assertTrue(proxy.contains("getThemeImage(\"kill_on\")"));
  }

  /** The source of a file of this package, without whitespace, so formatting does not matter. */
  private static String source(String fileName) throws IOException {
    String relative = "src/main/java/com/limegroup/gnutella/gui/search/" + fileName;
    Path path = Path.of(relative);
    if (!Files.exists(path)) {
      path = Path.of("desktop", relative);
    }
    return Files.readString(path).replaceAll("\\s+", "");
  }
}
