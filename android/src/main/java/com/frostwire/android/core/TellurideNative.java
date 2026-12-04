/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android.core;

/**
 * The entry points of {@code libtelluride_jni.so}, the Rust rewrite of Telluride (the {@code
 * telluride} submodule, crate {@code rs/jni}). The native names are fixed by that library, so the
 * package, class name and signatures here must not change.
 *
 * <p>All calls block until the answer is ready: call them from a background thread.
 */
public final class TellurideNative {
  private TellurideNative() {}

  static {
    System.loadLibrary("telluride_jni");
  }

  /**
   * Telluride's JSON for the media behind {@code pageUrl}; an error object ({@code
   * {"type":"error","message":...}}, the reason in words) when it failed; null only when the
   * library itself failed.
   */
  public static native String queryVideo(String pageUrl);

  /** Telluride's playlist JSON for {@code pageUrl}; an error object when it failed. */
  public static native String queryPlaylist(String pageUrl);

  /** Telluride's version, e.g. {@code telluride-rs 49.0.0 (build 49)}. */
  public static native String version();

  /**
   * Call once before the first query. {@code cacheDir} is where Telluride keeps the video website
   * challenges it has solved (an app has no {@code HOME}); {@code jsMemoryLimitMb} caps the heap of
   * the embedded JavaScript engine, 0 for the library's default (256 MB). Exceeding the cap makes
   * {@link #queryVideo} answer null.
   */
  public static native void init(String cacheDir, long jsMemoryLimitMb);

  /**
   * Solves the current video website player once and keeps it on disk, so the first query finds it
   * ready (a cold query costs seconds of CPU on a phone). Blocks while it works: call it from a
   * background thread. Answers the player id, or null when the video website was not reachable.
   */
  public static native String warmUp();
}
