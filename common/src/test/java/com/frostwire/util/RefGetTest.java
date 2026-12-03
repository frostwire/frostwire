/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.ref.WeakReference;
import org.junit.jupiter.api.Test;

/**
 * Ref.get reads a reference once, null-safe (alive() then get() reads twice and can race the GC).
 */
class RefGetTest {

  @Test
  void aNullReferenceGivesNull() {
    assertNull(Ref.get(null));
  }

  @Test
  void aLiveReferenceGivesItsReferent() {
    Object o = new Object();
    assertSame(o, Ref.get(new WeakReference<>(o)));
  }

  @Test
  void aClearedReferenceGivesNull() {
    WeakReference<Object> ref = new WeakReference<>(new Object());
    ref.clear();
    assertNull(Ref.get(ref));
  }

  @Test
  void theReferenceIsReadExactlyOnce() {
    final int[] reads = {0};
    Object o = new Object();
    WeakReference<Object> counting =
        new WeakReference<>(o) {
          @Override
          public Object get() {
            reads[0]++;
            return super.get();
          }
        };
    Ref.get(counting);
    assertEquals(1, reads[0]);
  }
}
