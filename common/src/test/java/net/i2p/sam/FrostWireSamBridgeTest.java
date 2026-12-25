/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package net.i2p.sam;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Properties;
import net.i2p.client.I2PSession;
import net.i2p.client.streaming.I2PSocketManager;
import org.junit.jupiter.api.Test;

/** The shipped SAM types, with no socket, router or connection. */
class FrostWireSamBridgeTest {
  private static <T> T stub(Class<T> type, String getter, Object value) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              if (method.getName().equals(getter)) return value;
              if (method.getName().equals("addDisconnectListener")) return null;
              throw new AssertionError(method.getName());
            }));
  }

  private static SAMv3Handler handler(String id, I2PSession session) throws Exception {
    SAMv3Handler handler = new SAMv3Handler(null, 3, 1, null);
    Properties options = new Properties();
    options.setProperty("i2cp.leaseSetEncType", "4,0");
    I2PSocketManager manager = stub(I2PSocketManager.class, "getSession", session);
    handler.setSession(new SAMv3StreamSession(id, options, handler, manager, 0));
    SAMv3Handler.sSessionsHash.put(id, new SessionRecord(id, options, handler));
    return handler;
  }

  @Test
  void selectsOnlyTheRegisteredStreamOnThisBridgeAndWaitsOutOverlap() throws Exception {
    I2PSession first = stub(I2PSession.class, "isClosed", false);
    I2PSession second = stub(I2PSession.class, "isClosed", false);
    String id = "ab".repeat(20);
    String next = "cd".repeat(20);
    SAMv3Handler a = handler(id, first);
    try {
      SAMv3Handler b = handler(next, second);
      try {
        assertSame(first, FrostWireSamBridge.select(List.of(a)));
        assertNull(FrostWireSamBridge.select(List.of(a, b)));
        assertSame(second, FrostWireSamBridge.select(List.of(b)));
      } finally {
        SAMv3Handler.sSessionsHash.del(next);
      }
      assertSame(first, FrostWireSamBridge.select(List.of(a, b)));
    } finally {
      SAMv3Handler.sSessionsHash.del(id);
    }
    assertNull(FrostWireSamBridge.select(List.of(a)));
  }
}
