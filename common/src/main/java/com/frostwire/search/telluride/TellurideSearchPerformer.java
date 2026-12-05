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

import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchListener;
import com.frostwire.util.Logger;
import com.frostwire.util.Ssl;
import com.frostwire.util.UrlUtils;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * V2-compatible search performer for Telluride (cloud backup/streaming platform). Uses non-HTTP
 * transport (local process on desktop, Python VM RPC on Android). Implements ISearchPerformer
 * directly without extending legacy V1 base classes.
 *
 * <p>This search performer only launches the RPC backend on desktop since we don't include a
 * standalone Python VM for desktop. In Android, a new Python VM is used for search and then some
 * methods here are used, like getValidResults()
 */
public class TellurideSearchPerformer implements ISearchPerformer {
  private static final Logger LOG = Logger.getLogger(TellurideSearchPerformer.class);
  private static Gson gson = null;

  private final long token;
  private final CountDownLatch performerLatch;

  /** How long perform() waits for Telluride's metadata before killing it and reporting an error. */
  static volatile long METADATA_TIMEOUT_SECONDS = 180;

  private volatile boolean timedOut;
  private final String url;
  private final TellurideSearchPerformerListener performerListener;
  private final File tellurideLauncher;
  private final boolean playlistMode;

  /**
   * True before the first {@link #perform()} finishes (it is reset to false at the start) and after
   * {@link #stop()} or the end of perform; not volatile.
   */
  protected boolean stopped;

  private SearchListener listener;

  /**
   * Creates a performer that lists the downloadable media of one page.
   *
   * @param token identifier of the search
   * @param _url the page URL; a social media website's {@code reel/} link is rewritten to {@code
   *     p/}
   * @param _performerListener receives the metadata, results and errors
   * @param _tellurideLauncher the Telluride executable
   */
  public TellurideSearchPerformer(
      long token,
      String _url,
      TellurideSearchPerformerListener _performerListener,
      File _tellurideLauncher) {
    this(token, _url, _performerListener, _tellurideLauncher, false);
  }

  /**
   * Creates a performer for a page or a playlist.
   *
   * @param token identifier of the search
   * @param _url the page URL; a social media website's {@code reel/} link is rewritten to {@code
   *     p/}
   * @param _performerListener receives the metadata, results and errors
   * @param _tellurideLauncher the Telluride executable
   * @param _playlistMode true to list the entries of a playlist, false to list the media of a
   *     single page
   */
  public TellurideSearchPerformer(
      long token,
      String _url,
      TellurideSearchPerformerListener _performerListener,
      File _tellurideLauncher,
      boolean _playlistMode) {
    this.token = token;

    if (_url.contains("instagram.com/reel")) {
      _url = _url.replace("reel/", "p/");
    }
    url = _url;
    performerListener = _performerListener;
    tellurideLauncher = _tellurideLauncher;
    playlistMode = _playlistMode;

    performerLatch = new CountDownLatch(1);
    if (gson == null) {
      gson = new GsonBuilder().create();
    }
  }

  /**
   * Launches the Telluride process for the URL and blocks until it has produced metadata or failed,
   * then marks the performer stopped. The process itself runs on its own thread. A missing or
   * non-executable launcher makes the launch throw {@code IllegalArgumentException}.
   */
  public void perform() {
    stopped = false;
    TellurideLauncher.Handle process =
        TellurideLauncher.launch(
            tellurideLauncher,
            url,
            null,
            false,
            !playlistMode,
            playlistMode,
            false,
            new TellurideProcessListener(this));
    try {
      if (!performerLatch.await(METADATA_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        // A Telluride that hangs on a network read would hold this search thread for ever.
        timedOut = true;
        process.destroy();
        LOG.warn("perform(): telluride gave no answer for " + url + ", gave up");
        if (performerListener != null) {
          performerListener.onError(getToken(), "Telluride did not answer in time");
        }
      }
    } catch (InterruptedException e) {
      process.destroy();
      Thread.currentThread().interrupt();
    }
    stopped = true;
  }

  @Override
  public void crawl(CrawlableSearchResult sr) {
    // TellurideSearchResults aren't crawleable, this won't be called, no crawl tasks will be
    // spawned for each result.
  }

  @Override
  public boolean isCrawler() {
    return false;
  }

  /**
   * Reads yt-dlp's JSON metadata for one video into the best video and audio results. Empty or
   * {@code null} metadata gives no results.
   *
   * @throws com.google.gson.JsonParseException if {@code jsonMeta} is not JSON of the shape yt-dlp
   *     prints
   */
  public static List<TellurideSearchResult> getValidResults(
      String jsonMeta,
      Gson gson,
      TellurideSearchPerformerListener performerListener,
      long token,
      String debugUrl) {
    return getValidResults(jsonMeta, gson, performerListener, token, debugUrl, false);
  }

  /**
   * Like the five argument version. With {@code tellurideDownloads}, results that an HTTP client
   * can't deliver are flagged {@link TellurideSearchResult#isDownloadedByTelluride()}: downloading
   * them runs Telluride itself on the page. That is a page whose only video is HLS (segments, not
   * one file), and the "(audio)" row of a page with only muxed files, which needs the audio taken
   * out of the video. Pages with a direct video and real audio streams behave as before.
   */
  public static List<TellurideSearchResult> getValidResults(
      String jsonMeta,
      Gson gson,
      TellurideSearchPerformerListener performerListener,
      long token,
      String debugUrl,
      boolean tellurideDownloads) {
    TellurideJSONResult result = gson.fromJson(jsonMeta, TellurideJSONResult.class);
    if (result == null) {
      LOG.info("getValidResults no metadata, no valid search results for " + debugUrl);
      return new ArrayList<>();
    }

    if (performerListener != null) {
      performerListener.onTellurideJSONResult(token, result);
    }

    // One large video website no longer offers muxed progressive MP4. Video is DASH
    // video-only (acodec=none) and audio is separate. Skip neither:
    // pick the best of each so a pasted watch URL shows video AND audio.
    ArrayList<TellurideSearchResult> results = new ArrayList<>();
    if (result.formats == null) {
      LOG.info("getValidResults formats are null, no valid search results for " + debugUrl);
      return results;
    }
    int originalResultCount = result.formats.size();
    TellurideJSONMediaFormat bestVideo = null;
    TellurideJSONMediaFormat bestAudio = null;
    TellurideJSONMediaFormat bestM4aAudio = null;
    TellurideJSONMediaFormat bestWebmAudio = null;
    TellurideJSONMediaFormat bestHls = null;
    TellurideJSONMediaFormat bestHlsAudio = null;
    for (TellurideJSONMediaFormat format : result.formats) {
      if (format == null || format.url == null || format.url.isEmpty()) {
        continue;
      }
      inferUnknownCodecs(format);
      if (isHls(format)) {
        if (tellurideDownloads) {
          if (!"none".equals(format.vcodec)) {
            if (bestHls == null || format.height >= bestHls.height) {
              bestHls = format;
            }
          } else if (!noCodec(format.acodec)) {
            bestHlsAudio = format; // listed worst to best: the later one wins
          }
        }
        continue;
      }
      if ("mhtml".equals(format.ext)) {
        continue;
      }
      if (originalResultCount > 1
          && format.height != 0
          && format.width > format.height
          && format.width < 320) {
        continue;
      }
      if (originalResultCount > 1 && format.height > format.width && format.height < 480) {
        continue;
      }
      if (noCodec(format.vcodec) && noCodec(format.acodec)) {
        continue;
      }
      boolean audioOnly = !noCodec(format.acodec) && noCodec(format.vcodec);
      if (audioOnly) {
        if (bestAudio == null || format.filesize > bestAudio.filesize) {
          bestAudio = format;
        }
        // Hidden mux sibling: best MP4-container audio (m4a/AAC), so a
        // DASH video-only row can be muxed with sound at download time
        // by the pure-Java MP4 restitcher (no WebM/Opus parsing needed).
        if (isMp4Audio(format)
            && (bestM4aAudio == null || format.filesize > bestM4aAudio.filesize)) {
          bestM4aAudio = format;
        }
        // Hidden mux sibling for WebM video rows: best WebM audio
        // (usually Opus). The WebM muxer copies codec bytes verbatim,
        // so any WebM-contained audio works.
        if (isWebmAudio(format)
            && (bestWebmAudio == null || format.filesize > bestWebmAudio.filesize)) {
          bestWebmAudio = format;
        }
      } else if (!noCodec(format.vcodec)) {
        if (bestVideo == null
            || format.height > bestVideo.height
            || (format.height == bestVideo.height && format.filesize >= bestVideo.filesize)) {
          bestVideo = format;
        }
      }
    }
    if (bestVideo == null && bestHls != null) {
      results.add(toTellurideDownloadResult(result, bestHls));
      // Telluride saves the audio as it is, so a page with HLS video and audio offers it too
      if (bestHlsAudio != null) {
        results.add(toTellurideAudioResult(result, bestHlsAudio));
      } else if (!noCodec(bestHls.acodec)) {
        results.add(toTellurideAudioResult(result, bestHls));
      }
      return results;
    }
    // Music websites and the like: audio that only exists as HLS segments. Telluride downloads the
    // page and saves the audio as it is.
    if (bestVideo == null && bestAudio == null && bestHlsAudio != null) {
      results.add(toTellurideAudioResult(result, bestHlsAudio));
      return results;
    }
    if (bestVideo != null) {
      TellurideSearchResult videoResult = toSearchResult(result, bestVideo);
      // Sibling only for pairs the muxers handle (single authority:
      // DashMux). Anything else downloads silent (status quo) rather
      // than fetching a sibling that would fail the mux.
      TellurideJSONMediaFormat sibling = null;
      if (noCodec(bestVideo.acodec)) {
        if ("mp4".equalsIgnoreCase(bestVideo.ext)) {
          sibling = bestM4aAudio;
        } else if ("webm".equalsIgnoreCase(bestVideo.ext)) {
          sibling = bestWebmAudio;
        }
      }
      if (sibling != null && DashMux.supportsPair(bestVideo.ext, sibling.ext)) {
        videoResult.setMuxAudio(
            sibling.url, sibling.ext, sibling.filesize, withFullRange(sibling.http_headers));
      }
      results.add(videoResult);
    }
    if (bestAudio != null) {
      results.add(toSearchResult(result, bestAudio));
    } else if (bestVideo != null && !noCodec(bestVideo.acodec)) {
      // Progressive muxed MP4 (itag 18): no separate DASH m4a. Still
      // offer an audio-labeled row so the user can pick audio. Saving the muxed URL would
      // keep the video, so where Telluride can run (desktop) it extracts the audio instead.
      TellurideSearchResult audioRow = toAudioLabeledResult(result, bestVideo);
      if (tellurideDownloads) {
        audioRow = toTellurideAudioResult(result, bestVideo);
      }
      results.add(audioRow);
    }
    return results;
  }

  private static TellurideSearchResult toSearchResult(
      TellurideJSONResult result, TellurideJSONMediaFormat format) {
    String videoFormatParenthesis = "";
    if (!noCodec(format.acodec) && noCodec(format.vcodec)) {
      videoFormatParenthesis = "(audio)";
    } else if (!noCodec(format.vcodec)) {
      if (format.width != 0 && format.height != 0) {
        videoFormatParenthesis = "(" + format.width + "x" + format.height + ")";
      } else if (format.width == 0 && format.height != 0) {
        videoFormatParenthesis = "(" + format.height + "p)";
      }
    } else if (format.height > 240) {
      videoFormatParenthesis = "(" + format.height + "p)";
    }
    LOG.info(
        "getValidResults acodec="
            + format.acodec
            + ", vcodec="
            + format.vcodec
            + ", ext="
            + format.ext
            + ", url="
            + format.url);
    String domainName = UrlUtils.extractDomainName(format.url);
    if (domainName != null) {
      Ssl.addValidDomain(domainName);
    }
    return new TellurideSearchResult(
        result.id,
        videoFormatParenthesis + " " + result.title,
        result.title + " " + videoFormatParenthesis + "." + format.ext,
        "Cloud:" + result.extractor,
        result.webpage_url,
        format.url,
        result.thumbnail,
        format.filesize,
        uploadDateToTimestamp(result.upload_date),
        withFullRange(format.http_headers));
  }

  /** The row for a page Telluride downloads itself: the page is the download "URL". */
  private static TellurideSearchResult toTellurideDownloadResult(
      TellurideJSONResult result, TellurideJSONMediaFormat hls) {
    String label = hls.height > 0 ? "(" + hls.height + "p)" : "";
    TellurideSearchResult row =
        new TellurideSearchResult(
            result.id,
            label + " " + result.title,
            result.title + " " + label + ".mp4",
            "Cloud:" + result.extractor,
            result.webpage_url,
            result.webpage_url,
            result.thumbnail,
            hls.filesize,
            uploadDateToTimestamp(result.upload_date),
            null);
    row.setDownloadedByTelluride(true);
    return row;
  }

  /**
   * The "(audio)" row of a page Telluride downloads itself: Telluride saves the audio as it is, so
   * the extension promised here is only the one the stream will most likely get; the real file name
   * arrives with Telluride's {@code Destination:} line. Unknown format: no extension.
   */
  private static TellurideSearchResult toTellurideAudioResult(
      TellurideJSONResult result, TellurideJSONMediaFormat source) {
    String ext = audioFileExtension(source);
    TellurideSearchResult row =
        new TellurideSearchResult(
            result.id,
            (ext.isEmpty() ? "(audio) " : "(audio " + ext + ") ") + result.title,
            result.title + " (audio)" + (ext.isEmpty() ? "" : "." + ext),
            "Cloud:" + result.extractor,
            result.webpage_url,
            result.webpage_url,
            result.thumbnail,
            0,
            uploadDateToTimestamp(result.upload_date),
            null);
    row.setDownloadedByTelluride(true);
    row.setTellurideAudioOnly(true);
    return row;
  }

  /**
   * The extension Telluride gives the audio of {@code format} when it saves it as it is: MP4-family
   * containers become m4a, WebM/Matroska webm, mp3, ogg, opus, flac, wav and aac keep theirs. When
   * the container says nothing (HLS, no ext) the audio codec decides; empty when neither does.
   */
  static String audioFileExtension(TellurideJSONMediaFormat format) {
    if (format == null) {
      return "";
    }
    String ext = format.ext == null ? "" : format.ext.toLowerCase(Locale.ROOT);
    switch (ext) {
      case "mp4":
      case "m4a":
      case "m4v":
      case "mov":
        return "m4a";
      case "webm":
      case "mka":
        return "webm";
      case "mp3":
      case "ogg":
      case "opus":
      case "flac":
      case "wav":
      case "aac":
        return ext;
      default:
        break;
    }
    String acodec = format.acodec == null ? "" : format.acodec.toLowerCase(Locale.ROOT);
    if (acodec.startsWith("mp4a")) {
      return "m4a";
    }
    if (acodec.startsWith("mp3")) {
      return "mp3";
    }
    if (acodec.startsWith("opus")) {
      return "opus";
    }
    if (acodec.startsWith("vorbis")) {
      return "ogg";
    }
    if (acodec.startsWith("flac")) {
      return "flac";
    }
    return "";
  }

  private static boolean isHls(TellurideJSONMediaFormat format) {
    return format.url.contains(".m3u8")
        || (format.protocol != null && format.protocol.startsWith("m3u8"));
  }

  private static TellurideSearchResult toAudioLabeledResult(
      TellurideJSONResult result, TellurideJSONMediaFormat muxed) {
    LOG.info(
        "getValidResults muxed fallback audio acodec="
            + muxed.acodec
            + ", ext="
            + muxed.ext
            + ", url="
            + muxed.url);
    String domainName = UrlUtils.extractDomainName(muxed.url);
    if (domainName != null) {
      Ssl.addValidDomain(domainName);
    }
    return new TellurideSearchResult(
        result.id,
        "(audio) " + result.title,
        result.title + " (audio)." + muxed.ext,
        "Cloud:" + result.extractor,
        result.webpage_url,
        muxed.url,
        result.thumbnail,
        muxed.filesize,
        uploadDateToTimestamp(result.upload_date),
        withFullRange(muxed.http_headers));
  }

  private static final Set<String> MEDIA_HEADER_ALLOWLIST =
      Set.of(
          "user-agent",
          "referer",
          "cookie",
          "origin",
          "accept",
          "accept-language",
          "authorization",
          "x-youtube-client-name",
          "x-youtube-client-version",
          "sec-fetch-mode");

  static Map<String, String> withFullRange(Map<String, String> headers) {
    Map<String, String> result = new HashMap<>();
    if (headers != null) {
      for (Map.Entry<String, String> entry : headers.entrySet()) {
        if (entry.getKey() == null || entry.getValue() == null) {
          continue;
        }
        if (MEDIA_HEADER_ALLOWLIST.contains(entry.getKey().toLowerCase(Locale.ROOT))) {
          result.put(entry.getKey(), entry.getValue());
        }
      }
    }
    result.put("Range", "bytes=0-");
    return result;
  }

  /**
   * Reads yt-dlp's JSON metadata for a playlist into one result per entry. Empty or {@code null}
   * metadata gives no results, and {@code null} entries are skipped.
   *
   * @throws com.google.gson.JsonParseException if {@code jsonMeta} is not JSON of the shape yt-dlp
   *     prints
   */
  public static List<TellurideSearchResult> getValidPlaylistResults(
      String jsonMeta,
      Gson gson,
      TellurideSearchPerformerListener performerListener,
      long token,
      String debugUrl) {
    TellurideJSONPlaylist playlist = gson.fromJson(jsonMeta, TellurideJSONPlaylist.class);
    ArrayList<TellurideSearchResult> results = new ArrayList<>();
    if (playlist == null || playlist.entries == null) {
      LOG.info("getValidPlaylistResults entries are null, no valid search results for " + debugUrl);
      return results;
    }
    for (TellurideJSONPlaylistEntry entry : playlist.entries) {
      if (entry == null) {
        continue;
      }
      String source = "Cloud:" + playlist.extractor;
      String detailsUrl = entry.webpage_url != null ? entry.webpage_url : entry.url;
      long creationTime = uploadDateToTimestamp(entry.upload_date);
      results.add(
          new TellurideSearchResult(
              entry.id, entry.title, source, detailsUrl, entry.thumbnail, creationTime));
    }
    return results;
  }

  private static final Pattern UPLOAD_DATE = Pattern.compile("\\d{8}");

  /**
   * yt-dlp's {@code upload_date} (YYYYMMDD, e.g. 20200324) as a timestamp on that day. A missing
   * date, or one that is not eight digits, means the current time.
   */
  private static long uploadDateToTimestamp(String yyyymmdd) {
    if (yyyymmdd == null || !UPLOAD_DATE.matcher(yyyymmdd).matches()) {
      return System.currentTimeMillis();
    }
    Calendar calendar = Calendar.getInstance();
    calendar.set(Calendar.YEAR, Integer.parseInt(yyyymmdd.substring(0, 4)));
    calendar.set(Calendar.MONTH, Integer.parseInt(yyyymmdd.substring(4, 6)) - 1);
    calendar.set(Calendar.DAY_OF_MONTH, Integer.parseInt(yyyymmdd.substring(6, 8)));
    return calendar.getTimeInMillis();
  }

  private void onMeta(String json) {
    if (timedOut) {
      return;
    }
    List<TellurideSearchResult> results =
        getValidResults(json, gson, performerListener, getToken(), url, true);
    onResults(results);

    if (performerListener != null) {
      performerListener.onSearchResults(getToken(), results);
    }
    performerLatch.countDown();
  }

  private void onPlaylistMeta(String json) {
    if (timedOut) {
      return;
    }
    List<TellurideSearchResult> results =
        getValidPlaylistResults(json, gson, performerListener, getToken(), url);
    onResults(results);

    if (performerListener != null) {
      performerListener.onSearchResults(getToken(), results);
    }
    performerLatch.countDown();
  }

  private void onError(String errorMessage) {
    if (timedOut) {
      return; // the killed process' last words: the search already reported the timeout
    }
    if (performerListener != null) {
      performerListener.onError(getToken(), errorMessage);
    }
    performerLatch.countDown();
  }

  @Override
  public long getToken() {
    return token;
  }

  @Override
  public void stop() {
    stopped = true;
    try {
      if (listener != null) {
        listener.onStopped(token);
      }
    } catch (Throwable e) {
      LOG.warn("Error sending finished signal to listener: " + e.getMessage());
    }
  }

  @Override
  public boolean isStopped() {
    return stopped;
  }

  @Override
  public SearchListener getListener() {
    return listener;
  }

  @Override
  public void setListener(SearchListener listener) {
    this.listener = listener;
  }

  @Override
  public boolean isDDOSProtectionActive() {
    return false;
  }

  /**
   * Delivers results to the search listener, if any. Does nothing once stopped; a null list is
   * delivered as empty; listener exceptions are logged and swallowed.
   *
   * @param results the results to deliver
   */
  protected void onResults(List<? extends com.frostwire.search.SearchResult> results) {
    if (stopped) {
      return;
    }
    try {
      if (results == null) {
        results = new ArrayList<>();
      }
      if (listener != null) {
        listener.onResults(token, results);
      }
    } catch (Throwable e) {
      LOG.warn("Error sending results to listener: " + e.getMessage());
    }
  }

  private static final Set<String> VIDEO_CONTAINERS =
      Set.of("mp4", "m4v", "webm", "mkv", "mov", "flv", "3gp", "avi", "ts");
  private static final Set<String> AUDIO_CONTAINERS =
      Set.of("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav");

  /**
   * Sites that list plain files (an adult video website's low and high MP4, a bare og:video) give
   * no codecs: yt-dlp leaves them null, which means "unknown", not "none". Judge such a format by
   * its container, as a muxed video or as audio, instead of dropping it for having no streams.
   */
  private static void inferUnknownCodecs(TellurideJSONMediaFormat format) {
    if (format.ext == null) {
      return;
    }
    String ext = format.ext.toLowerCase(Locale.ROOT);
    boolean video = VIDEO_CONTAINERS.contains(ext);
    boolean audio = AUDIO_CONTAINERS.contains(ext);
    if (format.vcodec == null && format.acodec == null) {
      if (video) {
        format.vcodec = "unknown";
        format.acodec = "unknown";
      } else if (audio) {
        format.vcodec = "none";
        format.acodec = "unknown";
      }
    } else if ("none".equals(format.vcodec) && format.acodec == null) {
      // no video stream, audio not named: an audio file
      format.acodec = "unknown";
    } else if ("none".equals(format.acodec) && format.vcodec == null) {
      // no audio stream, video not named: a video-only file
      format.vcodec = "unknown";
    }
  }

  private static boolean noCodec(String codec) {
    return codec == null || "none".equals(codec);
  }

  /** MP4-container audio (m4a/AAC, e.g. itag 140): muxable without WebM parsing. */
  static boolean isMp4Audio(TellurideJSONMediaFormat format) {
    if (format == null || noCodec(format.acodec) || !noCodec(format.vcodec)) {
      return false;
    }
    return "m4a".equalsIgnoreCase(format.ext) || "mp4".equalsIgnoreCase(format.ext);
  }

  /** WebM-container audio (usually Opus): muxable into WebM output verbatim. */
  static boolean isWebmAudio(TellurideJSONMediaFormat format) {
    if (format == null || noCodec(format.acodec) || !noCodec(format.vcodec)) {
      return false;
    }
    return "webm".equalsIgnoreCase(format.ext);
  }

  /**
   * Gson target for the JSON metadata yt-dlp prints for one video or audio page. Field names match
   * yt-dlp's.
   */
  public static class TellurideJSONResult {
    /**
     * The video id on its site.
     *
     * <p>The video id on its site.
     */
    public String id;

    /** Container extension of the default format, for example {@code mp4}. */
    public String ext;

    /** Title of the video. */
    public String title;

    /**
     * Name of the yt-dlp extractor that handled the page, used after {@code "Cloud:"} as the result
     * source.
     */
    public String extractor;

    /** URL of the page the media was found on. */
    public String webpage_url;

    /** Upload date as {@code YYYYMMDD}, may be null. */
    public String upload_date;

    /** Thumbnail URL, may be null. */
    public String thumbnail;

    /** Every downloadable format, listed by yt-dlp from worst to best; null when none was found. */
    public List<TellurideJSONMediaFormat> formats;
  }

  /** Gson target for the JSON metadata yt-dlp prints for a playlist. */
  public static class TellurideJSONPlaylist {
    /** Kind of the document; a playlist has the value {@code "playlist"}. */
    public String type;

    /** Title of the playlist. */
    public String title;

    /** Name of the yt-dlp extractor that handled the playlist page. */
    public String extractor;

    /** The playlist items; may be null, and an item may be null. */
    public List<TellurideJSONPlaylistEntry> entries;
  }

  /** One entry of a {@link TellurideJSONPlaylist}. */
  public static class TellurideJSONPlaylistEntry {
    /** The video id on its site. */
    public String id;

    /** Title of the entry. */
    public String title;

    /** URL yt-dlp gives for the entry, used when {@link #webpage_url} is null. */
    public String url;

    /** URL of the entry's page, preferred as the result's details URL. */
    public String webpage_url;

    /** Thumbnail URL, may be null. */
    public String thumbnail;

    /** Length of the entry as yt-dlp reports it (seconds in yt-dlp's JSON), 0 when absent. */
    public long duration;

    /** Upload date as {@code YYYYMMDD}, may be null. */
    public String upload_date;

    /** Number of views reported by the site, 0 when absent. */
    public long view_count;

    /** Description text of the entry, may be null. */
    public String description;
  }

  /**
   * One downloadable format of a video, as yt-dlp lists it. A codec of {@code "none"} means the
   * stream is absent; null means yt-dlp did not say.
   */
  public static class TellurideJSONMediaFormat {
    /** The extractor's identifier of the format, for example a video website itag. */
    @SuppressWarnings("unused")
    public String format_id;

    /** Direct URL of the media; formats without one are ignored. */
    public String url;

    /** Container extension of the format, for example {@code mp4}, {@code m4a} or {@code webm}. */
    public String ext;

    /** Audio codec, {@code "none"} for a stream without audio, null when yt-dlp does not say. */
    public String acodec;

    /** Size in bytes, 0 when unknown. */
    public long filesize;

    /** Video codec, {@code "none"} for an audio-only stream, null when yt-dlp does not say. */
    public String vcodec;

    /**
     * Transfer protocol as yt-dlp names it; values starting with {@code m3u8} are HLS playlists.
     */
    public String protocol;

    /** Video height in pixels, 0 when unknown or for audio. */
    public int height;

    /** Video width in pixels, 0 when unknown or for audio. */
    public int width;

    /**
     * Request headers the site wants sent when fetching the URL; only a safe subset is kept in the
     * result.
     */
    public Map<String, String> http_headers;
  }

  private static class TellurideProcessListener extends TellurideAbstractListener {
    private final TellurideSearchPerformer performer;

    public TellurideProcessListener(TellurideSearchPerformer performer) {
      this.performer = performer;
    }

    @Override
    public void onMeta(String json) {
      if (json.contains("\"type\"") && json.contains("\"playlist\"")) {
        performer.onPlaylistMeta(json);
      } else {
        performer.onMeta(json);
      }
    }

    @Override
    public void onError(String errorMessage) {
      performer.onError(errorMessage);
    }
  }
}
