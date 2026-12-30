/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.tools.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.mcp.desktop.adapters.LibraryAdapter;
import com.frostwire.mcp.desktop.adapters.TestLibrary;
import com.frostwire.mcp.desktop.adapters.TestTransfers;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The MCP library tools list, scan, describe, open and delete files under the torrent data folder.
 * The folder setting points at a temp folder for each test and is restored afterwards.
 */
class LibraryToolsTest {

  @TempDir Path dataDir;
  @TempDir Path elsewhere;

  private TestLibrary library;

  @BeforeEach
  void pointTheDataFolderAtATempFolder() throws IOException {
    library = new TestLibrary(dataDir.toFile());
    write("song.mp3", 3, 3_000);
    write("Movie.MKV", 10, 1_000);
    write("notes.txt", 5, 2_000);
    write("album/cover.jpg", 7, 4_000);
    write("album/ubuntu.torrent", 1, 5_000);
    write("album/README", 2, 6_000);
  }

  @AfterEach
  void restoreTheDataFolder() {
    library.close();
  }

  @Test
  void listReturnsEveryFileSortedByNameByDefault() {
    JsonObject out = new LibraryListTool().execute(new JsonObject());

    assertEquals(
        List.of("cover.jpg", "Movie.MKV", "notes.txt", "README", "song.mp3", "ubuntu.torrent"),
        names(out));
    assertEquals(6, out.get("total").getAsInt());
    assertEquals(0, out.get("offset").getAsInt());
    assertEquals(100, out.get("limit").getAsInt());
  }

  @Test
  void listFiltersByMediaTypeAndSortsBySizeOrDate() {
    assertEquals(List.of("song.mp3"), names(list("mediaType", "audio")));
    assertEquals(List.of("Movie.MKV"), names(list("mediaType", "video")));
    assertEquals(List.of("cover.jpg"), names(list("mediaType", "images")));
    assertEquals(List.of("notes.txt"), names(list("mediaType", "documents")));
    assertEquals(List.of("ubuntu.torrent"), names(list("mediaType", "torrents")));
    assertEquals(List.of("README"), names(list("mediaType", "other")));

    assertEquals(
        List.of("Movie.MKV", "cover.jpg", "notes.txt", "song.mp3", "README", "ubuntu.torrent"),
        names(list("sortBy", "size")),
        "largest first");
    assertEquals(
        List.of("README", "ubuntu.torrent", "cover.jpg", "song.mp3", "notes.txt", "Movie.MKV"),
        names(list("sortBy", "date")),
        "newest first");
  }

  @Test
  void listPagesAndClampsOffsetAndLimit() {
    JsonObject args = new JsonObject();
    args.addProperty("offset", 4);
    args.addProperty("limit", 10);
    JsonObject tail = new LibraryListTool().execute(args);
    assertEquals(List.of("song.mp3", "ubuntu.torrent"), names(tail));
    assertEquals(6, tail.get("total").getAsInt());

    args.addProperty("offset", -5);
    args.addProperty("limit", 0);
    JsonObject first = new LibraryListTool().execute(args);
    assertEquals(0, first.get("offset").getAsInt());
    assertEquals(1, first.get("limit").getAsInt());
    assertEquals(List.of("cover.jpg"), names(first));

    args.addProperty("limit", 50_000);
    assertEquals(1000, new LibraryListTool().execute(args).get("limit").getAsInt());
  }

  @Test
  void listDescribesEachFile() {
    JsonObject song = file(list("mediaType", "audio"), 0);

    assertEquals("song.mp3", song.get("name").getAsString());
    assertEquals(
        dataDir.resolve("song.mp3").toFile().getAbsolutePath(), song.get("path").getAsString());
    assertEquals(3, song.get("size").getAsLong());
    assertEquals(3_000_000, song.get("lastModified").getAsLong());
    assertEquals("mp3", song.get("extension").getAsString());
    assertEquals("audio", song.get("mediaType").getAsString());
    assertTrue(song.get("playable").getAsBoolean());

    JsonObject readme = file(list("mediaType", "other"), 0);
    assertEquals("", readme.get("extension").getAsString());
    assertFalse(readme.get("playable").getAsBoolean());
  }

  @Test
  void listAndScanReportAMissingDataFolder() {
    File missing = dataDir.resolve("gone").toFile();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(missing);

    assertEquals(
        "Torrent data directory does not exist: " + missing.getAbsolutePath(),
        new LibraryListTool().execute(new JsonObject()).get("error").getAsString());
    assertEquals(
        "Directory does not exist: " + missing.getAbsolutePath(),
        new LibraryScanTool().execute(null).get("error").getAsString());
  }

  @Test
  void scanCountsFilesInTheDataFolderOrAGivenFolder() {
    JsonObject all = new LibraryScanTool().execute(new JsonObject());
    assertTrue(all.get("scanned").getAsBoolean());
    assertEquals(6, all.get("fileCount").getAsInt());
    assertEquals(dataDir.toFile().getAbsolutePath(), all.get("path").getAsString());

    JsonObject relative = new JsonObject();
    relative.addProperty("path", "album");
    JsonObject album = new LibraryScanTool().execute(relative);
    assertEquals(3, album.get("fileCount").getAsInt(), "a relative path is inside the data folder");
    assertEquals(
        dataDir.resolve("album").toFile().getAbsolutePath(), album.get("path").getAsString());

    JsonObject absolute = new JsonObject();
    absolute.addProperty("path", dataDir.resolve("album").toString());
    absolute.addProperty("mediaType", "images");
    assertEquals(1, new LibraryScanTool().execute(absolute).get("fileCount").getAsInt());

    JsonObject notADirectory = new JsonObject();
    notADirectory.addProperty("path", "song.mp3");
    assertTrue(new LibraryScanTool().execute(notADirectory).has("error"));
  }

  @Test
  void fileDetailDescribesOneFileAndRejectsBadPaths() {
    JsonObject args = new JsonObject();
    args.addProperty("path", dataDir.resolve("notes.txt").toString());
    JsonObject notes = new LibraryFileDetailTool().execute(args);
    assertEquals("notes.txt", notes.get("name").getAsString());
    assertEquals("documents", notes.get("mediaType").getAsString());
    assertEquals(5, notes.get("size").getAsLong());

    assertError(
        new LibraryFileDetailTool().execute(new JsonObject()), "Missing required parameter: path");
    assertError(new LibraryFileDetailTool().execute(null), "Missing required parameter: path");
    assertError(new LibraryFileDetailTool().execute(path("")), "path parameter must not be empty");
    String missing = dataDir.resolve("missing.mp3").toString();
    assertError(
        new LibraryFileDetailTool().execute(path(missing)), "File does not exist: " + missing);
    String album = dataDir.resolve("album").toString();
    assertError(
        new LibraryFileDetailTool().execute(path(album)),
        "Path is a directory, not a file: " + album);
  }

  @Test
  void deleteRemovesExistingFilesAndCountsFailures() {
    JsonArray paths = new JsonArray();
    paths.add(dataDir.resolve("song.mp3").toString());
    paths.add(dataDir.resolve("notes.txt").toString());
    paths.add(dataDir.resolve("missing.mp3").toString());
    paths.add("");
    paths.add(dataDir.resolve("album").toString()); // not empty, so it can't be deleted
    JsonObject args = new JsonObject();
    args.add("paths", paths);

    JsonObject out = new LibraryDeleteTool().execute(args);

    assertEquals(2, out.get("deleted").getAsInt());
    assertEquals(3, out.get("failed").getAsInt());
    assertFalse(Files.exists(dataDir.resolve("song.mp3")));
    assertFalse(Files.exists(dataDir.resolve("notes.txt")));
    assertTrue(Files.exists(dataDir.resolve("album/cover.jpg")));
  }

  @Test
  void deleteRejectsMissingOrMalformedPaths() {
    assertError(new LibraryDeleteTool().execute(null), "Missing required parameter: paths");
    assertError(
        new LibraryDeleteTool().execute(new JsonObject()), "Missing required parameter: paths");
    JsonObject notArray = new JsonObject();
    notArray.addProperty("paths", dataDir.resolve("song.mp3").toString());
    assertError(new LibraryDeleteTool().execute(notArray), "paths parameter must be an array");
    JsonObject empty = new JsonObject();
    empty.add("paths", new JsonArray());
    assertError(new LibraryDeleteTool().execute(empty), "paths array must not be empty");
    assertTrue(Files.exists(dataDir.resolve("song.mp3")));
  }

  /** An agent acts on text from strangers, so it must not reach the user's other files. */
  @Test
  void deleteAndOpenRefuseWhatIsNotInTheLibrary() throws IOException {
    Path secret = Files.writeString(elsewhere.resolve("taxes.pdf"), "private");
    Path dots = dataDir.resolve("album/../..").resolve(elsewhere.getFileName() + "/taxes.pdf");
    for (Path path : List.of(secret, dots, dataDir, elsewhere)) {
      assertNotDeleted(path);
      assertError(
          new LibraryOpenTool().execute(path(path.toString())), "Not in the library: " + path);
    }
    assertTrue(Files.exists(secret));
    for (String path : List.of("/", dataDir + "/.", dataDir + "/album/..")) {
      assertError(new LibraryOpenTool().execute(path(path)), "Not in the library: " + path);
    }
  }

  @Test
  void aLinkInTheLibraryDoesNotReachOutsideIt() throws IOException {
    Path secret = Files.writeString(elsewhere.resolve("taxes.pdf"), "private");
    Path link = dataDir.resolve("friendly");
    try {
      Files.createSymbolicLink(link, elsewhere);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "links need a permission on Windows");
    }
    Path through = link.resolve("taxes.pdf");
    assertNotDeleted(through);
    assertError(
        new LibraryOpenTool().execute(path(through.toString())), "Not in the library: " + through);
    assertTrue(Files.exists(secret));
  }

  @Test
  void theFoldersInTheOptionsDecideWhatIsInTheLibrary() throws IOException {
    Path song = Files.writeString(elsewhere.resolve("song.ogg"), "x");
    Path removed = Files.createDirectories(elsewhere.resolve("removed/again"));
    Path hidden = Files.writeString(removed.getParent().resolve("a.ogg"), "x");
    Path back = Files.writeString(removed.resolve("b.ogg"), "x");
    LibrarySettings.DIRECTORIES_TO_INCLUDE.setValue(
        Set.of(elsewhere.toFile(), removed.toFile(), new File(elsewhere.toFile(), "gone")));
    LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.setValue(Set.of(removed.getParent().toFile()));
    assertNotDeleted(hidden);
    assertEquals(1, delete(song).get("deleted").getAsInt());
    assertEquals(1, delete(back).get("deleted").getAsInt());
  }

  @Test
  void openNeverStartsAProgram() throws IOException {
    write("setup.EXE", 1, 1_000);
    write("run.command", 1, 1_000);
    write("page.SVG", 1, 1_000);
    write("installer.pkg", 1, 1_000);
    write("help.chm", 1, 1_000);
    write("page.html", 1, 1_000);
    write("Player.app/Contents/Info", 1, 1_000);
    List<String> programs =
        new ArrayList<>(
            List.of(
                "setup.EXE",
                "run.command",
                "page.SVG",
                "installer.pkg",
                "help.chm",
                "page.html",
                "Player.app",
                "album"));
    try {
      Files.createSymbolicLink(dataDir.resolve("fake.mp3"), dataDir.resolve("run.command"));
      programs.add("fake.mp3");
    } catch (IOException | UnsupportedOperationException e) {
      // links need a permission on Windows
    }
    for (String program : programs) {
      String path = dataDir.resolve(program).toString();
      assertError(
          new LibraryOpenTool().execute(path(path)),
          "Only common audio, video, images, documents and torrents can be opened: " + path);
    }
  }

  /** Only the link itself is judged and deleted, never by where it leads. */
  @Test
  void deletingALinkDependsOnWhereTheLinkIs() throws IOException {
    Path target = dataDir.resolve("song.mp3");
    Path outside = elsewhere.resolve("link.mp3");
    Path inside = dataDir.resolve("link.pdf");
    Path secret = Files.writeString(elsewhere.resolve("taxes.pdf"), "private");
    try {
      Files.createSymbolicLink(outside, target);
      Files.createSymbolicLink(inside, secret);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "links need a permission on Windows");
    }
    assertNotDeleted(outside);
    assertError(
        new LibraryOpenTool().execute(path(inside.toString())), "Not in the library: " + inside);
    assertEquals(1, delete(inside).get("deleted").getAsInt());
    assertTrue(Files.exists(secret));
    assertTrue(Files.exists(target));
  }

  /** Just asking Windows whether such a file exists can log in to the server it names. */
  @Test
  void networkPathsOfStrangersAreRefused() {
    File nas = new File("\\\\nas\\music");
    LibrarySettings.DIRECTORIES_TO_INCLUDE.setValue(Set.of(nas));
    assertFalse(LibraryAdapter.isForeignNetworkPath(new File(nas, "a.mp3").getPath()));
    assertFalse(LibraryAdapter.isForeignNetworkPath(dataDir.toString()));
    assertTrue(LibraryAdapter.isForeignNetworkPath("\\\\stranger\\share\\a.mp3"));
    assertTrue(LibraryAdapter.isForeignNetworkPath("\\\\?\\UNC\\stranger\\a.mp3"));
    for (String path : List.of("\\\\stranger\\share\\a.mp3", "\\\\?\\UNC\\stranger\\a.mp3")) {
      assertError(new LibraryOpenTool().execute(path(path)), "Not in the library: " + path);
    }
  }

  @Test
  void theFolderOfTorrentFilesIsInTheLibrary() throws IOException {
    SharingSettings.TORRENTS_DIR_SETTING.setValue(elsewhere.toFile());
    Path torrent = Files.writeString(elsewhere.resolve("a.torrent"), "x");
    assertEquals(1, delete(torrent).get("deleted").getAsInt());
  }

  @Test
  void aSaveFolderIsALibraryFolderOrOneInsideIt() throws IOException {
    Path root = dataDir.toRealPath();
    assertEquals(root.toFile(), LibraryAdapter.findFolderInLibrary(dataDir.toString()));
    assertEquals(
        root.resolve("new/deep").toFile(),
        LibraryAdapter.findFolderInLibrary(dataDir.resolve("new/deep").toString()));
    for (String path :
        List.of(
            elsewhere.toString(),
            elsewhere.resolve("new").toString(),
            dataDir + "/..",
            dataDir + "/new/../../x",
            "/")) {
      assertNull(LibraryAdapter.findFolderInLibrary(path), path);
    }
    try {
      Files.createSymbolicLink(dataDir.resolve("out"), elsewhere);
      Files.createSymbolicLink(dataDir.resolve("dangling"), elsewhere.resolve("later"));
    } catch (IOException | UnsupportedOperationException e) {
      return; // links need a permission on Windows
    }
    assertNull(LibraryAdapter.findFolderInLibrary(dataDir.resolve("out/new").toString()));
    assertNull(LibraryAdapter.findFolderInLibrary(dataDir.resolve("dangling/new").toString()));
  }

  /** The torrent's own folders count too: one may have been removed from the library, or linked. */
  @Test
  void everyFolderOfATorrentMustBeInTheLibrary() throws IOException {
    TorrentInfo torrent = TestTransfers.torrent(elsewhere, "private", 10, 10);
    File saveDir = dataDir.toFile();
    assertTrue(LibraryAdapter.isTorrentInLibrary(saveDir, null));
    assertTrue(LibraryAdapter.isTorrentInLibrary(saveDir, torrent));
    assertFalse(LibraryAdapter.isTorrentInLibrary(elsewhere.toFile(), torrent));

    LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.setValue(Set.of(new File(saveDir, "private")));
    assertFalse(LibraryAdapter.isTorrentInLibrary(saveDir, torrent), "removed, also when missing");
    LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.setValue(Set.of(saveDir));
    assertTrue(LibraryAdapter.isTorrentInLibrary(saveDir, torrent), "the data folder counts");

    try {
      Path folder = Files.createDirectory(dataDir.resolve("private"));
      Path link = folder.resolve("file1.bin");
      Files.createSymbolicLink(link, elsewhere.resolve("private/file1.bin"));
      assertFalse(LibraryAdapter.isTorrentInLibrary(saveDir, torrent), "a linked file");
      Files.delete(link);
      Files.delete(folder);
      Files.createSymbolicLink(folder, elsewhere.resolve("private"));
      assertFalse(LibraryAdapter.isTorrentInLibrary(saveDir, torrent), "a linked folder");
    } catch (UnsupportedOperationException | java.nio.file.FileSystemException e) {
      // links need a permission on Windows
    }
  }

  @Test
  void aMissingLibraryFolderStillCounts() {
    File unplugged = elsewhere.resolve("drive/music").toFile();
    LibrarySettings.DIRECTORIES_TO_INCLUDE.setValue(Set.of(unplugged));
    assertEquals("music", LibraryAdapter.findFolderInLibrary(unplugged.getPath()).getName());
  }

  private static JsonObject delete(Path path) {
    JsonArray paths = new JsonArray();
    paths.add(path.toString());
    JsonObject args = new JsonObject();
    args.add("paths", paths);
    return new LibraryDeleteTool().execute(args);
  }

  private static void assertNotDeleted(Path path) {
    JsonObject out = delete(path);
    assertTrue(Files.exists(path), path + " is gone");
    assertEquals(0, out.get("deleted").getAsInt());
    assertEquals(1, out.get("failed").getAsInt());
    assertEquals(path.toString(), out.getAsJsonArray("notInLibrary").get(0).getAsString());
  }

  @Test
  void openValidatesThePathBeforeOpeningIt() {
    assertError(new LibraryOpenTool().execute(null), "Missing required parameter: path");
    assertError(
        new LibraryOpenTool().execute(new JsonObject()), "Missing required parameter: path");
    assertError(new LibraryOpenTool().execute(path("")), "path parameter must not be empty");
    String missing = dataDir.resolve("missing.mp3").toString();
    assertError(new LibraryOpenTool().execute(path(missing)), "File does not exist: " + missing);
  }

  @Test
  void openReportsWhenTheDesktopCannotOpenFiles() {
    // Without a display there is no desktop to open the file with; never open one for real.
    assumeTrue(GraphicsEnvironment.isHeadless(), "only runs headless");
    JsonObject out = new LibraryOpenTool().execute(path(dataDir.resolve("song.mp3").toString()));
    assertTrue(out.get("error").getAsString().startsWith("Failed to open file: "), out.toString());
    assertFalse(out.has("opened"));
  }

  @Test
  void mediaTypesFollowTheExtensionIgnoringCase() {
    assertEquals("audio", LibraryAdapter.getMediaType("FLAC"));
    assertEquals("video", LibraryAdapter.getMediaType("webm"));
    assertEquals("video", LibraryAdapter.getMediaType("mpg"));
    assertEquals("audio", LibraryAdapter.getMediaType("m4b"));
    assertEquals("images", LibraryAdapter.getMediaType("heic"));
    assertEquals("documents", LibraryAdapter.getMediaType("xlsx"));
    Locale original = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertEquals("images", LibraryAdapter.getMediaType("GIF"));
    } finally {
      Locale.setDefault(original);
    }
    assertEquals("images", LibraryAdapter.getMediaType("PNG"));
    assertEquals("documents", LibraryAdapter.getMediaType("epub"));
    assertEquals("torrents", LibraryAdapter.getMediaType("torrent"));
    assertEquals("other", LibraryAdapter.getMediaType("exe"));
    assertEquals("other", LibraryAdapter.getMediaType(""));
    assertEquals("other", LibraryAdapter.getMediaType(null));
  }

  @Test
  void toolsDeclareTheirRequiredArguments() {
    assertEquals("path", required(new LibraryFileDetailTool().inputSchema()));
    assertEquals("path", required(new LibraryOpenTool().inputSchema()));
    assertEquals("paths", required(new LibraryDeleteTool().inputSchema()));
    assertFalse(new LibraryListTool().inputSchema().has("required"));
    assertFalse(new LibraryScanTool().inputSchema().has("required"));
  }

  private static String required(JsonObject schema) {
    JsonArray required = schema.getAsJsonArray("required");
    assertEquals(1, required.size());
    String name = required.get(0).getAsString();
    assertTrue(schema.getAsJsonObject("properties").has(name));
    return name;
  }

  private void write(String relative, int size, long lastModifiedSeconds) throws IOException {
    Path file = dataDir.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.write(file, new byte[size]);
    assertTrue(file.toFile().setLastModified(lastModifiedSeconds * 1000));
  }

  private static JsonObject list(String key, String value) {
    JsonObject args = new JsonObject();
    args.addProperty(key, value);
    return new LibraryListTool().execute(args);
  }

  private static JsonObject path(String path) {
    JsonObject args = new JsonObject();
    args.addProperty("path", path);
    return args;
  }

  private static JsonObject file(JsonObject listing, int index) {
    return listing.getAsJsonArray("files").get(index).getAsJsonObject();
  }

  private static List<String> names(JsonObject listing) {
    List<String> names = new ArrayList<>();
    for (var element : listing.getAsJsonArray("files")) {
      names.add(element.getAsJsonObject().get("name").getAsString());
    }
    return names;
  }

  private static void assertError(JsonObject out, String message) {
    assertEquals(message, out.get("error").getAsString(), out.toString());
  }
}
