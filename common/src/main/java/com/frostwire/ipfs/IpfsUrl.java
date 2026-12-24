/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.frostwire.util.UrlUtils;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * A URL that names IPFS content by its CID: a gateway's path form ({@code
 * https://host/ipfs/CID/path}), a gateway's subdomain form ({@code https://CID.ipfs.host/path}) or
 * the native form ({@code ipfs://CID/path}). Immutable; two are equal when they name the same
 * content, whatever gateway they go through.
 *
 * <p>These URLs come from torrents, which anyone can write, and are turned into requests to a
 * server on the user's own computer. So a path that could leave {@code /ipfs/CID/} (dot segments,
 * escaped slashes, control characters) is not accepted, and a query is never carried over.
 */
public final class IpfsUrl {
  private static final int MAX_LENGTH = 8192;

  /** Of the escaped path, which can be several times longer than what was written. */
  private static final int MAX_PATH_LENGTH = 4096;

  private static final String IPFS_PATH = "/ipfs/";
  private static final String IPFS_LABEL = ".ipfs.";

  private final String cid;
  private final String path;
  private final boolean isNative;

  private IpfsUrl(String cid, String path, boolean isNative) {
    this.cid = cid;
    this.path = path;
    this.isNative = isNative;
  }

  /**
   * Reads an IPFS URL.
   *
   * @param url the URL, may be null
   * @return what it names, or null when it is not an IPFS URL, its CID is not valid, or it can't be
   *     asked of another gateway safely
   */
  public static IpfsUrl parse(String url) {
    if (url == null || url.length() > MAX_LENGTH) {
      return null;
    }
    URI uri;
    try {
      // As ASCII: it goes into a request line and to libtorrent
      uri = new URI(new URI(url).toASCIIString());
    } catch (URISyntaxException e) {
      return null;
    }
    String scheme = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
    String path = uri.getRawPath();
    if (path == null || !onlyNamesTheFile(uri.getRawQuery())) {
      return null;
    }
    if (scheme.equals("ipfs")) {
      return of(uri.getRawAuthority(), path, true);
    }
    if ((!scheme.equals("http") && !scheme.equals("https"))
        || uri.getHost() == null
        || uri.getRawUserInfo() != null) {
      return null;
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    int label = host.indexOf('.');
    if (label > 0 && host.startsWith(IPFS_LABEL, label)) {
      return of(host.substring(0, label), path, false);
    }
    if (path.startsWith(IPFS_PATH)) {
      int end = path.indexOf('/', IPFS_PATH.length());
      return end < 0
          ? of(path.substring(IPFS_PATH.length()), "", false)
          : of(path.substring(IPFS_PATH.length(), end), path.substring(end), false);
    }
    return null;
  }

  private static IpfsUrl of(String cid, String path, boolean isNative) {
    return path.length() <= MAX_PATH_LENGTH && IpfsCid.isValid(cid) && staysInside(path)
        ? new IpfsUrl(cid, path, isNative)
        : null;
  }

  /** No query, or one that only says how a browser saves the file; others change the content. */
  private static boolean onlyNamesTheFile(String query) {
    if (query == null) {
      return true;
    }
    for (String parameter : query.split("&")) {
      if (!parameter.startsWith("filename=") && !parameter.startsWith("download=")) {
        return false;
      }
    }
    return true;
  }

  private static boolean staysInside(String path) {
    for (String segment : path.split("/")) {
      String name = UrlUtils.decode(segment);
      if (name.equals(".") || name.equals("..")) {
        return false;
      }
      for (int i = 0; i < name.length(); i++) {
        char c = name.charAt(i);
        if (c == '/' || c == '\\' || Character.isISOControl(c)) {
          return false;
        }
      }
    }
    return true;
  }

  /** Whether the URL was {@code ipfs://}, which only IPFS software can fetch. */
  public boolean isNative() {
    return isNative;
  }

  /** Whether the path ends in a slash, so a web seed client adds the file's name to it. */
  boolean endsInSlash() {
    return path.endsWith("/");
  }

  /**
   * This content's URL on a gateway, in the path form every gateway serves.
   *
   * @param gateway the gateway to ask
   */
  public String at(IpfsAddress gateway) {
    return gateway + IPFS_PATH + cid + path;
  }

  /**
   * A file under this URL.
   *
   * @param filePath the file's path, with {@code /} between folders, not escaped
   * @return the file's URL, or null when the path would leave this one
   */
  IpfsUrl resolve(String filePath) {
    StringBuilder escaped = new StringBuilder(path);
    if (!endsInSlash()) {
      escaped.append('/');
    }
    String separator = "";
    for (String name : filePath.split("/")) {
      escaped.append(separator).append(UrlUtils.encode(name));
      separator = "/";
    }
    return of(cid, escaped.toString(), isNative);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof IpfsUrl && name().equals(((IpfsUrl) other).name());
  }

  @Override
  public int hashCode() {
    return name().hashCode();
  }

  /** libtorrent adds a slash to the web seeds of some torrents: the content is still the same. */
  private String name() {
    return endsInSlash() ? cid + path.substring(0, path.length() - 1) : cid + path;
  }

  /** Returns the native form, {@code ipfs://CID/path}. */
  @Override
  public String toString() {
    return "ipfs://" + cid + path;
  }
}
