/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.jlibtorrent.Entry;
import com.frostwire.util.Logger;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Finds FrostWire nodes on the same local network.
 *
 * <p>The DHT only knows a node by its public address, and a router normally refuses to connect a
 * machine to its own public address (hairpin NAT), so two computers on the same wifi never find
 * each other through it. Each node therefore periodically multicasts a tiny datagram carrying its
 * rUDP port; receivers take the sender's private address and offer {@code address:port} as a {@link
 * DiscoveredEndpoint#preferred preferred} candidate. The beacon is only a hint: the endpoint still
 * has to pass the rUDP identity handshake in {@link PeerDiscovery} before anything is trusted, and
 * nothing is ever answered.
 */
public final class LanPeerBeacon implements PeerDiscoverySource, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(LanPeerBeacon.class);

  /** Administratively scoped multicast group (never routed beyond the local network). */
  public static final String GROUP = "239.255.70.88";

  /**
   * UDP port the beacon listens on and sends its datagrams to, on the multicast group {@link
   * #GROUP}.
   */
  public static final int UDP_PORT = 6890;

  /** Milliseconds between two announcements of our own rUDP port. */
  public static final long ANNOUNCE_INTERVAL_MS = 10_000;

  /**
   * Milliseconds after which a LAN peer that has not been heard from stops being offered by {@link
   * #fetchEndpoints()}.
   */
  public static final long ENTRY_TTL_MS = 120_000;

  /** Maximum number of LAN peers remembered; the least recently heard are dropped first. */
  public static final int MAX_ENTRIES = 128;

  private static final String MAGIC = "FWIB1";
  private static final int MAX_DATAGRAM = 64;

  /** Pause after a failed receive: a socket the system broke fails again at once, every time. */
  private static final long FAILURE_PAUSE_MS = 1_000;

  /** Failed receives in a row after which the socket is taken for broken and opened again. */
  private static final int FAILURES_BEFORE_REOPEN = 3;

  /** Pause between attempts to open the socket again, for as long as the network is away. */
  private static final long REOPEN_PAUSE_MS = 10_000;

  /** Makes the unbound socket; tests hand out broken ones. */
  interface SocketFactory {
    MulticastSocket create() throws IOException;
  }

  private final int rudpPort;
  private final int udpPort;
  private final List<InetSocketAddress> directTargets;
  private final Predicate<InetAddress> acceptSender;
  private final long announceIntervalMs;
  private final long entryTtlMs;
  private final boolean multicast;
  private final SocketFactory sockets;
  private final Map<String, Long> seen = new LinkedHashMap<>();
  private volatile boolean closed;
  private volatile MulticastSocket socket;
  private Thread sender;
  private Thread receiver;

  /** Production beacon: multicast on every local interface, accepting private senders only. */
  public LanPeerBeacon(int rudpPort) {
    this(
        rudpPort,
        UDP_PORT,
        Collections.emptyList(),
        LanPeerBeacon::isPrivateLanAddress,
        ANNOUNCE_INTERVAL_MS,
        ENTRY_TTL_MS,
        true);
  }

  /**
   * Creates a beacon with explicit networking, mainly so tests can run without multicast.
   *
   * @param rudpPort our rUDP port, 1 to 65535, carried in every announcement
   * @param udpPort port the beacon listens on and multicasts to
   * @param unicastTargets peers to announce to directly, for networks that drop multicast
   * @param acceptSender which sender addresses are believed (private LAN addresses in production)
   * @param multicast also announce on the multicast group of every local interface
   */
  public LanPeerBeacon(
      int rudpPort,
      int udpPort,
      List<InetSocketAddress> unicastTargets,
      Predicate<InetAddress> acceptSender,
      long announceIntervalMs,
      long entryTtlMs,
      boolean multicast) {
    this(
        rudpPort,
        udpPort,
        unicastTargets,
        acceptSender,
        announceIntervalMs,
        entryTtlMs,
        multicast,
        () -> new MulticastSocket(null));
  }

  LanPeerBeacon(
      int rudpPort,
      int udpPort,
      List<InetSocketAddress> unicastTargets,
      Predicate<InetAddress> acceptSender,
      long announceIntervalMs,
      long entryTtlMs,
      boolean multicast,
      SocketFactory sockets) {
    if (rudpPort <= 0 || rudpPort > 65535) {
      throw new IllegalArgumentException("rudpPort out of range: " + rudpPort);
    }
    this.rudpPort = rudpPort;
    this.udpPort = udpPort;
    this.directTargets = new ArrayList<>(unicastTargets);
    this.acceptSender = acceptSender;
    this.announceIntervalMs = announceIntervalMs;
    this.entryTtlMs = entryTtlMs;
    this.multicast = multicast;
    this.sockets = sockets;
  }

  /**
   * Opens the socket and starts announcing/listening. Failure is non-fatal (wifi without
   * multicast).
   */
  public synchronized void start() {
    if (socket != null || closed) return;
    try {
      MulticastSocket s = openSocket();
      if (s == null) {
        LOG.info("LanPeerBeacon: no multicast-capable network interface, LAN discovery is off");
        return;
      }
      socket = s;
      receiver = daemon("lan-beacon-receive", this::receiveLoop);
      sender = daemon("lan-beacon-announce", this::announceLoop);
      receiver.start();
      sender.start();
      LOG.info("LanPeerBeacon started, rUDP port " + rudpPort);
    } catch (IOException | RuntimeException e) {
      LOG.info("LanPeerBeacon unavailable, LAN discovery is off: " + e);
    }
  }

  /** The bound socket, in the group on every LAN interface, or null when there is none to join. */
  private MulticastSocket openSocket() throws IOException {
    MulticastSocket s = sockets.create();
    boolean ready = false;
    try {
      s.setReuseAddress(true);
      s.bind(new InetSocketAddress(udpPort));
      s.setSoTimeout(1000);
      ready = !multicast || joinGroup(s) > 0 || !directTargets.isEmpty();
    } finally {
      if (!ready) {
        s.close();
      }
    }
    return ready ? s : null;
  }

  private static int joinGroup(MulticastSocket s) throws IOException {
    InetAddress group = InetAddress.getByName(GROUP);
    int joined = 0;
    for (NetworkInterface iface : lanInterfaces()) {
      try {
        s.joinGroup(new InetSocketAddress(group, 0), iface);
        joined++;
      } catch (IOException ignored) {
        // interface without multicast support
      }
    }
    return joined;
  }

  /** Replaces a broken socket. While that fails the old one stays, closed, to be tried again. */
  private synchronized void reopenSocket() {
    if (closed) return;
    socket.close(); // first, so the new one can have its port
    try {
      MulticastSocket s = openSocket();
      if (s != null) {
        socket = s;
        LOG.info("LanPeerBeacon: listening again on a new socket");
      }
    } catch (IOException | RuntimeException e) {
      LOG.debug("LanPeerBeacon: cannot open the socket again yet: " + e);
    }
  }

  /**
   * The UDP port the beacon listens on, or -1 when it is not running (not started, closed, or the
   * socket could not be opened). With a {@code udpPort} of 0 this is the port the system picked.
   */
  public synchronized int localPort() {
    MulticastSocket s = socket;
    return s == null || s.isClosed() ? -1 : s.getLocalPort();
  }

  @Override
  public List<DiscoveredEndpoint> fetchEndpoints() {
    long cutoff = System.currentTimeMillis() - entryTtlMs;
    List<DiscoveredEndpoint> out = new ArrayList<>();
    synchronized (seen) {
      seen.values().removeIf(lastSeen -> lastSeen < cutoff);
      for (String key : seen.keySet()) {
        int colon = key.lastIndexOf(':');
        out.add(
            new DiscoveredEndpoint(
                key.substring(0, colon), Integer.parseInt(key.substring(colon + 1)), true));
      }
    }
    return out;
  }

  @Override
  public Entry fetchIdentityEntry(byte[] peerPub) {
    return null;
  }

  @Override
  public synchronized void close() {
    closed = true;
    if (socket != null) {
      socket.close();
      socket = null;
    }
    for (Thread t : new Thread[] {sender, receiver}) {
      if (t != null) t.interrupt();
    }
  }

  // ---- wire format ----

  private static byte[] encode(int port) {
    return (MAGIC + " " + port).getBytes(StandardCharsets.US_ASCII);
  }

  /** The advertised rUDP port, or -1 for anything that is not a well-formed beacon. */
  private static int decode(byte[] data, int length) {
    if (length <= 0 || length > MAX_DATAGRAM) return -1;
    String text = new String(data, 0, length, StandardCharsets.US_ASCII);
    if (!text.startsWith(MAGIC + " ")) return -1;
    String number = text.substring(MAGIC.length() + 1);
    if (number.isEmpty() || number.length() > 5 || !number.chars().allMatch(Character::isDigit)) {
      return -1;
    }
    int port = Integer.parseInt(number);
    return port > 0 && port <= 65535 ? port : -1;
  }

  /** RFC 1918 private IPv4 space: the only senders a LAN beacon can honestly come from. */
  public static boolean isPrivateLanAddress(InetAddress address) {
    return address instanceof java.net.Inet4Address && address.isSiteLocalAddress();
  }

  // ---- loops ----

  private void announceLoop() {
    byte[] payload = encode(rudpPort);
    while (!closed) {
      MulticastSocket s = socket;
      if (s == null) return;
      try {
        if (multicast) {
          InetSocketAddress group = new InetSocketAddress(GROUP, udpPort);
          for (NetworkInterface iface : lanInterfaces()) {
            try {
              s.setNetworkInterface(iface);
              s.send(new DatagramPacket(payload, payload.length, group));
            } catch (IOException ignored) {
              // this interface cannot send multicast right now
            }
          }
        }
        for (InetSocketAddress target : directTargets) {
          s.send(new DatagramPacket(payload, payload.length, target));
        }
      } catch (IOException | RuntimeException e) {
        if (closed) return;
        LOG.debug("LanPeerBeacon announce failed: " + e);
      }
      try {
        Thread.sleep(announceIntervalMs);
      } catch (InterruptedException e) {
        return;
      }
    }
  }

  private void receiveLoop() {
    byte[] buffer = new byte[MAX_DATAGRAM + 1];
    int failures = 0;
    while (!closed) {
      MulticastSocket s = socket;
      if (s == null) return;
      DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
      try {
        s.receive(packet);
        failures = 0;
      } catch (SocketTimeoutException timeout) {
        failures = 0;
        continue;
      } catch (IOException e) {
        if (closed) return;
        failures++;
        if (failures == 1) {
          LOG.info("LanPeerBeacon cannot receive: " + e);
        }
        if (failures == FAILURES_BEFORE_REOPEN) {
          reopenSocket();
        } else if (failures > FAILURES_BEFORE_REOPEN) {
          if (!pause(REOPEN_PAUSE_MS)) return;
          reopenSocket();
        } else if (!pause(FAILURE_PAUSE_MS)) {
          return;
        }
        continue;
      }
      int port = decode(packet.getData(), packet.getLength());
      InetAddress sender = packet.getAddress();
      if (port < 0 || sender == null || !acceptSender.test(sender)) continue;
      remember(sender.getHostAddress(), port);
    }
  }

  /** False when {@link #close()} interrupted the wait. */
  private static boolean pause(long millis) {
    try {
      Thread.sleep(millis);
      return true;
    } catch (InterruptedException e) {
      return false;
    }
  }

  private void remember(String host, int port) {
    synchronized (seen) {
      String key = host + ":" + port;
      seen.remove(key);
      seen.put(key, System.currentTimeMillis());
      while (seen.size() > MAX_ENTRIES) {
        seen.remove(seen.keySet().iterator().next());
      }
    }
  }

  private static List<NetworkInterface> lanInterfaces() {
    List<NetworkInterface> out = new ArrayList<>();
    try {
      for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
          e != null && e.hasMoreElements(); ) {
        NetworkInterface iface = e.nextElement();
        try {
          if (iface.isUp()
              && iface.supportsMulticast()
              && !iface.isLoopback()
              && !iface.isPointToPoint()
              && hasIpv4(iface)) {
            out.add(iface);
          }
        } catch (IOException ignored) {
          // skip
        }
      }
    } catch (IOException ignored) {
      // no interfaces
    }
    return out;
  }

  private static boolean hasIpv4(NetworkInterface iface) {
    for (Enumeration<InetAddress> a = iface.getInetAddresses(); a.hasMoreElements(); ) {
      if (a.nextElement() instanceof java.net.Inet4Address) return true;
    }
    return false;
  }

  private static Thread daemon(String name, Runnable body) {
    Thread thread = new Thread(body, name);
    thread.setDaemon(true);
    return thread;
  }
}
