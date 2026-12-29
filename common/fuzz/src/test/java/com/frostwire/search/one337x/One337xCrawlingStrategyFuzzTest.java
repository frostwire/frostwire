/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.one337x;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.util.http.HttpClient;
import java.io.IOException;
import java.lang.reflect.Proxy;

/**
 * Fuzzes how the 1337x crawler turns a torrent's detail page (fetched from whichever mirror
 * answered, for every search result) into a complete torrent result. The HTTP client is a {@link
 * Proxy} that answers every request with the fuzzed page, so nothing touches the network. The
 * answers never fail, so a throw, a page that takes seconds to parse, or a null among the results
 * is a finding. Failures to parse a page are logged without the exception, so the harness cannot
 * see the ones it swallows.
 */
class One337xCrawlingStrategyFuzzTest {

  private static final FileSearchResult PRELIMINARY =
      CompositeFileSearchResult.builder()
          .displayName("ubuntu-24.04.1-desktop-amd64.iso")
          .filename("ubuntu-24.04.1-desktop-amd64.iso.torrent")
          .size(-1)
          .detailsUrl("https://www.1377x.to/torrent/6187471/ubuntu-24-04-1-desktop-amd64-iso/")
          .source("1337x")
          .creationTime(0)
          .preliminary(false)
          .crawlable()
          .build();

  @FuzzTest
  void crawlResults(FuzzedDataProvider data) throws IOException {
    String detailsHtml = data.consumeRemainingAsString();
    One337xCrawlingStrategy crawler = new One337xCrawlingStrategy(answering(detailsHtml), 1000);
    for (FileSearchResult r : crawler.crawl(PRELIMINARY)) {
      if (r == null) {
        throw new IllegalStateException("the crawler gave a null result");
      }
    }
  }

  private static HttpClient answering(String body) {
    return (HttpClient)
        Proxy.newProxyInstance(
            HttpClient.class.getClassLoader(),
            new Class<?>[] {HttpClient.class},
            (proxy, method, args) -> {
              if (method.getName().equals("get") && method.getReturnType() == String.class) {
                return body;
              }
              throw new UnsupportedOperationException(method.getName());
            });
  }
}
