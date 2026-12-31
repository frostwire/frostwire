/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.cloud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.mcp.desktop.adapters.TestLibrary;
import com.frostwire.search.telluride.TellurideLauncher;
import com.frostwire.search.telluride.TellurideListener;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The cloud tools ask Telluride for a web page's media formats and download its media. Telluride is
 * a fake that records how it was started and answers through the listener at once, the way the real
 * one reports metadata, errors and its exit code.
 */
class CloudToolsTest {

  private static final String PAGE = "https://video.example/watch?v=1";

  @TempDir Path dir;

  private FakeTelluride telluride;

  @BeforeEach
  void installAFakeTelluride() throws IOException {
    telluride = new FakeTelluride(Files.createFile(dir.resolve("telluride")).toFile());
  }

  @Test
  void searchStopsTellurideOnTimeout() {
    telluride.answer = listener -> {};
    JsonObject result = new CloudSearchTool(telluride, 0).execute(url(PAGE));

    assertTrue(result.get("error").getAsString().contains("timed out"));
    assertTrue(telluride.process.isDestroyed());
  }

  @Test
  void interruptedSearchStopsTellurideAndRestoresTheInterrupt() {
    telluride.answer = listener -> Thread.currentThread().interrupt();
    try {
      JsonObject result = new CloudSearchTool(telluride).execute(url(PAGE));

      assertTrue(Thread.currentThread().isInterrupted());
      assertEquals("Cloud search interrupted", result.get("error").getAsString());
      assertTrue(telluride.process.isDestroyed());
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void searchReturnsTheMediaFormats() {
    telluride.answer =
        listener ->
            listener.onMeta(
                "{\"id\":\"v1\",\"title\":\"A video\",\"thumbnail\":\"https://img/1.jpg\","
                    + "\"formats\":["
                    + "{\"format_id\":\"18\",\"ext\":\"mp4\",\"resolution\":\"640x360\","
                    + "\"filesize\":1000,\"vcodec\":\"avc1\",\"acodec\":\"mp4a\"},"
                    + "{\"format_id\":\"140\",\"ext\":\"m4a\",\"filesize\":null},"
                    + "\"junk\"]}");

    JsonObject out = new CloudSearchTool(telluride).execute(url(PAGE));

    assertEquals(PAGE, telluride.url);
    assertTrue(telluride.metaOnly, "a search only reads metadata");
    assertNull(telluride.saveDir);
    assertEquals("v1", out.get("id").getAsString());
    assertEquals("A video", out.get("title").getAsString());
    assertEquals("https://img/1.jpg", out.get("thumbnail").getAsString());
    JsonArray formats = out.getAsJsonArray("formats");
    assertEquals(2, formats.size(), "entries that aren't objects are skipped");
    JsonObject video = formats.get(0).getAsJsonObject();
    assertEquals("18", video.get("formatId").getAsString());
    assertEquals("mp4", video.get("ext").getAsString());
    assertEquals("640x360", video.get("resolution").getAsString());
    assertEquals(1000, video.get("fileSize").getAsLong());
    assertEquals("avc1", video.get("vcodec").getAsString());
    assertEquals("mp4a", video.get("acodec").getAsString());
    JsonObject audio = formats.get(1).getAsJsonObject();
    assertFalse(audio.has("fileSize"), "an unknown size is left out");
    assertFalse(audio.has("resolution"));
  }

  @Test
  void searchReportsWhatWentWrong() {
    telluride.answer = listener -> listener.onError("Unsupported URL");
    assertEquals("Unsupported URL", search().get("error").getAsString());

    telluride.answer = listener -> listener.onFinished(0);
    assertEquals("No metadata received from cloud source", search().get("error").getAsString());

    telluride.answer = listener -> listener.onMeta("[1,2]");
    assertEquals("Invalid metadata format received", search().get("error").getAsString());

    telluride.answer = listener -> listener.onMeta("{\"title\":");
    assertTrue(search().get("error").getAsString().startsWith("Failed to parse metadata: "));

    telluride.answer = listener -> listener.onMeta("{\"formats\":{}}");
    JsonObject noFormats = search();
    assertFalse(noFormats.has("error"));
    assertFalse(noFormats.has("formats"), "formats that aren't a list are left out");
  }

  @Test
  void downloadCompletesIntoTheGivenFolder() throws IOException {
    telluride.answer =
        listener -> {
          listener.onDestination("A video.mp4");
          listener.onFinished(0);
        };
    JsonObject args = url(PAGE);
    args.addProperty("saveDir", dir.toString());
    args.addProperty("audioOnly", true);

    JsonObject out;
    try (TestLibrary library = new TestLibrary(dir.toFile())) {
      assertNotNull(library);
      out = new CloudDownloadTool(telluride).execute(args);
    }

    assertEquals("completed", out.get("state").getAsString());
    assertEquals(
        new File(telluride.saveDir, "A video.mp4").getPath(), out.get("destination").getAsString());
    assertTrue(out.get("downloadId").getAsString().matches("[0-9a-f-]{36}"));
    assertEquals(dir.toRealPath().toFile(), telluride.saveDir);
    assertTrue(telluride.audioOnly);
    assertFalse(telluride.metaOnly);
  }

  /** Telluride would save in FrostWire's own folder instead. */
  @Test
  void downloadCreatesItsFolderOrStops() throws IOException {
    telluride.answer = listener -> listener.onFinished(0);
    Files.createFile(dir.resolve("file"));
    JsonObject args = url(PAGE);
    try (TestLibrary library = new TestLibrary(dir.toFile())) {
      assertNotNull(library);
      args.addProperty("saveDir", dir.resolve("file/new").toString());
      JsonObject out = new CloudDownloadTool(telluride).execute(args);
      assertTrue(out.get("error").getAsString().startsWith("Can't save files in "));
      assertNull(telluride.url);

      args.addProperty("saveDir", dir.resolve("new/deep").toString());
      new CloudDownloadTool(telluride).execute(args);
      assertTrue(Files.isDirectory(dir.resolve("new/deep")));
      assertEquals(PAGE, telluride.url);
    }
  }

  @Test
  void downloadRefusesAFolderOutsideTheLibrary() {
    JsonObject args = url(PAGE);
    args.addProperty("saveDir", dir.toString());

    JsonObject out = new CloudDownloadTool(telluride).execute(args);

    assertEquals(LibraryAdapter.SAVE_FOLDER_REFUSED, out.get("error").getAsString());
    assertNull(telluride.url, "nothing was downloaded");
  }

  @Test
  void downloadDefaultsToTheTorrentDataFolder() {
    telluride.answer = listener -> listener.onFinished(0);

    JsonObject out = new CloudDownloadTool(telluride).execute(url(PAGE));

    assertEquals("completed", out.get("state").getAsString());
    assertFalse(out.has("destination"));
    assertEquals(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue(), telluride.saveDir);
    assertFalse(telluride.audioOnly);
  }

  @Test
  void downloadReportsFailures() {
    telluride.answer = listener -> listener.onFinished(2);
    JsonObject exit = new CloudDownloadTool(telluride).execute(url(PAGE));
    assertEquals("failed", exit.get("state").getAsString());
    assertEquals(2, exit.get("exitCode").getAsInt());

    telluride.answer = CloudToolsTest::forbidden;
    JsonObject error = new CloudDownloadTool(telluride).execute(url(PAGE));
    assertEquals("failed", error.get("state").getAsString());
    assertEquals("HTTP Error 403", error.get("error").getAsString());
  }

  /** It always answered that the file was downloading, with an id that no other tool knew. */
  @Test
  void theHttpToolWaitsAndTellsHowTheDownloadEnded() {
    String song = dir.resolve("A song.m4a").toString();
    JsonObject args = url(PAGE);
    args.addProperty("extractAudio", true);
    telluride.answer =
        listener ->
            new Thread(
                    () -> {
                      listener.onError("ERROR: one try failed"); // not the end
                      LockSupport.parkNanos(200_000_000);
                      listener.onDestination(song);
                      listener.onFinished(0);
                    })
                .start();
    JsonObject done = new DownloadHttpTool(telluride).execute(args);
    assertEquals("completed", done.get("state").getAsString());
    assertEquals(song, done.get("destination").getAsString());
    assertTrue(telluride.audioOnly);

    telluride.answer = listener -> listener.onFinished(2);
    JsonObject exit = new DownloadHttpTool(telluride).execute(url(PAGE));
    assertEquals("failed", exit.get("state").getAsString());
    assertEquals(2, exit.get("exitCode").getAsInt());
    assertFalse(telluride.audioOnly);

    telluride.answer = CloudToolsTest::forbidden;
    JsonObject error = new DownloadHttpTool(telluride).execute(url(PAGE));
    assertEquals("failed", error.get("state").getAsString());
    assertEquals("HTTP Error 403", error.get("error").getAsString());

    telluride.answer =
        listener -> {
          throw new IllegalArgumentException("telluride is not executable");
        };
    assertEquals(
        "Could not start the download: telluride is not executable",
        new DownloadHttpTool(telluride).execute(url(PAGE)).get("error").getAsString());
  }

  /** The real one always tells its exit code after an error. */
  private static void forbidden(TellurideListener listener) {
    listener.onError("HTTP Error 403");
    listener.onFinished(1);
  }

  @Test
  void bothToolsNeedTelluride() {
    telluride.executable = new File(dir.toFile(), "missing");
    assertEquals(
        "Telluride executable not found",
        new CloudSearchTool(telluride).execute(url(PAGE)).get("error").getAsString());
    assertEquals(
        "Telluride executable not found",
        new CloudDownloadTool(telluride).execute(url(PAGE)).get("error").getAsString());

    telluride.executable = null;
    assertEquals(
        "Telluride executable not found",
        new CloudSearchTool(telluride).execute(url(PAGE)).get("error").getAsString());
    assertNull(telluride.url, "Telluride was never started");
  }

  @Test
  void bothToolsDeclareTheUrlArgument() {
    for (JsonObject schema :
        new JsonObject[] {
          new CloudSearchTool().inputSchema(), new CloudDownloadTool().inputSchema()
        }) {
      assertEquals("url", schema.getAsJsonArray("required").get(0).getAsString());
      assertTrue(schema.getAsJsonObject("properties").has("url"));
    }
  }

  private JsonObject search() {
    return new CloudSearchTool(telluride).execute(url(PAGE));
  }

  private static JsonObject url(String url) {
    JsonObject args = new JsonObject();
    args.addProperty("url", url);
    return args;
  }

  /** Records how it was started and answers through the listener before returning. */
  private static final class FakeTelluride implements TellurideRunner {
    final TellurideLauncher.Handle process = new TellurideLauncher.Handle();
    File executable;
    Consumer<TellurideListener> answer = listener -> listener.onFinished(0);
    String url;
    File saveDir;
    boolean audioOnly;
    boolean metaOnly;

    FakeTelluride(File executable) {
      this.executable = executable;
    }

    @Override
    public File executable() {
      return executable;
    }

    @Override
    public TellurideLauncher.Handle launch(
        File executable,
        String url,
        File saveDir,
        boolean audioOnly,
        boolean metaOnly,
        TellurideListener listener) {
      this.url = url;
      this.saveDir = saveDir;
      this.audioOnly = audioOnly;
      this.metaOnly = metaOnly;
      answer.accept(listener);
      return process;
    }
  }
}
