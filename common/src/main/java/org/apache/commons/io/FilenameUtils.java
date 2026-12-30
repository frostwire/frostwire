/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.commons.io;

import com.frostwire.util.StringUtils;
import java.io.File;
import java.util.Arrays;

/**
 * General filename and filepath manipulation utilities.
 *
 * <p>When dealing with filenames you can hit problems when moving from a Windows based development
 * machine to a Unix based production machine. This class aims to help avoid those problems.
 *
 * <p><b>NOTE</b>: You may be able to avoid using this class entirely simply by using JDK {@link
 * java.io.File File} objects and the two argument constructor {@link
 * java.io.File#File(java.io.File, java.lang.String) File(File,String)}.
 *
 * <p>Most methods on this class are designed to work the same on both Unix and Windows. Those that
 * don't include 'System', 'Unix' or 'Windows' in their name.
 *
 * <p>Most methods recognise both separators (forward and back), and both sets of prefixes. See the
 * javadoc of each method for details.
 *
 * <p>This class defines six components within a filename (example C:\dev\project\file.txt):
 *
 * <ul>
 *   <li>the prefix - C:\
 *   <li>the path - dev\project\
 *   <li>the full path - C:\dev\project\
 *   <li>the name - file.txt
 *   <li>the base name - file
 *   <li>the extension - txt
 * </ul>
 *
 * Note that this class works best if directory filenames end with a separator. If you omit the last
 * separator, it is impossible to determine if the filename corresponds to a file or a directory. As
 * a result, we have chosen to say it corresponds to a file.
 *
 * <p>This class only supports Unix and Windows style names. Prefixes are matched as follows:
 *
 * <pre>
 * Windows:
 * a\b\c.txt           --> ""          --> relative
 * \a\b\c.txt          --> "\"         --> current drive absolute
 * C:a\b\c.txt         --> "C:"        --> drive relative
 * C:\a\b\c.txt        --> "C:\"       --> absolute
 * \\server\a\b\c.txt  --> "\\server\" --> UNC
 *
 * Unix:
 * a/b/c.txt           --> ""          --> relative
 * /a/b/c.txt          --> "/"         --> absolute
 * ~/a/b/c.txt         --> "~/"        --> current user
 * ~                   --> "~/"        --> current user (slash added)
 * ~user/a/b/c.txt     --> "~user/"    --> named user
 * ~user               --> "~user/"    --> named user (slash added)
 * </pre>
 *
 * Both prefix styles are matched always, irrespective of the machine that you are currently running
 * on.
 *
 * <p>Origin of code: Excalibur, Alexandria, Tomcat, Commons-Utils.
 *
 * @version $Id: FilenameUtils.java 1307462 2012-03-30 15:13:11Z ggregory $
 * @since 1.1
 */
public class FilenameUtils {
  /**
   * The extension separator character.
   *
   * @since 1.4
   */
  public static final char EXTENSION_SEPARATOR = '.';

  /** The Unix separator character. */
  private static final char UNIX_SEPARATOR = '/';

  /** The Windows separator character. */
  private static final char WINDOWS_SEPARATOR = '\\';

  /** The system separator character. */
  private static final char SYSTEM_SEPARATOR = File.separatorChar;

  /** Instances should NOT be constructed in standard programming. */
  public FilenameUtils() {
    super();
  }

  // -----------------------------------------------------------------------

  /**
   * Determines if Windows file system is in use.
   *
   * @return true if the system is Windows
   */
  static boolean isSystemWindows() {
    return SYSTEM_SEPARATOR == WINDOWS_SEPARATOR;
  }

  // -----------------------------------------------------------------------

  /**
   * Checks if the character is a separator.
   *
   * @param ch the character to check
   * @return true if it is a separator character
   */
  private static boolean isSeparator(char ch) {
    return ch == UNIX_SEPARATOR || ch == WINDOWS_SEPARATOR;
  }

  static final int[] illegalChars = {
    34, 60, 62, 124, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21,
    22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 58, 42, 63, 92, 47
  };

  static {
    Arrays.sort(illegalChars);
  }

  /**
   * Removes every character that is illegal in Windows file names (see the {@code illegalChars}
   * table of this class) from the name; the remaining characters keep their order.
   *
   * @param badFileName the file name (not a path) to clean; must not be null
   * @return the name without illegal characters, possibly empty
   */
  public static String cleanWindowsIllegalFileNameChars(String badFileName) {
    StringBuilder cleanName = new StringBuilder();
    for (int i = 0; i < badFileName.length(); i++) {
      int c = (int) badFileName.charAt(i);
      if (Arrays.binarySearch(illegalChars, c) < 0) {
        cleanName.append((char) c);
      }
    }
    return cleanName.toString();
  }

  /**
   * Makes sure the given file name is cleaned up of any illegal characters, double spaces and
   * unicode characters that might prevent libtorrent from creating torrents or http downloads from
   * being written to disk (especially in Windows)
   */
  public static String sanitizeFilename(String filename) {
    String withoutInvalidChars = cleanWindowsIllegalFileNameChars(filename);
    String withoutUnicodeChars = StringUtils.removeUnicodeCharacters(withoutInvalidChars);
    return StringUtils.removeDoubleSpaces(withoutUnicodeChars);
  }

  // -----------------------------------------------------------------------

  /**
   * Returns the length of the filename prefix, such as <code>C:/</code> or <code>~/</code>.
   *
   * <p>This method will handle a file in either Unix or Windows format.
   *
   * <p>The prefix length includes the first slash in the full filename if applicable. Thus, it is
   * possible that the length returned is greater than the length of the input string.
   *
   * <pre>
   * Windows:
   * a\b\c.txt           --> ""          --> relative
   * \a\b\c.txt          --> "\"         --> current drive absolute
   * C:a\b\c.txt         --> "C:"        --> drive relative
   * C:\a\b\c.txt        --> "C:\"       --> absolute
   * \\server\a\b\c.txt  --> "\\server\" --> UNC
   *
   * Unix:
   * a/b/c.txt           --> ""          --> relative
   * /a/b/c.txt          --> "/"         --> absolute
   * ~/a/b/c.txt         --> "~/"        --> current user
   * ~                   --> "~/"        --> current user (slash added)
   * ~user/a/b/c.txt     --> "~user/"    --> named user
   * ~user               --> "~user/"    --> named user (slash added)
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on. ie.
   * both Unix and Windows prefixes are matched regardless.
   *
   * @param filename the filename to find the prefix in, null returns -1
   * @return the length of the prefix, -1 if invalid or null
   */
  public static int getPrefixLength(String filename) {
    if (filename == null) {
      return -1;
    }
    int len = filename.length();
    if (len == 0) {
      return 0;
    }
    char ch0 = filename.charAt(0);
    if (ch0 == ':') {
      return -1;
    }
    if (len == 1) {
      if (ch0 == '~') {
        return 2; // return a length greater than the input
      }
      return isSeparator(ch0) ? 1 : 0;
    } else {
      if (ch0 == '~') {
        int posUnix = filename.indexOf(UNIX_SEPARATOR, 1);
        int posWin = filename.indexOf(WINDOWS_SEPARATOR, 1);
        if (posUnix == -1 && posWin == -1) {
          return len + 1; // return a length greater than the input
        }
        posUnix = posUnix == -1 ? posWin : posUnix;
        posWin = posWin == -1 ? posUnix : posWin;
        return Math.min(posUnix, posWin) + 1;
      }
      char ch1 = filename.charAt(1);
      if (ch1 == ':') {
        ch0 = Character.toUpperCase(ch0);
        if (ch0 >= 'A' && ch0 <= 'Z') {
          if (len == 2 || !isSeparator(filename.charAt(2))) {
            return 2;
          }
          return 3;
        }
        return -1;
      } else if (isSeparator(ch0) && isSeparator(ch1)) {
        int posUnix = filename.indexOf(UNIX_SEPARATOR, 2);
        int posWin = filename.indexOf(WINDOWS_SEPARATOR, 2);
        if (posUnix == -1 && posWin == -1 || posUnix == 2 || posWin == 2) {
          return -1;
        }
        posUnix = posUnix == -1 ? posWin : posUnix;
        posWin = posWin == -1 ? posUnix : posWin;
        return Math.min(posUnix, posWin) + 1;
      } else {
        return isSeparator(ch0) ? 1 : 0;
      }
    }
  }

  /**
   * Returns the index of the last directory separator character.
   *
   * <p>This method will handle a file in either Unix or Windows format. The position of the last
   * forward or backslash is returned.
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to find the last path separator in, null returns -1
   * @return the index of the last separator character, or -1 if there is no such character
   */
  public static int indexOfLastSeparator(String filename) {
    if (filename == null) {
      return -1;
    }
    int lastUnixPos = filename.lastIndexOf(UNIX_SEPARATOR);
    int lastWindowsPos = filename.lastIndexOf(WINDOWS_SEPARATOR);
    return Math.max(lastUnixPos, lastWindowsPos);
  }

  /**
   * Returns the index of the last extension separator character, which is a dot.
   *
   * <p>This method also checks that there is no directory separator after the last dot. To do this
   * it uses {@link #indexOfLastSeparator(String)} which will handle a file in either Unix or
   * Windows format.
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to find the last path separator in, null returns -1
   * @return the index of the last separator character, or -1 if there is no such character
   */
  public static int indexOfExtension(String filename) {
    if (filename == null) {
      return -1;
    }
    int extensionPos = filename.lastIndexOf(EXTENSION_SEPARATOR);
    int lastSeparator = indexOfLastSeparator(filename);
    return lastSeparator > extensionPos ? -1 : extensionPos;
  }

  /**
   * Gets the path from a full filename, which excludes the prefix.
   *
   * <p>This method will handle a file in either Unix or Windows format. The method is entirely text
   * based, and returns the text before and including the last forward or backslash.
   *
   * <pre>
   * C:\a\b\c.txt --> a\b\
   * ~/a/b/c.txt  --> a/b/
   * a.txt        --> ""
   * a/b/c        --> a/b/
   * a/b/c/       --> a/b/c/
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * <p>This method drops the prefix from the result.
   *
   * @param filename the filename to query, null returns null
   * @return the path of the file, an empty string if none exists, null if invalid
   */
  public static String getPath(String filename) {
    return doGetPath(filename, 1);
  }

  /**
   * Does the work of getting the path.
   *
   * @param filename the filename
   * @param separatorAdd 0 to omit the end separator, 1 to return it
   * @return the path
   */
  private static String doGetPath(String filename, int separatorAdd) {
    if (filename == null) {
      return null;
    }
    int prefix = getPrefixLength(filename);
    if (prefix < 0) {
      return null;
    }
    int index = indexOfLastSeparator(filename);
    int endIndex = index + separatorAdd;
    if (prefix >= filename.length() || index < 0 || prefix >= endIndex) {
      return "";
    }
    return filename.substring(prefix, endIndex);
  }

  /**
   * Gets the name minus the path from a full filename.
   *
   * <p>This method will handle a file in either Unix or Windows format. The text after the last
   * forward or backslash is returned.
   *
   * <pre>
   * a/b/c.txt --> c.txt
   * a.txt     --> a.txt
   * a/b/c     --> c
   * a/b/c/    --> ""
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to query, null returns null
   * @return the name of the file without the path, or an empty string if none exists
   */
  public static String getName(String filename) {
    if (filename == null) {
      return null;
    }
    int index = indexOfLastSeparator(filename);
    return filename.substring(index + 1);
  }

  /**
   * Gets the base name, minus the full path and extension, from a full filename.
   *
   * <p>This method will handle a file in either Unix or Windows format. The text after the last
   * forward or backslash and before the last dot is returned.
   *
   * <pre>
   * a/b/c.txt --> c
   * a.txt     --> a
   * a/b/c     --> c
   * a/b/c/    --> ""
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to query, null returns null
   * @return the name of the file without the path, or an empty string if none exists
   */
  public static String getBaseName(String filename) {
    return removeExtension(getName(filename));
  }

  /**
   * Gets the extension of a filename.
   *
   * <p>This method returns the textual part of the filename after the last dot. There must be no
   * directory separator after the dot.
   *
   * <pre>
   * foo.txt      --> "txt"
   * a/b/c.jpg    --> "jpg"
   * a/b.txt/c    --> ""
   * a/b/c        --> ""
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to retrieve the extension of.
   * @return the extension of the file or an empty string if none exists or {@code null} if the
   *     filename is {@code null}.
   */
  public static String getExtension(String filename) {
    if (filename == null) {
      return null;
    }
    int index = indexOfExtension(filename);
    if (index == -1) {
      return "";
    } else {
      return filename.substring(index + 1);
    }
  }

  // -----------------------------------------------------------------------

  /**
   * Removes the extension from a filename.
   *
   * <p>This method returns the textual part of the filename before the last dot. There must be no
   * directory separator after the dot.
   *
   * <pre>
   * foo.txt    --> foo
   * a\b\c.jpg  --> a\b\c
   * a\b\c      --> a\b\c
   * a.b\c      --> a.b\c
   * </pre>
   *
   * <p>The output will be the same irrespective of the machine that the code is running on.
   *
   * @param filename the filename to query, null returns null
   * @return the filename minus the extension
   */
  public static String removeExtension(String filename) {
    if (filename == null) {
      return null;
    }
    int index = indexOfExtension(filename);
    if (index == -1) {
      return filename;
    } else {
      return filename.substring(0, index);
    }
  }
}
