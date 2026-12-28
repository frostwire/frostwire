/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.net.URI;

/**
 * Fuzzes {@link IpfsUrl#parse(String)} with web seeds as a torrent's author could write them.
 * Whatever is accepted becomes a request to the user's own computer, so it must stay under {@code
 * /ipfs/} there.
 */
class IpfsUrlFuzzTest {
  private static final IpfsAddress GATEWAY = IpfsAddress.parse("http://127.0.0.1:8080");

  @FuzzTest
  void parse(FuzzedDataProvider data) {
    String seed = data.consumeRemainingAsString();
    IpfsUrl url = IpfsUrl.parse(seed);
    if (url == null) {
      return;
    }
    String local = url.at(GATEWAY);
    if (!local.startsWith("http://127.0.0.1:8080/ipfs/")
        || !local.chars().allMatch(c -> c > ' ' && c < 127)
        || !URI.create(local).normalize().getPath().startsWith("/ipfs/")
        || !url.equals(IpfsUrl.parse(local))) {
      throw new IllegalStateException(local);
    }
  }
}
