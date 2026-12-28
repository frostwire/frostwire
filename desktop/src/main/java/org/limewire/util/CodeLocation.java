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

package org.limewire.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;

/**
 * Finds the jar or class directory a class is running from.
 *
 * <p>Use this instead of {@code getProtectionDomain().getCodeSource().getLocation()}. The launchers
 * keep a class data sharing archive ({@code -XX:SharedArchiveFile}), and the JVM goes on using it
 * after FrostWire is moved to another folder. For a class that comes from the archive, that call
 * then answers with the folder the archive was written from, or with null once that folder is gone.
 * The URL of the class file always comes from the class path of this run.
 */
public final class CodeLocation {
  private CodeLocation() {}

  /**
   * Returns the jar or class directory the class was loaded from.
   *
   * @param type a class of the application
   * @return the jar file or the root of the class directory, or null when it is neither (a class of
   *     the JDK, or one made at run time)
   */
  public static Path of(Class<?> type) {
    String classFile = type.getName().replace('.', '/') + ".class";
    try {
      URL url = type.getResource("/" + classFile);
      return url == null ? null : fromClassUrl(url.toString(), classFile);
    } catch (URISyntaxException | RuntimeException e) {
      return null;
    }
  }

  /** The jar or class directory in the URL of a class file, or null when it is in neither. */
  static Path fromClassUrl(String url, String classFile) throws URISyntaxException {
    String inJar = "!/" + classFile;
    if (url.startsWith("jar:file:") && url.endsWith(inJar)) {
      return Path.of(new URI(url.substring("jar:".length(), url.length() - inJar.length())));
    }
    if (url.startsWith("file:") && url.endsWith("/" + classFile)) {
      return Path.of(new URI(url.substring(0, url.length() - classFile.length())));
    }
    return null;
  }
}
