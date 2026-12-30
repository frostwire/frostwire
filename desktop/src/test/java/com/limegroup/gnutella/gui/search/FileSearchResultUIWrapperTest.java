/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.theme.SkinPopupMenu;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.engines.SearchEngineID;
import com.limegroup.gnutella.gui.GUIUtils;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import javax.swing.JMenuItem;
import org.junit.jupiter.api.Test;

class FileSearchResultUIWrapperTest {

  private static final String INFO_HASH = "0123456789abcdef0123456789abcdef01234567";
  private static final byte[] HOLDER = new byte[32];
  private static final String HOLDER_B64 =
      Base64.getUrlEncoder().withoutPadding().encodeToString(HOLDER);

  @Test
  void distributedResultUsesDetailsAndAlwaysOffersBrowseWhenHolderIsKnown() {
    String magnet = magnet("BACK 2 LIFE (audio).webm", "x.pe=192.0.2.4:6889");
    CompositeFileSearchResult result = result("Distributed", magnet);
    FileSearchResultUIWrapper wrapper = wrapper(result);
    SkinPopupMenu menu =
        (SkinPopupMenu) wrapper.createMenu(baseMenu(), new SearchResultDataLine[] {null}, null);

    assertTrue(hasItem(menu, "Distributed Result Details"));
    assertTrue(hasItem(menu, "Browse Shared Torrents"));
    assertFalse(hasItem(menu, "View in Distributed"));

    DistributedSearchResultDetailsWindow.Details details =
        DistributedSearchResultDetailsWindow.describe(result, "back 2 life", null);
    assertTrue(details.description.contains(INFO_HASH));
    assertTrue(details.description.contains("192.0.2.4:6889"));
    assertTrue(details.description.contains(magnet));
    assertArrayEquals(HOLDER, details.holderPub);
  }

  @Test
  void detailsAreLabeledFieldsAndIdentifiersAreCopyable() {
    String magnet = magnet("BACK 2 LIFE (audio).webm", "x.pe=192.0.2.4:6889&x.pe=10.0.0.5:6889");
    DistributedSearchResultDetailsWindow.Details details =
        DistributedSearchResultDetailsWindow.describe(
            result("Distributed", magnet), "back 2 life", null);

    assertEquals(INFO_HASH, field(details, "Info Hash").value);
    assertTrue(field(details, "Info Hash").copyable);
    assertTrue(field(details, "IceBridge Holder ID").copyable);
    assertEquals("192.0.2.4:6889\n10.0.0.5:6889", field(details, "Seeder endpoints").value);
    assertTrue(field(details, "Seeder endpoints").copyable);
    assertFalse(field(details, "Size").copyable, "plain facts are not copy targets");

    DistributedSearchResultDetailsWindow.Field magnetField = field(details, "Magnet URI");
    assertTrue(magnetField.copyable);
    assertEquals(magnet, magnetField.value, "copy always uses the full magnet");
    assertTrue(
        magnetField.display.length() <= DistributedSearchResultDetailsWindow.MAX_DISPLAY_CHARS);
    assertTrue(magnetField.display.endsWith("\u2026"));
  }

  @Test
  void theDetailsShowTheSizeThatTheResultsShow() {
    long size = 1_900_000_000L;
    CompositeFileSearchResult result = directFile().size(size).build();
    assertEquals(
        GUIUtils.getBytesInHuman(size),
        field(DistributedSearchResultDetailsWindow.describe(result, "song", null), "Size").value);
  }

  private static DistributedSearchResultDetailsWindow.Field field(
      DistributedSearchResultDetailsWindow.Details details, String label) {
    for (DistributedSearchResultDetailsWindow.Field f : details.fields) {
      if (f.label.equals(label)) {
        return f;
      }
    }
    throw new AssertionError("missing field " + label);
  }

  @Test
  void webSearchResultRetainsItsProviderPageAction() {
    FileSearchResultUIWrapper wrapper = wrapper(result("YouTube", magnet("video.webm", "")));
    SkinPopupMenu menu =
        (SkinPopupMenu) wrapper.createMenu(baseMenu(), new SearchResultDataLine[] {null}, null);

    assertTrue(hasItem(menu, "View in YouTube"));
    assertFalse(hasItem(menu, "Distributed Result Details"));
    assertFalse(hasItem(menu, "Browse Shared Torrents"));
  }

  @Test
  void downloadingADirectFileStartsOneWebDownload() {
    assertEquals(
        List.of("https://example.test/a/song.mp3|Song (An album)|song.mp3|4096"),
        webDownloadsOf(directFile().build()));
  }

  @Test
  void aFileThatCanAlsoBeStreamedIsDownloadedToo() {
    assertEquals(
        List.of("https://example.test/a/song.mp3|Song (An album)|song.mp3|4096"),
        webDownloadsOf(directFile().streaming("https://example.test/a/song.mp3").build()));
  }

  @Test
  void downloadingAFileMarksOnlyThatFileOfItsItem() {
    String page = "https://example.test/item";
    String song = keyOf(directFile().detailsUrl(page).build());
    String other =
        keyOf(directFile().download("https://example.test/a/b.mp3").detailsUrl(page).build());
    String torrent =
        keyOf(
            CompositeFileSearchResult.builder()
                .filename("item.torrent")
                .detailsUrl(page)
                .torrent("https://example.test/item.torrent", "", 3, null)
                .build());
    assertEquals(3, Set.of(song, other, torrent).size());
  }

  private static String keyOf(CompositeFileSearchResult result) {
    return DownloadedSearchResults.keyOf(wrapper(result));
  }

  @Test
  void theFileIsSavedWithANameTheSystemAccepts() {
    String started = webDownloadsOf(directFile().filename("हिन्दी\tगीत.mp3").build()).get(0);
    assertEquals("हिन्दी_गीत.mp3", started.split("\\|")[2]);
  }

  @Test
  void aResultWithNothingToDownloadStartsNothing() {
    CompositeFileSearchResult nothing =
        CompositeFileSearchResult.builder().displayName("Song").filename("song.mp3").build();
    assertEquals(List.of(), webDownloadsOf(nothing));
  }

  private static CompositeFileSearchResult.Builder directFile() {
    return CompositeFileSearchResult.builder()
        .displayName("Song (An album)")
        .filename("song.mp3")
        .size(4096)
        .source("Internet Archive")
        .download("https://example.test/a/song.mp3");
  }

  private static List<String> webDownloadsOf(CompositeFileSearchResult result) {
    List<String> started = new ArrayList<>();
    new FileSearchResultUIWrapper(
            result,
            DesktopSearchEngines.byId(SearchEngineID.INTERNET_ARCHIVE_ID),
            "song",
            (url, title, saveFileAs, size) ->
                started.add(url + "|" + title + "|" + saveFileAs + "|" + size))
        .download(false);
    return started;
  }

  private static CompositeFileSearchResult result(String source, String magnet) {
    return CompositeFileSearchResult.builder()
        .displayName("BACK 2 LIFE (audio).webm")
        .filename("BACK 2 LIFE (audio).webm")
        .size(1024)
        .detailsUrl(magnet)
        .source(source)
        .creationTime(1_700_000_000L)
        .torrent(magnet, INFO_HASH, 0, magnet)
        .build();
  }

  private static FileSearchResultUIWrapper wrapper(CompositeFileSearchResult result) {
    return new FileSearchResultUIWrapper(
        result, DesktopSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID), "back 2 life");
  }

  private static String magnet(String name, String extra) {
    return "magnet:?xt=urn:btih:"
        + INFO_HASH
        + "&dn="
        + name.replace(' ', '+')
        + (extra.isEmpty() ? "" : "&" + extra)
        + "&x.hp="
        + HOLDER_B64;
  }

  private static boolean hasItem(SkinPopupMenu menu, String text) {
    for (int i = 0; i < menu.getComponentCount(); i++) {
      if (menu.getComponent(i) instanceof JMenuItem
          && text.equals(((JMenuItem) menu.getComponent(i)).getText())) {
        return true;
      }
    }
    return false;
  }

  private static SkinPopupMenu baseMenu() {
    SkinPopupMenu menu = new SkinPopupMenu();
    menu.add(new JMenuItem("Base 1"));
    menu.add(new JMenuItem("Base 2"));
    menu.add(new JMenuItem("Base 3"));
    return menu;
  }
}
