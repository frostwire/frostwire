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

package com.frostwire.util;

import com.frostwire.util.http.HttpClient;
import com.frostwire.util.http.JdkHttpClient;
import com.frostwire.util.http.OkHttpClientWrapper;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Creates the {@link HttpClient} implementations FrostWire uses: OkHttp based clients, each {@link
 * HttpContext} with its own pool of two daemon threads, and a plain JDK client ({@code
 * JdkHttpClient}) for the cases where OkHttp is not wanted.
 *
 * @author gubatron
 * @author aldenml
 */
public class HttpClientFactory {
  private static Map<HttpContext, ThreadPool> okHttpClientPools = null;

  private static final boolean FORCE_JDK_HTTP_CLIENT = false;

  private static final Map<HttpContext, OkHttpClientWrapper> fwOKHTTPClients = new HashMap<>();
  private static final Object okHTTPClientLock = new Object();

  private HttpClientFactory() {}

  /**
   * Returns a new JDK {@code HttpURLConnection} based client, independent of the OkHttp pools.
   *
   * @return a fresh client on every call
   */
  public static HttpClient newInstance() {
    return new JdkHttpClient();
  }

  /**
   * Returns the shared OkHttp client of the given context, creating it on first use. The {@link
   * HttpContext#MISC} client is restricted to HTTP/1.1. On Windows XP a JDK client is returned
   * instead.
   *
   * @param context the kind of traffic the client is for, which selects its thread pool
   * @return the same instance for every call with the same context (except on Windows XP)
   */
  public static HttpClient getInstance(HttpContext context) {
    if (FORCE_JDK_HTTP_CLIENT) {
      return new JdkHttpClient();
    }

    if (isWindowsXP()) {
      return new JdkHttpClient();
    }
    if (okHttpClientPools == null) {
      okHttpClientPools = buildThreadPools();
    }
    synchronized (okHTTPClientLock) {
      if (!fwOKHTTPClients.containsKey(context)) {
        fwOKHTTPClients.put(
            context,
            new OkHttpClientWrapper(okHttpClientPools.get(context), context == HttpContext.MISC));
      }
    }
    return fwOKHTTPClients.get(context);
  }

  /**
   * Returns a new OkHttp client that uses the thread pool of the given context; it is not shared
   * and not cached. The {@link HttpContext#MISC} client is restricted to HTTP/1.1. On Windows XP a
   * JDK client is returned instead.
   *
   * @param context the kind of traffic the client is for, which selects its thread pool
   * @return a fresh client on every call
   */
  public static HttpClient newInstance(HttpContext context) {
    if (FORCE_JDK_HTTP_CLIENT || isWindowsXP()) {
      return new JdkHttpClient();
    }
    synchronized (okHTTPClientLock) {
      if (okHttpClientPools == null) {
        okHttpClientPools = buildThreadPools();
      }
      return new OkHttpClientWrapper(okHttpClientPools.get(context), context == HttpContext.MISC);
    }
  }

  private static Map<HttpContext, ThreadPool> buildThreadPools() {
    final HashMap<HttpContext, ThreadPool> map = new HashMap<>();
    map.put(
        HttpContext.SEARCH,
        new ThreadPool("OkHttpClient-searches", 2, 2, 2, new LinkedBlockingQueue<>(), true));
    map.put(
        HttpContext.DOWNLOAD,
        new ThreadPool("OkHttpClient-downloads", 2, 2, 2, new LinkedBlockingQueue<>(), true));
    map.put(
        HttpContext.MISC,
        new ThreadPool("OkHttpClient-misc", 2, 2, 2, new LinkedBlockingQueue<>(), true));
    return map;
  }

  private static boolean isWindowsXP() {
    String os = System.getProperty("os.name");
    os = os.toLowerCase(Locale.US);
    return os.contains("windows xp");
  }

  /**
   * The kinds of HTTP traffic FrostWire separates, each with its own client and its own pool of two
   * threads.
   */
  public enum HttpContext {
    /** Requests made by search engines while the user searches. */
    SEARCH,
    /** Requests that download content for a transfer. */
    DOWNLOAD,
    /** Everything else; its clients are restricted to HTTP/1.1. */
    MISC
  }
}
