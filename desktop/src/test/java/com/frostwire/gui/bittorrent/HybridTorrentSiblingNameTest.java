/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.add_files_listener;
import com.frostwire.jlibtorrent.swig.create_file_entry_vector;
import com.frostwire.jlibtorrent.swig.create_flags_t;
import com.frostwire.jlibtorrent.swig.create_torrent;
import com.frostwire.jlibtorrent.swig.error_code;
import com.frostwire.jlibtorrent.swig.libtorrent;
import com.frostwire.jlibtorrent.swig.set_piece_hashes_listener;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A hybrid (v1 and v2) torrent made from a folder holding {@code Stems/a.mp3} and {@code Stems.zip}
 * loads. libtorrent 2.1 used to sort the v1 file list by plain string ('.' before '/') and the v2
 * file tree by path component, and refused its own torrent: "the v1 and v2 file metadata does not
 * match" (frostwire/frostwire#1550, fixed upstream in arvidn/libtorrent#9183). Same calls as
 * TorrentUtil.makeTorrentAndDownload.
 */
class HybridTorrentSiblingNameTest {

  @TempDir Path dir;

  @Test
  void aFileNamedLikeASiblingFolderMakesATorrentThatLoads() throws Exception {
    Path album = Files.createDirectories(dir.resolve("album"));
    Path stems = Files.createDirectories(album.resolve("Stems"));
    Files.write(stems.resolve("a.mp3"), new byte[40_000]);
    Files.write(album.resolve("Stems.zip"), new byte[30_000]);

    add_files_listener all =
        new add_files_listener() {
          @Override
          public boolean pred(String p) {
            return true;
          }
        };
    create_file_entry_vector files;
    try {
      files = libtorrent.list_files_ex(album.toString(), all, new create_flags_t());
    } finally {
      all.delete();
    }
    create_torrent hybrid;
    try {
      hybrid = new create_torrent(files, 0);
    } finally {
      files.delete();
    }
    error_code ec = new error_code();
    try {
      libtorrent.set_piece_hashes_posix_disk_io(
          hybrid,
          dir.toString(),
          new set_piece_hashes_listener() {
            @Override
            public void progress(int piece) {}
          },
          ec);
      assertEquals(0, ec.value(), ec.message());
    } finally {
      ec.delete();
    }

    byte[] bytes = Vectors.byte_vector2bytes(hybrid.generate().bencode());
    TorrentInfo loaded = TorrentInfo.bdecode(bytes);

    java.util.Set<String> paths = new java.util.HashSet<>();
    for (int i = 0; i < loaded.numFiles(); i++) {
      paths.add(loaded.files().filePath(i).replace('\\', '/'));
    }
    // Hybrid torrents also hold pad files, to align each file to a piece.
    assertTrue(paths.contains("album/Stems/a.mp3"), paths::toString);
    assertTrue(paths.contains("album/Stems.zip"), paths::toString);
    assertTrue(loaded.infoHashes().hasV1() && loaded.infoHashes().hasV2(), "hybrid");
  }
}
