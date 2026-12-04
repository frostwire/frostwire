package com.frostwire.mp3;

/**
 * Thrown when tag or frame bytes are present but malformed: truncated, a length that runs past the
 * buffer, a bad text encoding byte or a missing terminator.
 */
public class InvalidDataException extends BaseException {

  /** Creates an exception with no message and no cause. */
  public InvalidDataException() {
    super();
  }

  /**
   * Creates an exception with a message.
   *
   * @param message what is wrong with the data; may be null
   */
  public InvalidDataException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a message and the failure behind it.
   *
   * @param message what is wrong with the data; may be null
   * @param cause the underlying failure, often an {@link ArrayIndexOutOfBoundsException} from a
   *     truncated buffer; may be null
   */
  public InvalidDataException(String message, Throwable cause) {
    super(message, cause);
  }
}
