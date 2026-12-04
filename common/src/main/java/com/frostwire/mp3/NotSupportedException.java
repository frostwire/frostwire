package com.frostwire.mp3;

/**
 * Thrown when an operation is not implemented for a kind of data, for example packing an obsolete
 * (ID3v2.2) frame back into bytes.
 */
public class NotSupportedException extends BaseException {

  /** Creates an exception with no message and no cause. */
  public NotSupportedException() {
    super();
  }

  /**
   * Creates an exception with a message.
   *
   * @param message what is not supported; may be null
   */
  public NotSupportedException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a message and the failure behind it.
   *
   * @param message what is not supported; may be null
   * @param cause the underlying failure; may be null
   */
  public NotSupportedException(String message, Throwable cause) {
    super(message, cause);
  }
}
