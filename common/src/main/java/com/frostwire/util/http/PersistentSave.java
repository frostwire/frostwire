/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util.http;

import com.frostwire.util.Logger;
import com.frostwire.util.http.HttpClient.ConnectionLostException;
import com.frostwire.util.http.HttpClient.RangeNotSupportedException;
import java.io.File;
import java.io.IOException;

/**
 * Saves a web file although the connection is lost on the way: it waits a moment and continues
 * where the file ends. It gives up when {@value #RETRIES} retries in a row brought nothing new.
 */
public final class PersistentSave {
  /** The wait before the first retry, in milliseconds; each further one is twice as long. */
  public static final long FIRST_WAIT = 2000;

  private static final int RETRIES = 3;
  private static final long LOOK_FOR_CANCEL = 100;
  private static final Logger LOG = Logger.getLogger(PersistentSave.class);

  private PersistentSave() {}

  /** One request for the file. */
  @FunctionalInterface
  public interface Request {
    /**
     * Saves the file.
     *
     * @param resume whether to continue where the file ends, or else to start it again
     * @throws IOException if it could not be saved whole
     */
    void save(boolean resume) throws IOException;
  }

  /**
   * Makes the request until the file is whole. If the server can't continue a file, it starts again
   * from the beginning. A canceled client ends it, also during a wait, and its listener is told.
   *
   * @param client the client that the request uses
   * @param file the file that the request writes
   * @param resume whether the first request continues the file
   * @param firstWait normally {@link #FIRST_WAIT}
   * @param request the request to make
   * @throws IOException the last failure, when it gives up or trying again can't help
   */
  public static void run(
      HttpClient client, File file, boolean resume, long firstWait, Request request)
      throws IOException {
    // Not the length before the last try: a server that can't continue the file and always stops at
    // the same place would be asked for it forever.
    long longest = resume ? file.length() : 0;
    int retries = 0;
    boolean goOn = resume;
    if (!resume) {
      file.delete(); // else a retry would continue what an earlier download left there
    }
    while (!client.isCanceled()) {
      try {
        request.save(goOn);
        return;
      } catch (RangeNotSupportedException e) {
        if (!goOn) {
          throw e;
        }
        goOn = false;
      } catch (ConnectionLostException e) {
        long length = file.length();
        if (length > longest) {
          longest = length;
          retries = 0;
        }
        if (retries == RETRIES && !client.isCanceled()) {
          throw e;
        }
        long wait = firstWait << retries++;
        LOG.info("Connection lost after " + length + " bytes, next try in " + wait + " ms: " + e);
        waitUnlessCanceled(client, wait, e);
        goOn = length > 0;
      }
    }
    client.onCancel();
  }

  private static void waitUnlessCanceled(HttpClient client, long millis, IOException lost)
      throws IOException {
    try {
      for (long left = millis; left > 0 && !client.isCanceled(); left -= LOOK_FOR_CANCEL) {
        Thread.sleep(Math.min(left, LOOK_FOR_CANCEL));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw lost;
    }
  }
}
