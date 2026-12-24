/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.frostwire.concurrent.concurrent.ExecutorsHelper;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.net.SocketFactory;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * One HTTP/1.1 request over a connection of its own to the user's IPFS node.
 *
 * <p>Not one of the app's HTTP clients, because a node answers an upload while it is still being
 * sent, with a line for each file: a client that reads the answer only after the last byte (all of
 * ours) and a node that waits for its answer to be read would wait for each other on a folder of
 * thousands of files. The answer is read on a thread of its own here. The node also reports a
 * failed upload in a trailer, which those clients hide.
 *
 * <p>It connects to the given address and no other: no proxy, no redirects, no retries.
 */
final class IpfsHttp {
  private static final int CONNECT_TIMEOUT_MS = 3_000;
  private static final int BUFFER_SIZE = 64 * 1024;
  private static final int MAX_LINE = 64 * 1024;
  private static final int MAX_HEADERS = 100;

  /** How long to look for the server's reason after it stopped accepting an upload. */
  private static final int REASON_TIMEOUT_MS = 3_000;

  private static final ScheduledExecutorService WATCHDOG =
      ExecutorsHelper.newScheduledThreadPool(1, "ipfs-node-timeout");

  /** Makes the TLS sockets; tests trust a certificate of their own. */
  static volatile Supplier<SocketFactory> tlsSockets = SSLSocketFactory::getDefault;

  private IpfsHttp() {}

  /** A TLS handshake that takes longer is given up. */
  private static final int HANDSHAKE_TIMEOUT_MS = 5_000;

  /** How much of a server's answer is read when only its headers matter. */
  private static final int MAX_HEAD = 1024 * 1024;

  /** Throws when a request must not be sent after all. */
  interface Check {
    void check() throws IOException;
  }

  /** Writes the body of a request. */
  interface Body {
    void writeTo(OutputStream out) throws IOException;
  }

  /**
   * An answer's status and headers.
   *
   * @param status the HTTP status code
   * @param headers the headers, and the trailers once the body was read, by lower case name
   */
  record Answer(int status, Map<String, String> headers) {
    /** The value of a header, or null. */
    String header(String name) {
      return headers.get(name);
    }
  }

  /**
   * Sends a GET and reads the status and headers of its answer; the body is never read.
   *
   * @param address the server
   * @param path the path to ask for, already escaped
   * @param range the value of the Range header
   * @param timeoutMs how long the whole exchange may take
   */
  static Answer get(IpfsAddress address, String path, String range, long timeoutMs)
      throws IOException {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
    try (Connection connection = connect(address)) {
      connection.closeAt(() -> deadline);
      InputStream in = input(connection, MAX_HEAD);
      OutputStream out = connection.socket.getOutputStream();
      out.write(head("GET", address, path, "Range: " + range));
      out.flush();
      return readHead(in);
    }
  }

  /**
   * Sends a POST whose body is streamed, handing over the lines of the answer as they come.
   *
   * @param address the server
   * @param path the path and query, already escaped
   * @param contentType the type of the body
   * @param connected called once connected and before anything is sent; what it throws comes out of
   *     here
   * @param body writes the body; when it throws, the request is cut short so the server can't take
   *     it for complete, and the exception comes out of here
   * @param stallMs how long to wait while nothing moves in either direction, or for the server to
   *     read more of the body, whatever it says meanwhile; and for the whole rest of the answer
   *     once the request is complete
   * @param maxAnswer how many bytes the answer may have
   * @param lines receives each line of the answer's body, on another thread, before this returns
   */
  static Answer post(
      IpfsAddress address,
      String path,
      String contentType,
      Check connected,
      Body body,
      long stallMs,
      long maxAnswer,
      Consumer<String> lines)
      throws IOException {
    try (Connection connection = connect(address)) {
      Progress progress = new Progress(TimeUnit.MILLISECONDS.toNanos(stallMs));
      connection.closeAt(progress::deadline);
      connected.check();
      FutureTask<Answer> answer = start(() -> readAnswer(connection, progress, maxAnswer, lines));
      ChunkedOutput out = new ChunkedOutput(connection.socket.getOutputStream(), progress, answer);
      boolean bodyGiven = false;
      try {
        out.writeHead(
            head(
                "POST",
                address,
                path,
                "Content-Type: " + contentType,
                "Transfer-Encoding: chunked"));
        body.writeTo(out);
        bodyGiven = true;
        out.finish();
        progress.requestComplete();
      } catch (IOException e) {
        if (!out.connectionFailed) {
          throw e;
        }
        return reasonFor(e, answer, bodyGiven);
      }
      return await(answer, Long.MAX_VALUE);
    }
  }

  /**
   * What the server said before it stopped listening, or the connection's own failure. A success
   * only counts once the whole body was given: a server may answer without waiting for the last,
   * empty chunk.
   */
  private static Answer reasonFor(IOException failure, FutureTask<Answer> answer, boolean bodyGiven)
      throws IOException {
    try {
      Answer early = await(answer, REASON_TIMEOUT_MS);
      if (bodyGiven || early.status() != 200) {
        return early;
      }
    } catch (IOException e) {
      failure.addSuppressed(e);
    }
    throw failure;
  }

  private static <T> FutureTask<T> start(Callable<T> work) {
    FutureTask<T> task = new FutureTask<>(work);
    Thread thread = new Thread(task, "ipfs-node");
    thread.setDaemon(true);
    thread.start();
    return task;
  }

  private static <T> T await(FutureTask<T> task, long timeoutMs) throws IOException {
    try {
      return task.get(timeoutMs, TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      throw e.getCause() instanceof IOException
          ? (IOException) e.getCause()
          : new IOException("the answer could not be read", e.getCause());
    } catch (TimeoutException e) {
      throw new SocketTimeoutException("no answer");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted", e);
    }
  }

  /** Reads the answer, and closes the connection: nothing else ends a write nobody reads. */
  private static Answer readAnswer(
      Connection connection, Progress progress, long maxAnswer, Consumer<String> lines)
      throws IOException {
    try (connection) {
      InputStream in = input(connection, maxAnswer);
      Answer answer = readHead(in);
      InputStream body = body(in, answer.headers());
      String line;
      while ((line = readLine(body)) != null) {
        progress.made();
        lines.accept(line);
      }
      return answer;
    }
  }

  /**
   * A connection with a deadline, which may move. A timer closes it then, because neither a read
   * nor a write can tell: TLS may read from the network many times before it has a byte of the
   * answer.
   */
  private static final class Connection implements Closeable {
    private final Socket tcp = new Socket(Proxy.NO_PROXY);
    private volatile LongSupplier deadlineNanos;
    private volatile boolean late;

    /** What to talk through: the connection itself, or TLS over it. */
    Socket socket = tcp;

    /** Takes the place of the deadline given before, if any. */
    void closeAt(LongSupplier deadlineNanos) {
      this.deadlineNanos = deadlineNanos;
      watch(deadlineNanos);
    }

    private void watch(LongSupplier deadline) {
      if (deadline != deadlineNanos || tcp.isClosed()) {
        return;
      }
      long left = deadline.getAsLong() - System.nanoTime();
      if (left > 0) {
        WATCHDOG.schedule(() -> watch(deadline), left, TimeUnit.NANOSECONDS);
        return;
      }
      late = true;
      try {
        close();
      } catch (IOException e) {
        // it is of no use any more
      }
    }

    /** Doesn't wait for a write in course, which closing TLS would do. */
    @Override
    public void close() throws IOException {
      tcp.close();
    }
  }

  /** When an upload last moved, and since when the server isn't reading what is being written. */
  private static final class Progress {
    private final long stallNanos;
    private volatile long last = System.nanoTime();
    private volatile long writeStart;
    private volatile boolean writing;
    private volatile boolean complete;

    Progress(long stallNanos) {
      this.stallNanos = stallNanos;
    }

    void made() {
      if (!complete) {
        last = System.nanoTime();
      }
    }

    /** From here on the answer has a fixed time to end: a server can always say one line more. */
    void requestComplete() {
      complete = true;
    }

    void writeStarts() {
      writeStart = System.nanoTime();
      writing = true;
    }

    void writeEnds() {
      made();
      writing = false;
    }

    long deadline() {
      return (writing ? writeStart : last) + stallNanos;
    }
  }

  private static Connection connect(IpfsAddress address) throws IOException {
    Connection connection = new Connection();
    try {
      connection.tcp.connect(
          new InetSocketAddress(address.connectHost(), address.port()), CONNECT_TIMEOUT_MS);
      if (address.isHttps()) {
        SSLSocket tls =
            (SSLSocket)
                ((SSLSocketFactory) tlsSockets.get())
                    .createSocket(connection.tcp, address.connectHost(), address.port(), true);
        SSLParameters parameters = tls.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(parameters);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HANDSHAKE_TIMEOUT_MS);
        connection.closeAt(() -> deadline);
        tls.startHandshake();
        connection.socket = tls;
      }
      return connection;
    } catch (IOException | RuntimeException e) {
      connection.close();
      throw e;
    }
  }

  private static byte[] head(String method, IpfsAddress address, String path, String... headers) {
    StringBuilder head = new StringBuilder();
    head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
    head.append("Host: ").append(address.authority()).append("\r\n");
    head.append("User-Agent: FrostWire\r\nConnection: close\r\n");
    for (String header : headers) {
      head.append(header).append("\r\n");
    }
    return head.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII);
  }

  private static InputStream input(Connection connection, long maxBytes) throws IOException {
    return new BufferedInputStream(new LimitedInput(connection, maxBytes), BUFFER_SIZE);
  }

  private static Answer readHead(InputStream in) throws IOException {
    while (true) {
      String statusLine = readLine(in);
      if (statusLine == null) {
        throw new EOFException("the connection was closed without an answer");
      }
      int status = status(statusLine);
      Map<String, String> headers = new HashMap<>();
      readHeaders(in, headers);
      if (status >= 200) {
        return new Answer(status, headers);
      }
    }
  }

  private static int status(String statusLine) throws IOException {
    String[] parts = statusLine.split(" ");
    if (parts.length > 1 && parts[0].startsWith("HTTP/1.") && parts[1].matches("[1-5][0-9]{2}")) {
      return Integer.parseInt(parts[1]);
    }
    throw new IOException("not an HTTP answer");
  }

  private static void readHeaders(InputStream in, Map<String, String> headers) throws IOException {
    for (int i = 0; i < MAX_HEADERS; i++) {
      String line = readLine(in);
      if (line == null) {
        throw new EOFException("the answer was cut short");
      }
      if (line.isEmpty()) {
        return;
      }
      int colon = line.indexOf(':');
      if (colon > 0) {
        headers.put(
            line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
            line.substring(colon + 1).trim());
      }
    }
    throw new IOException("too many headers");
  }

  /** The next line without its end, or null at the end of the stream. */
  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream line = new ByteArrayOutputStream();
    int b;
    while ((b = in.read()) != '\n') {
      if (b < 0) {
        return line.size() == 0 ? null : text(line);
      }
      if (line.size() == MAX_LINE) {
        throw new IOException("line too long");
      }
      line.write(b);
    }
    return text(line);
  }

  private static String text(ByteArrayOutputStream line) {
    String text = new String(line.toByteArray(), StandardCharsets.UTF_8);
    return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
  }

  private static InputStream body(InputStream in, Map<String, String> headers) throws IOException {
    if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding"))) {
      return new BodyInput(in, headers, true, 0);
    }
    long length = number(headers.get("content-length"));
    return length < 0 ? in : new BodyInput(in, headers, false, length);
  }

  /** The number in a header, or -1 when it is missing or not one. */
  static long number(String value) {
    try {
      return value == null ? -1 : Math.max(-1, Long.parseLong(value));
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /** Reads a connection, giving up when there is too much to read. */
  private static final class LimitedInput extends InputStream {
    private final Connection connection;
    private final InputStream in;
    private long bytesLeft;

    LimitedInput(Connection connection, long maxBytes) throws IOException {
      this.connection = connection;
      this.in = connection.socket.getInputStream();
      this.bytesLeft = maxBytes;
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      try {
        int read = in.read(b, off, len);
        bytesLeft -= read;
        if (bytesLeft >= 0) {
          return read;
        }
      } catch (IOException e) {
        throw connection.late ? new SocketTimeoutException("the server stopped answering") : e;
      }
      throw new IOException("the answer is too long");
    }
  }

  /** A body of a known length, or in chunks; an early end is an error, not the end. */
  private static final class BodyInput extends InputStream {
    private final InputStream in;
    private final Map<String, String> trailers;
    private final boolean chunked;
    private long left;
    private boolean first = true;
    private boolean ended;

    BodyInput(InputStream in, Map<String, String> trailers, boolean chunked, long length) {
      this.in = in;
      this.trailers = trailers;
      this.chunked = chunked;
      this.left = length;
    }

    @Override
    public int read() throws IOException {
      if (left == 0 && !ended) {
        ended = !chunked || !nextChunk();
      }
      if (ended) {
        return -1;
      }
      int b = in.read();
      if (b < 0) {
        throw new EOFException("the answer was cut short");
      }
      left--;
      return b;
    }

    private boolean nextChunk() throws IOException {
      if (!first) {
        readLine(in);
      }
      first = false;
      String size = readLine(in);
      if (size == null) {
        throw new EOFException("the answer was cut short");
      }
      try {
        left = Long.parseLong(size.split(";", 2)[0].trim(), 16);
      } catch (NumberFormatException e) {
        throw new IOException("bad chunk", e);
      }
      if (left > 0) {
        return true;
      }
      readHeaders(in, trailers);
      return false;
    }
  }

  /** Sends a body in chunks and records whether a failure was the connection's. */
  private static final class ChunkedOutput extends OutputStream {
    private final OutputStream out;
    private final Progress progress;
    private final FutureTask<Answer> answer;
    boolean connectionFailed;

    ChunkedOutput(OutputStream out, Progress progress, FutureTask<Answer> answer) {
      this.out = new BufferedOutputStream(out, BUFFER_SIZE);
      this.progress = progress;
      this.answer = answer;
    }

    void writeHead(byte[] head) throws IOException {
      send(head, 0, head.length);
    }

    @Override
    public void write(int b) throws IOException {
      write(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      if (len == 0) {
        return; // an empty chunk would end the body
      }
      byte[] size = (Integer.toHexString(len) + "\r\n").getBytes(StandardCharsets.US_ASCII);
      send(size, 0, size.length);
      send(b, off, len);
      send(new byte[] {'\r', '\n'}, 0, 2);
    }

    void finish() throws IOException {
      byte[] end = "0\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
      send(end, 0, end.length);
      progress.writeStarts();
      try {
        out.flush();
      } catch (IOException e) {
        connectionFailed = true;
        throw e;
      } finally {
        progress.writeEnds();
      }
    }

    private void send(byte[] b, int off, int len) throws IOException {
      try {
        if (answer.isDone()) {
          throw new IOException("the server answered before the upload ended");
        }
        progress.writeStarts();
        out.write(b, off, len);
      } catch (IOException e) {
        connectionFailed = true;
        throw e;
      } finally {
        progress.writeEnds();
      }
    }
  }
}
