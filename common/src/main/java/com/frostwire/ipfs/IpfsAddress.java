/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * The http or https address of an IPFS gateway or of a node's RPC interface, as the user typed it:
 * a host and a port, nothing else. Immutable.
 */
public final class IpfsAddress {
  /** Where a node serves its gateway unless told otherwise. */
  public static final String DEFAULT_GATEWAY = "http://127.0.0.1:8080";

  /** Where a node serves its RPC interface unless told otherwise. */
  public static final String DEFAULT_RPC = "http://127.0.0.1:5001";

  private static final int MAX_PORT = 65535;

  private final boolean https;
  private final String host;
  private final int port;

  private IpfsAddress(boolean https, String host, int port) {
    this.https = https;
    this.host = host;
    this.port = port;
  }

  /**
   * Reads an address. The scheme may be left out ({@code 127.0.0.1:8080}) and means http. The name
   * {@code localhost} becomes {@code 127.0.0.1}, where nodes listen: asked by that name, a node's
   * gateway redirects to {@code <cid>.ipfs.localhost}, which most systems can't resolve.
   *
   * @param text the address, may be null
   * @return the address, or null when it isn't a plain http or https one (another scheme, a user
   *     name, a path, a query, a port out of range)
   */
  public static IpfsAddress parse(String text) {
    if (text == null) {
      return null;
    }
    String address = text.trim();
    URI uri;
    try {
      uri = new URI(address.contains("://") ? address : "http://" + address);
    } catch (URISyntaxException e) {
      return null;
    }
    String scheme = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
    boolean https = scheme.equals("https");
    String path = uri.getRawPath();
    int port = uri.getPort();
    if ((!https && !scheme.equals("http"))
        || uri.getHost() == null
        || uri.getRawUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || !(path.isEmpty() || path.equals("/"))
        || port == 0
        || port > MAX_PORT) {
      return null;
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if (host.equals("localhost")) {
      host = "127.0.0.1";
    }
    return new IpfsAddress(https, host, port > 0 ? port : https ? 443 : 80);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof IpfsAddress && toString().equals(other.toString());
  }

  @Override
  public int hashCode() {
    return toString().hashCode();
  }

  /** Whether the address is https. */
  boolean isHttps() {
    return https;
  }

  /** The host to connect to; an IPv6 address comes without its brackets. */
  String connectHost() {
    return host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
  }

  /** The port, the scheme's own when the address has none. */
  int port() {
    return port;
  }

  /** The value of the Host header. */
  String authority() {
    return host + ":" + port;
  }

  /** Returns the address as a URL without a trailing slash, always with its port. */
  @Override
  public String toString() {
    return (https ? "https://" : "http://") + authority();
  }
}
