/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.ThreadPool;
import com.frostwire.util.http.HttpClient.ConnectionLostException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A web file is saved whole although the connection is lost on the way. */
class PersistentSaveTest {
  @TempDir File folder;
  private final AtomicInteger cancels = new AtomicInteger();
  private UnsteadyServer server;
  private ThreadPool pool;
  private OkHttpClientWrapper client;
  private File file;
  private boolean diskFull;

  @BeforeEach
  void setUp() throws IOException {
    server = new UnsteadyServer();
    pool = new ThreadPool("persistent-save", 2, new LinkedBlockingQueue<>(), true);
    client =
        new OkHttpClientWrapper(pool, true) {
          @Override
          FileOutputStream openFile(File f, boolean append) throws IOException {
            return diskFull
                ? new OkHttpClientWrapperLoopbackTest.FullDisk(f)
                : super.openFile(f, append);
          }
        };
    client.setListener(
        new HttpClient.HttpClientListenerAdapter() {
          @Override
          public void onCancel(HttpClient c) {
            cancels.incrementAndGet();
          }
        });
    file = new File(folder, "file");
  }

  @AfterEach
  void tearDown() {
    server.close();
    pool.shutdownNow();
  }

  private void save(boolean resume) throws IOException {
    PersistentSave.run(client, file, resume, 1, goOn -> client.save(server.url(), file, goOn));
  }

  private void assertWhole() throws IOException {
    assertEquals(UnsteadyServer.FILE, Files.readString(file.toPath()));
  }

  @Test
  void onlyTheMissingBytesAreAskedFor() throws IOException {
    server.drops.addAll(List.of(5, 3));

    save(false);

    assertWhole();
    assertEquals(List.of("null", "5", "8"), server.requested);
  }

  @Test
  void newBytesStartTheCountAgain() throws IOException {
    server.drops.addAll(List.of(1, 1, 1, 1, 1, 1));

    save(false);

    assertWhole();
    assertEquals(7, server.requested.size());
  }

  @Test
  void itGivesUpAfterThreeRetriesWithoutNewBytesAndKeepsTheFile() throws IOException {
    server.drops.addAll(List.of(5, 0, 0, 0));

    assertThrows(ConnectionLostException.class, () -> save(false));

    assertEquals(4, server.requested.size());
    assertEquals("01234", Files.readString(file.toPath()));
    save(true);
    assertWhole();
  }

  @Test
  void aFileThatWasReplacedOnTheServerIsSavedFromTheStart() throws IOException {
    assertSavedAfterReplacing("abcdefghijkl");
    assertSavedAfterReplacing("abc"); // ends before what has arrived
  }

  @Test
  void aFileReplacedByOneOfTheSameSizeIsKnownByItsTag() throws IOException {
    server.tag = "\"one\"";
    server.drops.addAll(List.of(5, 0, 0, 0));
    assertThrows(ConnectionLostException.class, () -> save(false));
    server.file = "abcdefghij";
    server.tag = "\"two\"";

    save(true);

    assertEquals("abcdefghij", Files.readString(file.toPath()));
  }

  private void assertSavedAfterReplacing(String other) throws IOException {
    server.file = UnsteadyServer.FILE;
    server.drops.addAll(List.of(5, 0, 0, 0));
    assertThrows(ConnectionLostException.class, () -> save(false));
    server.file = other;

    save(true);

    assertEquals(other, Files.readString(file.toPath()));
  }

  @Test
  void aServerThatSendsLessThanTheRestIsAskedAgain() throws IOException {
    server.drops.add(5);
    server.longestRange = 2;

    save(false);

    assertWhole();
    assertEquals(List.of("null", "5", "7", "9"), server.requested);
  }

  @Test
  void whatIsThereStaysUntilTheServerSendsTheFileAgain() throws IOException {
    Files.writeString(file.toPath(), "01234");
    server.ranges = false;
    server.close();

    assertThrows(ConnectionLostException.class, () -> client.save(server.url(), file));

    assertEquals("01234", Files.readString(file.toPath()));
  }

  @Test
  void whatAnEarlierDownloadLeftThereIsNotContinued() throws IOException {
    Files.writeString(file.toPath(), "other");
    server.drops.add(0);

    save(false);

    assertWhole();
  }

  @Test
  void aServerThatCannotContinueAFileSendsItAgain() throws IOException {
    server.ranges = false;
    server.drops.add(5);

    save(false);

    assertWhole();
  }

  @Test
  void aServerThatCannotContinueAndAlwaysStopsThereIsNotAskedForever() {
    server.ranges = false;
    server.alwaysDrop = 5;

    assertTimeoutPreemptively(
        Duration.ofSeconds(20),
        () -> assertThrows(ConnectionLostException.class, () -> save(false)));
  }

  @Test
  void nothingElseIsTriedAgain() {
    AtomicInteger tries = new AtomicInteger();
    IOException refused = new IOException("HTTP 404");

    IOException thrown =
        assertThrows(
            IOException.class,
            () ->
                PersistentSave.run(
                    client,
                    file,
                    false,
                    1,
                    goOn -> {
                      tries.incrementAndGet();
                      throw refused;
                    }));

    assertSame(refused, thrown);
    assertEquals(1, tries.get());

    diskFull = true;
    IOException full = assertThrows(IOException.class, () -> save(false));
    assertFalse(full instanceof ConnectionLostException, "a full disk is no lost connection");
    assertEquals(1, server.requested.size());
  }

  @Test
  void cancelEndsTheWait() {
    assertTimeoutPreemptively(
        Duration.ofSeconds(20),
        () ->
            PersistentSave.run(
                client,
                file,
                false,
                60_000,
                goOn -> {
                  new Thread(client::cancel).start();
                  throw new ConnectionLostException(new IOException("gone"));
                }));

    assertEquals(1, cancels.get());
  }

  @Test
  void aSilentServerIsALostConnection() throws IOException {
    try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      String url = "http://127.0.0.1:" + silent.getLocalPort() + "/file";
      ConnectionLostException lost =
          assertThrows(
              ConnectionLostException.class, () -> client.save(url, file, false, 200, "test"));
      assertInstanceOf(SocketTimeoutException.class, lost.getCause());
      assertTrue(file.exists());
    }
  }
}
