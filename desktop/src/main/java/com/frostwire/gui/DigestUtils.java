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

package com.frostwire.gui;

import java.io.*;
import java.math.BigInteger;
import java.security.MessageDigest;

/**
 * MD5 and SHA-256 helpers used to verify downloaded files against a published checksum. The digest
 * is a 32 character lowercase hexadecimal string.
 */
public class DigestUtils {
  /**
   * Returns true if the MD5 of the file corresponds to the given MD5 string. It works with
   * lowercase or uppercase, you don't need to worry about that.
   */
  public static boolean checkMD5(File f, String expectedMD5, DigestProgressListener listener) {
    if (isInvalidMD5(expectedMD5)) {
      return false;
    }
    String md5 = getMD5(f, listener);
    return compareMD5(md5, expectedMD5);
  }

  /**
   * Returns true when both strings are valid 32-digit hexadecimal MD5 values and equal, ignoring
   * case. A null or malformed argument makes the result false.
   *
   * @param md5a first checksum
   * @param md5b second checksum
   */
  public static boolean compareMD5(String md5a, String md5b) {
    if ((isInvalidMD5(md5a)) || (isInvalidMD5(md5b))) {
      return false;
    }
    return md5a.equalsIgnoreCase(md5b);
  }

  private static boolean isInvalidMD5(String md5) {
    if (md5 == null) {
      return true;
    }
    // Check length AND characters
    return !md5.matches("^[0-9A-Fa-f]{32}+$");
  }

  /**
   * Returns true when both strings are valid 64-digit hexadecimal SHA-256 values and equal,
   * ignoring case. A null or malformed argument makes the result false.
   *
   * @param a first checksum
   * @param b second checksum
   */
  public static boolean compareSHA256(String a, String b) {
    if (isInvalidSHA256(a) || isInvalidSHA256(b)) {
      return false;
    }
    return a.equalsIgnoreCase(b);
  }

  /** True when the string is not 64 hexadecimal digits. */
  public static boolean isInvalidSHA256(String sha256) {
    return sha256 == null || !sha256.matches("^[0-9A-Fa-f]{64}$");
  }

  /**
   * Computes the SHA-256 of a file, reading it fully; blocks for the duration of the read, so call
   * it off the EDT.
   *
   * @param f the file to digest
   * @return 64-character lowercase hex digest, or null if the file is missing or cannot be read
   */
  public static String getSHA256(File f) {
    try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
      MessageDigest m = MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) != -1) {
        m.update(buf, 0, n);
      }
      StringBuilder hex = new StringBuilder(64);
      for (byte b : m.digest()) {
        hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
      }
      return hex.toString();
    } catch (IOException | java.security.NoSuchAlgorithmException e) {
      return null;
    }
  }

  /**
   * Computes the MD5 of a file, reading it fully; blocks for the duration of the read, so call it
   * off the EDT.
   *
   * @param f the file to digest
   * @return 32-character lowercase hex digest, or null if the file is missing or cannot be read
   */
  public static String getMD5(File f) {
    return getMD5(f, null);
  }

  private static String getMD5(File f, DigestProgressListener listener) {
    try {
      return getMD5(new FileInputStream(f), f.length(), listener);
    } catch (FileNotFoundException e) {
      return null;
    }
  }

  private static String getMD5(InputStream is, long streamLength, DigestProgressListener listener) {
    try {
      MessageDigest m = MessageDigest.getInstance("MD5");
      byte[] buf = new byte[1024 * 4];
      int num_read;
      InputStream in = new BufferedInputStream(is);
      long total_read = 0;
      boolean stopped = false;
      while (!stopped && (num_read = in.read(buf)) != -1) {
        total_read += num_read;
        m.update(buf, 0, num_read);
        if (listener != null) {
          if (streamLength > 0) {
            int progressPercentage = (int) (total_read * 100 / streamLength);
            try {
              listener.onProgress(progressPercentage);
            } catch (Exception ignored) {
            }
          }
          if (listener.stopDigesting()) {
            stopped = true;
          }
        }
      }
      in.close();
      if (!stopped) {
        StringBuilder result = new StringBuilder(new BigInteger(1, m.digest()).toString(16));
        // pad with zeros if until it's 32 chars long.
        if (result.length() < 32) {
          int paddingSize = 32 - result.length();
          for (int i = 0; i < paddingSize; i++) {
            result.insert(0, "0");
          }
        }
        return result.toString();
      } else {
        return null;
      }
    } catch (Exception e) {
      return null;
    }
  }

  /** Callback for a long digest: reports progress and lets the caller abort. */
  public interface DigestProgressListener {
    /**
     * Called after each 4 KiB block that is read, only when the stream length is known. Exceptions
     * it throws are ignored.
     *
     * @param progressPercentage bytes read so far as a percentage of the file length (0 to 100)
     */
    void onProgress(int progressPercentage);

    /**
     * Polled after each block; returning true aborts the digest, which then yields no result
     * (null).
     *
     * @return true to stop digesting
     */
    boolean stopDigesting();
  }
}
