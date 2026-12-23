/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Decides which web seeds a torrent should have when the user has an IPFS gateway. */
public final class IpfsWebSeeds {
  /** Contents looked up per torrent: a torrent can list any number of IPFS web seeds. */
  static final int MAX_LOOKUPS = 8;

  private IpfsWebSeeds() {}

  /**
   * The web seeds a torrent should have, the ones on the user's gateway first. Web seeds that are
   * not IPFS stay as they are, and so do public gateways unless {@code onlyLocal} is set and the
   * user's gateway has the same content. Native {@code ipfs://} web seeds are left out: libtorrent
   * can't use them.
   *
   * @param seeds the torrent's web seeds
   * @param local the URL of a content on the user's gateway, or null when it doesn't have it; asked
   *     once for each content, whatever the number of gateways listed for it
   * @param onlyLocal whether the user's gateway replaces the public ones instead of joining them
   * @return the web seeds in the order they should be tried, without duplicates
   */
  public static List<String> plan(
      Collection<String> seeds, Function<IpfsUrl, String> local, boolean onlyLocal) {
    Map<IpfsUrl, String> found = new HashMap<>();
    Set<String> first = new LinkedHashSet<>();
    Set<String> rest = new LinkedHashSet<>();
    for (String seed : seeds) {
      IpfsUrl content = IpfsUrl.parse(seed);
      if (content == null) {
        rest.add(seed);
        continue;
      }
      if (!found.containsKey(content) && found.size() < MAX_LOOKUPS) {
        found.put(content, local.apply(content));
      }
      String url = found.get(content);
      if (url != null) {
        first.add(url);
      }
      if (!content.isNative() && (url == null || !onlyLocal)) {
        rest.add(seed);
      }
    }
    first.addAll(rest);
    return new ArrayList<>(first);
  }

  /**
   * Whether any of these web seeds is IPFS content.
   *
   * @param seeds the torrent's web seeds
   */
  public static boolean hasIpfs(Collection<String> seeds) {
    for (String seed : seeds) {
      if (IpfsUrl.parse(seed) != null) {
        return true;
      }
    }
    return false;
  }

  /**
   * The URL a client asks for one file of a torrent, given a web seed (BEP 19): a torrent of
   * several files adds the file's path to the web seed, one of a single file only when the web seed
   * ends in a slash.
   *
   * @param seed the web seed
   * @param filePath the file's path in the torrent, with {@code /} between folders
   * @param singleFile whether the torrent has a single file
   * @return the file's URL, or null when the path would leave the web seed's
   */
  public static IpfsUrl fileOf(IpfsUrl seed, String filePath, boolean singleFile) {
    return singleFile && !seed.endsInSlash() ? seed : seed.resolve(filePath);
  }
}
