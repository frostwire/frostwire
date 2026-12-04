package com.frostwire.mp3;

/**
 * An {@code int} holder that can be changed in place, used by {@link Mp3File} to count values in a
 * map without boxing a new {@link Integer} on each update. Not thread-safe.
 */
public class MutableInteger {
  private int value;

  /**
   * Creates a holder.
   *
   * @param value the initial value
   */
  public MutableInteger(int value) {
    this.value = value;
  }

  /** Adds one to the value. */
  public void increment() {
    value++;
  }

  /** Returns the current value. */
  public int getValue() {
    return value;
  }

  /**
   * Replaces the value.
   *
   * @param value the new value
   */
  public void setValue(int value) {
    this.value = value;
  }

  /** Two instances are equal when they hold the same {@code int} value. */
  public boolean equals(Object obj) {
    if (!(obj instanceof MutableInteger)) return false;
    if (super.equals(obj)) return true;
    MutableInteger other = (MutableInteger) obj;
    return value == other.value;
  }

  @Override
  public int hashCode() {
    return Integer.hashCode(value);
  }
}
