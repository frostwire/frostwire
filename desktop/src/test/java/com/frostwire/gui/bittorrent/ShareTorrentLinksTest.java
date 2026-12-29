/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.create_flags_t;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The links that the share window offers, for each type of torrent that FrostWire can create. */
class ShareTorrentLinksTest {
  private static final String PEERS = "&x.pe=203.0.113.7:6881";
  private static final String TRACKER = "udp://tracker.example:6969/announce";

  @TempDir private Path dir;

  @Test
  void aV2OnlyTorrentIsSharedByItsMagnet() throws Exception {
    TorrentInfo torrent = torrent(TorrentBuilder.V2_ONLY);
    assertNull(torrent.infoHashV1());

    String magnet = TorrentUtil.getMagnet(torrent, PEERS);

    assertTrue(magnet.contains("xt=urn:btmh:1220" + torrent.infoHashV2()), magnet);
    assertFalse(magnet.contains("urn:btih"), magnet);
    assertCarriesNameTrackerAndPeers(magnet);
    assertEquals(magnet, TorrentUtil.getShareLink(torrent, PEERS));
  }

  @Test
  void aV1TorrentIsSharedByItsWebLink() throws Exception {
    assertSharedByWebLink(torrent(TorrentBuilder.V1_ONLY));
  }

  @Test
  void aHybridTorrentIsSharedByItsWebLink() throws Exception {
    TorrentInfo torrent = torrent(new create_flags_t());

    assertSharedByWebLink(torrent);
    String magnet = TorrentUtil.getMagnet(torrent, PEERS);
    assertTrue(magnet.contains("xt=urn:btmh:1220" + torrent.infoHashV2()), magnet);
  }

  private static void assertSharedByWebLink(TorrentInfo torrent) {
    String link = TorrentUtil.getShareLink(torrent, PEERS);
    assertTrue(link.startsWith("http://maglnk.xyz/" + torrent.infoHashV1() + "/?dn="), link);
    assertCarriesNameTrackerAndPeers(link);

    String magnet = TorrentUtil.getMagnet(torrent, PEERS);
    assertTrue(magnet.contains("xt=urn:btih:" + torrent.infoHashV1()), magnet);
    assertCarriesNameTrackerAndPeers(magnet);
  }

  private static void assertCarriesNameTrackerAndPeers(String link) {
    assertTrue(link.contains("dn=song.mp3"), link);
    String decoded = URLDecoder.decode(link, StandardCharsets.UTF_8);
    assertTrue(decoded.contains("tr=" + TRACKER), decoded);
    assertTrue(link.endsWith(PEERS), link);
  }

  private TorrentInfo torrent(create_flags_t type) throws Exception {
    Path file = Files.write(dir.resolve("song.mp3"), new byte[20_000]);
    TorrentBuilder builder =
        new TorrentBuilder().path(file.toFile()).flags(type).addTracker(TRACKER);
    return TorrentInfo.bdecode(builder.generate().entry().bencode());
  }
}
