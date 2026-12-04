/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A router for tests of its controls: records calls and the threads they ran on. */
public final class FakeRouterSwitch implements I2pRouterSwitch {
  public volatile State state = State.OFF;
  public volatile String error;
  public final List<String> calls = new CopyOnWriteArrayList<>();
  public final List<Thread> callThreads = new CopyOnWriteArrayList<>();
  public final List<Runnable> listeners = new CopyOnWriteArrayList<>();

  @Override
  public State state() {
    return state;
  }

  @Override
  public String lastError() {
    return error;
  }

  @Override
  public void turnOn() {
    calls.add("on");
    callThreads.add(Thread.currentThread());
  }

  @Override
  public void turnOff() {
    calls.add("off");
    callThreads.add(Thread.currentThread());
  }

  @Override
  public Runnable onChange(Runnable l) {
    listeners.add(l);
    return () -> listeners.remove(l);
  }

  /** Changes the state and tells the listeners, as the lifecycle does. */
  public void change(State s, String e) {
    state = s;
    error = e;
    new ArrayList<>(listeners).forEach(Runnable::run);
  }
}
