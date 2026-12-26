/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The tracker dialogs never wait for libtorrent on the EDT. */
class TrackerDialogsThreadTest {
  private static final String OLD = "http://old.example/announce";
  private static final String NEW = "http://new.example/announce";

  private final List<Runnable> background = new ArrayList<>();
  private final List<String> calls = new ArrayList<>();

  private final Supplier<Set<String>> read =
      () -> {
        assertFalse(SwingUtilities.isEventDispatchThread(), "read on the EDT");
        calls.add("read");
        return Set.of(OLD);
      };

  @Test
  void theEditorWaitsForTheTrackersWithoutBlockingAndCannotSaveAnEmptyList() throws Exception {
    JTextArea[] text = new JTextArea[1];
    JButton[] accept = new JButton[1];
    SwingUtilities.invokeAndWait(
        () -> {
          text[0] = new JTextArea();
          accept[0] = new JButton();
          BTDownloadMediatorAdvancedMenuFactory.loadTrackers(
              read, text[0], accept[0], background::add);
          assertFalse(text[0].isEnabled());
          assertFalse(accept[0].isEnabled());
        });
    assertEquals(List.of(), calls);
    background.getFirst().run();
    SwingUtilities.invokeAndWait(
        () -> {
          assertEquals(OLD, text[0].getText().trim());
          assertTrue(text[0].isEnabled());
          assertTrue(accept[0].isEnabled());
        });
  }

  @Test
  void addingReadsAndWritesInTheBackgroundAndAnswersOnTheEdt() throws Exception {
    add(NEW);
    assertEquals(List.of("read", "write 2", "added true"), calls);
  }

  @Test
  void aTrackerAlreadyThereIsNotWrittenAgain() throws Exception {
    add(OLD);
    assertEquals(List.of("read", "duplicate true"), calls);
  }

  private void add(String url) throws Exception {
    SwingUtilities.invokeAndWait(
        () ->
            BTDownloadMediatorAdvancedMenuFactory.addTracker(
                url,
                read,
                urls -> {
                  assertFalse(SwingUtilities.isEventDispatchThread(), "write on the EDT");
                  calls.add("write " + urls.size());
                },
                () -> calls.add("added " + SwingUtilities.isEventDispatchThread()),
                () -> calls.add("duplicate " + SwingUtilities.isEventDispatchThread()),
                background::add));
    assertEquals(List.of(), calls);
    background.getFirst().run();
    SwingUtilities.invokeAndWait(() -> {});
  }
}
