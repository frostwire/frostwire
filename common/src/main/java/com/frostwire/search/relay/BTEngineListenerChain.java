/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.bittorrent.BTDownload;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.BTEngineListener;
import com.frostwire.util.Logger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Composite {@link BTEngineListener} that fans events out to a fixed set of inner listeners. Each
 * inner listener is invoked from the same call site as the chain, so off-EDT work still happens
 * inside the inner listener (this class is a pure dispatch helper).
 */
public final class BTEngineListenerChain implements BTEngineListener {

  private static final Logger LOG = Logger.getLogger(BTEngineListenerChain.class);

  private final List<BTEngineListener> delegates;

  /**
   * Creates a chain that forwards every engine event to each delegate, in the given order. The
   * array is copied, so later changes to it are not seen.
   *
   * @param delegates listeners to notify; must not be null (null elements are skipped at dispatch)
   * @throws NullPointerException if {@code delegates} is null
   */
  public BTEngineListenerChain(BTEngineListener... delegates) {
    Objects.requireNonNull(delegates, "delegates");
    this.delegates = Arrays.asList(delegates.clone());
  }

  /**
   * Replaces the engine's current listener with a chain that preserves any existing listener and
   * adds the new one. Returns the chain that was installed, or the existing listener if no new
   * listener was provided. Registration is atomic with removal and direct listener replacement;
   * dispatch uses the engine's published snapshot without this monitor.
   */
  public static BTEngineListener install(BTEngine engine, BTEngineListener extra) {
    if (engine == null) {
      throw new IllegalArgumentException("engine is null");
    }
    if (extra == null) {
      return engine.getListener();
    }
    synchronized (engine) {
      BTEngineListener existing = engine.getListener();
      if (existing == extra) {
        return existing;
      }
      BTEngineListener chain;
      if (existing == null) {
        chain = extra;
        LOG.info("Installed single BTEngineListener");
      } else if (existing instanceof BTEngineListenerChain) {
        chain = ((BTEngineListenerChain) existing).with(extra);
        LOG.info(
            "Appended 1 listener to existing chain; total size "
                + ((BTEngineListenerChain) chain).delegates.size());
      } else {
        chain = new BTEngineListenerChain(existing, extra);
        LOG.info("Wrapped existing listener into a 2-element chain");
      }
      engine.setListener(chain);
      return chain;
    }
  }

  /**
   * Removes only this listener by identity, preserving other engine listeners. Already dispatched
   * callbacks can still run; owners must revoke their own generation before removal. The engine
   * monitor protects only registration, never callback execution or resource shutdown.
   */
  public static boolean remove(BTEngine engine, BTEngineListener listener) {
    if (engine == null || listener == null) {
      return false;
    }
    synchronized (engine) {
      BTEngineListener existing = engine.getListener();
      BTEngineListener replacement = without(existing, listener);
      if (replacement == existing) {
        return false;
      }
      engine.setListener(replacement);
      return true;
    }
  }

  private static BTEngineListener without(BTEngineListener existing, BTEngineListener listener) {
    if (existing == listener) {
      return null;
    }
    if (!(existing instanceof BTEngineListenerChain)) {
      return existing;
    }
    BTEngineListenerChain chain = (BTEngineListenerChain) existing;
    List<BTEngineListener> kept = new ArrayList<>(chain.delegates.size());
    boolean changed = false;
    for (BTEngineListener delegate : chain.delegates) {
      BTEngineListener replacement = without(delegate, listener);
      changed |= replacement != delegate;
      if (replacement != null) {
        kept.add(replacement);
      }
    }
    if (!changed) {
      return existing;
    }
    if (kept.isEmpty()) {
      return null;
    }
    return kept.size() == 1
        ? kept.get(0)
        : new BTEngineListenerChain(kept.toArray(new BTEngineListener[0]));
  }

  /**
   * Returns a chain with {@code extra} appended after the current delegates. This instance is not
   * modified; it is returned itself when {@code extra} is already a delegate (identity comparison).
   *
   * @param extra listener to add; must not be null
   * @throws IllegalArgumentException if {@code extra} is null
   */
  public BTEngineListenerChain with(BTEngineListener extra) {
    if (extra == null) {
      throw new IllegalArgumentException("extra is null");
    }
    for (BTEngineListener d : delegates) {
      if (d == extra) {
        return this;
      }
    }
    BTEngineListener[] merged = new BTEngineListener[delegates.size() + 1];
    for (int i = 0; i < delegates.size(); i++) {
      merged[i] = delegates.get(i);
    }
    merged[delegates.size()] = extra;
    return new BTEngineListenerChain(merged);
  }

  @Override
  public void started(BTEngine engine) {
    forEach(d -> d.started(engine));
  }

  @Override
  public void stopped(BTEngine engine) {
    forEach(d -> d.stopped(engine));
  }

  @Override
  public void downloadAdded(BTEngine engine, BTDownload dl) {
    forEach(d -> d.downloadAdded(engine, dl));
  }

  @Override
  public void downloadUpdate(BTEngine engine, BTDownload dl) {
    forEach(d -> d.downloadUpdate(engine, dl));
  }

  @Override
  public void downloadFinished(BTEngine engine, BTDownload dl) {
    forEach(d -> d.downloadFinished(engine, dl));
  }

  /** Returns the number of delegates in this chain. */
  public int size() {
    return delegates.size();
  }

  private void forEach(java.util.function.Consumer<BTEngineListener> action) {
    for (BTEngineListener d : delegates) {
      if (d == null) {
        continue;
      }
      try {
        action.accept(d);
      } catch (Throwable t) {
        LOG.warn("Listener " + d + " threw, continuing", t);
      }
    }
  }
}
