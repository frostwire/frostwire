/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Links written by strangers open web pages and magnets, never files or other programs. */
class LauncherOpenUrlTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://example.org",
        "HTTPS://example.org/a?b=c",
        "magnet:?xt=urn:btih:0123456789012345678901234567890123456789"
      })
  void webPagesAndMagnetsAreOpened(String url) throws Exception {
    assertEquals(url, open(url));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "file:///C:/Windows/notepad.exe",
        "file://host/share/a.exe",
        "smb://host/share",
        "calc.exe",
        "ms-settings:",
        "http:",
        ""
      })
  void anythingElseIsRefusedOffTheEdt(String url) throws Exception {
    assertInstanceOf(SecurityException.class, open(url));
  }

  /** Returns the address that reached the browser, or the failure that was reported. */
  private static Object open(String url) throws Exception {
    CompletableFuture<Object> result = new CompletableFuture<>();
    CompletableFuture<Boolean> onEdt = new CompletableFuture<>();
    SwingUtilities.invokeAndWait(
        () ->
            Launcher.openURL(
                url,
                uri -> {
                  onEdt.complete(SwingUtilities.isEventDispatchThread());
                  result.complete(uri.toString());
                },
                e -> {
                  onEdt.complete(SwingUtilities.isEventDispatchThread());
                  result.complete(e);
                }));
    assertFalse(onEdt.get(5, TimeUnit.SECONDS));
    return result.get(5, TimeUnit.SECONDS);
  }
}
