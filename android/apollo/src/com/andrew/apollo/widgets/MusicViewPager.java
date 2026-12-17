/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo.widgets;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import java.util.function.Consumer;

/**
 * {@link ViewPager} that does not crash when the finger it follows lifts without it noticing.
 *
 * <p>ViewPager remembers the id of one finger and looks it up in every event without checking that
 * it is still there. It misses the finger lifting when a list inside it holds the gesture, or
 * during a fake drag (the profile header moves the pages that way). The next event then crashed in
 * {@code MotionEvent.getX}. This class follows the same finger. When it is gone, the pager gets a
 * cancel and ignores the rest of the gesture; the pages inside still get their events, and the next
 * touch works as usual.
 */
public final class MusicViewPager extends ViewPager {
  private static final int NO_FINGER = -1;

  /** The pointer id ViewPager looks up, or {@link #NO_FINGER} to keep events away from it. */
  private int finger = NO_FINGER;

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public MusicViewPager(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      finger = event.getPointerId(0);
    } else if (isFakeDragging()) {
      // ViewPager would end its own drag here and drop the speed tracker the fake drag still
      // needs: endFakeDrag then failed and the pager ignored every swipe afterwards.
      finger = NO_FINGER;
      return false;
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      finger = NO_FINGER;
    } else if (finger == NO_FINGER) {
      return false;
    } else if (isFingerGone(event) || isFingerLifting(event)) {
      // ViewPager changes to another finger here only in some of its states, which are private.
      finger = NO_FINGER;
      sendCancel(event, super::onInterceptTouchEvent);
      return false;
    }
    return super.onInterceptTouchEvent(event);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      finger = event.getPointerId(0);
    } else if (action == MotionEvent.ACTION_CANCEL) {
      finger = NO_FINGER;
    } else if (finger == NO_FINGER) {
      return true;
    } else if (isFingerGone(event)) {
      finger = NO_FINGER;
      sendCancel(event, super::onTouchEvent);
      return true;
    } else if (action == MotionEvent.ACTION_UP) {
      finger = NO_FINGER;
    } else if (!ignoresTouches()) {
      // The same choices as ViewPager: the newest finger, then one that is left.
      if (action == MotionEvent.ACTION_POINTER_DOWN) {
        finger = event.getPointerId(event.getActionIndex());
      } else if (isFingerLifting(event)) {
        finger = event.getPointerId(event.getActionIndex() == 0 ? 1 : 0);
      }
    }
    return super.onTouchEvent(event);
  }

  private boolean ignoresTouches() {
    PagerAdapter adapter = getAdapter();
    return isFakeDragging() || adapter == null || adapter.getCount() == 0;
  }

  private boolean isFingerGone(MotionEvent event) {
    return event.findPointerIndex(finger) < 0;
  }

  private boolean isFingerLifting(MotionEvent event) {
    return event.getActionMasked() == MotionEvent.ACTION_POINTER_UP
        && event.getPointerId(event.getActionIndex()) == finger;
  }

  private static void sendCancel(MotionEvent event, Consumer<MotionEvent> receiver) {
    MotionEvent cancel = MotionEvent.obtain(event);
    cancel.setAction(MotionEvent.ACTION_CANCEL);
    receiver.accept(cancel);
    cancel.recycle();
  }
}
