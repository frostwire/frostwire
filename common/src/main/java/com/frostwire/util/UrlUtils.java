/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.util;

import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import com.frostwire.util.http.HttpClient;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

/**
 * Static helpers to build, parse and test URLs and magnet links: encoding and decoding, info hash
 * extraction, magnet construction and choosing the fastest of several mirror domains.
 *
 * @author gubatron
 * @author aldenml
 */
public final class UrlUtils {
  private static final Pattern WEB_ADDRESS = Pattern.compile("(?i)https?://[^/?#\\s\\\\]\\S*");

  private static final Logger LOG = Logger.getLogger(UrlUtils.class);
  private static final Pattern infoHashPattern = Pattern.compile("([0-9A-Fa-f]{40})");
  private static final Pattern hexInfoHashPattern = Pattern.compile("[0-9A-Fa-f]{40}");
  private static final Pattern base32InfoHashPattern = Pattern.compile("[A-Za-z2-7]{32}");

  private UrlUtils() {}

  /**
   * Hot-path method: URL-encodes a string and converts spaces to %20. Optimized to use
   * String.replace instead of replaceAll for literal plus-sign replacement, avoiding regex
   * compilation overhead.
   *
   * @param s the string to encode, may be null
   * @return the URL-encoded string with spaces as %20, or empty string if input is null
   */
  public static String encode(String s) {
    if (s == null) {
      return "";
    }

    try {
      // gotta keep using the deprecated method because we need android min sdk to be 33, a long way
      // to go
      // Using replace() instead of replaceAll() - it's a literal replacement, no regex needed
      return URLEncoder.encode(s, StandardCharsets.UTF_8.name()).replace("+", "%20");
    } catch (UnsupportedEncodingException e) {
      LOG.error("UrlUtils.encode() -> " + e.getMessage(), e);
      return "";
    }
  }

  /**
   * Decodes {@code s} as UTF-8, leniently: a {@code %} not followed by two hex digits is kept as a
   * literal {@code %}, as browsers do, instead of failing the whole string. The input comes from
   * magnet links, the clipboard and other apps ("50% off", hand-edited links), and callers expect
   * this never to throw.
   */
  public static String decode(String s) {
    if (s == null) {
      return "";
    }

    try {
      // gotta keep using the deprecated method because we need android min sdk to be 33, a long way
      // to go
      return URLDecoder.decode(escapeStrayPercents(s), StandardCharsets.UTF_8.name());
    } catch (UnsupportedEncodingException e) {
      LOG.error("UrlUtils.decode() -> " + e.getMessage(), e);
      return "";
    }
  }

  /** Escapes each {@code %} that doesn't start a {@code %XX} escape as {@code %25}. */
  static String escapeStrayPercents(String s) {
    if (s.indexOf('%') < 0) {
      return s;
    }
    StringBuilder sb = new StringBuilder(s.length() + 8);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      boolean escape =
          i + 2 < s.length() && isHexDigit(s.charAt(i + 1)) && isHexDigit(s.charAt(i + 2));
      sb.append(c == '%' && !escape ? "%25" : String.valueOf(c));
    }
    return sb.toString();
  }

  private static boolean isHexDigit(char c) {
    return Character.digit(c, 16) >= 0 && c < 128;
  }

  /**
   * Builds a magnet URI {@code magnet:?xt=urn:btih:<hash>&dn=<name>&<trackers>}.
   *
   * @param infoHash the torrent's info hash, as it is to appear after {@code urn:btih:}
   * @param displayFilename the display name, URL-encoded here
   * @param trackerParameters ready-made parameters appended after an {@code &}, such as {@link
   *     com.frostwire.bittorrent.DefaultTrackers#MAGNET_URL_PARAMETERS}
   */
  public static String buildMagnetUrl(
      String infoHash, String displayFilename, String trackerParameters) {
    return "magnet:?xt=urn:btih:"
        + infoHash
        + "&dn="
        + UrlUtils.encode(displayFilename)
        + "&"
        + trackerParameters;
  }

  /** Request address for diagnostics, excluding query, fragment, and user credentials. */
  public static String logAddress(String url) {
    try {
      URI uri = new URI(url);
      if (uri.getScheme() == null || uri.getHost() == null) {
        return "<invalid-url>";
      }
      return uri.getScheme()
          + "://"
          + uri.getHost()
          + (uri.getPort() == -1 ? "" : ":" + uri.getPort())
          + (uri.getRawPath() == null ? "" : uri.getRawPath());
    } catch (URISyntaxException | NullPointerException e) {
      return "<invalid-url>";
    }
  }

  /**
   * Magnet with explicit peer endpoints ({@code &x.pe=host:port}, BEP 9 peer-address parameter) so
   * the torrent can be fetched directly from known seeders — used for Distributed search results,
   * whose content is often trackerless and unknown to the public swarm. At most 4 endpoints are
   * appended; blank entries are skipped.
   */
  public static String buildMagnetUrl(
      String infoHash,
      String displayFilename,
      String trackerParameters,
      java.util.List<String> peerEndpoints) {
    String base = buildMagnetUrl(infoHash, displayFilename, trackerParameters);
    if (peerEndpoints == null || peerEndpoints.isEmpty()) {
      return base;
    }
    StringBuilder sb = new StringBuilder(base);
    int added = 0;
    for (String ep : peerEndpoints) {
      if (ep == null || ep.isEmpty() || ep.length() > 256 || added >= 4) {
        continue;
      }
      sb.append("&x.pe=").append(ep);
      added++;
    }
    return sb.toString();
  }

  // can't use java records yet because of android 11 being the max compatible version
  private static class MirrorHeadDuration {
    private final String mirror;
    private final long duration;

    public MirrorHeadDuration(String mirror, long duration) {
      this.mirror = mirror;
      this.duration = duration;
    }

    public String mirror() {
      return mirror;
    }

    public long duration() {
      return duration;
    }
  }

  /**
   * Measures how long a mirror takes to answer an HTTPS {@code HEAD} request.
   *
   * @param httpClient the client used for the request
   * @param url the mirror's domain, without scheme; {@code https://} is prepended
   * @param maxWaitInMs the connect timeout of the request, in milliseconds
   * @return the elapsed time in milliseconds; {@code maxWaitInMs * 10} when the server answers with
   *     an HTTP status outside 100 to 399 or the request fails (the exception is logged), so that
   *     such a mirror is never preferred
   */
  public static long testHeadRequestDurationInMs(
      final HttpClient httpClient, String url, final int maxWaitInMs) {
    long t_a = System.currentTimeMillis();
    try {
      int httpCode = httpClient.head("https://" + url, maxWaitInMs, null);
      boolean validHttpCode = 100 <= httpCode && httpCode < 400;
      if (!validHttpCode) {
        LOG.error(
            "UrlUtils.testHeadRequestDurationInMs() -> "
                + url
                + " errored HTTP "
                + httpCode
                + " in "
                + (System.currentTimeMillis() - t_a)
                + "ms");
        return maxWaitInMs * 10L; // return a big number as to never consider it
      }
    } catch (Throwable t) {
      LOG.error("UrlUtils.testHeadRequestDurationInMs() -> " + url + " errored " + t.getMessage());
      // A refused connection or a failed TLS handshake ends in milliseconds; timed, it would make
      // the one mirror that cannot be reached the fastest.
      return maxWaitInMs * 10L;
    }
    return System.currentTimeMillis() - t_a;
  }

  /**
   * Probes mirror domains in parallel with HEAD requests and returns the one that answered fastest.
   * Blocks until every probe finished, so call it from a background thread. The mirrors are
   * shuffled and at most {@code maxNumberOfMirrorsToTest} of them are tried.
   *
   * @param httpClient the client used for the probes
   * @param mirrors the candidate domains, without scheme, not empty
   * @param minResponseTimeInMs despite the name, the connect timeout of each probe in milliseconds
   * @param maxNumberOfMirrorsToTest how many mirrors to probe at most; zero or less means all
   * @return the domain with the shortest measured time, or null when none of them answered or the
   *     wait was interrupted
   */
  public static String getFastestMirrorDomain(
      final HttpClient httpClient,
      final String[] mirrors,
      final int minResponseTimeInMs,
      int maxNumberOfMirrorsToTest) {
    String fastestMirror;
    ArrayList<String> mirrorList = new ArrayList<>(Arrays.asList(mirrors));
    Collections.shuffle(mirrorList);
    if (maxNumberOfMirrorsToTest > 0 && mirrorList.size() > maxNumberOfMirrorsToTest) {
      mirrorList = new ArrayList<>(mirrorList.subList(0, maxNumberOfMirrorsToTest));
    }
    final CountDownLatch latch = new CountDownLatch(mirrorList.size());
    ExecutorService executor = ThreadPool.newThreadPool("UrlUtils-MirrorFinder", 4, true);
    final java.util.List<MirrorHeadDuration> synchronizedMirrorDurations =
        Collections.synchronizedList(new ArrayList<>());
    for (String randomMirror : mirrorList) {
      executor.submit(
          () -> {
            try {
              long duration =
                  testHeadRequestDurationInMs(httpClient, randomMirror, minResponseTimeInMs);
              synchronizedMirrorDurations.add(new MirrorHeadDuration(randomMirror, duration));
            } finally {
              latch.countDown();
            }
          });
    }

    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      executor.shutdown();
    }
    // filter out all null elements from mirrorDurations
    synchronizedMirrorDurations.removeIf(Objects::isNull);
    // A failed probe counts as ten times the longest wait: such a mirror did not answer.
    synchronizedMirrorDurations.removeIf(m -> m.duration() >= minResponseTimeInMs * 10L);
    if (synchronizedMirrorDurations.isEmpty()) {
      return null;
    }
    if (synchronizedMirrorDurations.size() > 1) {
      synchronizedMirrorDurations.sort(
          (o1, o2) -> {
            if (o1.duration() < o2.duration()) {
              return -1;
            } else if (o1.duration() > o2.duration()) {
              return 1;
            }
            return 0;
          });
    }

    fastestMirror = synchronizedMirrorDurations.get(0).mirror();
    LOG.info(
        "UrlUtils.getFastestMirrorDomain() -> fastest mirror is "
            + fastestMirror
            + " in "
            + synchronizedMirrorDurations.get(0).duration()
            + "ms");
    return fastestMirror;
  }

  /**
   * Returns the host of a URL.
   *
   * @param url the URL to parse
   * @return the host, or {@code null} if the URL is not a valid URI or has no host
   */
  public static String extractDomainName(String url) {
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      return null;
    }
    return uri.getHost();
  }

  /**
   * Whether text is the address of a web page: {@code http} or {@code https}, in any case, with a
   * host and without spaces. Check addresses that strangers wrote, such as those in a torrent, with
   * this before handing them to the operating system, which also opens files, network folders and
   * other programs by address.
   */
  public static boolean isWebAddress(String text) {
    return text != null && WEB_ADDRESS.matcher(text).matches();
  }

  /**
   * Whether text is a link that may be opened whoever wrote it: a web page ({@link
   * #isWebAddress(String)}) or a magnet link, which the results of distributed searches have as
   * their page.
   */
  public static boolean isWebOrMagnetAddress(String text) {
    return isWebAddress(text) || text != null && text.regionMatches(true, 0, "magnet:?", 0, 8);
  }

  /**
   * Whether text a user typed, pasted or opened is a magnet link FrostWire can download: {@code
   * magnet:?} in any case with a v1 info hash in any form {@link #magnetHexInfoHash(String)} reads,
   * wherever its {@code xt} parameter is. Surrounding whitespace is ignored. Use this instead of
   * {@code startsWith("magnet:?xt=urn:btih:")}, which misses magnets whose {@code dn} or {@code tr}
   * comes first (frostwire/frostwire#1513).
   */
  public static boolean isMagnetLink(String text) {
    return text != null && magnetHexInfoHash(text.trim()) != null;
  }

  /**
   * Whether text is a link to a torrent: a magnet link ({@link #isMagnetLink(String)}), or an
   * http(s) URL whose path ends in {@code .torrent} in any case, with or without a query or
   * fragment. Surrounding whitespace is ignored.
   */
  public static boolean isTorrentLink(String text) {
    if (text == null) {
      return false;
    }
    String link = text.trim();
    if (isMagnetLink(link)) {
      return true;
    }
    if (!link.regionMatches(true, 0, "http://", 0, 7)
        && !link.regionMatches(true, 0, "https://", 0, 8)) {
      return false;
    }
    int end = link.length();
    int query = link.indexOf('?');
    if (query >= 0) {
      end = query;
    }
    int fragment = link.indexOf('#');
    if (fragment >= 0 && fragment < end) {
      end = fragment;
    }
    return end >= 8 && link.regionMatches(true, end - 8, ".torrent", 0, 8);
  }

  /**
   * The link to hand to the download code: trimmed, with a magnet link's scheme in lower case
   * ({@code Magnet:?} becomes {@code magnet:?}), since that code checks {@code
   * startsWith("magnet:")}. Anything else is returned trimmed; null stays null.
   */
  public static String normalizeTorrentLink(String text) {
    if (text == null) {
      return null;
    }
    String link = text.trim();
    if (link.regionMatches(true, 0, "magnet:", 0, 7) && !link.startsWith("magnet:")) {
      return "magnet:" + link.substring(7);
    }
    return link;
  }

  /**
   * The v1 info hash of a magnet link, as 40 lowercase hex digits, from its first {@code
   * xt=urn:btih:} parameter: 40 hex digits, or 32 base32 digits converted to hex (BEP 9). The
   * scheme, the parameter name and the urn are matched in any case and {@code xt} may come after
   * other parameters (frostwire/frostwire#1408). Null for anything else, including v2-only ({@code
   * urn:btmh:}) magnets and links cut short. Never throws: the link comes from users, web pages and
   * other apps. Unlike {@link #extractInfoHash(String)}, it doesn't pick up 40 hex digits found
   * elsewhere in the link.
   */
  public static String magnetHexInfoHash(String magnet) {
    if (magnet == null || !magnet.regionMatches(true, 0, "magnet:?", 0, 8)) {
      return null;
    }
    for (String param : magnet.substring(8).split("&")) {
      int eq = param.indexOf('=');
      if (eq < 0 || !param.substring(0, eq).equalsIgnoreCase("xt")) {
        continue;
      }
      String urn = param.substring(eq + 1);
      if (urn.indexOf('%') >= 0) {
        urn = decode(urn);
      }
      if (!urn.regionMatches(true, 0, "urn:btih:", 0, 9)) {
        continue;
      }
      String hash = urn.substring(9);
      if (hexInfoHashPattern.matcher(hash).matches()) {
        return hash.toLowerCase(Locale.ROOT);
      }
      if (base32InfoHashPattern.matcher(hash).matches()) {
        return base32ToHex(hash);
      }
      return null;
    }
    return null;
  }

  /** RFC 4648 base32 (no padding) to lowercase hex: 32 digits are exactly 20 bytes. */
  private static String base32ToHex(String base32) {
    StringBuilder hex = new StringBuilder(40);
    long buffer = 0;
    int bits = 0;
    for (int i = 0; i < base32.length(); i++) {
      char c = Character.toUpperCase(base32.charAt(i));
      int value = c >= 'A' && c <= 'Z' ? c - 'A' : c - '2' + 26;
      buffer = (buffer << 5) | value;
      bits += 5;
      while (bits >= 4) {
        bits -= 4;
        hex.append(Character.forDigit((int) ((buffer >> bits) & 0xF), 16));
      }
    }
    return hex.toString();
  }

  /**
   * Finds the first run of 40 hexadecimal digits (a v1 info hash) in a text such as a URL.
   *
   * @param url the text to search
   * @return the 40 hex digits as written, or {@code null} if there is none
   */
  public static String extractInfoHash(String url) {
    Matcher matcher = infoHashPattern.matcher(url);
    if (matcher.find()) {
      return matcher.group(1);
    }
    return null;
  }
}
