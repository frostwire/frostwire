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

package com.frostwire.util.http;

import com.frostwire.util.Logger;
import com.frostwire.util.UserAgentGenerator;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Base class of the {@link HttpClient} implementations: it supplies the default timeout and user
 * agent, maps the shorter overloads to the full ones, forwards progress events to the listener and
 * keeps the cancellation flag. Subclasses implement the full-argument HEAD, GET, POST and save
 * methods.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractHttpClient implements HttpClient {
  /** Timeout used by the overloads that take none, in milliseconds (10 seconds). */
  protected static final int DEFAULT_TIMEOUT = 10000;

  /**
   * User agent used by the overloads that take none. It is chosen once, at class loading, with
   * {@link com.frostwire.util.UserAgentGenerator#getUserAgent()}, so every client of the process
   * sends the same one.
   */
  protected static final String DEFAULT_USER_AGENT = UserAgentGenerator.getUserAgent();

  private static final Logger LOG = Logger.getLogger(AbstractHttpClient.class);

  /**
   * The registered progress listener, {@code null} when none. Not volatile: set it before starting
   * a request.
   */
  protected HttpClientListener listener;

  /**
   * Whether {@link #cancel()} was called; read by the download loops of subclasses, hence volatile.
   */
  protected volatile boolean canceled = false;

  /**
   * Closes a resource ignoring {@code null} and {@link IOException}.
   *
   * @param closeable the resource to close, may be {@code null}
   */
  protected static void closeQuietly(Closeable closeable) {
    try {
      if (closeable != null) {
        closeable.close();
      }
    } catch (IOException ioe) {
      // ignore
    }
  }

  /**
   * Copies every entry of one multi-valued map (such as response headers) into another; the value
   * lists are shared, not copied. Does nothing if either map is {@code null}.
   *
   * @param origin the map to read
   * @param destination the map that receives the entries
   */
  protected static void copyMultiMap(
      Map<String, List<String>> origin, Map<String, List<String>> destination) {
    if (origin == null || destination == null) {
      return;
    }
    for (String key : origin.keySet()) {
      destination.put(key, origin.get(key));
    }
  }

  @Override
  public HttpClientListener getListener() {
    return listener;
  }

  @Override
  public void setListener(HttpClientListener listener) {
    this.listener = listener;
  }

  @Override
  public void onCancel() {
    if (getListener() != null) {
      try {
        getListener().onCancel(this);
      } catch (Exception e) {
        LOG.warn(e.getMessage(), e);
      }
    }
  }

  @Override
  public void onData(byte[] b, int i, int n) {
    if (getListener() != null) {
      getListener().onData(this, b, 0, n);
    }
  }

  @Override
  public void onError(Exception e) {
    if (getListener() != null) {
      try {
        getListener().onError(this, e);
      } catch (Exception e2) {
        LOG.warn(e2.getMessage());
      }
    } else {
      e.printStackTrace();
    }
  }

  @Override
  public void onComplete() {
    if (getListener() != null) {
      try {
        getListener().onComplete(this);
      } catch (Exception e) {
        LOG.warn(e.getMessage(), e);
      }
    }
  }

  @Override
  public abstract int head(
      String url, int connectTimeoutInMillis, Map<String, List<String>> outputHeaders)
      throws IOException;

  @Override
  public String get(String url) throws IOException {
    return get(url, DEFAULT_TIMEOUT, DEFAULT_USER_AGENT);
  }

  @Override
  public String get(String url, int timeoutInMillis) throws IOException {
    return get(url, timeoutInMillis, DEFAULT_USER_AGENT);
  }

  @Override
  public String get(String url, int timeout, String userAgent) throws IOException {
    return get(url, timeout, userAgent, null, null);
  }

  @Override
  public String get(String url, int timeout, String userAgent, String referrer, String cookie)
      throws IOException {
    return get(url, timeout, userAgent, referrer, cookie, null);
  }

  @Override
  public abstract String get(
      String url,
      int timeout,
      String userAgent,
      String referrer,
      String cookie,
      Map<String, String> customHeaders)
      throws IOException;

  @Override
  public byte[] getBytes(String url) {
    return getBytes(url, DEFAULT_TIMEOUT);
  }

  @Override
  public byte[] getBytes(String url, int timeout) {
    return getBytes(url, timeout, null);
  }

  @Override
  public byte[] getBytes(String url, int timeout, String referrer) {
    return getBytes(url, timeout, DEFAULT_USER_AGENT, referrer);
  }

  @Override
  public byte[] getBytes(String url, int timeout, String userAgent, String referrer) {
    return getBytes(url, timeout, userAgent, referrer, null);
  }

  @Override
  public abstract byte[] getBytes(
      String url, int timeout, String userAgent, String referrer, String cookies);

  @Override
  public void save(String url, File file) throws IOException {
    save(url, file, false, DEFAULT_TIMEOUT, DEFAULT_USER_AGENT);
  }

  @Override
  public void save(String url, File file, boolean resume) throws IOException {
    save(url, file, resume, DEFAULT_TIMEOUT, DEFAULT_USER_AGENT);
  }

  @Override
  public void save(String url, File file, boolean resume, Map<String, String> extraHeaders)
      throws IOException {
    save(url, file, resume, DEFAULT_TIMEOUT, DEFAULT_USER_AGENT, null, extraHeaders);
  }

  @Override
  public void save(String url, File file, boolean resume, int timeout, String userAgent)
      throws IOException {
    save(url, file, resume, timeout, userAgent, null);
  }

  @Override
  public void save(
      String url, File file, boolean resume, int timeout, String userAgent, String referrer)
      throws IOException {
    save(url, file, resume, timeout, userAgent, referrer, null);
  }

  @Override
  public abstract void save(
      String url,
      File file,
      boolean resume,
      int timeout,
      String userAgent,
      String referrer,
      Map<String, String> extraHeaders)
      throws IOException;

  @Override
  public abstract String post(
      String url, int timeout, String userAgent, Map<String, String> formData) throws IOException;

  @Override
  public String post(String url, int timeout, String userAgent, String content, boolean gzip)
      throws IOException {
    return post(url, timeout, userAgent, content, "text/plain", gzip);
  }

  /**
   * Posts text with the given content type; the form and plain text overloads of {@link HttpClient}
   * end up here.
   *
   * @param url the URL to post to
   * @param timeout connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param content the request body, encoded as UTF-8
   * @param postContentType the {@code Content-Type} of the body
   * @param gzip whether to compress the request body
   * @return the response body
   * @throws IOException if the request fails or the server answers with a status outside 200 to 299
   */
  public abstract String post(
      String url,
      int timeout,
      String userAgent,
      String content,
      String postContentType,
      boolean gzip)
      throws IOException;

  @Override
  public void cancel() {
    canceled = true;
  }

  @Override
  public void resetCancellation() {
    canceled = false;
  }

  @Override
  public boolean isCanceled() {
    return canceled;
  }

  /**
   * Encodes form fields as {@code key=value} pairs joined by {@code &}, each key and value
   * URL-encoded as UTF-8; a {@code null} value becomes an empty string.
   *
   * @param formData the fields, may be {@code null} or empty
   * @return the UTF-8 bytes of the encoded form, empty if there are no fields
   * @throws UnsupportedEncodingException never in practice, declared by the URL encoder
   */
  protected byte[] getFormDataBytes(Map<String, String> formData)
      throws UnsupportedEncodingException {
    StringBuilder sb = new StringBuilder();
    if (formData != null && formData.size() > 0) {
      for (Map.Entry<String, String> kv : formData.entrySet()) {
        // the Charset overloads of URLEncoder need Android API 33 (minSdk is 26): use the name
        sb.append("&");
        sb.append(URLEncoder.encode(kv.getKey(), StandardCharsets.UTF_8.name()));
        sb.append("=");
        String value = kv.getValue();
        sb.append(value == null ? "" : URLEncoder.encode(value, StandardCharsets.UTF_8.name()));
      }
      sb.deleteCharAt(0);
    }
    return sb.toString().getBytes(StandardCharsets.UTF_8);
  }
}
