package com.limegroup.gnutella.gui.shell;

import java.io.IOException;
import org.limewire.util.SystemUtils;

/**
 * Windows registry registration of FrostWire as handler of the legacy {@code Magnet Handlers}
 * protocol, under {@code HKEY_CURRENT_USER/SOFTWARE/Magnet/Handlers/<program>}, as the original
 * magnet specification used. The registry calls block.
 */
public class WindowsMagnetHandlerAssociation extends WindowsAssociation {
  private static final String HKCU = "HKEY_CURRENT_USER";
  private static final String HANDLER = "SOFTWARE\\Magnet\\Handlers\\";
  private final String program;

  /**
   * Creates the association.
   *
   * @param program the key name of the handler under {@code Magnet/Handlers}, also its description
   * @param executable the path of the program to launch
   */
  public WindowsMagnetHandlerAssociation(String program, String executable) {
    super(executable);
    this.program = program;
  }

  /**
   * Reads the {@code ShellExecute} value of the handler key and extracts the program path from it.
   *
   * @return the registered program path, or an empty string when none is registered
   * @throws IOException if the registry cannot be read
   */
  protected String get() throws IOException {
    return parsePath(SystemUtils.registryReadText(HKCU, HANDLER + program, "ShellExecute"));
  }

  /**
   * Writes the handler key under {@code HKEY_CURRENT_USER}: default value, {@code DefaultIcon},
   * {@code Description}, {@code kt}, {@code ShellExecute} (the program followed by {@code "%URL"})
   * and the {@code urn:sha1} under the {@code Type} subkey value.
   */
  public void register() {
    /*
     * Create the following Registry keys and values:
     *
     * Root                Key          Variable      Value
     * ------------------  -----------  ------------  ---------------------------------------------
     * HKEY_LOCAL_MACHINE  SOFTWARE
     *                      Magnet
     *                       Handlers
     *                        program                program
     *                                  DefaultIcon   executable,0
     *                                  Description   program
     *                                  kt            0
     *                                  ShellExecute  program "%URL"
     *                         Type
     *                                  urn:sha1      0
     */
    SystemUtils.registryWriteText(HKCU, HANDLER + program, "", program);
    SystemUtils.registryWriteText(
        HKCU, HANDLER + program, "DefaultIcon", "\"" + executable + "\",0");
    SystemUtils.registryWriteText(HKCU, HANDLER + program, "Description", program);
    SystemUtils.registryWriteNumber(HKCU, HANDLER + program, "kt", 0);
    SystemUtils.registryWriteText(
        HKCU, HANDLER + program, "ShellExecute", "\"" + executable + "\" \"%URL\"");
    SystemUtils.registryWriteNumber(HKCU, HANDLER + program + "\\Type", "urn:sha1", 0);
  }

  /** Deletes the whole handler key of this program. */
  public void unregister() {
    SystemUtils.registryDelete(HKCU, HANDLER + program);
  }
}
