/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What the I2P side of FrostWire is doing, as short timestamped lines: the built-in router starting
 * and stopping, its own log, the external router answering or not, the engine's SAM bridge errors.
 * The desktop's I2P console and its MCP tools read it; anything may write to it from any thread.
 *
 * <p>Bounded: the oldest lines are dropped. Never blocks the writer and never throws into it.
 */
public final class I2pEventLog {
  /** Most lines kept. */
  public static final int CAPACITY = 2000;

  /** Who a line is about. */
  public enum Source {
    /** FrostWire's own router. */
    BUILT_IN,
    /** A router the user runs. */
    EXTERNAL,
    /** FrostWire's torrent engine talking to whichever router is in use. */
    ENGINE
  }

  /** How serious a line is. */
  public enum Level {
    /** Normal news. */
    INFO,
    /** Something is off but working. */
    WARN,
    /** Something failed. */
    ERROR
  }

  /**
   * One line of the log.
   *
   * @param id increasing number, to ask for "what is new since"
   * @param timeMillis when it happened
   * @param source who it is about
   * @param level how serious
   * @param text what happened
   */
  public record Entry(long id, long timeMillis, Source source, Level level, String text) {
    /** The line as plain text, for the clipboard and for support requests. */
    public String format() {
      return java.time.Instant.ofEpochMilli(timeMillis) + " " + level + " " + source + " " + text;
    }
  }

  private static final I2pEventLog INSTANCE = new I2pEventLog();

  private final ArrayDeque<Entry> entries = new ArrayDeque<>();
  private final CopyOnWriteArrayList<Consumer<Entry>> listeners = new CopyOnWriteArrayList<>();
  private long nextId = 1;
  private final int capacity;

  /** Creates an empty log keeping at most {@code capacity} lines. */
  I2pEventLog(int capacity) {
    this.capacity = Math.max(1, capacity);
  }

  private I2pEventLog() {
    this(CAPACITY);
  }

  /** The one log of this FrostWire. */
  public static I2pEventLog instance() {
    return INSTANCE;
  }

  /**
   * Adds a line and tells the listeners.
   *
   * @param source who it is about
   * @param level how serious
   * @param text what happened, one line
   */
  public void log(Source source, Level level, String text) {
    Entry entry;
    synchronized (this) {
      entry =
          new Entry(
              nextId++,
              System.currentTimeMillis(),
              source,
              level,
              text == null ? "" : text.strip());
      entries.addLast(entry);
      while (entries.size() > capacity) {
        entries.removeFirst();
      }
    }
    for (Consumer<Entry> l : listeners) {
      try {
        l.accept(entry);
      } catch (RuntimeException ignored) {
        // a broken listener must not stop the I2P code that logged
      }
    }
  }

  /** Adds an informational line. */
  public void info(Source source, String text) {
    log(source, Level.INFO, text);
  }

  /** Adds a warning line. */
  public void warn(Source source, String text) {
    log(source, Level.WARN, text);
  }

  /** Adds an error line. */
  public void error(Source source, String text) {
    log(source, Level.ERROR, text);
  }

  /** Every line kept, oldest first. */
  public synchronized List<Entry> snapshot() {
    return new ArrayList<>(entries);
  }

  /**
   * The lines after {@code afterId}, oldest first, at most {@code limit} of the newest of them.
   *
   * @param afterId a line id from an earlier read, or 0 for everything kept
   * @param limit most lines to return
   * @return the lines, never null
   */
  public synchronized List<Entry> since(long afterId, int limit) {
    List<Entry> out = new ArrayList<>();
    for (Entry e : entries) {
      if (e.id() > afterId) {
        out.add(e);
      }
    }
    int max = Math.max(1, limit);
    return out.size() > max ? new ArrayList<>(out.subList(out.size() - max, out.size())) : out;
  }

  /** Forgets every line (ids keep increasing). */
  public synchronized void clear() {
    entries.clear();
  }

  /** Calls {@code listener} for every line added from now on. */
  public void addListener(Consumer<Entry> listener) {
    listeners.add(listener);
  }

  /** Stops calling {@code listener}. */
  public void removeListener(Consumer<Entry> listener) {
    listeners.remove(listener);
  }
}
