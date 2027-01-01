/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Initializes the JDK's drag classes off the EDT, without breaking them when a drag cursor can't be
 * loaded.
 *
 * <p>DragSource's static initializer loads six cursors and throws when one of them fails. Java
 * never runs a failed initializer again, so every later mouse press in a tree or table that allows
 * dragging threw NoClassDefFoundError before it could select anything (Icebase #0c8fc22cb4a3). The
 * toolkit keeps the cursors it has loaded and tries a failed one again, so they are loaded here
 * first, and the classes stay untouched until the first drag when that fails.
 */
final class DragSourceWarmUp {
  /** The desktop properties DragSource's static initializer reads. */
  static final List<String> CURSORS =
      List.of(
          "DnD.Cursor.CopyDrop",
          "DnD.Cursor.MoveDrop",
          "DnD.Cursor.LinkDrop",
          "DnD.Cursor.CopyNoDrop",
          "DnD.Cursor.MoveNoDrop",
          "DnD.Cursor.LinkNoDrop");

  /**
   * The first mouse press in a drag-enabled table initialized DragSource on the EDT, and the first
   * drag its DragSourceContext (Icebase #e1c372ba0f4b).
   */
  static final List<String> CLASSES =
      List.of("java.awt.dnd.DragSource", "java.awt.dnd.DragSourceContext");

  private DragSourceWarmUp() {}

  /** Loads the cursors, then initializes the classes; throws when a cursor can't be loaded. */
  static void warmUp() {
    if (GraphicsEnvironment.isHeadless()) {
      return;
    }
    warmUp(Toolkit.getDefaultToolkit()::getDesktopProperty, JdkWarmUp::initializeClasses);
  }

  static void warmUp(Function<String, ?> loadCursor, Consumer<List<String>> initialize) {
    CURSORS.forEach(loadCursor::apply);
    initialize.accept(CLASSES);
  }
}
