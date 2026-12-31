/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.libtorrent;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SessionParams;
import com.frostwire.jlibtorrent.TcpEndpoint;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.swig.create_torrent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A torrent, a real running {@link TestEngine} that downloads it, and seeders on 127.0.0.1 that can
 * feed that download. Nothing leaves the machine.
 */
public final class LoopbackTorrent implements AutoCloseable {

  private static final AtomicInteger SALTS = new AtomicInteger((int) System.nanoTime());

  public final TestEngine local;
  public final TorrentInfo album;
  public final File seedDir;
  private final Path root;
  private final int salt;
  private final List<SessionManager> seeders = new ArrayList<>();
  private int downloads;

  /**
   * Builds a torrent under {@code root} with the given paths relative to the album folder. With no
   * paths, the album contains one.mp3 and two.txt.
   */
  public LoopbackTorrent(Path root, String... paths) throws Exception {
    this.root = root;
    seedDir = root.resolve("seed").toFile();
    // different bytes, so a different info hash, in every test: the application's engine, which
    // every test restarts, remembers per-torrent settings (such as a pause) by info hash
    salt = SALTS.incrementAndGet();
    Path folder = seedDir.toPath().resolve("album");
    if (paths.length == 0) {
      TestEngine.content(folder.resolve("one.mp3"), 40_000, salt);
      TestEngine.content(folder.resolve("two.txt"), 20_000, ~salt);
    } else {
      for (int i = 0; i < paths.length; i++) {
        TestEngine.content(folder.resolve(paths[i]), 40_000, salt + i);
      }
    }
    album = TestEngine.torrent(folder.toFile(), create_torrent.v1_only);
    local = TestEngine.start(root.resolve("engine"));
  }

  /** Where {@code album} is seeded; the seeder is stopped by {@link #close()}. */
  public TcpEndpoint seederEndpoint() {
    SessionManager seeder = TestEngine.seed(album, seedDir);
    seeders.add(seeder);
    TestEngine.await(() -> seeder.swig().listen_port() > 0, "the seeder listens");
    return new TcpEndpoint("127.0.0.1", seeder.swig().listen_port());
  }

  /**
   * A peer that has only {@code one.mp3}: a download from it gets that file and then waits for the
   * rest, so the peer stays connected to the download instead of leaving when it is done.
   */
  public TcpEndpoint partialSeederEndpoint() throws Exception {
    File partialDir = Files.createDirectories(root.resolve("partial")).toFile();
    TestEngine.content(partialDir.toPath().resolve("album/one.mp3"), 40_000, salt);
    SessionManager peer = new SessionManager(false);
    peer.start(new SessionParams(TestEngine.localOnlySettings()));
    seeders.add(peer);
    peer.download(album, partialDir);
    TestEngine.await(
        () -> {
          TorrentHandle th = peer.find(album);
          return th != null
              && th.isValid()
              && th.status(true).state() == TorrentStatus.State.DOWNLOADING;
        },
        "the partial peer checked its file");
    TestEngine.await(() -> peer.swig().listen_port() > 0, "the partial peer listens");
    return new TcpEndpoint("127.0.0.1", peer.swig().listen_port());
  }

  /**
   * The pieces that hold bytes of {@code name} only. Which file comes first in the torrent depends
   * on the order the file system lists the album's folder in (it differs between a developer's Mac
   * and a CI runner's Linux), so a test must never assume one.
   */
  public List<Integer> piecesOnlyIn(String name) {
    int file = fileIndex(name);
    long start = album.files().fileOffset(file);
    long end = start + album.files().fileSize(file);
    List<Integer> pieces = new ArrayList<>();
    for (int piece = 0; piece < album.numPieces(); piece++) {
      long first = (long) piece * album.pieceLength();
      if (first >= start && first + album.pieceSize(piece) <= end) {
        pieces.add(piece);
      }
    }
    return pieces;
  }

  /** The piece that holds the end of the album's first file and the start of its second. */
  public int spanningPiece() {
    int second = fileIndex("one.mp3") == 0 ? fileIndex("two.txt") : fileIndex("one.mp3");
    return (int) (album.files().fileOffset(second) / album.pieceLength());
  }

  /** The file name that comes first in the torrent, and the one that comes second. */
  public String[] namesInOrder() {
    return fileIndex("one.mp3") == 0
        ? new String[] {"one.mp3", "two.txt"}
        : new String[] {"two.txt", "one.mp3"};
  }

  /** The index of the file whose path ends with {@code name}. */
  public int fileIndex(String name) {
    for (int i = 0; i < album.numFiles(); i++) {
      if (album.files().filePath(i).endsWith(name)) {
        return i;
      }
    }
    throw new AssertionError("no file named " + name);
  }

  /**
   * The engine's download of {@code album} into a folder of its own (one per call, so a second
   * download of the same torrent starts from nothing), optionally fed by a local seeder.
   */
  public BTDownload add(boolean[] selection, boolean withSeeder) throws Exception {
    return add(selection, withSeeder ? List.of(seederEndpoint()) : null);
  }

  /** {@link #add(boolean[], boolean)} fed by the given peers. */
  public BTDownload add(boolean[] selection, List<TcpEndpoint> peers) throws Exception {
    File saveDir = Files.createDirectories(root.resolve("save" + downloads++)).toFile();
    local.engine.download(album, saveDir, selection, peers);
    return TestEngine.Events.next(local.events.added, "album");
  }

  @Override
  public void close() {
    for (SessionManager seeder : seeders) {
      seeder.stop();
    }
    local.close();
  }
}
