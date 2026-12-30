/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.state;

import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchManager;
import com.frostwire.search.SearchResult;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;

/**
 * Registry of the MCP search sessions by token. It is a {@code SearchListener} that routes results,
 * stops and errors of the {@code SearchManager} to the right session. Starting a search discards
 * the ones that ended a while ago, see {@link #cleanup()}.
 */
public class SearchSessionManager implements SearchListener {
  private static final SearchSessionManager INSTANCE = new SearchSessionManager();
  private static final long SESSION_TTL_MS = 10 * 60 * 1000L;

  private final Map<Long, SearchSession> sessions = new ConcurrentHashMap<>();
  private final AtomicLong tokenCounter = new AtomicLong(1);

  /** The time in epoch milliseconds; tests put it forward. */
  volatile LongSupplier clock = System::currentTimeMillis;

  private SearchSessionManager() {}

  /** Returns the singleton. */
  public static SearchSessionManager instance() {
    return INSTANCE;
  }

  /**
   * Starts a search, assigning the next token, and returns its session, which says which engines
   * are searched and which were left out ({@link SearchSession#getChoice}).
   *
   * @param keywords the text to search
   * @param engineIds names of the engine ids to use, or null or empty for every enabled engine
   * @return the new session
   */
  public SearchSession createSearch(String keywords, List<String> engineIds) {
    return start(
        keywords,
        token ->
            EngineChoice.choose(
                DesktopSearchEngines.all(),
                engineIds,
                engine -> engine.getPerformer(token, keywords)));
  }

  /**
   * Starts a search run by the performers {@code performersFor} makes for its token.
   * Package-private so tests can run a search on performers of their own.
   */
  SearchSession startSearch(String keywords, LongFunction<List<ISearchPerformer>> performersFor) {
    return start(keywords, token -> EngineChoice.of(performersFor.apply(token)));
  }

  private SearchSession start(String keywords, LongFunction<EngineChoice> choiceFor) {
    cleanup();
    long token = tokenCounter.getAndIncrement();
    EngineChoice choice = choiceFor.apply(token);
    SearchSession session = new SearchSession(token, keywords, choice, () -> clock.getAsLong());
    sessions.put(token, session);
    SearchManager searchManager = SearchManager.getInstance();
    for (ISearchPerformer performer : choice.performers()) {
      searchManager.perform(performer);
    }
    // The SearchManager reports a search stopped whenever none of its tasks is left, which can
    // happen while later performers are still being handed to it. Only reports after every
    // performer was handed over count; if all of them finished before that, the search is done.
    session.setSubmitted();
    completeIfOver(session);
    return session;
  }

  /**
   * Completes a session whose search has nothing left to run. {@link #onStopped} does that as well,
   * but it isn't heard while the MCP server is stopped or restarting.
   */
  private static void completeIfOver(SearchSession session) {
    if (session.isSubmitted() && !SearchManager.getInstance().isSearching(session.getToken())) {
      session.setComplete();
    }
  }

  /**
   * Returns the session with that token, or null when unknown or already cleaned up.
   *
   * @param token the token returned by {@link #createSearch}
   */
  public SearchSession getSession(long token) {
    SearchSession session = sessions.get(token);
    if (session != null) {
      completeIfOver(session);
    }
    return session;
  }

  @Override
  public void onResults(long token, List<? extends SearchResult> results) {
    SearchSession session = sessions.get(token);
    if (session != null) {
      session.addResults(results);
    }
  }

  /**
   * The SearchManager calls this when no task of the search is left running. Its performers don't
   * mark themselves stopped when they finish (only stop() does), so this is when the search ends,
   * once all of its performers were handed to the SearchManager.
   */
  @Override
  public void onStopped(long token) {
    SearchSession session = sessions.get(token);
    if (session != null && session.isSubmitted()) {
      session.setComplete();
    }
  }

  @Override
  public void onError(long token, SearchError error) {
    SearchSession session = sessions.get(token);
    if (session != null) {
      session.setError(error.message());
    }
  }

  /**
   * Forgets the sessions that ended more than 10 minutes ago, and their results; running sessions
   * are kept.
   */
  public void cleanup() {
    long now = clock.getAsLong();
    sessions
        .entrySet()
        .removeIf(
            entry -> {
              SearchSession session = entry.getValue();
              completeIfOver(session);
              return session.isComplete() && (now - session.getEndedAt()) > SESSION_TTL_MS;
            });
  }
}
