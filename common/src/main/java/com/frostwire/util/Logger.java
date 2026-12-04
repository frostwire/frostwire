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

import static java.util.logging.Level.INFO;
import static java.util.logging.Level.WARNING;

import java.util.logging.Level;

/**
 * Thin wrapper over {@link java.util.logging.Logger} used across FrostWire. The logger is named
 * after the simple name of the class that asks for it, every message can be prefixed with a
 * process-wide context prefix, and the {@code showCallingMethodInfo} flavors append the calling
 * file, method, line and thread name. Messages below the level that the underlying logger accepts
 * are dropped without building the message.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Logger {
  private final java.util.logging.Logger jul;
  private final String name;

  private static String contextPrefix;

  private static final Object lock = new Object();

  private Logger(java.util.logging.Logger jul) {
    this.jul = jul;
    this.name = jul.getName();
  }

  /**
   * Sets a text that is prepended to every message logged from now on by every logger (for example
   * to tell apart several FrostWire instances in one log).
   *
   * @param prefix the prefix, prepended as is (include any separator); {@code null} clears it
   */
  public static void setContextPrefix(String prefix) {
    synchronized (lock) {
      contextPrefix = prefix;
    }
  }

  /** Removes the context prefix set with {@link #setContextPrefix(String)}. */
  public static void clearContextPrefix() {
    synchronized (lock) {
      contextPrefix = null;
    }
  }

  /**
   * Returns a logger named after the simple name of a class (without package).
   *
   * @param clazz the class that logs
   */
  public static Logger getLogger(Class<?> clazz) {
    return new Logger(java.util.logging.Logger.getLogger(clazz.getSimpleName()));
  }

  private static String getCallingMethodInfo() {
    Thread currentThread = Thread.currentThread();
    StackTraceElement[] stackTrace = currentThread.getStackTrace();
    String caller = " - <Thread not scheduled yet>";
    if (stackTrace.length >= 5) {
      StackTraceElement stackElement = stackTrace[5];
      caller =
          " - Called from <"
              + stackElement.getFileName()
              + "::"
              + stackElement.getMethodName()
              + ":"
              + stackElement.getLineNumber()
              + " on thread:"
              + currentThread.getName()
              + ">";
    }
    if (stackTrace.length >= 6) {
      StackTraceElement stackElement = stackTrace[6];
      caller =
          "\n - invoked by  <"
              + stackElement.getFileName()
              + "::"
              + stackElement.getMethodName()
              + ":"
              + stackElement.getLineNumber()
              + " on thread:"
              + currentThread.getName()
              + ">";
    }
    return caller;
  }

  private static String appendCallingMethodInfo(String msg) {
    return msg + getCallingMethodInfo();
  }

  /** Returns the name of this logger, the simple name of the class it was created for. */
  public String getName() {
    return name;
  }

  /**
   * Logs a message at INFO level.
   *
   * @param msg the message
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void info(String msg, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(INFO)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(INFO, name, "", msg);
  }

  /** Logs a message at INFO level. */
  public void info(String msg) {
    info(msg, false);
  }

  /**
   * Logs a message and a throwable at INFO level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void info(String msg, Throwable e, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(INFO)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(Level.INFO, name, "", msg, e);
  }

  /**
   * Logs a message and a throwable at INFO level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   */
  public void info(String msg, Throwable e) {
    info(msg, e, false);
  }

  /**
   * Logs a message at WARNING level.
   *
   * @param msg the message
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void warn(String msg, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(WARNING)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(WARNING, name, "", msg);
  }

  /** Logs a message at WARNING level. */
  public void warn(String msg) {
    warn(msg, false);
  }

  /**
   * Logs a message and a throwable at WARNING level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void warn(String msg, Throwable e, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(WARNING)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(WARNING, name, "", msg, e);
  }

  /**
   * Logs a message and a throwable at WARNING level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   */
  public void warn(String msg, Throwable e) {
    warn(msg, e, false);
  }

  /**
   * Logs a message at SEVERE level.
   *
   * @param msg the message
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void error(String msg, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(Level.SEVERE)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(Level.SEVERE, name, "", msg);
  }

  /** Logs a message at SEVERE level. */
  public void error(String msg) {
    error(msg, false);
  }

  /**
   * Logs a message and a throwable at SEVERE level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void error(String msg, Throwable e, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(Level.SEVERE)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(Level.SEVERE, name, "", msg, e);
  }

  /**
   * Logs a message and a throwable at SEVERE level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   */
  public void error(String msg, Throwable e) {
    error(msg, e, false);
  }

  /**
   * Logs a debug message. It is emitted at INFO level, the same level as {@link #info(String,
   * boolean)}, so it is not filtered separately from it.
   *
   * @param msg the message
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void debug(String msg, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(INFO)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(INFO, name, "", msg);
  }

  /** Logs a debug message, emitted at INFO level. */
  public void debug(String msg) {
    debug(msg, false);
  }

  /**
   * Logs a debug message and a throwable, emitted at INFO level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   * @param showCallingMethodInfo {@code true} to append the caller's file, method, line and thread
   */
  public void debug(String msg, Throwable e, boolean showCallingMethodInfo) {
    if (!jul.isLoggable(INFO)) {
      return;
    }
    if (showCallingMethodInfo) {
      msg = appendCallingMethodInfo(msg);
    }
    if (contextPrefix != null) {
      msg = contextPrefix + msg;
    }
    jul.logp(Level.INFO, name, "", msg, e);
  }

  /**
   * Logs a debug message and a throwable, emitted at INFO level.
   *
   * @param msg the message
   * @param e the throwable whose stack trace is logged
   */
  public void debug(String msg, Throwable e) {
    debug(msg, e, false);
  }
}
