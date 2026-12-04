/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter (@marcelinkaaa)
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

import com.frostwire.android.util.SystemUtils;

/**
 * Schedules repeating {@link TimerObserver#onTime()} callbacks on the UI thread by re-posting a
 * delayed task, without a dedicated timer thread. Observers are held weakly; see {@link
 * TimerSubscription}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TimerService {
  private TimerService() {}

  /**
   * Starts calling {@link TimerObserver#onTime()} on the observer every {@code intervalSec}
   * seconds. The first call happens one interval after subscribing. Every tick is posted to the UI
   * thread, so {@code onTime()} runs on the main thread. The observer is held weakly and the
   * ticking stops when it is garbage collected or the returned subscription is unsubscribed.
   *
   * @param observer object to notify
   * @param intervalSec seconds between notifications
   * @return the subscription, to be unsubscribed when the observer no longer needs ticks
   */
  public static TimerSubscription subscribe(TimerObserver observer, int intervalSec) {
    TimerSubscription subscription = new TimerSubscription(observer);
    // LOG.info("subscribe(" + observer.getClass().getCanonicalName() + ") has created a new
    // TimerSubscription@" + subscription.hashCode());
    long interval = intervalSec * 1000L;

    SystemUtils.postToUIThreadDelayed(new TimerTask(subscription, interval), interval);
    return subscription;
  }

  /**
   * Restarts the ticking of an existing subscription with a (possibly different) observer: the
   * subscription is marked subscribed again and a new tick is scheduled on the UI thread. Meant to
   * resume a subscription that was unsubscribed, for example when a screen is shown again.
   *
   * @param observer object to notify
   * @param mTimerSubscription subscription previously returned by {@link #subscribe}
   * @param intervalSec seconds between notifications
   */
  public static void reSubscribe(
      TimerObserver observer, TimerSubscription mTimerSubscription, int intervalSec) {
    mTimerSubscription.setObserver(observer);
    // LOG.info("reSubscribe(mTimerSubscription=@" + mTimerSubscription.hashCode() + ",
    // intervalSec=" + intervalSec + ")");
    long intervalInMs = intervalSec * 1000L;
    SystemUtils.postToUIThreadDelayed(
        new TimerTask(mTimerSubscription, intervalInMs), intervalInMs);
  }

  private static final class TimerTask implements Runnable {
    private final TimerSubscription subscription;
    private final long interval;

    TimerTask(TimerSubscription subscription, long interval) {
      this.subscription = subscription;
      this.interval = interval;
    }

    @Override
    public void run() {
      if (subscription.isSubscribed()) {
        // LOG.info("TimerTask.run() TimerSubscription@" + subscription.hashCode() + " is still
        // subscribed. Observer=" + subscription.observerClassName);
        subscription.onTime();
        SystemUtils.postToUIThreadDelayed(this, interval);
      }
    }
  }
}
