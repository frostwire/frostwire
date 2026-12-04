package com.limegroup.gnutella.gui.bugs;

/**
 * Unchecked exception that {@code DeadlockSupport} creates, with the stack trace of the first
 * deadlocked thread, to report a detected deadlock through {@code DeadlockBugManager}.
 */
public class DeadlockException extends RuntimeException {
  /** Creates the exception without a message. */
  public DeadlockException() {}
}
