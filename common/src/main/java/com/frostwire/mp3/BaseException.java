package com.frostwire.mp3;

/**
 * Root of the checked exceptions the MP3 and ID3 tag code throws: {@link InvalidDataException},
 * {@link NoSuchTagException}, {@link NotSupportedException} and {@link UnsupportedTagException}.
 */
public class BaseException extends Exception {

  /** Creates an exception with no message and no cause. */
  public BaseException() {
    super();
  }

  /**
   * Creates an exception with a message.
   *
   * @param message what went wrong; may be null
   */
  public BaseException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a message and the exception that triggered it.
   *
   * @param message what went wrong; may be null
   * @param cause the underlying failure; may be null
   */
  public BaseException(String message, Throwable cause) {
    super(message, cause);
  }

  /**
   * Returns the class name and message of this exception and of every cause in its chain, for
   * logging.
   *
   * @return text of the form {@code [pkg.Class: message] caused by [pkg.Cause: message]}; the
   *     {@code : message} part is left out when a message is null or empty
   */
  public String getDetailedMessage() {
    Throwable t = this;
    StringBuilder s = new StringBuilder();
    while (true) {
      s.append('[');
      s.append(t.getClass().getName());
      if (t.getMessage() != null && t.getMessage().length() > 0) {
        s.append(": ");
        s.append(t.getMessage());
      }
      s.append(']');
      t = t.getCause();
      if (t != null) {
        s.append(" caused by ");
      } else {
        break;
      }
    }
    return s.toString();
  }
}
