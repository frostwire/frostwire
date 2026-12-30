/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.WholeFiles;
import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.PersistentSave;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.apache.commons.io.FilenameUtils;

/**
 * The sound of a video that a site keeps in a file of its own.
 *
 * @param url where the sound is
 * @param extension the kind of its file, for example {@code m4a}
 * @param headers what to send with the request, may be null
 */
public record DashSound(String url, String extension, Map<String, String> headers) {
  private static final Logger LOG = Logger.getLogger(DashSound.class);
  private static final int TRIES = 3; // googlevideo ends long replies early

  /** Returns the sound that the video of this result lacks, or null if it has all it needs. */
  public static DashSound of(TellurideSearchResult result) {
    return result.needsAudioMux()
        ? new DashSound(
            result.getMuxAudioUrl(), result.getMuxAudioExt(), result.getMuxAudioHeaders())
        : null;
  }

  /**
   * Fetches the sound and puts it into the video. If that fails or is canceled, the video stays as
   * it is, without sound. Takes as long as the download, so call it on the download's thread.
   *
   * @param video the finished video, which is replaced
   * @param canceled asked during the fetch and before each step
   * @return whether the video has its sound now
   */
  public boolean addTo(File video, BooleanSupplier canceled) {
    if (!video.exists()) {
      return false;
    }
    File sound = beside(video, extension);
    File merged = beside(video, "merged.mp4");
    try {
      fetch(sound, canceled);
      if (canceled.getAsBoolean()) {
        return false;
      }
      String kind = FilenameUtils.getExtension(video.getName());
      if (!DashMux.muxIfSupported(video, sound, kind, extension, merged)) {
        LOG.warn("Can't put ." + extension + " sound into the ." + kind + " video " + video);
        return false;
      }
      if (canceled.getAsBoolean()) {
        return false;
      }
      WholeFiles.replace(merged.toPath(), video.toPath());
      return true;
    } catch (Throwable e) { // a damaged file can also exhaust the memory or the stack
      LOG.warn("The video stays without sound: " + video, e);
      return false;
    } finally {
      delete(sound);
      delete(merged);
    }
  }

  private void fetch(File file, BooleanSupplier canceled) throws IOException {
    HttpClient client = HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD);
    client.setListener(
        new HttpClient.HttpClientListenerAdapter() {
          @Override
          public void onData(HttpClient c, byte[] buffer, int offset, int length) {
            cancelIf(canceled, c);
          }
        });
    for (int attempt = 1; ; attempt++) {
      try {
        PersistentSave.run(
            client,
            file,
            attempt > 1,
            PersistentSave.FIRST_WAIT,
            goOn -> {
              if (!cancelIf(canceled, client)) {
                client.save(url, file, goOn, headers);
              }
            });
        return;
      } catch (IOException e) {
        if (attempt == TRIES) {
          throw e;
        }
        LOG.warn("Fetching the sound of a video failed, try " + attempt + " of " + TRIES, e);
      }
    }
  }

  private static boolean cancelIf(BooleanSupplier canceled, HttpClient client) {
    boolean stop = canceled.getAsBoolean();
    if (stop) {
      client.cancel();
    }
    return stop;
  }

  private static File beside(File video, String ending) {
    return new File(video.getAbsoluteFile().getParent(), ".mux-" + video.getName() + "." + ending);
  }

  private static void delete(File file) {
    if (file.exists() && !file.delete()) {
      file.deleteOnExit();
    }
  }
}
