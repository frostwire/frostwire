/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.util;

import com.frostwire.util.Logger;
import com.sun.jna.Function;
import com.sun.jna.Memory;

/**
 * Asks Windows for the user's Documents folder through JNA. The call in SystemUtilities.dll could
 * not return letters that the language of the system does not have.
 */
final class WindowsDocumentsFolder {
  private static final Logger LOG = Logger.getLogger(WindowsDocumentsFolder.class);
  private static final int CSIDL_PERSONAL = 5;
  private static final int MAX_PATH = 260; // letters, with the zero at the end
  private static final int S_OK = 0;

  private WindowsDocumentsFolder() {}

  /** Returns its path, or null if there is none or Windows can't be asked. */
  static String path() {
    try {
      Memory path = new Memory(2L * MAX_PATH);
      int result =
          Function.getFunction("shell32", "SHGetFolderPathW", Function.ALT_CONVENTION)
              .invokeInt(new Object[] {null, CSIDL_PERSONAL, null, 0, path});
      if (result == S_OK) {
        return path.getWideString(0);
      }
      LOG.warn("Windows has no Documents folder: " + Integer.toHexString(result));
    } catch (
        Error e) { // not only LinkageError: JNA throws a plain one for a DLL of another version
      LOG.warn("Can't ask Windows for the Documents folder", e);
    }
    return null;
  }
}
