package com.frostwire.mp3;

/**
 * Thrown when a buffer does not hold the tag being parsed: too short, or lacking the {@code ID3}
 * (ID3v2) or {@code TAG} (ID3v1) marker.
 */
public class NoSuchTagException extends BaseException {

  /** Creates an exception with no message and no cause. */
  public NoSuchTagException() {
    super();
  }

  /**
   * Creates an exception with a message.
   *
   * @param message why no tag was found; may be null
   */
  public NoSuchTagException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a message and the failure behind it.
   *
   * @param message why no tag was found; may be null
   * @param cause the underlying failure; may be null
   */
  public NoSuchTagException(String message, Throwable cause) {
    super(message, cause);
  }
}
