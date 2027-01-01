/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Icebase #0c8fc22cb4a3: a cursor that failed once broke every later press in the Library tree. */
class DragSourceWarmUpTest {
  private final List<String> steps = new ArrayList<>();

  @Test
  void theCursorsLoadBeforeTheClassesAreInitialized() {
    DragSourceWarmUp.warmUp(steps::add, steps::addAll);

    // The names DragSource.java reads, in its order: a missing one could still break the class.
    assertEquals(
        List.of(
            "DnD.Cursor.CopyDrop",
            "DnD.Cursor.MoveDrop",
            "DnD.Cursor.LinkDrop",
            "DnD.Cursor.CopyNoDrop",
            "DnD.Cursor.MoveNoDrop",
            "DnD.Cursor.LinkNoDrop",
            "java.awt.dnd.DragSource",
            "java.awt.dnd.DragSourceContext"),
        steps);
  }

  @Test
  void aCursorThatFailsLeavesTheClassesForTheFirstDrag() {
    for (String broken : DragSourceWarmUp.CURSORS) {
      RuntimeException failure = new RuntimeException("failed to load system cursor: " + broken);

      RuntimeException thrown =
          assertThrows(
              RuntimeException.class,
              () ->
                  DragSourceWarmUp.warmUp(
                      name -> {
                        if (name.equals(broken)) {
                          throw failure;
                        }
                        return null;
                      },
                      steps::addAll));

      assertEquals(failure, thrown);
      assertTrue(steps.isEmpty(), broken);
    }
  }

  @Test
  void theClassesExistAndNoOtherListInitializesThem() {
    for (String name : DragSourceWarmUp.CLASSES) {
      assertDoesNotThrow(() -> Class.forName(name, false, getClass().getClassLoader()));
    }
    assertTrue(Collections.disjoint(JdkWarmUp.classesToInitialize(true), DragSourceWarmUp.CLASSES));
  }
}
