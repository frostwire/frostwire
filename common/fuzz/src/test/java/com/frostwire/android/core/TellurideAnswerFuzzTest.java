/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;

/**
 * Fuzzes how Android reads the native Telluride library's answer: {@code errorMessage} decides
 * whether the text is an error object and extracts its message. The answer carries text a site made
 * Telluride say, so it is untrusted. The contract: null exactly when the text does not start with
 * the error object, never a throw, never a null for an error object.
 */
class TellurideAnswerFuzzTest {

  @FuzzTest
  void errorMessage(FuzzedDataProvider data) {
    String json = data.consumeRemainingAsString();
    String message = TellurideAnswer.errorMessage(json);
    boolean looksLikeAnError = json.startsWith("{\"type\":\"error\"");
    if (looksLikeAnError == (message == null)) {
      throw new IllegalStateException(
          "errorMessage returned "
              + message
              + " for a "
              + (looksLikeAnError ? "" : "non-")
              + "error answer");
    }
  }
}
