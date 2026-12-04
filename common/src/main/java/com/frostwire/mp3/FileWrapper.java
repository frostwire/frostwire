package com.frostwire.mp3;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Snapshot of a file's name, length and modification time taken when the wrapper is created, used
 * as the base of {@link Mp3File}. The values do not follow later changes to the file on disk.
 */
public class FileWrapper {
  /**
   * The file on disk; set by the filename constructor, and never set by the protected no-argument
   * one.
   */
  protected File file;

  /**
   * Path as given to the constructor; {@code null} when created with the no-argument constructor.
   */
  protected String filename;

  /** Size of the file in bytes at construction time. */
  protected long length;

  /**
   * Modification time at construction time, in milliseconds since the epoch as {@link
   * java.io.File#lastModified()} reports it.
   */
  protected long lastModified;

  /**
   * For subclasses that fill in their own state; leaves the file, name, length and modification
   * time unset.
   */
  protected FileWrapper() {}

  /**
   * Wraps an existing, readable file and records its length and modification time.
   *
   * @param filename path of the file
   * @throws java.io.FileNotFoundException when the file does not exist
   * @throws IOException when the file is not readable
   */
  public FileWrapper(String filename) throws IOException {
    this.filename = filename;
    init();
    length = file.length();
    lastModified = file.lastModified();
  }

  private void init() throws IOException {
    file = new File(filename);
    if (!file.exists()) throw new FileNotFoundException("File not found " + filename);
    if (!file.canRead()) throw new IOException("File not readable");
  }

  /** Returns the path given to the constructor. */
  public String getFilename() {
    return filename;
  }

  /** Returns the file size in bytes as it was when the wrapper was created. */
  public long getLength() {
    return length;
  }

  /**
   * Returns the file's modification time, in milliseconds since the epoch, as it was when the
   * wrapper was created.
   */
  public long getLastModified() {
    return lastModified;
  }
}
