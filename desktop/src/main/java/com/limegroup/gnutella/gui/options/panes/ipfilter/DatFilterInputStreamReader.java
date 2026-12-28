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

import com.frostwire.regex.Matcher;
import com.frostwire.regex.Pattern;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Reads eMule {@code ipfilter.dat} lists, where a line looks like {@code 001.002.003.004 -
 * 001.002.003.255 , 000 , description}, falling back to the P2P {@code name:start-end} form.
 * Leading zeros in the addresses are stripped. Blank lines and lines starting with {@code #} are
 * skipped.
 */
public class DatFilterInputStreamReader implements IPFilterInputStreamReader {
  private static final Pattern P2P_LINE_PATTERN =
      Pattern.compile("(.*)\\:(.*)\\-(.*)$", java.util.regex.Pattern.COMMENTS);

  /** eMule ipfilter.dat line: `001.002.003.004 - 001.002.003.255 , 000 , description`. */
  private static final Pattern EMULE_LINE_PATTERN =
      Pattern.compile(
          "^(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})\\s*-\\s*(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})\\s*(?:,\\s*\\d*\\s*(?:,(.*))?)?$");

  private final BufferedReader br;
  private InputStream is;
  private int bytesRead;

  /**
   * Opens the file for reading with the platform default charset.
   *
   * @param uncompressedFile the plain-text block list, already gunzipped or unzipped
   */
  public DatFilterInputStreamReader(File uncompressedFile) {
    try {
      this.is = new FileInputStream(uncompressedFile);
    } catch (FileNotFoundException e) {
      e.printStackTrace();
    }
    br = new BufferedReader(new InputStreamReader(is));
    bytesRead = 0;
  }

  @Override
  public IPRange readLine() {
    try {
      String line;
      while ((line = br.readLine()) != null) {
        bytesRead += line.length();
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) {
          continue;
        }
        Matcher emule = EMULE_LINE_PATTERN.matcher(line);
        if (emule.find()) {
          String description = emule.group(3) == null ? "" : emule.group(3).trim();
          return new IPRange(
              description,
              IPFilterRangeValidator.withoutLeadingZeros(emule.group(1)),
              IPFilterRangeValidator.withoutLeadingZeros(emule.group(2)));
        }
        Matcher matcher = P2P_LINE_PATTERN.matcher(line);
        if (matcher.find()) {
          return new IPRange(matcher.group(1), matcher.group(2), matcher.group(3));
        }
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
  public void close() {
    try {
      is.close();
      br.close();
    } catch (Throwable t) {
      t.printStackTrace();
    }
  }
}
