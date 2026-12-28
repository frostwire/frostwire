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
import java.util.Set;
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

  private static IpfsWebSeeds.Change plan(
      List<String> current,
      List<String> original,
      Function<IpfsUrl, String> local,
      boolean onlyLocal) {
    return IpfsWebSeeds.plan(current, original, local, onlyLocal);
  }

  private static IpfsWebSeeds.Change change(List<String> add, List<String> remove) {
    return new IpfsWebSeeds.Change(Set.copyOf(add), Set.copyOf(remove));
  }

  @Test
  void theLocalGatewayJoinsAndNothingElseIsTouched() {
    List<String> seeds = List.of(MIRROR, PUBLIC, OTHER_PUBLIC, NATIVE);
    assertEquals(change(List.of(LOCAL), List.of()), plan(seeds, seeds, HAS, false));
  }

  @Test
  void onlyLocalDropsThePublicGatewaysButNotTheOtherMirrors() {
    List<String> seeds = List.of(PUBLIC, MIRROR, OTHER_PUBLIC, NATIVE);
    assertEquals(
        change(List.of(LOCAL), List.of(PUBLIC, OTHER_PUBLIC)), plan(seeds, seeds, HAS, true));
  }

  @Test
  void withoutTheContentThePublicGatewaysStayEvenWithOnlyLocal() {
    List<String> seeds = List.of(PUBLIC, MIRROR, NATIVE);
    for (boolean onlyLocal : new boolean[] {true, false}) {
      assertEquals(change(List.of(), List.of()), plan(seeds, seeds, HAS_NOT, onlyLocal));
    }
  }

  @Test
  void aChangeIsUndoneAndRedoneFromTheOriginalOnes() {
    List<String> original = List.of(PUBLIC, MIRROR);
    List<String> replaced = List.of(LOCAL, MIRROR);
    assertEquals(change(List.of(PUBLIC), List.of(LOCAL)), plan(replaced, original, HAS_NOT, false));
    assertEquals(change(List.of(PUBLIC), List.of()), plan(replaced, original, HAS, false));
    assertEquals(change(List.of(), List.of()), plan(replaced, original, HAS, true));
    String moved = "http://127.0.0.1:9090/ipfs/" + V0;
    assertEquals(
        change(List.of(moved), List.of(LOCAL)), plan(replaced, original, content -> moved, true));
  }

  @Test
  void eachContentIsLookedUpOnceAndKeepsItsOwnAnswer() {
    List<String> asked = new ArrayList<>();
    String second = "https://" + V1_BASE32 + ".ipfs.gateway.example";
    List<String> seeds = List.of(PUBLIC, NATIVE, OTHER_PUBLIC, second);
    IpfsWebSeeds.Change change =
        plan(
            seeds,
            seeds,
            content -> {
              asked.add(content.toString());
              return content.toString().contains(V0) ? LOCAL : null;
            },
            true);
    assertEquals(List.of("ipfs://" + V0, "ipfs://" + V1_BASE32), asked);
    assertEquals(change(List.of(LOCAL), List.of(PUBLIC, OTHER_PUBLIC)), change);
  }

  @Test
  void aTorrentsOwnWebSeedOnTheGatewayStays() {
    for (boolean onlyLocal : new boolean[] {true, false}) {
      assertEquals(
          change(List.of(), List.of()), plan(List.of(LOCAL), List.of(LOCAL), HAS, onlyLocal));
    }
  }

  @Test
  void aTorrentCannotAskForAnyNumberOfLookups() {
    List<String> seeds = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      seeds.add(PUBLIC + "/" + i);
    }
    List<String> asked = new ArrayList<>();
    IpfsWebSeeds.Change change =
        plan(
            seeds,
            seeds,
            content -> {
              asked.add(content.toString());
              return null;
            },
            true);
    assertEquals(IpfsWebSeeds.MAX_LOOKUPS, asked.size());
    assertEquals(change(List.of(), List.of()), change);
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
