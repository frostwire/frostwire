/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.gui.FramedDialog;
import com.limegroup.gnutella.gui.LimeJFrame;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The test JVM is headless, so this guards the source shape of two bugs, each verified on a real
 * screen: {@code showDialog()} made the dialog non-modal and then disposed its window right away,
 * so the setup wizard vanished the instant it appeared; and the wizard opened a second, invisible
 * window to get a taskbar button on Windows (frostwire/frostwire#1739).
 */
class FramedDialogTest {

  private static String source() throws Exception {
    return Files.readString(
            Path.of(System.getProperty("user.dir"))
                .resolve("src/main/java/com/limegroup/gnutella/gui/FramedDialog.java"),
            StandardCharsets.UTF_8)
        .replaceAll("\\s+", "");
  }

  private static String showDialogBody() throws Exception {
    String compact = source();
    int start = compact.indexOf("publicvoidshowDialog(RunnableonClosed){");
    int end = compact.indexOf("publicJDialoggetDialog()");
    assertTrue(start >= 0 && end > start);
    return compact.substring(start, end);
  }

  @Test
  void showDialogNeverForcesTheDialogNonModal() throws Exception {
    assertFalse(showDialogBody().contains("setModal(false)"));
  }

  @Test
  void dialogIsDisposedOnlyAfterItReturns() throws Exception {
    String body = showDialogBody();
    int shown = body.indexOf("dialog.setVisible(true);");
    int disposed = body.indexOf("finally{dialog.dispose();onClosed.run();}");
    assertTrue(shown >= 0, "dialog must be shown");
    assertTrue(
        disposed > shown,
        "dispose(), then onClosed, must run after setVisible returns, in a finally");
  }

  @Test
  void theDialogIsTheOnlyWindowAndHasNoOwner() throws Exception {
    String source = source();
    assertTrue(
        source.contains("newJDialog((Window)null)"),
        "a dialog with an owner, even Swing's shared one, has no taskbar button on Windows");
    assertFalse(
        LimeJFrame.class.isAssignableFrom(FramedDialog.class), "no frame around the dialog");
    assertEquals(1, source.split("setVisible\\(true\\)", -1).length - 1, "windows shown");
  }
}
