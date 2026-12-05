/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** A Telluride that hangs must not hold the search thread for ever. */
final class TellurideSearchPerformerTimeoutTest {

  private static final class Listener implements TellurideSearchPerformerListener {
    final List<String> errors = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void onTellurideBinaryNotFound(IllegalArgumentException e) {}

    @Override
    public void onTellurideJSONResult(
        long token, TellurideSearchPerformer.TellurideJSONResult result) {}

    @Override
    public void onError(long token, String errorMessage) {
      errors.add(errorMessage);
    }

    @Override
    public void onSearchResults(long token, List<TellurideSearchResult> results) {}
  }

  @Test
  @Timeout(60)
  void aTelluridethatNeverAnswersIsKilledAndTheSearchEndsWithOneError(@TempDir File tmp)
      throws Exception {
    Assumptions.assumeTrue(
        new File("/bin/sh").canExecute() && !System.getProperty("os.name").startsWith("Windows"));
    File script = new File(tmp, "telluride.sh");
    Files.writeString(script.toPath(), "#!/bin/sh\nsleep 120\n");
    Assumptions.assumeTrue(script.setExecutable(true));
    Listener listener = new Listener();
    long timeout = TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS;
    TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS = 1;
    try {
      TellurideSearchPerformer performer =
          new TellurideSearchPerformer(1, "http://example.test/v", listener, script, false);

      long start = System.nanoTime();
      performer.perform();
      long seconds = (System.nanoTime() - start) / 1_000_000_000L;

      assertTrue(seconds < 30, "perform() gave up after " + seconds + " s");
      Thread.sleep(500); // the killed process' own end must not report a second error
      assertEquals(List.of("Telluride did not answer in time"), listener.errors);
    } finally {
      TellurideSearchPerformer.METADATA_TIMEOUT_SECONDS = timeout;
    }
  }
}
