package com.frostwire.mp3;

/**
 * Thrown when a tag is recognised but cannot be handled: an ID3v2 major version other than 2, 3 or
 * 4, or unknown bits set in the header flags.
 */
public class UnsupportedTagException extends BaseException {

  /** Creates an exception with no message and no cause. */
  public UnsupportedTagException() {
    super();
  }

  /**
   * Creates an exception with a message.
   *
   * @param message why the tag is unsupported; may be null
   */
  public UnsupportedTagException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a message and the failure behind it.
   *
   * @param message why the tag is unsupported; may be null
   * @param cause the underlying failure; may be null
   */
  public UnsupportedTagException(String message, Throwable cause) {
    super(message, cause);
  }
}
