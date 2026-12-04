/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.util;

import java.lang.ref.*;

/**
 * Small helpers to create and inspect {@code java.lang.ref} references, so callers can choose the
 * strength of a reference by method name and handle {@code null} references uniformly.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Ref {
  private Ref() {}

  /**
   * Returns {@code obj} itself, named so that code can show it picks a strong reference.
   *
   * @param obj the object
   * @return {@code obj}
   */
  public static <T> T strong(T obj) {
    return obj;
  }

  /**
   * Wraps an object in a weak reference, cleared by the garbage collector as soon as the object is
   * only weakly reachable.
   *
   * @param obj the referent
   */
  public static <T> WeakReference<T> weak(T obj) {
    return new WeakReference<T>(obj);
  }

  /**
   * Wraps an object in a soft reference, kept by the garbage collector until memory is needed.
   *
   * @param obj the referent
   */
  public static <T> SoftReference<T> soft(T obj) {
    return new SoftReference<T>(obj);
  }

  /**
   * Wraps an object in a phantom reference that is enqueued once the object has been finalized, for
   * cleanup actions.
   *
   * @param obj the referent
   * @param q the queue the reference is enqueued on
   */
  public static <T> PhantomReference<T> phantom(T obj, ReferenceQueue<? super T> q) {
    return new PhantomReference<T>(obj, q);
  }

  /**
   * The referent, read once. {@code Ref.alive(ref)} followed by {@code ref.get()} reads twice, and
   * the garbage collector can clear a weak reference in between (a null where the check promised an
   * object); read once into a local instead.
   *
   * @return the referent, or null when the reference is null or was cleared
   */
  public static <T> T get(Reference<T> ref) {
    return ref != null ? ref.get() : null;
  }

  /**
   * Returns whether the reference exists and its referent has not been cleared. The referent can
   * still be cleared right after this returns, so use {@link #get(Reference)} when the object
   * itself is needed.
   *
   * @param ref the reference, may be {@code null}
   */
  public static <T> boolean alive(Reference<T> ref) {
    return ref != null && ref.get() != null;
  }

  /**
   * Clears the reference so that it no longer holds its referent. Does nothing for {@code null};
   * any exception is printed and swallowed.
   *
   * @param ref the reference to clear, may be {@code null}
   */
  public static void free(Reference<?> ref) {
    try {
      if (ref != null) {
        ref.clear();
      }
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }
}
