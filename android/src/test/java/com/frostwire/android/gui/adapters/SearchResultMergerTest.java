/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.SearchResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * A torrent that both a search engine and a distributed-search peer found is listed once, as the
 * peer's copy: only that copy names the peer the finished download endorses. Engines answer first,
 * so the list used to hold both and a tap on the engine's row endorsed no one.
 */
public class SearchResultMergerTest {

  private static final String HASH = "a918ba3a87a918ba3a87a918ba3a87a918ba3a87";
  private static final byte[] PEER = new byte[32];

  static {
    Arrays.fill(PEER, (byte) 7);
  }

  @Test
  public void thePeersCopyTakesTheEnginesRowInPlace() {
    SearchResult before = torrent("0000000000000000000000000000000000000000", null);
    SearchResult engine = torrent(HASH, null);
    SearchResult after = torrent("1111111111111111111111111111111111111111", null);
    List<SearchResult> list = new ArrayList<>(Arrays.asList(before, engine, after));

    SearchResult peers = torrent(HASH, PEER);
    SearchResultMerger.merge(list, Collections.singletonList(peers));

    assertEquals(Arrays.asList(before, peers, after), list);
  }

  @Test
  public void anEngineCopyAfterThePeersIsLeftOut() {
    SearchResult peers = torrent(HASH, PEER);
    List<SearchResult> list = new ArrayList<>(Collections.singletonList(peers));

    SearchResultMerger.merge(list, Collections.singletonList(torrent(HASH.toUpperCase(), null)));

    assertEquals(Collections.singletonList(peers), list);
  }

  @Test
  public void bothCopiesInOneBatchKeepOnlyThePeers() {
    List<SearchResult> list = new ArrayList<>();
    SearchResult peers = torrent(HASH, PEER);

    SearchResultMerger.merge(list, Arrays.asList(torrent(HASH, null), peers));

    assertEquals(Collections.singletonList(peers), list);
  }

  @Test
  public void aSecondPeerDoesNotTakeTheFirstPeersCredit() {
    SearchResult first = torrent(HASH, PEER);
    List<SearchResult> list = new ArrayList<>(Collections.singletonList(first));
    byte[] other = new byte[32];
    Arrays.fill(other, (byte) 9);

    SearchResultMerger.merge(list, Collections.singletonList(torrent(HASH, other)));

    assertEquals(1, list.size());
    assertSame(first, list.get(0));
  }

  @Test
  public void copiesFromEnginesOnlyStayAsBefore() {
    SearchResult a = torrent(HASH, null);
    SearchResult b = torrent(HASH, null);
    SearchResult notTorrent =
        CompositeFileSearchResult.builder()
            .displayName("video")
            .filename("video.mp4")
            .source("YT")
            .build();
    List<SearchResult> list = new ArrayList<>(Collections.singletonList(a));

    SearchResultMerger.merge(list, Arrays.asList(b, notTorrent));

    assertEquals(Arrays.asList(a, b, notTorrent), list);
  }

  private static SearchResult torrent(String hash, byte[] peer) {
    CompositeFileSearchResult.Builder b =
        CompositeFileSearchResult.builder()
            .displayName("file")
            .filename("file.mp4")
            .size(1000)
            .source(peer == null ? "Engine" : "Distributed")
            .torrent("magnet:?xt=urn:btih:" + hash, hash, 1, null);
    if (peer != null) {
      b.distributedSourcePeerPub(peer);
    }
    return b.build();
  }
}
