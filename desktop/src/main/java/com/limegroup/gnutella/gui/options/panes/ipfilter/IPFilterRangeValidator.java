/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes.ipfilter;

import com.frostwire.jlibtorrent.swig.address;
import com.frostwire.jlibtorrent.swig.error_code;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Checks ranges with the same libtorrent parser that is used when installing filter rules. */
public final class IPFilterRangeValidator {

  private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
  private static final Pattern LEADING_ZEROS = Pattern.compile("\\b0+(?=\\d)");

  private IPFilterRangeValidator() {}

  /**
   * Parses both ends of a range. Never looks up a host name.
   *
   * @param range the range to check
   * @return its two addresses
   * @throws IllegalArgumentException if one of them is no IP address, if one is IPv4 and the other
   *     IPv6, or if the first comes after the last
   */
  public static ParsedRange parse(IPRange range) {
    String first = withoutLeadingZeros(range.startAddress());
    String last = withoutLeadingZeros(range.endAddress());
    error_code startError = new error_code();
    address start = address.from_string(first, startError);
    if (startError.failed()) {
      throw new IllegalArgumentException("Invalid start IP address: " + range.startAddress());
    }
    error_code endError = new error_code();
    address end = address.from_string(last, endError);
    if (endError.failed()) {
      throw new IllegalArgumentException("Invalid end IP address: " + range.endAddress());
    }
    byte[] low = bytes(first);
    byte[] high = bytes(last);
    if (low.length != high.length || Arrays.compareUnsigned(low, high) > 0) {
      throw new IllegalArgumentException(
          "Not a range: " + range.startAddress() + " to " + range.endAddress());
    }
    return new ParsedRange(start, end);
  }

  /**
   * Block lists pad IPv4 addresses with zeros, as in {@code 001.002.000.010}, which Linux does not
   * take as an address.
   *
   * @param address an address, or any other text
   * @return {@code 1.2.0.10}, or the text as it is if it is no padded IPv4 address
   */
  static String withoutLeadingZeros(String address) {
    return IPV4.matcher(address).matches()
        ? LEADING_ZEROS.matcher(address).replaceAll("")
        : address;
  }

  /** Only for text that libtorrent took as an address, which Java then doesn't look up either. */
  private static byte[] bytes(String address) {
    try {
      return InetAddress.getByName(address).getAddress();
    } catch (UnknownHostException e) {
      throw new IllegalArgumentException("Invalid IP address: " + address, e);
    }
  }

  /**
   * The two ends of a range as libtorrent addresses.
   *
   * @param start the first address
   * @param end the last address
   */
  public record ParsedRange(address start, address end) {}
}
