/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Decides how a torrent's IPFS web seeds change when the user has an IPFS gateway. */
public final class IpfsWebSeeds {
  /** Contents looked up per torrent: a torrent can list any number of IPFS web seeds. */
  static final int MAX_LOOKUPS = 8;

  private IpfsWebSeeds() {}

  /**
   * What to change in a torrent's web seeds.
   *
   * @param add the web seeds to add
   * @param remove the web seeds to remove
   */
  public record Change(Set<String> add, Set<String> remove) {
    /**
     * Returns what is still to be changed.
     *
     * @param current the web seeds the torrent has now
     */
    public Change left(Collection<String> current) {
      Set<String> missing = new LinkedHashSet<>(add);
      missing.removeAll(current);
      Set<String> lingering = new LinkedHashSet<>(remove);
      lingering.retainAll(current);
      return new Change(missing, lingering);
    }

    /** Returns whether there is nothing to change. */
    public boolean isEmpty() {
      return add.isEmpty() && remove.isEmpty();
    }
  }

  /**
   * How to go from the web seeds a torrent has to the ones it should have: its own, with the user's
   * gateway for each IPFS content it has, joining the public gateways or replacing them. Only IPFS
   * web seeds are ever added or removed. Native {@code ipfs://} ones stay: libtorrent can't use
   * them and leaves them alone.
   *
   * @param current the web seeds the torrent has now
   * @param original the web seeds it had before any change
   * @param local the URL of a content on the user's gateway, or null when it doesn't have it; asked
   *     once for each content, whatever the number of gateways listed for it
   * @param onlyLocal whether the user's gateway replaces the public ones instead of joining them
   */
  public static Change plan(
      Collection<String> current,
      Collection<String> original,
      Function<IpfsUrl, String> local,
      boolean onlyLocal) {
    Map<IpfsUrl, String> found = new HashMap<>();
    Set<String> wanted = new LinkedHashSet<>();
    for (String seed : original) {
      IpfsUrl content = IpfsUrl.parse(seed);
      if (content == null) {
        continue;
      }
      if (!found.containsKey(content) && found.size() < MAX_LOOKUPS) {
        found.put(content, local.apply(content));
      }
      String url = found.get(content);
      if (url != null) {
        wanted.add(url);
      }
      if (content.isNative() || url == null || !onlyLocal) {
        wanted.add(seed);
      }
    }
    Set<String> add = new LinkedHashSet<>(wanted);
    add.removeAll(current);
    Set<String> remove = new LinkedHashSet<>();
    for (String seed : current) {
      if (!wanted.contains(seed) && IpfsUrl.parse(seed) != null) {
        remove.add(seed);
      }
    }
    return new Change(add, remove);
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
