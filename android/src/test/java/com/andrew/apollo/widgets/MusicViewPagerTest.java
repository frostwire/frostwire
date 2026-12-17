/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicViewPagerTest {
  private final ViewPager pager = new MusicViewPager(RuntimeEnvironment.getApplication(), null);
  private int lastAction = -1;
  private int state = ViewPager.SCROLL_STATE_IDLE;

  private void layout(boolean childHandlesTouch) {
    pager.addOnPageChangeListener(
        new ViewPager.SimpleOnPageChangeListener() {
          @Override
          public void onPageScrollStateChanged(int newState) {
            state = newState;
          }
        });
    pager.setAdapter(
        new PagerAdapter() {
          @Override
          public int getCount() {
            return 2;
          }

          @Override
          public boolean isViewFromObject(View view, Object object) {
            return view == object;
          }

          @Override
          public Object instantiateItem(ViewGroup parent, int position) {
            View child = new View(parent.getContext());
            child.setOnTouchListener(
                (view, event) -> {
                  lastAction = event.getActionMasked();
                  return childHandlesTouch;
                });
            parent.addView(child);
            return child;
          }
        });
    org.robolectric.Robolectric.buildActivity(android.app.Activity.class)
        .setup()
        .get()
        .setContentView(pager);
    int size = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
    pager.measure(size, size);
    pager.layout(0, 0, 400, 400);
  }

  private void send(int action, int... ids) {
    assertTrue(dispatch(action, 100, ids));
  }

  private boolean dispatch(int action, float x, int... ids) {
    MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[ids.length];
    MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.length];
    for (int i = 0; i < ids.length; i++) {
      properties[i] = new MotionEvent.PointerProperties();
      properties[i].id = ids[i];
      coords[i] = new MotionEvent.PointerCoords();
      coords[i].x = x + i;
      coords[i].y = 100;
    }
    MotionEvent event =
        MotionEvent.obtain(
            1,
            2,
            action,
            ids.length,
            properties,
            coords,
            0,
            0,
            1,
            1,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0);
    try {
      boolean handled = pager.dispatchTouchEvent(event);
      assertEquals(action, event.getAction());
      return handled;
    } finally {
      event.recycle();
    }
  }

  @Test
  public void eventWithoutTheFingerDoesNotCrashAndTheNextGestureWorks() {
    layout(true);
    send(MotionEvent.ACTION_DOWN, 0);
    dispatch(MotionEvent.ACTION_MOVE, 100, 1);
    send(MotionEvent.ACTION_DOWN, 3);
    send(MotionEvent.ACTION_UP, 3);
    assertEquals(MotionEvent.ACTION_UP, lastAction);
  }

  @Test
  public void losingTheFingerDuringASwipeReturnsToThePageAndTheNextSwipeWorks() {
    layout(false);
    send(MotionEvent.ACTION_DOWN, 0);
    dispatch(MotionEvent.ACTION_MOVE, 40, 0);
    dispatch(MotionEvent.ACTION_MOVE, 0, 0);
    assertEquals(ViewPager.SCROLL_STATE_DRAGGING, state);
    send(MotionEvent.ACTION_MOVE, 1);
    assertTrue(state != ViewPager.SCROLL_STATE_DRAGGING);
    send(MotionEvent.ACTION_UP, 1);
    assertEquals(0, pager.getCurrentItem());
    swipeToNextPage();
  }

  @Test
  public void swipeContinuesWithTheOtherFingerWhenTheFirstLifts() {
    layout(false);
    send(MotionEvent.ACTION_DOWN, 0);
    dispatch(MotionEvent.ACTION_MOVE, 40, 0);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    send(MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    int before = pager.getScrollX();
    dispatch(MotionEvent.ACTION_MOVE, 20, 0);
    assertTrue(pager.getScrollX() > before);
    assertEquals(ViewPager.SCROLL_STATE_DRAGGING, state);
    send(MotionEvent.ACTION_UP, 0);
  }

  private void swipeToNextPage() {
    dispatch(MotionEvent.ACTION_DOWN, 390, 0);
    for (int x = 340; x >= 40; x -= 50) {
      dispatch(MotionEvent.ACTION_MOVE, x, 0);
    }
    dispatch(MotionEvent.ACTION_UP, 40, 0);
    assertEquals(1, pager.getCurrentItem());
  }

  @Test
  public void aNormalSwipeChangesThePage() {
    layout(false);
    swipeToNextPage();
  }

  @Test
  public void normalPointerChangesAndReorderingReachChild() {
    layout(true);
    send(MotionEvent.ACTION_DOWN, 3);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 3, 7);
    send(MotionEvent.ACTION_MOVE, 7, 3);
    send(MotionEvent.ACTION_POINTER_UP, 7, 3);
    send(MotionEvent.ACTION_UP, 3);
    assertEquals(MotionEvent.ACTION_UP, lastAction);
  }

  /** The phone's own events are fine here: the list inside kept the pager from seeing the lift. */
  @Test
  public void fingerLiftedWhileAListHeldTheGestureDoesNotCrashInterception() {
    layout(true);
    send(MotionEvent.ACTION_DOWN, 0);
    pager.requestDisallowInterceptTouchEvent(true);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    send(MotionEvent.ACTION_POINTER_UP, 0, 1);
    pager.requestDisallowInterceptTouchEvent(false);
    send(MotionEvent.ACTION_MOVE, 1);
    assertEquals(MotionEvent.ACTION_MOVE, lastAction);
    send(MotionEvent.ACTION_UP, 1);
  }

  /** The pager ignores touches during a fake drag, so it misses fingers that lift meanwhile. */
  @Test
  public void fingerLiftedDuringAFakeDragDoesNotCrashDelivery() {
    layout(false);
    send(MotionEvent.ACTION_DOWN, 0);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    pager.beginFakeDrag();
    send(MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 2);
    pager.endFakeDrag();
    send(MotionEvent.ACTION_MOVE, 0, 2);
    send(MotionEvent.ACTION_POINTER_UP, 0, 2);
    send(MotionEvent.ACTION_UP, 2);
  }

  /** The profile header moves the pages while another finger touches a list in them. */
  @Test
  public void aTouchOnAListDuringAFakeDragDoesNotBreakTheFakeDrag() {
    layout(true);
    assertTrue(pager.beginFakeDrag());
    send(MotionEvent.ACTION_DOWN, 0);
    send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1);
    send(MotionEvent.ACTION_POINTER_UP, 0, 1);
    send(MotionEvent.ACTION_UP, 1);
    pager.endFakeDrag();
    assertTrue(!pager.isFakeDragging());
    swipeToNextPage();
  }
}
