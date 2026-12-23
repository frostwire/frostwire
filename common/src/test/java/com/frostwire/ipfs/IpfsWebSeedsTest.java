/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import static com.frostwire.ipfs.IpfsCidTest.V0;
import static com.frostwire.ipfs.IpfsCidTest.V1_BASE32;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class IpfsWebSeedsTest {
  private static final IpfsAddress GATEWAY = IpfsAddress.parse("127.0.0.1:8080");
  private static final String MIRROR = "https://mirror.example/file.iso";
  private static final String PUBLIC = "https://gateway.example/ipfs/" + V0;
  private static final String OTHER_PUBLIC = "https://other.example/ipfs/" + V0;
  private static final String NATIVE = "ipfs://" + V0;
  private static final String LOCAL = "http://127.0.0.1:8080/ipfs/" + V0;
  private static final Function<IpfsUrl, String> HAS = content -> content.at(GATEWAY);
  private static final Function<IpfsUrl, String> HAS_NOT = content -> null;

  @Test
  void theLocalGatewayGoesFirstAndThePublicOnesStay() {
    assertEquals(
        List.of(LOCAL, MIRROR, PUBLIC, OTHER_PUBLIC),
        IpfsWebSeeds.plan(List.of(MIRROR, PUBLIC, OTHER_PUBLIC), HAS, false));
  }

  @Test
  void onlyLocalDropsThePublicGatewaysButNotTheOtherMirrors() {
    assertEquals(
        List.of(LOCAL, MIRROR),
        IpfsWebSeeds.plan(List.of(PUBLIC, MIRROR, OTHER_PUBLIC), HAS, true));
  }

  @Test
  void withoutTheContentThePublicGatewaysStayEvenWithOnlyLocal() {
    for (boolean onlyLocal : new boolean[] {true, false}) {
      assertEquals(
          List.of(PUBLIC, MIRROR), IpfsWebSeeds.plan(List.of(PUBLIC, MIRROR), HAS_NOT, onlyLocal));
    }
  }

  @Test
  void aNativeWebSeedIsReplacedOrDropped() {
    for (boolean onlyLocal : new boolean[] {true, false}) {
      assertEquals(
          List.of(LOCAL, MIRROR), IpfsWebSeeds.plan(List.of(NATIVE, MIRROR), HAS, onlyLocal));
      assertEquals(List.of(MIRROR), IpfsWebSeeds.plan(List.of(NATIVE, MIRROR), HAS_NOT, onlyLocal));
    }
  }

  @Test
  void eachContentIsLookedUpOnceAndKeepsItsOwnAnswer() {
    List<String> asked = new ArrayList<>();
    String second = "https://" + V1_BASE32 + ".ipfs.gateway.example";
    List<String> plan =
        IpfsWebSeeds.plan(
            List.of(PUBLIC, NATIVE, OTHER_PUBLIC, second),
            content -> {
              asked.add(content.toString());
              return content.toString().contains(V0) ? LOCAL : null;
            },
            true);
    assertEquals(List.of("ipfs://" + V0, "ipfs://" + V1_BASE32), asked);
    assertEquals(List.of(LOCAL, second), plan);
  }

  @Test
  void aWebSeedAlreadyOnTheLocalGatewayIsNotRepeated() {
    assertEquals(List.of(LOCAL), IpfsWebSeeds.plan(List.of(LOCAL), HAS, false));
    assertEquals(List.of(LOCAL), IpfsWebSeeds.plan(List.of(LOCAL), HAS, true));
  }

  @Test
  void aTorrentCannotAskForAnyNumberOfLookups() {
    List<String> seeds = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      seeds.add(PUBLIC + "/" + i);
    }
    List<String> asked = new ArrayList<>();
    List<String> plan =
        IpfsWebSeeds.plan(
            seeds,
            content -> {
              asked.add(content.toString());
              return null;
            },
            true);
    assertEquals(IpfsWebSeeds.MAX_LOOKUPS, asked.size());
    assertEquals(seeds, plan);
  }

  @Test
  void ipfsWebSeedsAreFoundAmongOthers() {
    assertTrue(IpfsWebSeeds.hasIpfs(List.of(MIRROR, NATIVE)));
    assertFalse(IpfsWebSeeds.hasIpfs(List.of(MIRROR)));
    assertFalse(IpfsWebSeeds.hasIpfs(List.of()));
  }

  @Test
  void theFileIsFoundAsWebSeedClientsDo() {
    IpfsUrl bare = IpfsUrl.parse(PUBLIC);
    IpfsUrl folder = IpfsUrl.parse(PUBLIC + "/");
    assertEquals(NATIVE, IpfsWebSeeds.fileOf(bare, "a b.iso", true).toString());
    assertEquals(NATIVE + "/a%20b.iso", IpfsWebSeeds.fileOf(folder, "a b.iso", true).toString());
    assertEquals(NATIVE + "/Album/1", IpfsWebSeeds.fileOf(bare, "Album/1", false).toString());
    assertEquals(NATIVE + "/Album/1", IpfsWebSeeds.fileOf(folder, "Album/1", false).toString());
  }
}
