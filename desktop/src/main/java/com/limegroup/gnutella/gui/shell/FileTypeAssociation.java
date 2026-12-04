package com.limegroup.gnutella.gui.shell;

import com.frostwire.util.Logger;
import com.frostwire.util.filetypes.*;
import org.limewire.util.SystemUtils;

/**
 * Makes FrostWire the default handler of a file type (by extension and MIME type) through the
 * {@code com.frostwire.util.filetypes} association service. Instances are created by {@code
 * FrostAssociations} for {@code .torrent} files. Registration touches the OS registry or shell
 * database and can be slow, so call these methods off the EDT.
 */
public class FileTypeAssociation implements ShellAssociation {
  private static final Logger LOG = Logger.getLogger(FileTypeAssociation.class);
  private static final AssociationService SERVICE = new AssociationService();
  private final String extension;
  private final String mimeType;
  private final String executable;
  private final String verb;
  private final Association association = new Association();

  /**
   * Describes the association; nothing is registered until {@link #register()}.
   *
   * @param extension the file extension without a dot, for example {@code torrent}
   * @param mimeType the MIME type of the files
   * @param executable the command line that opens a file, for example the program path and {@code
   *     "%1"} on Windows
   * @param verb the shell verb to register, for example {@code open}
   * @param description the name of the file type shown by the OS
   * @param iconPath the icon file for the file type; may be null for none
   */
  public FileTypeAssociation(
      String extension,
      String mimeType,
      String executable,
      String verb,
      String description,
      String iconPath) {
    this.extension = extension;
    this.mimeType = mimeType;
    this.executable = executable;
    this.verb = verb;
    Action action = new Action(verb, executable);
    association.addAction(action);
    association.addFileExtension(extension);
    association.setMimeType(mimeType);
    association.setName(description); // only used on unix
    association.setDescription(description);
    if (iconPath != null) // don't chance passing null to jdic
    association.setIconFileName(iconPath);
  }

  /**
   * Returns true when no program handles this file type, so FrostWire can take it over without
   * displacing another program. Also true when the association service fails to answer for lack of
   * a consistent registry, so our entry gets inserted.
   *
   * @return true if the type is free to be registered
   */
  public boolean isAvailable() {
    try {
      // if no association at all, then it is available
      Association f = SERVICE.getFileExtensionAssociation(extension);
      if (f != null && f == SERVICE.getMimeTypeAssociation(mimeType)) return true;
    } catch (IllegalArgumentException iae) {
      // SEE: LWC-1170
      // If JDIC bails on us, the registry might be a little confused...
      // so let's fix it by inserting ours.
      LOG.warn("Can't check availability!", iae);
      return true;
    }
    // still check for a default handler.
    String extHandler = SystemUtils.getDefaultExtensionHandler(extension);
    return ("".equals(extHandler) && "".equals(SystemUtils.getDefaultMimeHandler(mimeType)));
  }

  /**
   * Returns whether FrostWire currently handles this file type: the registered action for the verb
   * runs our executable, or our executable is both the default extension handler and the default
   * MIME handler. False when the association service fails to answer.
   *
   * @return true if FrostWire is the handler
   */
  public boolean isRegistered() {
    Association f;
    try {
      f = SERVICE.getFileExtensionAssociation(extension);
    } catch (IllegalArgumentException iae) {
      // SEE: LWC-1170
      LOG.warn("Can't check registration!", iae);
      return false;
    }
    if (f == null) return false;
    Action open = f.getActionByVerb(verb);
    if (open == null) return false;
    if (executable.equals(open.getCommand())) return true;
    return executable.equals(SystemUtils.getDefaultExtensionHandler(extension))
        && executable.equals(SystemUtils.getDefaultMimeHandler(mimeType));
  }

  /**
   * Registers FrostWire for the user, flushing the shell icon cache afterwards. Failures, including
   * an association that already exists, are logged and not thrown.
   */
  public void register() {
    try {
      SERVICE.registerUserAssociation(association);
      SystemUtils.flushIconCache();
    } catch (AssociationAlreadyRegisteredException | RegisterFailedException ignore) {
      LOG.error("can't addRefreshListener", ignore);
    }
  }

  /**
   * Removes the user association found for the extension and the one found for the MIME-type
   * lookup, flushing the shell icon cache after each. Failures are logged and not thrown.
   */
  public void unregister() {
    try {
      forceUnregister(SERVICE.getFileExtensionAssociation(extension));
      forceUnregister(SERVICE.getMimeTypeAssociation(extension));
    } catch (IllegalArgumentException ignored) {
      // SEE: LWC-1170
      LOG.warn("Can't unregister!", ignored);
    }
  }

  private void forceUnregister(Association f) {
    if (f == null) return;
    try {
      SERVICE.unregisterUserAssociation(f);
      SystemUtils.flushIconCache();
    } catch (AssociationNotRegisteredException | RegisterFailedException ignore) {
      LOG.error("can't unregister", ignore);
    }
  }

  /** Returns the extension, MIME type, executable and verb separated by colons, for logging. */
  public String toString() {
    return extension + ":" + mimeType + ":" + executable + ":" + verb;
  }
}
