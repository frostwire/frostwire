/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Adapted from I2PSnark DHT by zzz (GPLv2, NodeInfo from zzzot, relicensed to GPLv2).
 *     I2PSnark Copyright (C) 2003 Mark J. Wielaard. GPLv2 or any later version
 *     per I2P LICENSE.txt. FrostWire modifications by Angel Leon.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p.dht;

import com.frostwire.util.Bencode;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Bounded I2PSnark KRPC subset. Validate the entire packet before changing node state. */
final class Krpc {
  static final int MAX_PACKET = 4096;
  static final int K = 8;
  static final int MAX_PEERS = 64;
  final byte[] transaction;
  final String method;
  final byte[] id;
  final byte[] target;
  final byte[] token;
  final boolean seed;
  final boolean noSeed;
  final List<Contact> nodes = new ArrayList<>();
  final List<byte[]> peers = new ArrayList<>();
  final boolean hasResults;

  Krpc(byte[] payload, boolean signed) {
    require(payload != null && payload.length <= MAX_PACKET);
    Map<String, Object> message = dict(Bencode.decode(payload, 4, MAX_PACKET, 128));
    transaction = bounded(message.get("t"), 16);
    String type = Bencode.asString(message.get("y"));
    boolean query = "q".equals(type);
    require(query || "r".equals(type));
    method = query ? Bencode.asString(message.get("q")) : "reply";
    Map<String, Object> args = dict(message.get(query ? "a" : "r"));
    id = bytes(args.get("id"), 20);
    require(method != null && (query || !signed));
    require(signed == (query && !"announce_peer".equals(method)));
    token = args.containsKey("token") ? bounded(args.get("token"), 64) : null;
    seed = "announce_peer".equals(method) && flag(args, "seed");
    noSeed = "get_peers".equals(method) && flag(args, "noseed");
    hasResults = args.containsKey("nodes") || args.containsKey("values");
    switch (method) {
      case "ping":
        target = null;
        break;
      case "find_node":
        target = bytes(args.get("target"), 20);
        break;
      case "announce_peer":
        require(token != null);
        Long port = Bencode.asLong(args.get("port"));
        require(port != null && port > 0 && port <= 65535);
        target = bytes(args.get("info_hash"), 20);
        break;
      case "get_peers":
        target = bytes(args.get("info_hash"), 20);
        break;
      case "reply":
        require(!query);
        target = null;
        if (args.containsKey("nodes")) {
          require(!args.containsKey("values") && args.get("nodes") instanceof byte[]);
          byte[] data = (byte[]) args.get("nodes");
          require(data.length % Contact.SIZE == 0 && data.length <= K * Contact.SIZE);
          ByteBuffer in = ByteBuffer.wrap(data);
          while (in.hasRemaining()) nodes.add(Contact.read(in));
        } else if (args.containsKey("values")) {
          List<Object> list = Bencode.asList(args.get("values"));
          require(list != null && list.size() <= MAX_PEERS);
          for (Object item : list) peers.add(bytes(item, 32));
        }
        break;
      default:
        throw new IllegalArgumentException("Unsupported method");
    }
  }

  private static boolean flag(Map<String, Object> args, String name) {
    Object value = args.get(name);
    require(value == null || Long.valueOf(0).equals(value) || Long.valueOf(1).equals(value));
    return Long.valueOf(1).equals(value);
  }

  private static Map<String, Object> dict(Object value) {
    Map<String, Object> result = Bencode.asDictionary(value);
    require(result != null);
    return result;
  }

  static byte[] bytes(Object value, int length) {
    byte[] data = bounded(value, length);
    require(data.length == length);
    return data;
  }

  private static byte[] bounded(Object value, int max) {
    require(value instanceof byte[]);
    byte[] data = (byte[]) value;
    require(data.length > 0 && data.length <= max);
    return data;
  }

  private static void require(boolean valid) {
    if (!valid) throw new IllegalArgumentException("Malformed I2P KRPC");
  }

  static byte[] announce(byte[] id, byte[] tx, byte[] target, byte[] token, boolean seed) {
    Map<String, Object> args = new HashMap<>();
    args.put("info_hash", target);
    args.put("token", token);
    args.put("port", 6881); // Ignored on I2P, included for compatibility with I2PSnark.
    args.put("seed", seed ? 1 : 0);
    return encode(id, tx, "announce_peer", args);
  }

  static byte[] query(byte[] id, byte[] tx, byte[] infoHash) {
    Map<String, Object> args = new HashMap<>();
    if (infoHash != null) args.put("info_hash", infoHash);
    return encode(id, tx, infoHash == null ? "ping" : "get_peers", args);
  }

  static byte[] reply(byte[] id, byte[] tx, Map<String, Object> args) {
    return encode(id, tx, null, args);
  }

  private static byte[] encode(byte[] id, byte[] tx, String method, Map<String, Object> args) {
    Map<String, Object> message = new HashMap<>();
    args.put("id", id);
    message.put("t", tx);
    message.put("y", method == null ? "r" : "q");
    if (method != null) message.put("q", method);
    message.put(method == null ? "r" : "a", args);
    return Bencode.encode(message);
  }
}
