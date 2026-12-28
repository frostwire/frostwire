/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.Ssl;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.InputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.X509ExtendedTrustManager;
import org.junit.jupiter.api.Test;

class TellurideSearchPerformerBestFormatsTest {

  @Test
  void youtubeDashPicksBestVideoAndBestAudio() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"Test Video\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/audio-small.m4a\",\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"none\",\"filesize\":100,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/audio-best.m4a\",\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"none\",\"filesize\":4000,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/v1080.mp4\",\"ext\":\"mp4\",\"acodec\":\"none\","
            + "\"vcodec\":\"avc1\",\"filesize\":8000,\"height\":1080,\"width\":1920},"
            + "{\"url\":\"https://ex/v720.mp4\",\"ext\":\"mp4\",\"acodec\":\"none\","
            + "\"vcodec\":\"avc1\",\"filesize\":3000,\"height\":720,\"width\":1280},"
            + "{\"url\":\"https://ex/hls.m3u8\",\"ext\":\"mp4\",\"acodec\":\"none\","
            + "\"vcodec\":\"avc1\",\"filesize\":90000,\"height\":1080,\"width\":1920}"
            + "]}";
    Gson gson = new GsonBuilder().create();
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, gson, null, -1, "https://www.youtube.com/watch?v=abc");

    assertEquals(2, results.size());
    assertTrue(results.get(0).getFilename().contains("1920x1080"));
    assertTrue(results.get(0).getDownloadUrl().contains("v1080.mp4"));
    assertTrue(results.get(1).getFilename().contains("(audio)"));
    assertTrue(results.get(1).getDownloadUrl().contains("audio-best.m4a"));
  }

  @Test
  void muxedProgressiveStillOffersAudioRow() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"LAGOS\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/itag18.mp4\",\"ext\":\"mp4\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"avc1.42001E\",\"filesize\":4494476,\"height\":360,\"width\":360}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");
    assertEquals(2, results.size());
    assertTrue(results.get(0).getFilename().contains("360x360"));
    assertTrue(results.get(1).getFilename().contains("(audio)"));
  }

  @Test
  void dashVideoCarriesHiddenM4aSibling() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"Test Video\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/audio-opus.webm\",\"ext\":\"webm\",\"acodec\":\"opus\","
            + "\"vcodec\":\"none\",\"filesize\":99999,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/audio-mid.m4a\",\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"none\",\"filesize\":4000,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/v1080.mp4\",\"ext\":\"mp4\",\"acodec\":\"none\","
            + "\"vcodec\":\"avc1\",\"filesize\":8000,\"height\":1080,\"width\":1920}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");

    assertEquals(2, results.size());
    // Visible audio row keeps the best audio regardless of container (opus here).
    assertTrue(results.get(1).getDownloadUrl().contains("audio-opus.webm"));
    // Hidden mux sibling is the best MP4-container audio, not the shown row.
    TellurideSearchResult video = results.get(0);
    assertTrue(video.needsAudioMux());
    assertTrue(video.getMuxAudioUrl().contains("audio-mid.m4a"));
    assertEquals("m4a", video.getMuxAudioExt());
    assertEquals(4000, video.getMuxAudioFilesize());
    assertTrue(video.getMuxAudioHeaders().containsKey("Range"));
  }

  @Test
  void muxedVideoCarriesNoSibling() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"LAGOS\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/itag18.mp4\",\"ext\":\"mp4\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"avc1.42001E\",\"filesize\":4494476,\"height\":360,\"width\":360}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");
    assertEquals(2, results.size());
    assertTrue(!results.get(0).needsAudioMux());
  }

  @Test
  void dashVideoWithoutM4aCarriesNoSibling() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"Test Video\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/audio-opus.webm\",\"ext\":\"webm\",\"acodec\":\"opus\","
            + "\"vcodec\":\"none\",\"filesize\":99999,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/v1080.mp4\",\"ext\":\"mp4\",\"acodec\":\"none\","
            + "\"vcodec\":\"avc1\",\"filesize\":8000,\"height\":1080,\"width\":1920}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");
    assertEquals(2, results.size());
    assertTrue(!results.get(0).needsAudioMux());
    assertTrue(results.get(1).getDownloadUrl().contains("audio-opus.webm"));
  }

  @Test
  void webmVideoCarriesNoSibling() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"Test Video\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/audio-mid.m4a\",\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"none\",\"filesize\":4000,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/v2160.webm\",\"ext\":\"webm\",\"acodec\":\"none\","
            + "\"vcodec\":\"vp09\",\"filesize\":90000,\"height\":2160,\"width\":3840}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");
    assertEquals(2, results.size());
    // No WebM audio in the format list: m4a can't pair with WebM video.
    assertTrue(!results.get(0).needsAudioMux());
  }

  @Test
  void webmVideoCarriesOpusSibling() {
    String json =
        "{"
            + "\"id\":\"abc\","
            + "\"title\":\"Test Video\","
            + "\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=abc\","
            + "\"thumbnail\":\"https://i.ytimg.com/x.jpg\","
            + "\"upload_date\":\"20240101\","
            + "\"formats\":["
            + "{\"url\":\"https://ex/audio-mid.m4a\",\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\","
            + "\"vcodec\":\"none\",\"filesize\":4000,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/audio-opus.webm\",\"ext\":\"webm\",\"acodec\":\"opus\","
            + "\"vcodec\":\"none\",\"filesize\":8000,\"height\":0,\"width\":0},"
            + "{\"url\":\"https://ex/v2160.webm\",\"ext\":\"webm\",\"acodec\":\"none\","
            + "\"vcodec\":\"vp09\",\"filesize\":90000,\"height\":2160,\"width\":3840}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=abc");
    assertEquals(2, results.size());
    // Visible audio row keeps the best audio; hidden sibling is the WebM one.
    assertTrue(results.get(1).getDownloadUrl().contains("audio-opus.webm"));
    TellurideSearchResult video = results.get(0);
    assertTrue(video.needsAudioMux());
    assertTrue(video.getMuxAudioUrl().contains("audio-opus.webm"));
    assertEquals("webm", video.getMuxAudioExt());
  }

  /**
   * An adult video website's plain MP4s come with null codecs (unknown, as in yt-dlp), and HLS is
   * not offered.
   */
  @Test
  void plainFilesWithUnknownCodecsAreOfferedAndTheLaterOneWins() {
    String json =
        "{"
            + "\"id\":\"x\",\"title\":\"A title\",\"extractor\":\"XVideos\","
            + "\"webpage_url\":\"https://www.xvideos.com/video.x/a\","
            + "\"formats\":["
            + "{\"format_id\":\"mp4-low\",\"url\":\"https://cdn.example.com/low.mp4\","
            + "\"ext\":\"mp4\",\"acodec\":null,\"vcodec\":null},"
            + "{\"format_id\":\"mp4-high\",\"url\":\"https://cdn.example.com/high.mp4\","
            + "\"ext\":\"mp4\",\"acodec\":null,\"vcodec\":null},"
            + "{\"format_id\":\"hls-1080p\",\"url\":\"https://cdn.example.com/master.m3u8\","
            + "\"ext\":\"mp4\",\"acodec\":null,\"vcodec\":null,\"height\":1080,\"width\":1920}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.xvideos.com/video.x/a");

    assertTrue(results.size() >= 1);
    assertTrue(results.get(0).getDownloadUrl().contains("high.mp4"));
  }

  @Test
  void anAudioFileWithUnknownCodecsIsAnAudioResult() {
    String json =
        "{"
            + "\"id\":\"a\",\"title\":\"Song\",\"extractor\":\"generic\","
            + "\"webpage_url\":\"https://example.com/p\","
            + "\"formats\":[{\"format_id\":\"generic-0\",\"url\":\"https://example.com/s.mp3\","
            + "\"ext\":\"mp3\",\"acodec\":null,\"vcodec\":null}]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://example.com/p");

    assertEquals(1, results.size());
    assertTrue(results.get(0).getFilename().contains("(audio)"));
  }

  private static final String PAGE = "https://xhamster.com/videos/a-b-xh1";

  private static String hlsOnlyPage() {
    return "{"
        + "\"id\":\"xh1\",\"title\":\"A title\",\"extractor\":\"XHamster\","
        + "\"webpage_url\":\""
        + PAGE
        + "\","
        + "\"formats\":["
        + "{\"format_id\":\"hls-720\",\"url\":\"https://cdn.example.com/m/720/index\","
        + "\"protocol\":\"m3u8_native\",\"ext\":\"mp4\",\"acodec\":null,\"vcodec\":null,"
        + "\"height\":720,\"width\":1280},"
        + "{\"format_id\":\"hls-1080\",\"url\":\"https://cdn.example.com/m/1080.m3u8\","
        + "\"protocol\":\"m3u8_native\",\"ext\":\"mp4\",\"acodec\":null,\"vcodec\":null,"
        + "\"height\":1080,\"width\":1920}"
        + "]}";
  }

  /** HLS needs Telluride's own downloader: the row is the page, labelled with the best height. */
  @Test
  void hlsOnlyPageIsDownloadedByTelluride() {
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            hlsOnlyPage(), new GsonBuilder().create(), null, -1, PAGE, true);

    // plain HLS files carry no codecs: judged muxed, so the audio row is offered too
    assertEquals(2, results.size());
    assertTrue(results.get(1).isTellurideAudioOnly());
    TellurideSearchResult row = results.get(0);
    assertTrue(row.isDownloadedByTelluride());
    assertEquals(PAGE, row.getDownloadUrl());
    assertTrue(row.getFilename().contains("(1080p)"));
    assertTrue(row.getDisplayName().contains("(1080p)"));
  }

  /** Android calls the five argument version, which must not start offering pages. */
  @Test
  void hlsOnlyPageGivesNothingWithoutTheTellurideFallback() {
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            hlsOnlyPage(), new GsonBuilder().create(), null, -1, PAGE);

    assertTrue(results.isEmpty());
  }

  /** A working direct video wins, so video websites and the like keep downloading over HTTP. */
  @Test
  void aDirectVideoBeatsHls() {
    String json =
        hlsOnlyPage()
            .replace(
                "\"formats\":[",
                "\"formats\":[{\"format_id\":\"mp4\",\"url\":\"https://cdn.example.com/v.mp4\","
                    + "\"ext\":\"mp4\",\"acodec\":\"mp4a\",\"vcodec\":\"avc1\","
                    + "\"height\":480,\"width\":854},");
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, PAGE, true);

    assertFalse(results.get(0).isDownloadedByTelluride());
    assertTrue(results.get(0).getDownloadUrl().endsWith("v.mp4"));
  }

  private static String muxedOnlyPage() {
    return "{"
        + "\"id\":\"ph1\",\"title\":\"A title\",\"extractor\":\"PornHub\","
        + "\"webpage_url\":\"https://www.pornhub.com/view_video.php?viewkey=ph1\","
        + "\"formats\":["
        + "{\"format_id\":\"720p\",\"url\":\"https://cdn.example.com/720.mp4\","
        + "\"ext\":\"mp4\",\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1.64001f\","
        + "\"height\":720,\"width\":1280,\"filesize\":1000}"
        + "]}";
  }

  /**
   * Saving the muxed URL of an "(audio)" row would keep the video: where Telluride runs, the row is
   * Telluride's, audio only, on the page.
   */
  @Test
  void theAudioRowOfAMuxedOnlyPageIsExtractedByTelluride() {
    String page = "https://www.pornhub.com/view_video.php?viewkey=ph1";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            muxedOnlyPage(), new GsonBuilder().create(), null, -1, page, true);

    assertEquals(2, results.size());
    assertFalse(results.get(0).isDownloadedByTelluride());
    assertTrue(results.get(0).getDownloadUrl().endsWith("720.mp4"));
    TellurideSearchResult audio = results.get(1);
    assertTrue(audio.isDownloadedByTelluride());
    assertTrue(audio.isTellurideAudioOnly());
    assertEquals(page, audio.getDownloadUrl());
    // the audio is saved as it is: an MP4 source gives m4a, never a promised mp3
    assertTrue(audio.getFilename().endsWith("(audio).m4a"));
    assertTrue(audio.getDisplayName().startsWith("(audio m4a)"));
  }

  /** A muxed WebM page keeps its audio as webm, not mp3. */
  @Test
  void theAudioRowOfAMuxedWebmPageIsWebm() {
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            muxedOnlyPage().replace("\"ext\":\"mp4\"", "\"ext\":\"webm\""),
            new GsonBuilder().create(),
            null,
            -1,
            "https://example.com/p",
            true);

    TellurideSearchResult audio = results.get(results.size() - 1);
    assertTrue(audio.isTellurideAudioOnly());
    assertTrue(audio.getFilename().endsWith("(audio).webm"));
    assertFalse(audio.getFilename().contains("mp3"));
  }

  /** Audio is saved as it is, so a page whose video is HLS offers the audio row as well. */
  @Test
  void anHlsPageWithAudioAlsoOffersATellurideAudioRow() {
    String json =
        hlsOnlyPage()
            .replace(
                "\"acodec\":null,\"vcodec\":null,\"height\":1080",
                "\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1\",\"height\":1080");
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, PAGE, true);

    assertEquals(2, results.size());
    assertFalse(results.get(0).isTellurideAudioOnly());
    TellurideSearchResult audio = results.get(1);
    assertTrue(audio.isDownloadedByTelluride());
    assertTrue(audio.isTellurideAudioOnly());
    assertEquals(PAGE, audio.getDownloadUrl());
    assertTrue(audio.getFilename().endsWith("(audio).m4a"));
  }

  /** The extension is what Telluride gives the audio as it is, empty when unknown. */
  @Test
  void audioFileExtensionFollowsTelluridesAsIsRules() {
    assertEquals("m4a", ext("mp4", null));
    assertEquals("m4a", ext("m4a", "mp4a.40.2"));
    assertEquals("webm", ext("webm", "opus"));
    assertEquals("mp3", ext("mp3", null));
    assertEquals("ogg", ext("ogg", null));
    assertEquals("flac", ext("FLAC", null));
    assertEquals("m4a", ext(null, "mp4a.40.2"));
    assertEquals("opus", ext("", "opus"));
    assertEquals("", ext("ts", "ac-3"));
    assertEquals("", ext(null, null));
    assertEquals("", TellurideSearchPerformer.audioFileExtension(null));
  }

  private static String ext(String ext, String acodec) {
    TellurideSearchPerformer.TellurideJSONMediaFormat f =
        new TellurideSearchPerformer.TellurideJSONMediaFormat();
    f.ext = ext;
    f.acodec = acodec;
    return TellurideSearchPerformer.audioFileExtension(f);
  }

  /** Without Telluride (Android) the row stays what it was. */
  @Test
  void theAudioRowStaysAnHttpRowWithoutTheTellurideFlag() {
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            muxedOnlyPage(),
            new GsonBuilder().create(),
            null,
            -1,
            "https://www.pornhub.com/view_video.php?viewkey=ph1");

    assertEquals(2, results.size());
    assertFalse(results.get(1).isDownloadedByTelluride());
    assertTrue(results.get(1).getDownloadUrl().endsWith("720.mp4"));
  }

  /** A real audio stream (video website m4a) is saved over HTTP, flag or not. */
  @Test
  void aRealAudioStreamIsNotTellurides() {
    String json =
        "{\"id\":\"y\",\"title\":\"T\",\"extractor\":\"youtube\","
            + "\"webpage_url\":\"https://www.youtube.com/watch?v=y\",\"formats\":["
            + "{\"format_id\":\"140\",\"url\":\"https://cdn.example.com/a.m4a\","
            + "\"ext\":\"m4a\",\"acodec\":\"mp4a.40.2\",\"vcodec\":\"none\","
            + "\"filesize\":100,\"height\":0,\"width\":0},"
            + "{\"format_id\":\"137\",\"url\":\"https://cdn.example.com/v.mp4\","
            + "\"ext\":\"mp4\",\"acodec\":\"none\",\"vcodec\":\"avc1\","
            + "\"filesize\":1000,\"height\":1080,\"width\":1920}]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.youtube.com/watch?v=y", true);

    assertEquals(2, results.size());
    assertFalse(results.get(1).isDownloadedByTelluride());
    assertTrue(results.get(1).getDownloadUrl().endsWith("a.m4a"));
  }

  /** Coub: the audio says no video and leaves its codec null, the video says no audio likewise. */
  @Test
  void aFormatWithOneSideNoneAndTheOtherUnknownIsStillOffered() {
    String json =
        "{"
            + "\"id\":\"c\",\"title\":\"A loop\",\"extractor\":\"Coub\","
            + "\"webpage_url\":\"https://coub.com/view/c\","
            + "\"formats\":["
            + "{\"format_id\":\"audio\",\"url\":\"https://cdn.example.com/a.mp3\","
            + "\"ext\":\"mp3\",\"acodec\":null,\"vcodec\":\"none\"},"
            + "{\"format_id\":\"video\",\"url\":\"https://cdn.example.com/v.mp4\","
            + "\"ext\":\"mp4\",\"acodec\":\"none\",\"vcodec\":null,"
            + "\"height\":720,\"width\":1280}"
            + "]}";
    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://coub.com/view/c");

    assertEquals(2, results.size());
    assertTrue(results.get(0).getDownloadUrl().contains("v.mp4"));
    assertTrue(results.get(1).getFilename().contains("(audio)"));
  }

  /** Music website: the only audio is HLS. Desktop has Telluride download the page as an mp3. */
  @Test
  void hlsOnlyAudioIsATellurideAudioDownloadOnDesktopAndNothingOnAndroid() {
    String json =
        "{"
            + "\"id\":\"s\",\"title\":\"A track\",\"extractor\":\"Soundcloud\","
            + "\"webpage_url\":\"https://soundcloud.com/a/b\","
            + "\"formats\":["
            + "{\"format_id\":\"hls_aac_96k\",\"url\":\"https://cdn.example.com/96.m3u8\","
            + "\"protocol\":\"m3u8_native\",\"ext\":\"m4a\",\"vcodec\":\"none\","
            + "\"acodec\":\"mp4a.40.2\"},"
            + "{\"format_id\":\"hls_aac_160k\",\"url\":\"https://cdn.example.com/160.m3u8\","
            + "\"protocol\":\"m3u8_native\",\"ext\":\"m4a\",\"vcodec\":\"none\","
            + "\"acodec\":\"mp4a.40.2\"}"
            + "]}";
    Gson gson = new GsonBuilder().create();
    List<TellurideSearchResult> desktop =
        TellurideSearchPerformer.getValidResults(
            json, gson, null, -1, "https://soundcloud.com/a/b", true);
    assertEquals(1, desktop.size());
    assertTrue(desktop.get(0).isDownloadedByTelluride());
    assertTrue(desktop.get(0).isTellurideAudioOnly());
    assertEquals("https://soundcloud.com/a/b", desktop.get(0).getDownloadUrl());

    assertEquals(
        0,
        TellurideSearchPerformer.getValidResults(json, gson, null, -1, "https://soundcloud.com/a/b")
            .size());
  }

  /**
   * Looking a video up must not turn off the certificate checks of the server it comes from, nor of
   * others under the same parent domain.
   */
  @Test
  void theServersOfAVideoStillNeedAValidCertificate() throws Exception {
    String json =
        "{\"id\":\"abc\",\"title\":\"Talk\",\"extractor\":\"generic\","
            + "\"webpage_url\":\"https://www.videohost.example/abc\",\"upload_date\":\"20240101\","
            + "\"formats\":[{\"url\":\"https://media.videohost.co.example/abc.mp4\",\"ext\":\"mp4\","
            + "\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1\",\"filesize\":1000,"
            + "\"height\":360,\"width\":640}]}";

    List<TellurideSearchResult> results =
        TellurideSearchPerformer.getValidResults(
            json, new GsonBuilder().create(), null, -1, "https://www.videohost.example/abc");

    assertEquals(2, results.size(), "a video and its audio");
    X509ExtendedTrustManager trust = (X509ExtendedTrustManager) Ssl.nullTrustManager();
    X509Certificate[] selfSigned = {selfSignedCertificate()};
    for (String host : new String[] {"media.videohost.co.example", "other.videohost.co.example"}) {
      assertFalse(Ssl.fwHostnameVerifier().verify(host, null), host);
      SSLContext context = SSLContext.getInstance("TLS");
      context.init(null, null, null);
      SSLEngine engine = context.createSSLEngine(host, 443);
      assertThrows(
          CertificateException.class,
          () -> trust.checkServerTrusted(selfSigned, "RSA", engine),
          host);
    }
  }

  private static X509Certificate selfSignedCertificate() throws Exception {
    try (InputStream in =
        TellurideSearchPerformerBestFormatsTest.class.getResourceAsStream(
            "/self-signed-test.crt")) {
      return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
    }
  }
}
