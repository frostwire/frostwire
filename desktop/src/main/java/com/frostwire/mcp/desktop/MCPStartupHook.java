/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop;

import com.frostwire.mcp.MCPServer;
import com.frostwire.mcp.desktop.notifications.MCPNotificationBridge;
import com.frostwire.mcp.desktop.transport.TlsConfig;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.settings.MCPSettings;

/**
 * Owns the lifecycle of the single embedded MCP server, configured by {@code MCPSettings}: starts
 * it at application startup when enabled, and stops, restarts and reports on it for the UI. The
 * server reference is volatile; the start, stop and restart methods are not synchronized, so call
 * them from one thread at a time.
 */
public final class MCPStartupHook {

  private static final Logger LOG = Logger.getLogger(MCPStartupHook.class);

  private static volatile MCPServer mcpServer;

  private MCPStartupHook() {}

  /**
   * Starts the server at application startup when {@code MCP_SERVER_ENABLED} or {@code
   * MCP_SERVER_AUTO_START} is set; a failure is logged and not thrown.
   */
  public static void initialize() {
    boolean enabled = MCPSettings.MCP_SERVER_ENABLED.getValue();
    boolean autoStart = MCPSettings.MCP_SERVER_AUTO_START.getValue();
    if (!enabled && !autoStart) {
      return;
    }
    try {
      startServer();
    } catch (Exception e) {
      LOG.error("MCP auto-start failed: " + e.getMessage(), e);
    }
  }

  /**
   * Starts the server on the configured host and port (TLS per {@code MCP_SERVER_TLS_ENABLED}) and
   * connects it to the notification bridge. Does nothing if it is already running.
   *
   * @throws Exception if the server cannot be created or started, for example when the port is in
   *     use
   */
  public static void startServer() throws Exception {
    if (mcpServer != null) {
      LOG.info("MCP server already running, skipping start");
      return;
    }

    String host = MCPSettings.MCP_SERVER_HOST.getValue();
    int port = MCPSettings.MCP_SERVER_PORT.getValue();
    TlsConfig tlsConfig = new TlsConfig();
    tlsConfig.setEnabled(MCPSettings.MCP_SERVER_TLS_ENABLED.getValue());

    LOG.info(
        "Starting MCP server on " + host + ":" + port + " (TLS=" + tlsConfig.isEnabled() + ")");
    try {
      MCPServer server = FrostWireMCPServerFactory.createServer(host, port, tlsConfig);
      mcpServer = server;
      server.start();
      MCPNotificationBridge.instance().setServer(server);
      LOG.info("MCP server started successfully on " + host + ":" + port);
    } catch (Throwable e) {
      mcpServer = null;
      LOG.error("Failed to start MCP server: " + e.getMessage(), e);
      throw new Exception("Failed to start MCP server: " + e.getMessage(), e);
    }
  }

  /**
   * Detaches the notification bridge and stops the server; a no-op when none is running. Errors
   * while stopping are logged.
   */
  public static void stopServer() {
    MCPServer server = mcpServer;
    if (server != null) {
      try {
        MCPNotificationBridge.instance().setServer(null);
        server.stop();
      } catch (Throwable e) {
        LOG.error("Error stopping MCP server: " + e.getMessage(), e);
      } finally {
        mcpServer = null;
      }
    }
  }

  /**
   * Stops the server, waits up to 3 seconds for the port to be released, then starts it again with
   * the current settings. Blocks while waiting.
   *
   * @throws Exception if the new server cannot be started
   */
  public static void restartServer() throws Exception {
    String host = MCPSettings.MCP_SERVER_HOST.getValue();
    int port = MCPSettings.MCP_SERVER_PORT.getValue();
    stopServer();
    waitForPortFree(host, port, 3000);
    startServer();
  }

  private static void waitForPortFree(String host, int port, int timeoutMs) {
    long deadline = System.currentTimeMillis() + timeoutMs;
    while (System.currentTimeMillis() < deadline) {
      try (java.net.Socket s = new java.net.Socket()) {
        s.connect(new java.net.InetSocketAddress(host, port), 200);
      } catch (java.io.IOException e) {
        LOG.info("Port " + port + " is free");
        return;
      }
      try {
        Thread.sleep(100);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    LOG.warn("Port " + port + " still in use after " + timeoutMs + "ms, proceeding anyway");
  }

  /** Returns true when a server exists and has started. */
  public static boolean isRunning() {
    MCPServer server = mcpServer;
    return server != null && server.isStarted();
  }

  /**
   * Returns the endpoint clients connect to, built from the current settings: {@code
   * http(s)://host:port/mcp}.
   */
  public static String getServerUrl() {
    String host = MCPSettings.MCP_SERVER_HOST.getValue();
    int port = MCPSettings.MCP_SERVER_PORT.getValue();
    String scheme = MCPSettings.MCP_SERVER_TLS_ENABLED.getValue() ? "https" : "http";
    return scheme + "://" + host + ":" + port + "/mcp";
  }
}
