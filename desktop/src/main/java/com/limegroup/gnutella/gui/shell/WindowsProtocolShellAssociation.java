package com.limegroup.gnutella.gui.shell;

import java.io.IOException;
import org.limewire.util.SystemUtils;

/**
 * A registration in the Windows Registry that sets a program as the default viewer for a custom Web
 * link protocol.
 */
public class WindowsProtocolShellAssociation extends WindowsAssociation {
  private static final String HKCU = "HKEY_CURRENT_USER";
  private final String protocol;
  private final String name;

  /**
   * Make a new WindowsProtocolShellAssociation, specifying the program and protocol it will check
   * for and set.
   *
   * @param protocol The protocol without punctuation
   * @param name The common name of the protocol
   */
  public WindowsProtocolShellAssociation(String executable, String protocol, String name) {
    super(executable);
    this.protocol = "Software\\Classes\\" + protocol;
    this.name = name;
  }

  /**
   * Reads the {@code shell\open\command} of the protocol key and extracts the program path from it.
   *
   * @return the registered program path, or an empty string when none is registered
   * @throws IOException if the registry cannot be read
   */
  protected String get() throws IOException {
    String command = SystemUtils.registryReadText(HKCU, protocol + "\\shell\\open\\command", "");
    return parsePath(command);
  }

  /**
   * Registers the program for the protocol under {@code
   * HKEY_CURRENT_USER\Software\Classes\<protocol>}: the {@code URL:<name>} default value, {@code
   * URL Protocol}, {@code DefaultIcon} and the {@code shell\open\command}, which runs the program
   * with {@code "%1"}.
   */
  public void register() {

    /*
     * Create the following Registry keys and values:
     *
     * Root                Key           Variable      Value
     * ------------------  ------------  ------------  ---------------------------------------------
     * HKEY_CLASSES_ROOT   protocol                      URL:name
     *                                   URL Protocol
     *                      DefaultIcon                executable,0
     *                      shell
     *                       open
     *                        command                  executable "%1"
     */
    SystemUtils.registryWriteText(
        HKCU, protocol, "", "URL:" + name); // Changed for testing purposes only
    SystemUtils.registryWriteText(HKCU, protocol, "URL Protocol", "");
    SystemUtils.registryWriteText(
        HKCU,
        protocol + "\\DefaultIcon",
        "",
        "\""
            + executable
            + "\",0"); // FTA: Once the file is associated, Here we can change the icon to a better
    // one
    SystemUtils.registryWriteText(
        HKCU, protocol + "\\shell\\open\\command", "", "\"" + executable + "\" \"%1\"");
  }

  /** Deletes the protocol key under {@code HKEY_CURRENT_USER\Software\Classes}. */
  public void unregister() {
    SystemUtils.registryDelete(HKCU, protocol);
  }
}
