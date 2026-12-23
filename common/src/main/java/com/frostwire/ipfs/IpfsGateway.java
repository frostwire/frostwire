/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.frostwire.util.Logger;
import java.io.IOException;

/** Asks an IPFS gateway whether it can serve a file. */
public final class IpfsGateway {
  private static final Logger LOG = Logger.getLogger(IpfsGateway.class);

  /** A node that doesn't hold the content looks for it on the network; this is how long it gets. */
  private static final long TIMEOUT_MS = 10_000;

  private final IpfsAddress address;
  private final long timeoutMs;

  /**
   * Creates a client of the gateway at the given address.
   *
   * @param address the gateway's address
   */
  public IpfsGateway(IpfsAddress address) {
    this(address, TIMEOUT_MS);
  }

  IpfsGateway(IpfsAddress address, long timeoutMs) {
    this.address = address;
    this.timeoutMs = timeoutMs;
  }

  /**
   * Whether the gateway answers for this file. Asks for one byte and compares the size the gateway
   * reports with the torrent's, since port 8080 is a popular one and other servers answer 200 to
   * anything. Blocks up to a few seconds: never on the UI thread.
   *
   * @param file the file's URL, on any gateway
   * @param size the file's size in bytes, more than zero
   * @return true when it answers 206 or 200 with a file of that size; false for anything else, a
   *     redirect or a failure included
   */
  public boolean has(IpfsUrl file, long size) {
    try {
      String path = file.at(address).substring(address.toString().length());
      IpfsHttp.Answer answer = IpfsHttp.get(address, path, "bytes=0-0", timeoutMs);
      return sizeOf(answer) == size;
    } catch (IOException | RuntimeException e) {
      LOG.info("The IPFS gateway " + address + " can't serve " + file + ": " + e.getMessage());
      return false;
    }
  }

  private static long sizeOf(IpfsHttp.Answer answer) {
    if (answer.status() == 206) {
      String range = String.valueOf(answer.header("content-range"));
      return range.startsWith("bytes 0-0/")
          ? IpfsHttp.number(range.substring("bytes 0-0/".length()))
          : -1;
    }
    // libtorrent also takes a server that ignores ranges, as long as it says the length
    return answer.status() == 200 ? IpfsHttp.number(answer.header("content-length")) : -1;
  }
}
