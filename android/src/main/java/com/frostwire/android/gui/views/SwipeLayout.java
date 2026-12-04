/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.gui.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.GestureDetector.SimpleOnGestureListener;
import android.view.MotionEvent;
import android.widget.LinearLayout;

/**
 * Vertical layout that detects horizontal swipes (flings) anywhere over it and reports them to an
 * {@link OnSwipeListener}, while still dispatching the touch events to its children. A swipe is
 * mostly horizontal, longer than 100 pixels and faster than 100 pixels per second; a swipe to the
 * right that starts within the first 70 pixels of the left edge is ignored, so it does not clash
 * with the navigation drawer's edge gesture. Exceptions thrown while dispatching touches are
 * swallowed (the event is reported as not handled).
 *
 * @author gubatron
 * @author aldenml
 */
public class SwipeLayout extends LinearLayout {

  private static final float DELTA_THRESHOLD = 100;
  private static final float VELOCITY_THRESHOLD = 100;

  private static final float LEFT_MARGIN = 70;

  private GestureDetector detector;
  private OnSwipeListener listener;

  /**
   * Creates the layout from code.
   *
   * @param context the context
   */
  public SwipeLayout(Context context) {
    this(context, null);
  }

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public SwipeLayout(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent ev) {
    if (detector == null) {
      detector =
          new GestureDetector(
              getContext(),
              new SwipeGestureAdapter() {
                @Override
                public void onSwipeLeft() {
                  if (listener != null) {
                    listener.onSwipeLeft();
                  }
                }

                @Override
                public void onSwipeRight() {
                  if (listener != null) {
                    listener.onSwipeRight();
                  }
                }
              });
    }

    try {
      return (detector != null && detector.onTouchEvent(ev)) || super.dispatchTouchEvent(ev);
    } catch (Throwable t) {
      return false;
    }
  }

  /** Returns the swipe listener, or null if none was set. */
  public OnSwipeListener getOnSwipeListener() {
    return listener;
  }

  /**
   * Sets the listener told about horizontal swipes.
   *
   * @param listener the listener, or null for none
   */
  public void setOnSwipeListener(OnSwipeListener listener) {
    this.listener = listener;
  }

  /**
   * Gesture listener that turns a fling into {@link #onSwipeLeft()} or {@link #onSwipeRight()}
   * using the thresholds described in {@link SwipeLayout}. The fling handler is final; subclasses
   * only override the two swipe callbacks.
   */
  public static class SwipeGestureAdapter extends SimpleOnGestureListener {

    private MotionEvent lastOnDownEvent = null;

    /** Creates the adapter. */
    public SwipeGestureAdapter() {}

    @Override
    public boolean onDown(MotionEvent e) {
      lastOnDownEvent = e;
      return false;
    }

    @Override
    public final boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
      if (e1 == null) {
        e1 = lastOnDownEvent;
      }
      if (e1 == null || e2 == null) {
        return false;
      }

      float dx = e2.getX() - e1.getX();
      float dy = e2.getY() - e1.getY();

      if (Math.abs(dx) > Math.abs(dy)) {
        if (Math.abs(dx) > DELTA_THRESHOLD && Math.abs(velocityX) > VELOCITY_THRESHOLD) {
          if (dx > 0) {
            if (e1.getX() >= LEFT_MARGIN) {
              onSwipeRight();
            }
          } else {
            onSwipeLeft();
          }
        }
      }

      return false;
    }

    /** Called when the user swiped to the left. Does nothing by default. */
    public void onSwipeLeft() {}

    /**
     * Called when the user swiped to the right, away from the left edge strip. Does nothing by
     * default.
     */
    public void onSwipeRight() {}
  }

  /** Listener of horizontal swipes on a {@link SwipeLayout}. */
  public interface OnSwipeListener {

    /** Called when the user swiped from right to left. */
    void onSwipeLeft();

    /**
     * Called when the user swiped from left to right, starting at least 70 pixels from the left
     * edge.
     */
    void onSwipeRight();
  }
}
