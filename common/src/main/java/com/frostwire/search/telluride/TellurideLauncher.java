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

package com.frostwire.search.telluride;

import com.frostwire.concurrent.concurrent.ThreadExecutor;
import com.frostwire.util.Logger;
import java.io.*;
import java.nio.charset.StandardCharsets;

/**
 * A Java process builder and parser for the telluride cloud downloader. Launches the process
 * passing the appropriate options, parses its output to dispatch events to a TellurideListener
 */
public final class TellurideLauncher {

  private static final Logger LOG = Logger.getLogger(TellurideLauncher.class);

  /**
   * The running process of one {@link #launch}, so a cancel kills it at once, also while it prints
   * nothing (the metadata fetch, a merge, a stalled connection) and the output loop has no line to
   * check {@link TellurideListener#aborted()} on.
   */
  public static final class Handle {
    private volatile Process process;
    private volatile boolean destroyed;

    /** Kills the process and everything it started (ffmpeg of a merge); safe at any time. */
    public void destroy() {
      destroyed = true;
      Process p = process;
      if (p != null) {
        destroyTree(p);
      }
    }

    /** Whether {@link #destroy()} was called. */
    public boolean isDestroyed() {
      return destroyed;
    }

    private void started(Process p) {
      process = p;
      if (destroyed) {
        destroyTree(p);
      }
    }

    private static void destroyTree(Process p) {
      // Process.descendants() and java.lang.ProcessHandle are not in the Android runtime this
      // class is also compiled for, so they are called by reflection (desktop only in practice).
      try {
        Object descendants = Process.class.getMethod("descendants").invoke(p);
        java.lang.reflect.Method destroy =
            Class.forName("java.lang.ProcessHandle").getMethod("destroyForcibly");
        ((java.util.stream.Stream<?>) descendants)
            .forEach(
                handle -> {
                  try {
                    destroy.invoke(handle);
                  } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // already gone
                  }
                });
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        // no such API here, or the process is gone: kill what we can
      }
      p.destroyForcibly();
    }
  }

  /**
   * We're not using this method anymore, we now communicate with Telluride via HTTP We're leaving
   * this code for unit test purposes.
   *
   * @param metaOnly Get only metadata about the downloadUrl. If set to true, it ignores audioOnly
   */
  public static Handle launch(
      final File executable,
      final String downloadUrl,
      final File saveDirectory,
      final boolean audioOnly,
      final boolean metaOnly,
      final boolean playlistOnly,
      final boolean verboseOutput,
      TellurideListener processListener) {
    checkExecutable(executable);
    final Handle handle = new Handle();
    ThreadExecutor.startThread(
        launchRunnable(
            handle,
            executable,
            downloadUrl,
            saveDirectory,
            audioOnly,
            metaOnly,
            playlistOnly,
            verboseOutput,
            processListener),
        "telluride-process-adapter:" + downloadUrl);
    return handle;
  }

  private static void checkExecutable(final File executable) {
    if (executable == null) {
      throw new IllegalArgumentException(
          "TellurideLauncher::checkExecutable executable path is null, no telluride to launch");
    }
    if (!executable.isFile()) {
      throw new IllegalArgumentException(
          "TellurideLauncher::checkExecutable " + executable + " is not a file");
    }
    if (!executable.canExecute()) {
      throw new IllegalArgumentException(
          "TellurideLauncher::checkExecutable " + executable + " is not executable");
    }
  }

  private static Runnable launchRunnable(
      final Handle handle,
      final File executable,
      final String downloadUrl,
      final File saveDirectory,
      final boolean audioOnly,
      final boolean metaOnly,
      final boolean playlistOnly,
      final boolean verboseOutput,
      TellurideListener processListener) {
    return () -> {
      // "--" ends the options: a link that starts with a dash is a link, never an option
      java.util.List<String> command = new java.util.ArrayList<>();
      command.add(executable.getAbsolutePath());
      if (playlistOnly) {
        command.add("-p");
      } else if (metaOnly) {
        command.add("-m");
      } else if (audioOnly) {
        command.add("-a");
      }
      command.add("--");
      command.add(downloadUrl);
      ProcessBuilder processBuilder = new ProcessBuilder(command);
      if (saveDirectory != null && saveDirectory.isDirectory() && saveDirectory.canWrite()) {
        processBuilder.directory(saveDirectory);
      }
      processBuilder.redirectErrorStream(true); // merge stderr into stdout
      Process process = null;
      try {
        process = processBuilder.start();
        handle.started(process);
        final InputStream stdOut = process.getInputStream();
        final BufferedReader reader =
            new BufferedReader(new InputStreamReader(stdOut, StandardCharsets.UTF_8));
        TellurideParser parser = null;
        if (processListener != null) {
          parser = new TellurideParser(processListener, metaOnly || playlistOnly);
        }
        String line;
        while ((line = reader.readLine()) != null) {
          if (verboseOutput) {
            System.out.println(
                "TellurideLauncher::launchRunnable [" + executable.getName() + "] " + line);
          }
          if (handle.isDestroyed() || (processListener != null && processListener.aborted())) {
            handle.destroy();
            break;
          }
          if (parser != null) {
            parser.parse(line);
          }
        }
        process.waitFor();
        if (verboseOutput) {
          System.out.println("TellurideLauncher::launchRunnable Exit-Code: " + process.exitValue());
        }
        if (parser != null) {
          parser.done();
        }
        if (processListener != null) {
          processListener.onFinished(process.exitValue());
        }
      } catch (IOException | InterruptedException e) {
        if (e instanceof InterruptedException) {
          Thread.currentThread().interrupt();
        }
        LOG.error("TellurideLauncher::launchRunnable", e);
        if (process != null) {
          handle.destroy();
        }
        // Whoever waits for this process (a transfer row, a search thread) must hear it is over.
        if (processListener != null) {
          try {
            processListener.onError("ERROR: could not run telluride: " + e.getMessage());
          } finally {
            processListener.onFinished(-1);
          }
        }
      }
    };
  }
}
