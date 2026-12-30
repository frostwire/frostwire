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

import com.frostwire.util.*;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLPeerUnverifiedException;
import okhttp3.*;
import okio.Buffer;
import okio.BufferedSink;
import okio.GzipSink;
import okio.Okio;

/**
 * COMMON An OkHttpClient based AbstractHttpClient.
 *
 * <p>SECURITY AUDIT NOTE (C24): Crawl URLs and fetchBytes URLs are taken from search-result
 * HTML/JSON with no host validation at the HTTP client layer. The Ssl.FWHostnameVerifier domain
 * list only decides which hosts get the lenient TLS checks of the scraped search sites; every other
 * host gets the browser's checks (trusted chain, certificate naming the host). An allowlist check
 * rejecting loopback/internal IPs (127.0.0.0/8, 10.0.0.0/8, 169.254.0.0/16) was considered but
 * intentionally left as-is. Do NOT add IP-range blocking without verifying it doesn't break
 * legitimate CDN/cloud-fronted sites.
 *
 * @author gubatron
 * @author aldenml
 */
public class OkHttpClientWrapper extends AbstractHttpClient {
  /**
   * Connection pool shared by every OkHttp client of the process (up to 8 idle connections kept for
   * 30 seconds). {@link #cancelAllRequests()} evicts it.
   */
  public static final ConnectionPool CONNECTION_POOL = new ConnectionPool(8, 30, TimeUnit.SECONDS);

  private static final Logger LOG = Logger.getLogger(OkHttpClientWrapper.class);

  /**
   * Maximum response body size for get() and post() (16 MB, unzipped). Prevents OOM from malicious
   * servers.
   */
  private static final long MAX_STRING_RESPONSE_BYTES = 16L * 1024 * 1024;

  /** Maximum response body size for getBytes() (32 MB — allows large .torrent files). */
  private static final long MAX_BYTES_RESPONSE_BYTES = 32L * 1024 * 1024;

  private static final Pattern CONTENT_RANGE_PATTERN =
      Pattern.compile("^bytes (\\d+)-\\d+/(\\d+|\\*)$", Pattern.CASE_INSENSITIVE);

  /**
   * Bytes asked for at a time from a host that slows down whole-file requests. Telluride's formats
   * carry the same number as {@code http_chunk_size}.
   */
  private static final long PACED_HOST_RANGE_BYTES = 10L * 1024 * 1024;

  private static final int HTTP_RANGE_NOT_SATISFIABLE = 416;

  private final ThreadPool pool;
  private final OkHttpClient sharedClient;

  /** The file saved last, its whole size and its ETag; -1 and null when the server gave none. */
  private File knownFile;

  private long knownSize;
  private String knownTag;

  /**
   * Creates a client whose requests are dispatched on the given pool, with HTTP/2 allowed.
   *
   * @param pool the thread pool used by the OkHttp dispatcher
   */
  public OkHttpClientWrapper(final ThreadPool pool) {
    this(pool, false);
  }

  /**
   * Creates a client whose requests are dispatched on the given pool.
   *
   * @param pool the thread pool used by the OkHttp dispatcher
   * @param http1Only {@code true} to restrict the client to HTTP/1.1
   */
  public OkHttpClientWrapper(final ThreadPool pool, boolean http1Only) {
    this.pool = pool;
    OkHttpClient.Builder builder = newOkHttpClient(pool);
    if (http1Only) {
      builder.protocols(Collections.singletonList(Protocol.HTTP_1_1));
    }
    this.sharedClient = builder.build();
  }

  /** The protocols this client offers to a server. */
  List<Protocol> protocols() {
    return sharedClient.protocols();
  }

  /**
   * Evicts every connection of the shared {@link #CONNECTION_POOL} from a new background thread,
   * which closes the idle ones. Used when searches are canceled and when the app shuts down.
   * Returns immediately and never throws.
   */
  public static void cancelAllRequests() {
    try {
      // We're in common so we'll just fire off this one thread here.
      // This occurs when we cancel searches and when we shutdown the app.
      new Thread("OkHttpClientWrapper::cancelAllRequests") {
        @Override
        public void run() {
          try {
            CONNECTION_POOL.evictAll();
          } catch (Throwable t) {
            LOG.error(t.getMessage(), t);
          }
        }
      }.start();
    } catch (Throwable ignored) {
    }
  }

  /**
   * Creates the OkHttp builder shared by all FrostWire clients: dispatcher on {@code pool}, the
   * shared {@link #CONNECTION_POOL}, redirects followed, a 10 second connect timeout, a 5 second
   * ping interval and the trust settings of {@link #configNullSsl(OkHttpClient.Builder)}.
   *
   * @param pool the thread pool used by the OkHttp dispatcher
   * @return a configured builder, not yet built
   */
  public static OkHttpClient.Builder newOkHttpClient(ThreadPool pool) {
    OkHttpClient.Builder searchClient = new OkHttpClient.Builder();
    searchClient.dispatcher(new Dispatcher(pool));
    searchClient.connectionPool(CONNECTION_POOL);
    searchClient.followRedirects(true);
    searchClient.connectTimeout(DEFAULT_TIMEOUT, TimeUnit.MILLISECONDS);
    searchClient.pingInterval(5, TimeUnit.SECONDS);
    searchClient = configNullSsl(searchClient);
    return searchClient;
  }

  /**
   * Configures the builder's TLS: certificates are checked by {@link
   * com.frostwire.util.Ssl#nullTrustManager()} and host names by {@link
   * com.frostwire.util.Ssl#fwHostnameVerifier()} (lenient for the scraped search sites, like a
   * browser for every other host), redirects between HTTP and HTTPS are followed, and clear text
   * plus all TLS versions and cipher suites are enabled.
   *
   * @param b the builder to configure
   * @return the same builder
   */
  public static OkHttpClient.Builder configNullSsl(OkHttpClient.Builder b) {
    b.followSslRedirects(true);
    b.hostnameVerifier(Ssl.fwHostnameVerifier());
    b.sslSocketFactory(Ssl.nullSocketFactory(), Ssl.nullTrustManager());
    ConnectionSpec spec0 = cipherSpec(ConnectionSpec.CLEARTEXT);
    ConnectionSpec spec1 = cipherSpec(ConnectionSpec.COMPATIBLE_TLS);
    ConnectionSpec spec2 = cipherSpec(ConnectionSpec.MODERN_TLS);
    ConnectionSpec spec3 = cipherSpec(ConnectionSpec.RESTRICTED_TLS);
    b.connectionSpecs(Arrays.asList(spec0, spec1, spec2, spec3));
    return b;
  }

  private static ConnectionSpec cipherSpec(ConnectionSpec spec) {
    ConnectionSpec.Builder b = new ConnectionSpec.Builder(spec);
    if (spec.isTls()) {
      b = b.allEnabledCipherSuites();
      b = b.allEnabledTlsVersions();
    }
    return b.build();
  }

  @Override
  public int head(String url, int connectTimeoutInMillis, Map<String, List<String>> outputHeaders)
      throws IOException {
    OkHttpClient client =
        sharedClient
            .newBuilder()
            .connectTimeout(connectTimeoutInMillis, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .build();
    Request req =
        new Request.Builder().url(url).header("User-Agent", DEFAULT_USER_AGENT).head().build();
    Response resp = client.newCall(req).execute();
    closeQuietly(resp.body());
    copyMultiMap(resp.headers().toMultimap(), outputHeaders);
    return resp.code();
  }

  @Override
  public byte[] getBytes(
      String url, int timeout, String userAgent, String referrer, String cookies) {
    byte[] result = null;
    OkHttpClient client =
        sharedClient
            .newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .build();
    final Request.Builder builder = prepareRequestBuilder(url, userAgent, referrer, cookies);
    ResponseBody responseBody = null;
    try {
      Response response = getSyncResponse(client, builder);
      int code = response.code();
      if (code < 200 || code >= 300) {
        LOG.warn(
            "OkHttpClientWrapper::getBytes - HTTP " + code + " for " + UrlUtils.logAddress(url));
        closeQuietly(response.body());
        return null;
      }
      responseBody = response.body();
      if (responseBody != null) {
        if (isLargerThan(responseBody, MAX_BYTES_RESPONSE_BYTES)) {
          LOG.warn(
              "OkHttpClientWrapper::getBytes - response too large (over "
                  + MAX_BYTES_RESPONSE_BYTES
                  + " bytes) for "
                  + UrlUtils.logAddress(url));
          closeQuietly(responseBody);
          return null;
        }
        result = responseBody.bytes();
      }
    } catch (Throwable e) {
      LOG.error("Error getting bytes from http body response: " + e.getMessage());
    } finally {
      if (responseBody != null) {
        closeQuietly(responseBody);
      }
    }
    return result;
  }

  @Override
  public String get(
      String url,
      int timeoutMillis,
      String userAgent,
      String referrer,
      String cookie,
      Map<String, String> customHeaders)
      throws IOException {
    String result = null;
    OkHttpClient client =
        sharedClient
            .newBuilder()
            .connectTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .build();
    final Request.Builder builder = prepareRequestBuilder(url, userAgent, referrer, cookie);
    addCustomHeaders(customHeaders, builder);
    ResponseBody responseBody = null;
    try {
      Response response = getSyncResponse(client, builder);
      int code = response.code();
      if (code < 200 || code >= 300) {
        LOG.warn("OkHttpClientWrapper::get - HTTP " + code + " for " + UrlUtils.logAddress(url));
        closeQuietly(response.body());
        return null;
      }
      responseBody = response.body();
      if (responseBody != null) {
        if (isLargerThan(responseBody, MAX_STRING_RESPONSE_BYTES)) {
          LOG.warn(
              "OkHttpClientWrapper::get - response too large (over "
                  + MAX_STRING_RESPONSE_BYTES
                  + " bytes) for "
                  + UrlUtils.logAddress(url));
          closeQuietly(responseBody);
          return null;
        }
        result = responseBody.string();
      }
    } catch (IOException ioe) {
      throw ioe;
    } catch (Throwable e) {
      LOG.error(e.getMessage(), e);
    } finally {
      if (responseBody != null) {
        closeQuietly(responseBody);
      }
    }
    return result;
  }

  @Override
  public void save(
      String url,
      File file,
      boolean resume,
      int timeout,
      String userAgent,
      String referrer,
      Map<String, String> extraHeaders)
      throws IOException {
    final boolean append = resume && file.exists();
    final long rangeStart = append ? file.length() : -1;
    // It is emptied when the reply arrives, not before: without one, it can still be continued.
    final FileOutputStream fos = openFile(file, true);
    final BufferedOutputStream bos = new BufferedOutputStream(fos, 32768); // 32 KiB buffer
    OkHttpClient client =
        sharedClient
            .newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .build();
    final Request.Builder builder = prepareRequestBuilder(url, userAgent, referrer, null);
    addCustomHeaders(extraHeaders, builder);
    final long totalBytesWritten;
    try {
      long rangeBytes = hasRange(extraHeaders) ? 0 : rangeBytes(url);
      totalBytesWritten =
          rangeBytes > 0
              ? saveInRanges(client, builder, url, file, rangeStart, rangeBytes, bos, fos)
              : saveAtOnce(client, builder, url, file, rangeStart, bos, fos);
      writeLastBytes(bos);
    } finally {
      closeQuietly(bos);
      closeQuietly(fos);
    }
    LOG.info(
        "OkHttpClientWrapper::save - finished, totalBytesWritten="
            + totalBytesWritten
            + " file="
            + file.getAbsolutePath());
    if (canceled) {
      onCancel();
    } else {
      onComplete();
    }
  }

  /** Opens the file a download is saved to; a test can make its writes fail. */
  FileOutputStream openFile(File file, boolean append) throws IOException {
    return new FileOutputStream(file, append);
  }

  /**
   * Writes what is still in the buffer and closes the file. That fails when the disk is full, for
   * example, and the file is then damaged: the download must not be reported as complete. For a
   * canceled one it doesn't matter, because it goes on from the bytes that did reach the file.
   */
  private void writeLastBytes(BufferedOutputStream bos) throws IOException {
    try {
      bos.close();
    } catch (IOException e) {
      if (!canceled) {
        throw e;
      }
    }
  }

  /**
   * How many bytes to ask for at a time when saving {@code url}, 0 to ask for the whole file. The
   * video host of YouTube sends a whole file at about twice the speed it plays at, and a range of
   * it as fast as the connection allows.
   */
  long rangeBytes(String url) {
    HttpUrl parsed = HttpUrl.parse(url);
    if (parsed == null) {
      return 0;
    }
    String host = parsed.host();
    return host.equals("googlevideo.com") || host.endsWith(".googlevideo.com")
        ? PACED_HOST_RANGE_BYTES
        : 0;
  }

  private static boolean hasRange(Map<String, String> headers) {
    if (headers != null) {
      for (String name : headers.keySet()) {
        if ("Range".equalsIgnoreCase(name)) {
          return true;
        }
      }
    }
    return false;
  }

  /** One request for everything from {@code rangeStart}, or for the whole file when it is -1. */
  private long saveAtOnce(
      OkHttpClient client,
      Request.Builder builder,
      String url,
      File file,
      long rangeStart,
      BufferedOutputStream bos,
      FileOutputStream fos)
      throws IOException {
    addRangeHeader(rangeStart, -1, builder);
    try (Response response = requestFile(client, builder)) {
      logSave(response, url);
      if (rangeStart >= 0) {
        requireMore(response, url);
      }
      requireSuccess(response, url, file, bos, fos);
      if (rangeStart >= 0) {
        requireRange(response, url, rangeStart);
        requireSameFile(file, response, url);
      } else {
        startFile(file, fos, response);
      }
      onHeaders(response.headers());
      long written = writeBody(response, url, bos);
      if (!canceled && rangeStart >= 0 && rangeStart + written < wholeSize(response)) {
        throw new ConnectionLostException(new EOFException("The server sent only a part"));
      }
      return written;
    }
  }

  /**
   * Saves the file with one request after another, each for the next {@code rangeBytes}. To the
   * listener it is one download: it gets the headers of the first response only, whose
   * Content-Range has the size of the file. A server that does not do ranges gets one request for
   * the whole file, as {@link #saveAtOnce} makes.
   */
  private long saveInRanges(
      OkHttpClient client,
      Request.Builder builder,
      String url,
      File file,
      long rangeStart,
      long rangeBytes,
      BufferedOutputStream bos,
      FileOutputStream fos)
      throws IOException {
    final long start = Math.max(0, rangeStart);
    long offset = start;
    long size = -1;
    while (!canceled) {
      final boolean first = offset == start;
      addRangeHeader(offset, offset + rangeBytes - 1, builder);
      try (Response response = requestFile(client, builder)) {
        if (first) {
          logSave(response, url);
        }
        if (response.code() == HTTP_RANGE_NOT_SATISFIABLE) {
          if (first && rangeStart < 0) {
            builder.removeHeader("Range");
            return saveAtOnce(client, builder, url, file, rangeStart, bos, fos);
          }
          if (!first && size < 0) {
            break; // the server never said the size, and the file ended with the last range
          }
          requireMore(response, url);
        }
        requireSuccess(response, url, file, bos, fos);
        if (first && rangeStart < 0 && response.code() != HttpURLConnection.HTTP_PARTIAL) {
          startFile(file, fos, response);
          onHeaders(response.headers()); // it ignored the range: this is the whole file
          return writeBody(response, url, bos);
        }
        requireRange(response, url, offset);
        long total = contentRangeTotal(response.header("Content-Range"));
        if (first) {
          if (rangeStart < 0) {
            startFile(file, fos, response);
          } else {
            requireSameFile(file, response, url);
          }
          size = total;
          onHeaders(response.headers());
        } else if (size >= 0 && total >= 0 && total != size) {
          throw new IOException(
              "The file changed while downloading, from "
                  + size
                  + " to "
                  + total
                  + " bytes: "
                  + UrlUtils.logAddress(url));
        }
        long written = writeBody(response, url, bos);
        offset += written;
        if (size >= 0 ? offset >= size : written < rangeBytes) {
          break;
        }
        if (written == 0 && !canceled) {
          throw new IOException("Empty bytes range from " + UrlUtils.logAddress(url));
        }
      }
    }
    return offset - start;
  }

  private static void logSave(Response response, String url) {
    LOG.info(
        "OkHttpClientWrapper::save - HTTP "
            + response.code()
            + " "
            + response.message()
            + " url="
            + UrlUtils.logAddress(url));
  }

  private static void requireSuccess(
      Response response, String url, File file, BufferedOutputStream bos, FileOutputStream fos)
      throws IOException {
    if (response.isSuccessful()) {
      return;
    }
    closeQuietly(bos);
    closeQuietly(fos);
    if (file.length() == 0) { // opening it made it
      file.delete();
    }
    throw new IOException(
        "HTTP " + response.code() + " " + response.message() + " url=" + UrlUtils.logAddress(url));
  }

  private void startFile(File file, FileOutputStream fos, Response response) throws IOException {
    fos.getChannel().truncate(0);
    knownFile = file;
    knownSize = wholeSize(response);
    knownTag = response.header("ETag");
  }

  /** Bytes of a file that was replaced on the server must not be added to those of the old one. */
  private void requireSameFile(File file, Response response, String url) throws IOException {
    if (!file.equals(knownFile)) {
      return; // saved by another client: nothing to compare with
    }
    long size = wholeSize(response);
    String tag = response.header("ETag");
    if ((size >= 0 && knownSize >= 0 && size != knownSize)
        || (tag != null && knownTag != null && !tag.equals(knownTag))) {
      throw new RangeNotSupportedException("The file has changed: " + UrlUtils.logAddress(url));
    }
  }

  /** The size of the whole file, or -1 when the server does not say it. */
  private static long wholeSize(Response response) {
    return response.code() == HttpURLConnection.HTTP_PARTIAL
        ? contentRangeTotal(response.header("Content-Range"))
        : response.body().contentLength();
  }

  /** The file on the server ends before ours does, so it is not the one that ours began with. */
  private static void requireMore(Response response, String url) throws IOException {
    if (response.code() == HTTP_RANGE_NOT_SATISFIABLE) {
      throw new RangeNotSupportedException("Nothing to continue: " + UrlUtils.logAddress(url));
    }
  }

  private void requireRange(Response response, String url, long rangeStart) throws IOException {
    if (response.code() != HttpURLConnection.HTTP_PARTIAL) {
      throw new RangeNotSupportedException(
          "Server ignored bytes range request for " + UrlUtils.logAddress(url));
    }
    long responseRangeStart = contentRangeStart(response.header("Content-Range"));
    if (responseRangeStart != rangeStart) {
      throw new HttpRangeOutOfBoundsException(responseRangeStart, rangeStart);
    }
  }

  /** Copies the body to {@code out}, telling the listener, until it ends or is canceled. */
  private long writeBody(Response response, String url, BufferedOutputStream out)
      throws IOException {
    ResponseBody responseBody = response.body();
    if (responseBody == null) {
      throw new IOException("Empty HTTP response body for " + UrlUtils.logAddress(url));
    }
    final InputStream in = responseBody.byteStream();
    long written = 0;
    byte[] b = new byte[32768]; // 32 KiB buffer
    int n;
    while (!canceled && (n = readBody(in, b)) != -1) {
      if (!canceled) {
        out.write(b, 0, n);
        written += n;
        onData(b, 0, n);
      }
    }
    return written;
  }

  private Response requestFile(OkHttpClient client, Request.Builder builder) throws IOException {
    try {
      return getSyncResponse(client, builder);
    } catch (IOException e) {
      throw isUntrusted(e) ? e : new ConnectionLostException(e);
    }
  }

  private static int readBody(InputStream in, byte[] buffer) throws IOException {
    try {
      return in.read(buffer);
    } catch (IOException e) {
      throw new ConnectionLostException(e);
    }
  }

  /** Whether the server's certificate was refused. */
  private static boolean isUntrusted(Throwable e) {
    for (; e != null; e = e.getCause()) {
      if (e instanceof SSLPeerUnverifiedException || e instanceof CertificateException) {
        return true;
      }
    }
    return false;
  }

  private void onHeaders(Headers headers) {
    if (getListener() != null) {
      try {
        getListener().onHeaders(this, headers.toMultimap());
      } catch (Exception e) {
        LOG.warn(e.getMessage(), e);
      }
    }
  }

  @Override
  public String post(String url, int timeout, String userAgent, Map<String, String> formData)
      throws IOException {
    return post(
        url,
        timeout,
        userAgent,
        "application/x-www-form-urlencoded; charset=utf-8",
        getFormDataBytes(formData),
        false);
  }

  @Override
  public String post(
      String url,
      int timeout,
      String userAgent,
      String content,
      String postContentType,
      boolean gzip)
      throws IOException {
    return post(
        url, timeout, userAgent, postContentType, content.getBytes(StandardCharsets.UTF_8), gzip);
  }

  @Override
  public String post(String url, int timeout, String content, String postContentType)
      throws IOException {
    canceled = false;
    OkHttpClient client =
        sharedClient
            .newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .build();
    Request.Builder request =
        new Request.Builder()
            .url(url)
            .post(
                RequestBody.create(
                    content.getBytes(StandardCharsets.UTF_8), MediaType.parse(postContentType)));
    return getPostSyncResponse(client, request);
  }

  private String post(
      String url,
      int timeout,
      String userAgent,
      String postContentType,
      byte[] postData,
      boolean gzip)
      throws IOException {
    canceled = false;
    OkHttpClient.Builder clientBuilder =
        sharedClient
            .newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .followRedirects(false);
    if (gzip) {
      clientBuilder.addInterceptor(new GzipRequestInterceptor());
    }
    OkHttpClient client = clientBuilder.build();
    final Request.Builder builder = prepareRequestBuilder(url, userAgent, null, null);
    final RequestBody requestBody = RequestBody.create(postData, MediaType.parse(postContentType));
    builder.post(requestBody);
    return getPostSyncResponse(client, builder);
  }

  private String getPostSyncResponse(OkHttpClient client, Request.Builder builder)
      throws IOException {
    String result = null;
    final Response response = this.getSyncResponse(client, builder);
    try {
      int httpResponseCode = response.code();
      if (httpResponseCode < 200 || httpResponseCode >= 300) {
        throw new ResponseCodeNotSupportedException(httpResponseCode);
      }
      if (canceled) {
        onCancel();
      } else {
        ResponseBody body = response.body();
        if (isLargerThan(body, MAX_STRING_RESPONSE_BYTES)) {
          throw new IOException("Response over " + MAX_STRING_RESPONSE_BYTES + " bytes");
        }
        result = body.string();
        onComplete();
      }
    } finally {
      closeQuietly(response.body());
    }
    return result;
  }

  /**
   * Whether a response body has more than {@code limit} bytes, reading no more than it takes to
   * tell. What it reads stays buffered for {@code bytes()} or {@code string()}. The declared length
   * alone is not enough: a chunked reply has none, and neither has one that OkHttp unzips.
   */
  private static boolean isLargerThan(ResponseBody body, long limit) throws IOException {
    return body.contentLength() > limit || body.source().request(limit + 1);
  }

  private void addRangeHeader(long rangeStart, long rangeEnd, Request.Builder builderRef) {
    if (rangeStart < 0) {
      return;
    }
    StringBuilder sb = new StringBuilder();
    sb.append("bytes=");
    sb.append(rangeStart);
    sb.append('-');
    if (rangeEnd > 0 && rangeEnd > rangeStart) {
      sb.append(rangeEnd);
    }
    builderRef.header("Range", sb.toString());
  }

  private static long contentRangeStart(String contentRange) {
    return contentRangeNumber(contentRange, 1);
  }

  /** The size of the whole file, or -1 when the server does not say it. */
  private static long contentRangeTotal(String contentRange) {
    return contentRangeNumber(contentRange, 2);
  }

  private static long contentRangeNumber(String contentRange, int group) {
    if (contentRange == null) {
      return -1;
    }
    Matcher matcher = CONTENT_RANGE_PATTERN.matcher(contentRange);
    if (!matcher.matches()) {
      return -1;
    }
    try {
      return Long.parseLong(matcher.group(group));
    } catch (NumberFormatException ignored) {
      return -1;
    }
  }

  private Request.Builder prepareRequestBuilder(
      String url, String userAgent, String referrer, String cookie) {
    Request.Builder builder = new Request.Builder();
    builder.url(url);
    if (!StringUtils.isNullOrEmpty(userAgent)) {
      builder.header("User-Agent", userAgent);
    }
    builder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
    builder.header("Accept-Language", "en-us,en;q=0.5");
    if (!StringUtils.isNullOrEmpty(referrer)) {
      try {
        builder.header("Referer", referrer); // [sic - typo in HTTP protocol]
      } catch (IllegalArgumentException illegalEx) {
        LOG.info("Referer value: " + referrer);
        LOG.warn(illegalEx.getMessage(), illegalEx);
      }
    }
    if (!StringUtils.isNullOrEmpty(cookie)) {
      builder.header("Cookie", cookie);
    }
    return builder;
  }

  private void addCustomHeaders(Map<String, String> customHeaders, Request.Builder builder) {
    if (customHeaders != null && customHeaders.size() > 0) {
      for (Map.Entry<String, String> header : customHeaders.entrySet()) {
        try {
          builder.header(header.getKey(), header.getValue());
        } catch (Throwable e) {
          LOG.warn(
              "addCustomHeaders: skipping header '" + header.getKey() + "': " + e.getMessage(), e);
        }
      }
    }
  }

  private Response getSyncResponse(OkHttpClient client, Request.Builder builder)
      throws IOException {
    final Request request = builder.build();
    return client.newCall(request).execute();
  }

  /** This interceptor compresses the HTTP request body. Many web servers can't handle this! */
  class GzipRequestInterceptor implements Interceptor {
    @Override
    public Response intercept(Chain chain) throws IOException {
      Request originalRequest = chain.request();
      if (originalRequest.body() == null || originalRequest.header("Content-Encoding") != null) {
        return chain.proceed(originalRequest);
      }
      Request compressedRequest =
          originalRequest
              .newBuilder()
              .header("Content-Encoding", "gzip")
              .method(originalRequest.method(), forceContentLength(gzip(originalRequest.body())))
              .build();
      return chain.proceed(compressedRequest);
    }

    /** https://github.com/square/okhttp/issues/350 */
    private RequestBody forceContentLength(final RequestBody requestBody) throws IOException {
      final Buffer buffer = new Buffer();
      requestBody.writeTo(buffer);
      return new RequestBody() {
        @Override
        public MediaType contentType() {
          return requestBody.contentType();
        }

        @Override
        public long contentLength() {
          return buffer.size();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
          sink.write(buffer.snapshot());
        }
      };
    }

    private RequestBody gzip(final RequestBody body) {
      return new RequestBody() {
        @Override
        public MediaType contentType() {
          return body.contentType();
        }

        @Override
        public long contentLength() {
          return -1; // We don't know the compressed length in advance!
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
          BufferedSink gzipSink = Okio.buffer(new GzipSink(sink));
          body.writeTo(gzipSink);
          gzipSink.close();
        }
      };
    }
  }
}
