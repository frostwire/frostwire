/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.ThreadPool;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Saving in ranges from the hosts that send a whole file slowly: YouTube's video host sends one at
 * about twice its playback speed. A loopback server stands in for it, with ranges of 4 bytes.
 */
final class OkHttpClientWrapperRangesTest {

  private static final String FILE = "0123456789";

  /** How the server answers a request for bytes {@code start} to {@code end} of the file. */
  private interface Answer {
    void to(HttpExchange exchange, int start, int end) throws IOException;
  }

  private final List<String> requested = new CopyOnWriteArrayList<>();
  private final List<String> events = new ArrayList<>();
  private Answer answer = (ex, start, end) -> sendRange(ex, start, end, "" + FILE.length());
  private boolean diskFull;
  private HttpServer server;
  private ThreadPool pool;
  private OkHttpClientWrapper client;
  private String url;

  @TempDir File tmp;

  @BeforeEach
  void start() throws IOException {
    pool = new ThreadPool("okhttp-ranges", 2, new LinkedBlockingQueue<>(), true);
    client =
        new OkHttpClientWrapper(pool, true) {
          @Override
          long rangeBytes(String address) {
            return 4;
          }

          @Override
          FileOutputStream openFile(File file, boolean append) throws IOException {
            return diskFull
                ? new OkHttpClientWrapperLoopbackTest.FullDisk(file)
                : super.openFile(file, append);
          }
        };
    client.setListener(
        new HttpClient.HttpClientListenerAdapter() {
          @Override
          public void onHeaders(HttpClient c, Map<String, List<String>> headers) {
            events.add("headers " + headers.get("Content-Range"));
          }

          @Override
          public void onData(HttpClient c, byte[] buffer, int offset, int length) {
            events.add("data " + length);
          }

          @Override
          public void onComplete(HttpClient c) {
            events.add("complete");
          }

          @Override
          public void onCancel(HttpClient c) {
            events.add("cancel");
          }
        });
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/video",
        ex -> {
          String range = ex.getRequestHeaders().getFirst("Range");
          requested.add(String.valueOf(range));
          if (range == null) {
            send(ex, 200, FILE);
            return;
          }
          String[] ends = range.substring("bytes=".length()).split("-");
          int end = ends.length == 1 ? FILE.length() - 1 : Integer.parseInt(ends[1]);
          answer.to(ex, Integer.parseInt(ends[0]), Math.min(end, FILE.length() - 1));
        });
    server.start();
    url = "http://127.0.0.1:" + server.getAddress().getPort() + "/video";
  }

  @AfterEach
  void stop() {
    server.stop(0);
    pool.shutdownNow();
  }

  private static void send(HttpExchange ex, int code, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    ex.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      ex.getResponseBody().write(bytes);
    }
    ex.close();
  }

  private static void sendRange(HttpExchange ex, int start, int end, String size)
      throws IOException {
    if (start >= FILE.length()) {
      send(ex, 416, "");
      return;
    }
    ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + size);
    send(ex, 206, FILE.substring(start, end + 1));
  }

  private File partial(String content) throws IOException {
    File f = new File(tmp, "video.mp4");
    Files.writeString(f.toPath(), content);
    return f;
  }

  @Test
  void theVideoHostIsAskedForRangesAndTheOthersForTheWholeFile() {
    OkHttpClientWrapper real = new OkHttpClientWrapper(pool, true);
    assertEquals(
        10 * 1024 * 1024,
        real.rangeBytes("https://rr4---sn-ab5l6nrs.googlevideo.com/videoplayback?itag=140"));
    assertEquals(0, real.rangeBytes("https://example.com/googlevideo.com/a.mp4"));
    assertEquals(0, real.rangeBytes("https://notgooglevideo.com/a.mp4"));
    assertEquals(0, real.rangeBytes("https://googlevideo.com.example.org/a.mp4"));
    assertEquals(0, real.rangeBytes("not an address"));
  }

  @Test
  void theFileArrivesInRangesAndTheListenerSeesOneDownload() throws IOException {
    File f = new File(tmp, "video.mp4");

    client.save(url, f);

    assertEquals(FILE, Files.readString(f.toPath()));
    assertEquals(List.of("bytes=0-3", "bytes=4-7", "bytes=8-11"), requested);
    assertEquals(
        List.of("headers [bytes 0-3/10]", "data 4", "data 4", "data 2", "complete"), events);
  }

  @Test
  void aPartialFileIsContinuedInRanges() throws IOException {
    File f = partial("01234");

    client.save(url, f, true);

    assertEquals(FILE, Files.readString(f.toPath()));
    assertEquals(List.of("bytes=5-8", "bytes=9-12"), requested);
    assertEquals("headers [bytes 5-8/10]", events.get(0));
  }

  @Test
  void aServerThatIgnoresRangesSendsTheWholeFileOnce() throws IOException {
    answer = (ex, start, end) -> send(ex, 200, FILE);
    File f = new File(tmp, "video.mp4");

    client.save(url, f);

    assertEquals(FILE, Files.readString(f.toPath()));
    assertEquals(1, requested.size());
    assertEquals("complete", events.get(events.size() - 1));

    // a partial file can't be continued with it, as before
    File partial = partial("01234");
    assertThrows(
        HttpClient.RangeNotSupportedException.class, () -> client.save(url, partial, true));
    assertEquals("01234", Files.readString(partial.toPath()));
  }

  @Test
  void aServerThatRefusesRangesIsAskedForTheWholeFile() throws IOException {
    answer = (ex, start, end) -> send(ex, 416, "");
    File f = new File(tmp, "video.mp4");

    client.save(url, f);

    assertEquals(FILE, Files.readString(f.toPath()));
    assertEquals(List.of("bytes=0-3", "null"), requested);
  }

  @Test
  void aRangeThatStartsSomewhereElseIsNeverWritten() throws IOException {
    answer = (ex, start, end) -> sendRange(ex, start == 0 ? 0 : start - 1, end, "10");
    File f = new File(tmp, "video.mp4");

    assertThrows(HttpClient.HttpRangeOutOfBoundsException.class, () -> client.save(url, f));

    assertEquals("0123", Files.readString(f.toPath()));
    assertFalse(events.contains("complete"));
  }

  @Test
  void aFileThatChangesOnTheWayFails() {
    answer = (ex, start, end) -> sendRange(ex, start, end, start == 0 ? "10" : "11");

    assertThrows(IOException.class, () -> client.save(url, new File(tmp, "video.mp4")));

    assertFalse(events.contains("complete"));
  }

  @Test
  void aFileWhoseSizeIsNeverToldEndsWithItsLastRange() throws IOException {
    answer = (ex, start, end) -> sendRange(ex, start, end, "*");
    File f = new File(tmp, "video.mp4");
    client.save(url, f);
    assertEquals(FILE, Files.readString(f.toPath()));

    // the last range was a whole one: the server says there is no more
    Files.writeString(f.toPath(), "01");
    client.save(url, f, true);
    assertEquals(FILE, Files.readString(f.toPath()));
    assertEquals("bytes=10-13", requested.get(requested.size() - 1));
  }

  @Test
  void anErrorOnALaterRangeKeepsWhatArrivedForTheNextTry() throws IOException {
    Answer good = answer;
    answer =
        (ex, start, end) -> {
          if (start == 0) {
            good.to(ex, start, end);
          } else {
            send(ex, 503, "busy");
          }
        };
    File f = new File(tmp, "video.mp4");

    assertThrows(IOException.class, () -> client.save(url, f));

    assertEquals("0123", Files.readString(f.toPath()));
    answer = good;
    client.save(url, f, true);
    assertEquals(FILE, Files.readString(f.toPath()));

    answer = (ex, start, end) -> send(ex, 403, "");
    File refused = new File(tmp, "refused.mp4");
    assertThrows(IOException.class, () -> client.save(url, refused));
    assertFalse(refused.exists(), "a failed download leaves no empty file behind");
  }

  @Test
  void aFileWhoseLastBytesDoNotFitOnTheDiskIsNotComplete() {
    diskFull = true;

    assertThrows(IOException.class, () -> client.save(url, new File(tmp, "video.mp4")));

    assertEquals(3, requested.size(), "every range arrived");
    assertFalse(events.contains("complete"));
  }

  @Test
  void cancelingStopsBeforeTheNextRange() throws IOException {
    client.setListener(
        new HttpClient.HttpClientListenerAdapter() {
          @Override
          public void onData(HttpClient c, byte[] buffer, int offset, int length) {
            c.cancel();
          }

          @Override
          public void onComplete(HttpClient c) {
            events.add("complete");
          }

          @Override
          public void onCancel(HttpClient c) {
            events.add("cancel");
          }
        });

    client.save(url, new File(tmp, "video.mp4"));

    assertEquals(1, requested.size());
    assertEquals(List.of("cancel"), events);
  }

  @Test
  void aRangeTheCallerAsksForIsLeftAlone() throws IOException {
    File f = new File(tmp, "video.mp4");

    client.save(url, f, false, Collections.singletonMap("range", "bytes=2-8"));

    assertEquals(List.of("bytes=2-8"), requested);
    assertTrue(f.length() == 7);
  }
}
