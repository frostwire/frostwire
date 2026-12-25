/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package net.i2p.sam;

import java.io.File;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.i2p.client.I2PSession;

/**
 * Loopback bridge with access to its own streaming handlers. SAM 2.7 exposes these types only
 * inside this package. Never borrow a session from the process-wide SAM registry alone.
 */
public final class FrostWireSamBridge extends SAMBridge {
  private static final Pattern LIBTORRENT_ID = Pattern.compile("[0-9a-f]{40}");
  private final Set<SAMv3Handler> handlers = ConcurrentHashMap.newKeySet();

  /** Starts with the runner's SAM port, I2CP settings and private router directory. */
  public FrostWireSamBridge(int port, Properties settings, File directory) {
    super("127.0.0.1", port, false, settings, new File(directory, "sam.keys").getPath(), directory);
  }

  /** Tracks only live v3 handlers on this bridge. */
  @Override
  public void register(Handler handler) {
    super.register(handler);
    if (handler instanceof SAMv3Handler v3) handlers.add(v3);
  }

  /** Drops the handler before SAM closes it. */
  @Override
  public void unregister(Handler handler) {
    handlers.remove(handler);
    super.unregister(handler);
  }

  /** Returns the borrowed libtorrent session, or null while absent or ambiguous during a reopen. */
  public I2PSession torrentSession() {
    return select(handlers);
  }

  static I2PSession select(Iterable<SAMv3Handler> handlers) {
    I2PSession found = null;
    for (SAMv3Handler handler : handlers) {
      // SAM publishes the new session by writing SESSION STATUS under this lock.
      Session current;
      synchronized (handler.getWriteLock()) {
        current = handler.getSession();
      }
      if (!(current instanceof SAMv3StreamSession stream)) continue;
      String id = stream.getNick();
      // libtorrent i2p_stream.hpp uses 20 random bytes in hex and requests ECIES + ElGamal.
      if (!LIBTORRENT_ID.matcher(id).matches()) continue;
      SessionRecord record = SAMv3Handler.sSessionsHash.get(id);
      if (record == null
          || record.getHandler() != handler
          || !"4,0".equals(record.getProps().getProperty("i2cp.leaseSetEncType"))) continue;
      I2PSession session = stream.socketMgr.getSession();
      if (session.isClosed()) continue;
      if (found != null) return null;
      found = session;
    }
    return found;
  }
}
