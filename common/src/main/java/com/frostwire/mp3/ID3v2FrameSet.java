package com.frostwire.mp3;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * All frames of a tag that share one frame ID. Most IDs occur once; others, such as {@code COMM} or
 * {@code APIC}, may repeat. Not thread-safe.
 */
public class ID3v2FrameSet {
  private String id;
  private ArrayList<ID3v2Frame> frames;

  /**
   * Creates an empty set.
   *
   * @param id the frame ID shared by the frames
   */
  public ID3v2FrameSet(String id) {
    this.id = id;
    frames = new ArrayList<ID3v2Frame>();
  }

  /** Returns the frame ID of this set. */
  public String getId() {
    return id;
  }

  /** Removes all frames from the set. */
  public void clear() {
    frames.clear();
  }

  /**
   * Appends a frame.
   *
   * @param frame a frame whose ID is expected to equal {@link #getId()}; not checked
   */
  public void addFrame(ID3v2Frame frame) {
    frames.add(frame);
  }

  /** Returns the frames in the order added or parsed; the live list, not a copy. */
  public List<ID3v2Frame> getFrames() {
    return frames;
  }

  @Override
  public String toString() {
    return this.id + ": " + frames.size();
  }

  /** Sets are equal when their IDs and frame lists are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2FrameSet)) return false;
    if (super.equals(obj)) return true;
    ID3v2FrameSet other = (ID3v2FrameSet) obj;
    if (id == null) {
      if (other.id != null) return false;
    } else if (other.id == null) return false;
    else if (!id.equals(other.id)) return false;
    if (frames == null) {
      if (other.frames != null) return false;
    } else if (other.frames == null) return false;
    else if (!frames.equals(other.frames)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, frames);
  }
}
