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

package com.frostwire.gui.bittorrent;

import com.frostwire.mp3.*;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.frostwire.transfers.HlsAudioDownloader;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.ThreadPool;
import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.HttpClient.HttpClientListener;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * An HTTP transfer of a SoundCloud track (a direct stream or an HLS playlist). It downloads to a
 * temporary audio file, which can be previewed while the transfer is running, then tags the MP3
 * with the track's metadata and cover art (see {@link #prepareMP3File}) or simply renames the file
 * to its final name.
 *
 * @author gubatron
 * @author aldenml
 */
public class SoundcloudDownload extends HttpBTDownload {
  private static final Logger LOG = Logger.getLogger(SoundcloudDownload.class);
  private static final Executor SOUNDCLOUD_THREAD_POOL =
      ThreadPool.newThreadPool("SoundcloudDownload", 6, true);
  private final SoundcloudSearchResult sr;

  SoundcloudDownload(SoundcloudSearchResult sr) {
    super(sr.getFilename(), sr.getSize(), "");
    this.sr = sr;
    start();
  }

  @Override
  HttpClientListener createHttpClientListener() {
    return new HttpDownloadListenerImpl(this);
  }

  @Override
  public long getSize() {
    if (isCompleted() && getSaveLocation().exists()) {
      return getSaveLocation().length();
    }
    return size;
  }

  @Override
  public String getDisplayName() {
    return sr.getDisplayName();
  }

  @Override
  public String getName() {
    return sr.getFilename();
  }

  @Override
  public void resume() {
    if (!canStartAgain()) {
      return;
    }
    httpClient.resetCancellation();
    start();
  }

  @Override
  public String getHash() {
    return sr.getHash();
  }

  private void start() {
    state = TransferState.WAITING;
    SOUNDCLOUD_THREAD_POOL.execute(
        () -> {
          String downloadUrl = null;
          try {
            holdFiles();
            File temp = incompleteFile;
            downloadUrl = sr.getDownloadUrl();
            if (downloadUrl == null) {
              throw new IOException("SoundCloud returned no stream URL for " + sr.getDetailsUrl());
            }
            if (httpClient.isCanceled()) { // while it was waiting; save() would forget that
              httpClient.getListener().onCancel(httpClient);
              return;
            }
            if (sr.isHls()) {
              HlsAudioDownloader.save(httpClient, downloadUrl, temp);
            } else {
              httpClient.save(downloadUrl, temp, false);
            }
          } catch (Throwable e) {
            LOG.error("SoundCloud audio download failed", e);
            onDownloadError(e);
          }
        });
  }

  @Override
  void cleanupIncomplete() {
    super.cleanupIncomplete();
    cleanupFile(taggedFile());
  }

  /** The copy of the incomplete file that gets the title, artist and cover. */
  private File taggedFile() {
    return new File(incompleteFile.getPath() + ".tagged");
  }

  @Override
  public boolean equals(Object obj) {
    return obj instanceof SoundcloudDownload
        && sr.getHash().equals(((SoundcloudDownload) obj).sr.getHash());
  }

  @Override
  public int hashCode() {
    return sr.getHash().hashCode();
  }

  private boolean setAlbumArt(String mp3Filename, String mp3outputFilename) {
    if (sr.isHls()) {
      return false; // AAC/M4A cannot be tagged by the MP3 ID3 writer.
    }
    try {
      byte[] imageBytes =
          HttpClientFactory.getInstance(HttpClientFactory.HttpContext.DOWNLOAD)
              .getBytes(sr.getThumbnailUrl());
      return prepareMP3File(mp3Filename, mp3outputFilename, imageBytes, sr);
    } catch (Throwable e) {
      return false;
    }
  }

  /**
   * Rewrites the ID3 tags of an MP3 file: a new ID3v1 tag and an ID3v2.3 tag (with padding) holding
   * the track's title, artist, an album of the form {@code "user: title via SoundCloud.com"}, the
   * track's page URL and the cover art, saved to a second file.
   *
   * @param mp3Filename path of the MP3 to read
   * @param mp3outputFilename path the tagged copy is written to
   * @param imageBytes cover art, tagged as {@code image/jpg}
   * @param sr the SoundCloud track that supplies the tag values
   * @return always true; failures are reported by the exceptions
   * @throws IOException if the files can't be read or written
   * @throws UnsupportedTagException if the MP3's existing tag is of an unsupported kind
   * @throws InvalidDataException if the file is not valid MP3 data
   * @throws NotSupportedException if the tag can't be written
   */
  public static boolean prepareMP3File(
      String mp3Filename, String mp3outputFilename, byte[] imageBytes, SoundcloudSearchResult sr)
      throws IOException, UnsupportedTagException, InvalidDataException, NotSupportedException {
    Mp3File mp3 = new Mp3File(mp3Filename);
    ID3Wrapper newId3Wrapper = new ID3Wrapper(new ID3v1Tag(), new ID3v23Tag());
    newId3Wrapper.setAlbum(sr.getUsername() + ": " + sr.getDisplayName() + " via SoundCloud.com");
    newId3Wrapper.setArtist(sr.getUsername());
    newId3Wrapper.setTitle(sr.getDisplayName());
    newId3Wrapper.setAlbumImage(imageBytes, "image/jpg");
    newId3Wrapper.setUrl(sr.getDetailsUrl());
    newId3Wrapper.getId3v2Tag().setPadding(true);
    mp3.setId3v1Tag(newId3Wrapper.getId3v1Tag());
    mp3.setId3v2Tag(newId3Wrapper.getId3v2Tag());
    mp3.save(mp3outputFilename);
    return true;
  }

  @Override
  public File getPreviewFile() {
    if (isCompleted()) {
      return completeFile;
    } else {
      return incompleteFile;
    }
  }

  private final class HttpDownloadListenerImpl implements HttpClientListener {
    private final SoundcloudDownload dl;

    HttpDownloadListenerImpl(SoundcloudDownload soundcloudDownload) {
      dl = soundcloudDownload;
    }

    @Override
    public void onError(HttpClient client, Throwable e) {
      cleanup();
      releaseFiles();
      state = TransferState.ERROR; // last: from here on Resume takes new names
    }

    @Override
    public void onData(HttpClient client, byte[] buffer, int offset, int length) {
      if (!state.equals(TransferState.PAUSING) && !state.equals(TransferState.CANCELING)) {
        bytesReceived += length;
        updateAverageDownloadSpeed();
        state = TransferState.DOWNLOADING;
      }
    }

    @Override
    public void onComplete(HttpClient client) {
      if (state != TransferState.REDIRECTING) {
        File tagged = taggedFile();
        boolean hasTags = setAlbumArt(incompleteFile.getAbsolutePath(), tagged.getAbsolutePath());
        if (client.isCanceled()) {
          onCancel(client);
          return;
        }
        if (!moveIntoPlace(hasTags ? tagged : incompleteFile)) {
          cleanup();
          releaseFiles();
          state = TransferState.ERROR_MOVING_INCOMPLETE;
          return;
        }
        cleanupIncomplete();
        if (client.isCanceled()) {
          onCancel(client);
          return;
        }
        state = TransferState.FINISHED;
        releaseFiles();
        if (SharingSettings.SEED_FINISHED_TORRENTS.getValue()) {
          BittorrentDownload.RendererHelper.onSeedTransfer(dl, false);
        }
      }
    }

    @Override
    public void onCancel(HttpClient client) {
      if (state.equals(TransferState.CANCELING)) {
        cleanup();
        state = TransferState.CANCELED;
      } else if (state.equals(TransferState.PAUSING)) {
        state = TransferState.PAUSED;
        return;
      } else {
        state = TransferState.CANCELED;
      }
      releaseFiles();
    }

    @Override
    public void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields) {
      if (headerFields != null && headerFields.containsKey("Content-Length")) {
        String lengthStr = headerFields.get("Content-Length").get(0);
        SoundcloudDownload.this.size = Long.parseLong(lengthStr);
      }
    }
  }
}
