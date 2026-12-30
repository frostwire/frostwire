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

package com.limegroup.gnutella;

import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import com.frostwire.util.UrlUtils;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.OtherInstanceNotice;
import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import org.apache.commons.io.IOUtils;
import org.limewire.util.StringUtils;

/**
 * Local control channel used to hand work to an already running FrostWire. A second instance, or a
 * browser, sends an HTTP GET to a tiny server bound to 127.0.0.1 on port 45099 ({@code /download}
 * for magnets and torrents, {@code /show} to bring the window to the front). Web pages can send
 * such a request too, so only another FrostWire may name a file. Also queues a request given on the
 * command line until the UI is ready.
 */
public class ExternalControl {
  private static final Logger LOG = Logger.getLogger(ExternalControl.class);
  private static final String NL = "\015\012";
  private static final String LOCALHOST_IP = "127.0.0.1";
  private static final String LOCALHOST_NAME = "localhost";
  private static final int SERVER_PORT = 45099;
  private static final int READ_TIMEOUT_MS = 10_000;
  private static final int MAX_REQUEST_LENGTH = 1024 * 1024;

  /** Sent by a FrostWire that hands a link or file to the one already running. */
  private static final String INSTANCE_HEADER = "X-FrostWire-Instance";

  private static ExternalControl INSTANCE;
  private final ActivityCallback activityCallback;
  private volatile String enqueuedRequest = null;
  // seams for tests: the port, the pause after a failure, ask a running FrostWire, tell the user,
  // end this process
  int serverPort = SERVER_PORT;
  long retryPauseMs = 1_000;
  Predicate<String> otherInstanceProbe = this::testForFrostWire;
  Runnable otherInstanceNotice = OtherInstanceNotice::show;
  IntConsumer exit = System::exit;

  ExternalControl(ActivityCallback activityCallback) {
    this.activityCallback = activityCallback;
  }

  /**
   * Returns the process-wide instance, creating it with the given callback on first use. The
   * callback of later calls is ignored; the lazy creation is not synchronized.
   *
   * @param activityCallback the UI callback used to restore the window and start downloads
   */
  public static ExternalControl instance(ActivityCallback activityCallback) {
    if (INSTANCE == null) {
      INSTANCE = new ExternalControl(activityCallback);
    }
    return INSTANCE;
  }

  /**
   * Starts a background thread that accepts connections on 127.0.0.1:45099 and serves each request
   * on its own thread. Only loopback peers are answered. If the port can't be had, that is logged
   * and no requests are received.
   */
  public void startServer() {
    new Thread(
            () -> {
              try (ServerSocket server =
                  new ServerSocket(serverPort, 50, InetAddress.getByName(LOCALHOST_IP))) {
                acceptAll(server, connection -> new Thread(connection).start());
              } catch (IOException e) {
                LOG.error("Can't receive links from other programs on port " + serverPort, e);
              }
            })
        .start();
  }

  /**
   * Hands every connection to {@code threads} until the server is closed. One that fails, also for
   * lack of memory, doesn't end this: a FrostWire that no longer answers here gets no links, and
   * the next one the user opens starts a second FrostWire.
   */
  void acceptAll(ServerSocket server, Executor threads) {
    Class<?> lastFailure = null; // the first of a row of the same kind says it all
    while (!server.isClosed()) {
      try {
        accept(server, threads);
        lastFailure = null;
      } catch (IOException | RuntimeException | OutOfMemoryError e) {
        if (server.isClosed()) {
          return;
        }
        if (e.getClass() != lastFailure) {
          report(e);
        }
        lastFailure = e.getClass();
        pause();
      }
    }
  }

  private void accept(ServerSocket server, Executor threads) throws IOException {
    Socket socket = server.accept();
    try {
      threads.execute(() -> answer(socket));
    } catch (RuntimeException | OutOfMemoryError e) {
      socket.close();
      throw e;
    }
  }

  /** Reports a failure, and lets nothing out: without memory, this can fail too. */
  private static void report(Throwable e) {
    try {
      LOG.error("A connection from another program failed", e);
      if (e instanceof OutOfMemoryError) {
        Thread thread = Thread.currentThread();
        thread.getUncaughtExceptionHandler().uncaughtException(thread, e);
      }
    } catch (RuntimeException | OutOfMemoryError lost) {
      // the report is lost, the links that come later are not
    }
  }

  /** Keeps a lasting failure from taking a processor. */
  private void pause() {
    try {
      Thread.sleep(retryPauseMs);
    } catch (InterruptedException e) {
      // only closing the server ends the loop
    }
  }

  private void answer(Socket socket) {
    boolean closeSocket = true;
    try {
      String address = socket.getInetAddress().getHostAddress();
      if (address.equals(LOCALHOST_NAME) || address.equals(LOCALHOST_IP)) {
        socket.setSoTimeout(READ_TIMEOUT_MS);
        closeSocket = serve(socket.getInputStream(), socket.getOutputStream());
      }
    } catch (IOException | RuntimeException e) {
      LOG.warn("A request from another program failed", e);
    } finally {
      if (closeSocket) {
        IOUtils.closeQuietly(socket);
      }
    }
  }

  /**
   * Reads one request and answers it. One that is too large gets no answer. Returns whether the
   * connection can be closed.
   */
  boolean serve(InputStream is, OutputStream os) throws IOException {
    Reader reader = new BufferedReader(new InputStreamReader(is, GUIUtils.DEFAULT_ENCODING));
    int left = MAX_REQUEST_LENGTH;
    String request = null;
    Map<String, String> headers = new HashMap<>();
    while (true) {
      String line = readLine(reader, left);
      if (line == null) {
        return true;
      }
      left -= line.length() + 1;
      if (request == null) {
        request = line;
      } else if (line.isEmpty()) {
        break;
      } else {
        int colon = line.indexOf(':');
        if (colon > 0) {
          headers.putIfAbsent(
              line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
              line.substring(colon + 1).trim());
        }
      }
    }
    int end = request.lastIndexOf(' ');
    if (!request.toUpperCase(Locale.ROOT).startsWith("GET ") || end < 4) {
      return true;
    }
    return process(request.substring(4, end), isFromFrostWire(headers), os);
  }

  /** Returns a line without its end, or null if it is longer than {@code max} or has no end. */
  private static String readLine(Reader reader, int max) throws IOException {
    StringBuilder line = new StringBuilder();
    int c;
    while ((c = reader.read()) != '\n') {
      if (c == -1 || line.length() >= max) {
        return null;
      }
      line.append((char) c);
    }
    int last = line.length() - 1;
    return last >= 0 && line.charAt(last) == '\r' ? line.substring(0, last) : line.toString();
  }

  /**
   * Whether another FrostWire sent the request, not a web page. A browser doesn't let a page add
   * our header to a request to another site without asking that site first, which this server never
   * allows. A page whose own domain name points at 127.0.0.1 can add it, but not change Host.
   */
  private boolean isFromFrostWire(Map<String, String> headers) {
    return headers.containsKey(INSTANCE_HEADER.toLowerCase(Locale.ROOT))
        && (LOCALHOST_IP + ":" + serverPort).equals(headers.get("host"));
  }

  @SuppressWarnings("RedundantThrows")
  boolean process(String get, boolean fromFrostWire, OutputStream os) throws IOException {
    Map<String, String> original_params = new HashMap<>();
    Map<String, String> lc_params = new HashMap<>();
    List<String> source_params = new ArrayList<>();
    int pos = get.indexOf('?');
    String arg_str;
    if (pos == -1) {
      arg_str = "";
    } else {
      arg_str = get.substring(pos + 1);
      pos = arg_str.lastIndexOf(' ');
      if (pos >= 0) {
        arg_str = arg_str.substring(0, pos).trim();
      }
      StringTokenizer tok = new StringTokenizer(arg_str, "&");
      while (tok.hasMoreTokens()) {
        String arg = tok.nextToken();
        pos = arg.indexOf('=');
        if (pos == -1) {
          String lhs = arg.trim();
          original_params.put(lhs, "");
          lc_params.put(lhs.toLowerCase(GUIUtils.LOCALE_ENGLISH), "");
        } else {
          String lhs = arg.substring(0, pos).trim();
          String lc_lhs = lhs.toLowerCase(GUIUtils.LOCALE_ENGLISH);
          // Lenient: a stray % in a forwarded value must not throw out of this handler.
          String rhs = UrlUtils.decode(arg.substring(pos + 1).trim());
          original_params.put(lhs, rhs);
          lc_params.put(lc_lhs, rhs);
          if (lc_lhs.equals("xsource")) {
            source_params.add(rhs);
          }
        }
      }
    }
    if (get.startsWith("/download")) {
      String info_hash = lc_params.get("info_hash");
      if (info_hash != null) {
        if (activityCallback.isRemoteDownloadsAllowed()) {
          writeJSReply(os, "checkResult(1);");
          handleTorrentMagnetRequest("magnet:?xt=urn:btih:" + info_hash + '&' + arg_str);
        } else {
          writeJSReply(os, "checkResult(0);");
        }
        return true;
      } else {
        // this handles when FrostWire is already open. The second instance forwarded
        // parameters to us via HTTP, encoding the url once (testForFrostWire); the parameter
        // parsing above already decoded it. Decoding it again turned the link's own escapes
        // (%25, +) into literal characters.
        String url = lc_params.get("url");
        if (!StringUtils.isNullOrEmpty(url) && activityCallback.isRemoteDownloadsAllowed()) {
          boolean link = UrlUtils.isTorrentLink(url);
          if (url.startsWith("magnet:?") || UrlUtils.isMagnetLink(url)) {
            handleTorrentMagnetRequest(url);
          } else if (link || url.startsWith("file://") || isTorrentFile(url)) {
            // Opening a file asks the user nothing, and a network path makes Windows log in to the
            // server it names. A web page may not make FrostWire fetch an address either.
            if (!fromFrostWire) {
              LOG.warn("Refused a request to open a torrent that didn't come from FrostWire");
              writeForbidden(os);
              return true;
            }
            if (link) {
              handleTorrentMagnetRequest(url);
            } else {
              handleTorrentRequest(url);
            }
          }
        }
        writeHTTPReply(os);
        return true;
      }
    } else if (get.startsWith("/show")) {
      writeHTTPReply(os);
      restoreApplication();
      return true;
    }
    writeNotFound(os);
    return true;
  }

  private void writeForbidden(OutputStream os) {
    PrintWriter pw = new PrintWriter(new OutputStreamWriter(os));
    pw.print("HTTP/1.1 403 Forbidden" + NL + "Content-Length: 0" + NL + NL);
    pw.flush();
  }

  private void writeNotFound(OutputStream os) {
    PrintWriter pw = new PrintWriter(new OutputStreamWriter(os));
    pw.print("HTTP/1.0 404 Not Found" + NL + NL);
    pw.flush();
  }

  private void writeJSReply(OutputStream os, String string) {
    PrintWriter pw = new PrintWriter(new OutputStreamWriter(os));
    pw.print("HTTP/1.1 200 OK" + NL);
    pw.print("Cache-Control: no-cache" + NL);
    pw.print("Pragma: no-cache" + NL);
    pw.print("Content-Type: text/javascript" + NL);
    pw.print("Content-Length: " + string.length() + NL + NL);
    pw.write(string);
    pw.flush();
  }

  private void writeHTTPReply(OutputStream os) {
    PrintWriter pw = new PrintWriter(new OutputStreamWriter(os));
    pw.print("HTTP/1.1 200 OK" + NL);
    pw.print("Cache-Control: no-cache" + NL);
    pw.print("Pragma: no-cache" + NL);
    pw.print("Content-Type: text/plain" + NL);
    pw.print("Content-Length: " + "Running".length() + NL + NL);
    pw.write("Running");
    pw.flush();
  }

  /**
   * Concatenates the command line arguments, without separators, into one request string.
   *
   * @param args the program arguments @return the concatenation of all arguments, empty when there
   *     are none
   */
  public String preprocessArgs(String[] args) {
    LOG.info("enter proprocessArgs");
    StringBuilder arg = new StringBuilder();
    for (String s : args) {
      arg.append(s);
    }
    return arg.toString();
  }

  /**
   * Uses the magnet infrastructure to check if FrostWire is running. If it is, it is restored, the
   * user is told in a message box that only one FrostWire can run at a time on a computer, and this
   * instance exits. Note that the already-running FrostWire is not checked for 'allow multiple
   * instances' -- only the instance that was just started.
   */
  public void checkForActiveFrostWire() {
    if (otherInstanceProbe.test(null)) {
      LOG.info("checkForActiveFrostWire: another FrostWire is running on this computer, exiting");
      otherInstanceNotice.run();
      exit.accept(0);
    }
  }

  /**
   * Asks a running instance on this machine to handle the given link or file, and exits this
   * process with status 0 if one answered. A link or .torrent is handed over silently, that is what
   * opening it asked for; any other argument gets the message box of {@link
   * #checkForActiveFrostWire()}. Only acts on Windows and Linux.
   *
   * @param arg a magnet URI, an http(s) link or a path ending in {@code .torrent}; anything else
   *     just asks the running instance to show itself
   */
  public void checkForActiveFrostWire(String arg) {
    if ((OSUtils.isWindows() || OSUtils.isLinux()) && otherInstanceProbe.test(arg)) {
      LOG.info("checkForActiveFrostWire: handed over to the FrostWire already running, exiting");
      if (!isDownloadRequest(arg)) {
        otherInstanceNotice.run();
      }
      exit.accept(0);
    }
  }

  /**
   * Whether a startup argument is something the running FrostWire downloads (a magnet, an http(s)
   * link or a .torrent file) rather than a plain start.
   *
   * @param arg the argument, may be null
   * @return true for a magnet URI, an http(s) link or a path ending in {@code .torrent} in any case
   */
  static boolean isDownloadRequest(String arg) {
    return arg != null
        && (arg.startsWith("http://")
            || arg.startsWith("https://")
            || arg.startsWith("magnet:?")
            || UrlUtils.isTorrentLink(arg)
            || isTorrentFile(arg));
  }

  /**
   * Remembers a request to run later with {@link #runQueuedControlRequest()}, replacing any request
   * that was already queued.
   *
   * @param arg the magnet URI or torrent path given at startup
   */
  public void enqueueControlRequest(String arg) {
    enqueuedRequest = arg;
  }

  /**
   * Runs and clears the request stored by {@link #enqueueControlRequest(String)}, if any: magnets,
   * web links to torrents and .torrent paths are handed to the {@link ActivityCallback}. Does
   * nothing when nothing is queued.
   */
  public void runQueuedControlRequest() {
    if (enqueuedRequest != null) {
      String request = enqueuedRequest;
      enqueuedRequest = null;
      if (UrlUtils.isTorrentLink(request)) {
        LOG.info(
            "ExternalControl.runQueuedControlRequest() handleTorrentMagnetRequest() - " + request);
        handleTorrentMagnetRequest(request);
      } else if (isTorrentFile(request)) {
        LOG.info("ExternalControl.runQueuedControlRequest() handleTorrentRequest() - " + request);
        handleTorrentRequest(request);
      } else {
        LOG.info("ExternalControl.runQueuedControlRequest() handleMagnetRequest() - " + request);
        handleMagnetRequest(request);
      }
    }
  }

  /** Any valid magnet form: {@code dn} or {@code tr} may come first (frostwire/frostwire#1513). */
  private boolean isTorrentMagnetRequest(String request) {
    return UrlUtils.isMagnetLink(request);
  }

  private void handleTorrentMagnetRequest(String request) {
    ActivityCallback callback = restoreApplication();
    LOG.info(
        "handleTorrentMagnetRequest restored application. About to callback.handleTorrentMagnet()");
    callback.handleTorrentMagnet(UrlUtils.normalizeTorrentLink(request), true);
  }

  /** A path ending in {@code .torrent} in any case. Ask about links first: they may end so too. */
  private static boolean isTorrentFile(String arg) {
    String path = arg.trim().toLowerCase(Locale.ROOT);
    // magnets pointing to .torrent files are just magnets for now
    return path.endsWith(".torrent") && !path.startsWith("magnet:");
  }

  // refactored the download logic into a separate method
  private void handleMagnetRequest(String arg) {
    LOG.info("enter handleMagnetRequest");
    if (isTorrentMagnetRequest(arg)) {
      LOG.info("ExternalControl.handleMagnetRequest(" + arg + ") -> handleTorrentMagnetRequest()");
      handleTorrentMagnetRequest(arg);
      return;
    }
    // ActivityCallback callback = restoreApplication();
    MagnetOptions[] options = MagnetOptions.parseMagnet(arg);
    if (options.length == 0) {
      LOG.warn("Invalid magnet, ignoring: " + arg);
    }
  }

  private ActivityCallback restoreApplication() {
    activityCallback.restoreApplication();
    activityCallback.showDownloads();
    return activityCallback;
  }

  private void handleTorrentRequest(String arg) {
    LOG.info("enter handleTorrentRequest");
    ActivityCallback callback = restoreApplication();
    File torrentFile = new File(arg.trim());
    callback.handleTorrent(torrentFile);
  }

  /**
   * Check if the client is already running, and if so, pop it up. Sends the MAGNET message along
   * the given socket.
   *
   * @return true if a local FrostWire responded with a true.
   */
  private boolean testForFrostWire(String arg) {
    try {
      // LOG.info("testForFrostWire(arg = ["+arg+"])");
      String urlParameter;
      if (isDownloadRequest(arg)) {
        urlParameter = "/download?url=" + UrlUtils.encode(arg);
      } else {
        urlParameter = "/show";
      }
      // LOG.info("urlParameter = " + urlParameter);
      final String response =
          HttpClientFactory.getInstance(HttpClientFactory.HttpContext.MISC)
              .get(
                  "http://" + LOCALHOST_IP + ":" + serverPort + urlParameter,
                  1000,
                  null,
                  null,
                  null,
                  Map.of(INSTANCE_HEADER, "1"));
      if (response != null) {
        return true;
      }
    } catch (Exception ignored) {
    }
    return false;
  }
}
