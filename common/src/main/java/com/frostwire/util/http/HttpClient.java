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

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * A pure java based HTTP client with resume capabilities.
 *
 * @author gubatron
 * @author aldenml
 */
public interface HttpClient {
  /**
   * Returns the listener that receives progress events of downloads, or {@code null} when none is
   * set.
   */
  HttpClientListener getListener();

  /**
   * Sets the listener that receives events of the requests made with this client.
   *
   * @param listener the new listener, or {@code null} to remove it
   */
  void setListener(HttpClientListener listener);

  /**
   * Notifies the listener that the current request was canceled. Called by implementations, not by
   * users of the client.
   */
  void onCancel();

  /**
   * Notifies the listener that a chunk of the response body was received. Called by
   * implementations, not by users of the client.
   *
   * @param b the buffer holding the data
   * @param i offset of the chunk in the buffer
   * @param n number of bytes in the chunk
   */
  void onData(byte[] b, int i, int n);

  /**
   * Notifies the listener that the request failed. Called by implementations, not by users of the
   * client.
   *
   * @param e the failure
   */
  void onError(Exception e);

  /**
   * Notifies the listener that the request finished successfully. Called by implementations, not by
   * users of the client.
   */
  void onComplete();

  /** Returns the HTTP response code */
  int head(String url, int connectTimeoutInMillis, Map<String, List<String>> outputHeaders)
      throws IOException;

  /**
   * Fetches a URL as text with the default timeout and a default browser user agent.
   *
   * @param url the URL to fetch
   * @return the body decoded as UTF-8
   * @throws IOException if the connection fails or times out
   */
  String get(String url) throws IOException;

  /**
   * Fetches a URL as text with a default browser user agent.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @return the body decoded as UTF-8
   * @throws IOException if the connection fails or times out
   */
  String get(String url, int timeout) throws IOException;

  /**
   * Fetches a URL as text.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @return the body decoded as UTF-8
   * @throws IOException if the connection fails or times out
   */
  String get(String url, int timeout, String userAgent) throws IOException;

  /**
   * Fetches a URL as text.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @param cookie the {@code Cookie} header, omitted when {@code null} or empty
   * @return the body decoded as UTF-8
   * @throws IOException if the connection fails or times out
   */
  String get(String url, int timeout, String userAgent, String referrer, String cookie)
      throws IOException;

  /**
   * Fetches a URL as text. The OkHttp implementation answers {@code null} (after logging) instead
   * of failing when the server replies with a status outside 200 to 299, or the body is over 16 MB.
   *
   * @param url the URL to fetch
   * @param timeoutMillis the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @param cookie the {@code Cookie} header, omitted when {@code null} or empty
   * @param customHeaders extra request headers, may be {@code null}; headers that cannot be sent
   *     are skipped
   * @return the body decoded as UTF-8, or {@code null} as described above
   * @throws IOException if the connection fails or times out
   */
  String get(
      String url,
      int timeoutMillis,
      String userAgent,
      String referrer,
      String cookie,
      Map<String, String> customHeaders)
      throws IOException;

  /**
   * Downloads a URL into memory with the default timeout and a default browser user agent.
   *
   * @param url the URL to fetch
   * @return the body, or {@code null} if the request failed (see {@link #getBytes(String, int,
   *     String, String, String)})
   */
  byte[] getBytes(String url);

  /**
   * Downloads a URL into memory with a default browser user agent.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @return the body, or {@code null} if the request failed
   */
  byte[] getBytes(String url, int timeout);

  /**
   * Downloads a URL into memory with a default browser user agent.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @return the body, or {@code null} if the request failed
   */
  byte[] getBytes(String url, int timeout, String referrer);

  /**
   * Downloads a URL into memory.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @return the body, or {@code null} if the request failed
   */
  byte[] getBytes(String url, int timeout, String userAgent, String referrer);

  /**
   * Downloads a URL into memory. Unlike the text variants this never throws: errors are logged and
   * {@code null} is returned. The OkHttp implementation also returns {@code null} for a status
   * outside 200 to 299 and for a body over 32 MB.
   *
   * @param url the URL to fetch
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @param cookies the {@code Cookie} header, omitted when {@code null} or empty
   * @return the body, or {@code null} if the request failed
   */
  byte[] getBytes(String url, int timeout, String userAgent, String referrer, String cookies);

  /**
   * Downloads a URL into a file, overwriting it, with the default timeout and user agent.
   *
   * @param url the URL to download
   * @param file the destination file
   * @throws IOException if the request or the file write fails
   */
  void save(String url, File file) throws IOException;

  /**
   * Downloads a URL into a file with the default timeout and user agent.
   *
   * @param url the URL to download
   * @param file the destination file
   * @param resume when {@code true} and the file exists, the download continues at the file's
   *     length with a {@code Range} request; otherwise the file is overwritten
   * @throws IOException if the request or the file write fails, or resuming is not possible (see
   *     {@link RangeNotSupportedException} and {@link HttpRangeOutOfBoundsException})
   */
  void save(String url, File file, boolean resume) throws IOException;

  /**
   * Downloads a URL into a file with the default timeout and user agent.
   *
   * @param url the URL to download
   * @param file the destination file
   * @param resume when {@code true} and the file exists, the download continues at the file's
   *     length
   * @param extraHeaders extra request headers, may be {@code null}
   * @throws IOException if the request or the file write fails, or resuming is not possible
   */
  void save(String url, File file, boolean resume, Map<String, String> extraHeaders)
      throws IOException;

  /**
   * Downloads a URL into a file.
   *
   * @param url the URL to download
   * @param file the destination file
   * @param resume when {@code true} and the file exists, the download continues at the file's
   *     length
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @throws IOException if the request or the file write fails, or resuming is not possible
   */
  void save(String url, File file, boolean resume, int timeout, String userAgent)
      throws IOException;

  /**
   * Downloads a URL into a file.
   *
   * @param url the URL to download
   * @param file the destination file
   * @param resume when {@code true} and the file exists, the download continues at the file's
   *     length
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @throws IOException if the request or the file write fails, or resuming is not possible
   */
  void save(String url, File file, boolean resume, int timeout, String userAgent, String referrer)
      throws IOException;

  /**
   * Downloads a URL into a file, streaming the body to the file and to the listener. A non-2xx
   * reply fails with an {@code IOException}. Progress is reported to the {@link
   * HttpClientListener}: headers, then data chunks, then complete or cancel (see {@link
   * #cancel()}). On resume the server must answer {@code 206} with a {@code Content-Range} that
   * starts at the file's length.
   *
   * @param url the URL to download
   * @param file the destination file
   * @param resume when {@code true} and the file exists, the download continues at the file's
   *     length
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param referrer the {@code Referer} header, omitted when {@code null} or empty
   * @param extraHeaders extra request headers, may be {@code null}
   * @throws RangeNotSupportedException if resuming and the server ignored the range request
   * @throws HttpRangeOutOfBoundsException if the server's range start differs from the file's
   *     length
   * @throws ConnectionLostException if the server can't be reached or stops sending; what arrived
   *     is in the file
   * @throws IOException if the request or the file write fails
   */
  void save(
      String url,
      File file,
      boolean resume,
      int timeout,
      String userAgent,
      String referrer,
      Map<String, String> extraHeaders)
      throws IOException;

  /**
   * Posts a form as {@code application/x-www-form-urlencoded}.
   *
   * @param url the URL to post to
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param formData the form fields, URL-encoded as UTF-8; may be {@code null} for an empty form
   * @return the response body
   * @throws IOException if the request fails or the server answers with a status outside 200 to 299
   */
  String post(String url, int timeout, String userAgent, Map<String, String> formData)
      throws IOException;

  /**
   * Posts text as {@code text/plain}.
   *
   * @param url the URL to post to
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param content the request body, encoded as UTF-8
   * @param gzip whether to compress the request body (many servers cannot handle that)
   * @return the response body
   * @throws IOException if the request fails or the server answers with a status outside 200 to 299
   */
  String post(String url, int timeout, String userAgent, String content, boolean gzip)
      throws IOException;

  /**
   * Posts text with a given content type.
   *
   * @param url the URL to post to
   * @param timeout the connect, read and write timeout in milliseconds
   * @param userAgent the {@code User-Agent} header, omitted when {@code null} or empty
   * @param content the request body, encoded as UTF-8
   * @param postContentType the {@code Content-Type} of the body
   * @param gzip whether to compress the request body (many servers cannot handle that)
   * @return the response body
   * @throws IOException if the request fails or the server answers with a status outside 200 to 299
   */
  String post(
      String url,
      int timeout,
      String userAgent,
      String content,
      String postContentType,
      boolean gzip)
      throws IOException;

  /** Posts content without adding a User-Agent or other request metadata. */
  String post(String url, int timeout, String content, String postContentType) throws IOException;

  /**
   * Aborts the transfer in progress: downloads stop at the next chunk and report cancellation to
   * the listener. The flag stays set until {@link #resetCancellation()} (a POST clears it when it
   * starts).
   */
  void cancel();

  /** Clears the canceled flag so that the client can be used again after {@link #cancel()}. */
  void resetCancellation();

  /** Returns whether {@link #cancel()} was called and not reset since. */
  boolean isCanceled();

  /**
   * Receives the progress of the requests made with a client, most useful for file downloads (the
   * {@code save} methods). Callbacks run on the thread that makes the request.
   */
  interface HttpClientListener {
    /**
     * The request failed.
     *
     * @param client the client that made the request
     * @param e the failure
     */
    void onError(HttpClient client, Throwable e);

    /**
     * A chunk of the response body arrived.
     *
     * @param client the client that made the request
     * @param buffer the buffer holding the chunk
     * @param offset where the chunk starts in the buffer
     * @param length number of bytes in the chunk
     */
    void onData(HttpClient client, byte[] buffer, int offset, int length);

    /**
     * The request finished successfully.
     *
     * @param client the client that made the request
     */
    void onComplete(HttpClient client);

    /**
     * The request was canceled with {@link HttpClient#cancel()}.
     *
     * @param client the client that made the request
     */
    void onCancel(HttpClient client);

    /**
     * The response headers of a download arrived, before its body.
     *
     * @param httpClient the client that made the request
     * @param headerFields the response headers, name to values
     */
    void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields);
  }

  /**
   * Base class of {@link HttpClientListener} with empty methods, for listeners that care about only
   * some events.
   */
  abstract class HttpClientListenerAdapter implements HttpClientListener {
    /** Ignores the failure. */
    public void onError(HttpClient client, Throwable e) {}

    /** Ignores the data chunk. */
    public void onData(HttpClient client, byte[] buffer, int offset, int length) {}

    /** Ignores completion. */
    public void onComplete(HttpClient client) {}

    /** Ignores cancellation. */
    public void onCancel(HttpClient client) {}

    /** Ignores the response headers. */
    public void onHeaders(HttpClient httpClient, Map<String, List<String>> headerFields) {}
  }

  /** A resumed download could not continue where the file ended. */
  class HttpRangeException extends IOException {

    HttpRangeException(String message) {
      super(message);
    }
  }

  /**
   * The server could not be reached, or stopped sending before the reply was whole; the cause says
   * how. Asking again can help, unlike after a refused request, a certificate that isn't trusted or
   * a file that can't be written, which fail with other exceptions.
   */
  final class ConnectionLostException extends IOException {

    /** Creates the exception for the failure that the connection had. */
    public ConnectionLostException(IOException cause) {
      super(cause);
    }
  }

  /**
   * The server ignored the {@code Range} request of a resumed download (it did not answer {@code
   * 206 Partial Content}), or has another file by now.
   */
  final class RangeNotSupportedException extends HttpRangeException {

    RangeNotSupportedException(String message) {
      super(message);
    }
  }

  /** The server's {@code Content-Range} starts somewhere other than the end of the partial file. */
  final class HttpRangeOutOfBoundsException extends HttpRangeException {

    HttpRangeOutOfBoundsException(long rangeStart, long expectedRangeStart) {
      super(
          "HttpRange Out of Bounds error: start="
              + rangeStart
              + " expected start="
              + expectedRangeStart);
    }
  }

  /**
   * A POST was answered with a status outside 200 to 299; the status is available through the
   * package-private {@code getResponseCode()}.
   */
  final class ResponseCodeNotSupportedException extends IOException {
    private final int responseCode;

    ResponseCodeNotSupportedException(int code) {
      responseCode = code;
    }

    int getResponseCode() {
      return responseCode;
    }
  }
}
