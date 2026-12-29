/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.frostwire.search.internetarchive.InternetArchiveCrawlingStrategy;
import com.frostwire.search.one337x.One337xCrawlingStrategy;
import com.frostwire.util.http.HttpClient;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * An engine that needs a second page for each result reads up to a hundred of them, one after
 * another. It must show what each page gives at once, and read no more of them when the search is
 * stopped: it went on to the last page, for minutes, and kept its thread from the next search.
 */
class SearchPerformerCrawlTest {

  private static final String ARCHIVE_PAGE =
      "{\"files\":{\"/song.mp3\":{\"size\":\"1\",\"format\":\"VBR MP3\"}}}";
  private static final String TORRENT_PAGE =
      "<div class=\"box-info-heading clearfix\"><a class=\"x\" href=\"magnet:?xt=urn:btih:aa\""
          + " onclick=\"y\">m</a><strong>Language</strong><span>English</span>"
          + "<strong>Total size</strong><span>1 MB</span>"
          + "<strong>Date uploaded</strong><span>today</span>"
          + "<strong>Seeders</strong><span class=\"seeds\">5</span>";

  /** What happened, in order: the pages asked for and the results that arrived. */
  private final List<String> events = new ArrayList<>();

  private SearchPerformer performer;

  @Test
  void aStoppedInternetArchiveSearchReadsNoMorePages() {
    crawl(new InternetArchiveCrawlingStrategy(answering(ARCHIVE_PAGE, this::stop), 1000));
    assertEquals(List.of("page 1"), events);
  }

  @Test
  void aStopped1337xSearchReadsNoMorePages() {
    crawl(new One337xCrawlingStrategy(answering(TORRENT_PAGE, this::stop), 1000));
    assertEquals(List.of("page 1"), events);
  }

  @Test
  void theFilesOfEachInternetArchivePageArriveAtOnce() {
    crawl(new InternetArchiveCrawlingStrategy(answering(ARCHIVE_PAGE, page -> {}), 1000));
    assertEquals(
        List.of(
            "page 1", "song (Result 1)", "page 2", "song (Result 2)", "page 3", "song (Result 3)"),
        events);
  }

  @Test
  void theTorrentOfEach1337xPageArrivesAtOnce() {
    crawl(new One337xCrawlingStrategy(answering(TORRENT_PAGE, page -> {}), 1000));
    assertEquals(List.of("page 1", "Result 1", "page 2", "Result 2", "page 3", "Result 3"), events);
  }

  @Test
  void aPageThatFailsDoesNotHideTheOthers() {
    crawl(
        new One337xCrawlingStrategy(
            answering(
                TORRENT_PAGE,
                page -> {
                  if (page.equals("2")) {
                    throw new IllegalStateException("broken page");
                  }
                }),
            1000));
    assertEquals(List.of("page 1", "Result 1", "page 2", "page 3", "Result 3"), events);
  }

  private void stop(String page) {
    performer.stop();
  }

  /** Runs a search that finds three results, each with a page to read. */
  private void crawl(CrawlingStrategy strategy) {
    List<FileSearchResult> found = new ArrayList<>();
    for (int i = 1; i <= 3; i++) {
      found.add(
          CompositeFileSearchResult.builder()
              .displayName("Result " + i)
              .filename("item" + i)
              .detailsUrl("https://example.org/" + i)
              .preliminary(true)
              .build());
    }
    SearchPattern pattern =
        new SearchPattern() {
          @Override
          public String getSearchUrl(String encodedKeywords) {
            return "https://example.org/search";
          }

          @Override
          public List<FileSearchResult> parseResults(String responseBody) {
            return found;
          }
        };
    performer =
        new SearchPerformer(
            1, "q", "q", pattern, strategy, 1000, client((url) -> "the search page"));
    performer.setListener(
        new SearchListener() {
          @Override
          public void onResults(long token, List<? extends SearchResult> results) {
            results.forEach(r -> events.add(r.getDisplayName()));
          }

          @Override
          public void onError(long token, SearchError error) {
            events.add("error " + error.message());
          }

          @Override
          public void onStopped(long token) {}
        });
    performer.perform();
  }

  /** Answers every page, after telling which one was asked for. */
  private HttpClient answering(String body, Consumer<String> whileReading) {
    return client(
        url -> {
          String page = url.substring(url.lastIndexOf('/') + 1);
          events.add("page " + page);
          whileReading.accept(page);
          return body;
        });
  }

  private interface Answer {
    String to(String url) throws IOException;
  }

  private static HttpClient client(Answer answer) {
    return (HttpClient)
        Proxy.newProxyInstance(
            HttpClient.class.getClassLoader(),
            new Class<?>[] {HttpClient.class},
            (proxy, method, args) -> {
              if (!method.getName().equals("get")) {
                throw new UnsupportedOperationException(method.getName());
              }
              return answer.to((String) args[0]);
            });
  }
}
