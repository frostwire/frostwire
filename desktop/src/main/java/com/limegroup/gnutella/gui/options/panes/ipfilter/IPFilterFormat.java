/*
 *     Created by Angel Leon (@gubatron)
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
package com.limegroup.gnutella.gui.options.panes.ipfilter;

/**
 * The block-list file formats the IP filter import understands. {@code
 * IPFilterPaneItem.getIPFilterFileFormat(File)} detects one from the first 4 KiB of a file.
 */
public enum IPFilterFormat {
  /** PeerGuardian text format: {@code description:startAddress-endAddress} per line. */
  P2P,
  /** eMule {@code ipfilter.dat}: {@code start - end , level , description} per line. */
  DAT,
  /** One IPv4 network in CIDR notation ({@code a.b.c.d/prefix}) per line. */
  CIDR,
  /** Hosts-file format: an address followed by a domain name per line. */
  HOSTS
}
