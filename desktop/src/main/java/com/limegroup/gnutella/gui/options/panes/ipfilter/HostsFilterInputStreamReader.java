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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Reads hosts-file style block lists ({@code 0.0.0.0 domain.example}). Each line yields a
 * single-address range whose description is the domain; blank lines, lines starting with {@code #}
 * or {@code ;}, lines with fewer than two tokens, and entries for 127.0.0.1, ::1 or localhost are
 * skipped.
 */
public class HostsFilterInputStreamReader implements IPFilterInputStreamReader {
  private final BufferedReader br;
  private final InputStream is;
  private int bytesRead;

  /**
   * Opens the file for reading with the platform default charset.
   *
   * @param uncompressedFile the plain-text block list, already gunzipped or unzipped
   */
  public HostsFilterInputStreamReader(File uncompressedFile) {
    InputStream tempIs = null;
    try {
      tempIs = new FileInputStream(uncompressedFile);
    } catch (FileNotFoundException e) {
      e.printStackTrace();
    }
    this.is = tempIs;
    this.br = new BufferedReader(new InputStreamReader(is));
    this.bytesRead = 0;
  }

  @Override
  public IPRange readLine() {
    try {
      String line;
      while ((line = br.readLine()) != null) {
        bytesRead += line.length();
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
          continue;
        }
        String[] tokens = line.split("\\s+");
        if (tokens.length < 2) {
          continue;
        }
        String ip = tokens[0];
        String domain = tokens[1];
        if ("127.0.0.1".equals(ip) || "::1".equals(ip) || "localhost".equalsIgnoreCase(ip)) {
          continue;
        }
        return new IPRange(domain, ip, ip);
      }
    } catch (IOException e) {
      e.printStackTrace();
    }
    return null;
  }

  @Override
  public int bytesRead() {
    return bytesRead;
  }

  @Override
  public int available() {
    try {
      return is.available();
    } catch (IOException e) {
      e.printStackTrace();
      return -1;
    }
  }

  @Override
  public void close() {
    try {
      is.close();
      br.close();
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }
}
