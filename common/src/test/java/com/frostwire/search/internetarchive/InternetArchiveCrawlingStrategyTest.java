/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.internetarchive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.util.http.HttpClient;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The files the crawler finds in an Internet Archive item: each must have something to download,
 * and a page that a person can read.
 */
class InternetArchiveCrawlingStrategyTest {

  private static final String ITEM =
      "{\"files\":{"
          + "\"/disc 1/song one.mp3\":{\"size\":\"100\",\"format\":\"VBR MP3\"},"
          + "\"/notes.pdf\":{\"size\":\"20\",\"format\":\"Text PDF\"},"
          + "\"/album_archive.torrent\":{\"size\":\"3\",\"format\":\"Archive BitTorrent\"},"
          + "\"/album_meta.xml\":{\"size\":\"5\",\"format\":\"Metadata\"}}}";

  @Test
  void everyFileHasADownload() {
    List<CompositeFileSearchResult> files = crawl();
    assertEquals(3, files.size());

    CompositeFileSearchResult song = files.get(0);
    assertEquals("song one.mp3", song.getFilename());
    assertEquals("song one (An album)", song.getDisplayName());
    assertEquals(100, song.getSize());
    assertEquals(
        "https://archive.org/download/album/disc%201/song%20one.mp3",
        song.getHttpDownloadUrl().orElseThrow());
    assertTrue(song.isStreamable());

    CompositeFileSearchResult document = files.get(1);
    assertEquals(
        "https://archive.org/download/album/notes.pdf",
        document.getHttpDownloadUrl().orElseThrow());
    assertFalse(document.isTorrent());

    CompositeFileSearchResult torrent = files.get(2);
    assertEquals(
        "https://archive.org/download/album/album_archive.torrent",
        torrent.getTorrentUrl().orElseThrow());
    assertFalse(torrent.isHttpDownloadable());
  }

  @Test
  void theDetailsPageOfAFileIsTheOnePeopleRead() {
    for (CompositeFileSearchResult file : crawl()) {
      assertEquals("https://archive.org/details/album", file.getDetailsUrl());
      assertFalse(file.isPreliminary());
    }
  }

  /** Crawls the item that the search answers with, as the performer does. */
  private static List<CompositeFileSearchResult> crawl() {
    List<FileSearchResult> found =
        new InternetArchiveSearchPattern()
            .parseResults(
                "{\"response\":{\"docs\":[{\"identifier\":\"album\",\"title\":\"An album\"}]}}");
    List<String> requested = new ArrayList<>();
    List<CompositeFileSearchResult> files = new ArrayList<>();
    new InternetArchiveCrawlingStrategy(answering(requested), 1000, 1)
        .crawlResults(
            found,
            new SearchListener() {
              @Override
              public void onResults(long token, List<? extends SearchResult> results) {
                results.forEach(r -> files.add((CompositeFileSearchResult) r));
              }

              @Override
              public void onError(long token, SearchError error) {}

              @Override
              public void onStopped(long token) {}
            },
            1);
    assertEquals(List.of("https://archive.org/details/album?output=json"), requested);
    return files;
  }

  private static HttpClient answering(List<String> requested) {
    return (HttpClient)
        Proxy.newProxyInstance(
            HttpClient.class.getClassLoader(),
            new Class<?>[] {HttpClient.class},
            (proxy, method, args) -> {
              if (method.getName().equals("get") && method.getReturnType() == String.class) {
                requested.add((String) args[0]);
                return ITEM;
              }
              throw new UnsupportedOperationException(method.getName());
            });
  }
}
