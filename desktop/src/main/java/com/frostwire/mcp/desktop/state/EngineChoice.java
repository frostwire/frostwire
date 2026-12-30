/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.state;

import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.util.Logger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The engines one search runs on, and those it left out.
 *
 * @param engines ids of the engines being searched
 * @param notSearched the engines asked for, or enabled, that are not searched
 * @param performers what runs the search, one for each of {@code engines}
 */
public record EngineChoice(
    List<String> engines, List<NotSearched> notSearched, List<ISearchPerformer> performers) {

  private static final Logger LOG = Logger.getLogger(EngineChoice.class);

  /** Why an engine is not searched. */
  public enum Reason {
    /** No engine has this id. */
    UNKNOWN,
    /** The user has it switched off. */
    OFF,
    /** It is on, but can't search yet: no mirror found, or its relay isn't connected. */
    NOT_READY;

    /** Returns the word MCP clients get, such as {@code not_ready}. */
    public String id() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /**
   * An engine that is not searched.
   *
   * @param id the engine's id, as the client wrote it
   * @param reason why it was left out
   */
  public record NotSearched(String id, Reason reason) {}

  /** A search on {@code performers} that belong to no engine. */
  static EngineChoice of(List<ISearchPerformer> performers) {
    return new EngineChoice(List.of(), List.of(), performers);
  }

  /**
   * Chooses among {@code all} the engines named in {@code ids}, or those switched on when it is
   * null or empty. {@code performerFor} gives null for an engine that isn't ready.
   */
  static EngineChoice choose(
      List<SearchEngine> all,
      List<String> ids,
      Function<SearchEngine, ISearchPerformer> performerFor) {
    Map<String, SearchEngine> byId = new LinkedHashMap<>();
    all.forEach(engine -> byId.put(engine.getId().name(), engine));
    Set<String> wanted = new LinkedHashSet<>(ids == null || ids.isEmpty() ? enabled(all) : ids);

    EngineChoice choice = new EngineChoice(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    for (String id : wanted) {
      SearchEngine engine = byId.get(id);
      if (engine == null) {
        choice.notSearched.add(new NotSearched(id, Reason.UNKNOWN));
      } else if (!engine.isEnabled()) {
        choice.notSearched.add(new NotSearched(id, Reason.OFF));
      } else {
        ISearchPerformer performer = performerOrNull(engine, performerFor);
        if (performer == null) {
          choice.notSearched.add(new NotSearched(id, Reason.NOT_READY));
        } else {
          choice.engines.add(id);
          choice.performers.add(performer);
        }
      }
    }
    return choice;
  }

  /** An engine can stop being ready between the check and the start: the others still search. */
  private static ISearchPerformer performerOrNull(
      SearchEngine engine, Function<SearchEngine, ISearchPerformer> performerFor) {
    try {
      return performerFor.apply(engine);
    } catch (RuntimeException e) {
      LOG.warn("Search engine " + engine.getId() + " could not start", e);
      return null;
    }
  }

  private static List<String> enabled(List<SearchEngine> all) {
    return all.stream().filter(SearchEngine::isEnabled).map(e -> e.getId().name()).toList();
  }

  /** Why nothing is searched, in words for the client, or null when something is. */
  public String error() {
    if (!performers.isEmpty()) {
      return null;
    }
    if (notSearched.isEmpty()) {
      return "No search engine is switched on";
    }
    return notSearched.stream()
        .map(engine -> engine.id() + " (" + engine.reason().id() + ")")
        .collect(Collectors.joining(", ", "No search engine ran: ", ""));
  }
}
