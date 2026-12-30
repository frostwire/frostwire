/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.state;

import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * State of one search started through MCP: the keywords, the engine searches (performers) running
 * it, and the results collected so far. Results, completion and error are safe to read from other
 * threads while the search runs.
 */
public class SearchSession {
  private final long token;
  private final String keywords;
  private final EngineChoice choice;
  private final List<SearchResult> results = Collections.synchronizedList(new ArrayList<>());
  private volatile boolean complete;
  private volatile boolean submitted;
  private volatile String error;
  private final LongSupplier clock;
  private final long createdAt;
  private volatile long endedAt;

  /**
   * Creates a session and records its creation time.
   *
   * @param token identifier handed to MCP clients
   * @param keywords the searched text
   * @param performers the engine searches already created for this session
   */
  public SearchSession(long token, String keywords, List<ISearchPerformer> performers) {
    this(token, keywords, EngineChoice.of(performers), System::currentTimeMillis);
  }

  SearchSession(long token, String keywords, EngineChoice choice, LongSupplier clock) {
    this.token = token;
    this.keywords = keywords;
    this.choice = choice;
    this.error = choice.error();
    this.clock = clock;
    this.createdAt = clock.getAsLong();
  }

  /**
   * Appends results received from the search engines.
   *
   * @param newResults the new batch
   */
  public void addResults(List<? extends SearchResult> newResults) {
    results.addAll(newResults);
  }

  /** Marks the session complete. */
  public void setComplete() {
    if (!complete) {
      endedAt = clock.getAsLong();
      complete = true;
    }
  }

  /** Every performer of the search has been handed to the SearchManager. */
  void setSubmitted() {
    this.submitted = true;
  }

  boolean isSubmitted() {
    return submitted;
  }

  /**
   * Records the failure of a search engine; it does not complete the session.
   *
   * @param error the message; some exceptions have none
   */
  public void setError(String error) {
    this.error = error == null || error.isBlank() ? "A search engine failed" : error;
  }

  /** Returns the session's identifier, the value MCP clients pass back to poll and cancel it. */
  public long getToken() {
    return token;
  }

  /** Returns which engines this session searches, and which it left out. */
  public EngineChoice getChoice() {
    return choice;
  }

  /** Returns the searched text. */
  public String getKeywords() {
    return keywords;
  }

  /**
   * Returns a read-only live view of the results collected so far; it grows while the search runs.
   */
  public List<SearchResult> getResults() {
    return Collections.unmodifiableList(results);
  }

  /** Returns true once the search finished or was cancelled. */
  public boolean isComplete() {
    return complete;
  }

  /**
   * Returns the last error message reported by a search, or why no engine ran, or null when there
   * was none.
   */
  public String getError() {
    return error;
  }

  /** Returns when the session was created, in epoch milliseconds. */
  public long getCreatedAt() {
    return createdAt;
  }

  /** When the session was completed, in epoch milliseconds; 0 while it runs. */
  long getEndedAt() {
    return endedAt;
  }

  /** Returns true when every performer reports itself stopped. */
  public boolean allPerformersStopped() {
    for (ISearchPerformer p : choice.performers()) {
      if (!p.isStopped()) {
        return false;
      }
    }
    return true;
  }

  /** Stops every performer and marks the session complete. */
  public void cancel() {
    for (ISearchPerformer p : choice.performers()) {
      p.stop();
    }
    setComplete();
  }
}
