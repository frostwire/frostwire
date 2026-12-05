/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.frostwire.mcp.transport.MCPTransport;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * FrostWire's Model Context Protocol server: a JSON-RPC 2.0 request handler that serves {@code
 * initialize}, {@code ping}, {@code tools/list}, {@code tools/call}, {@code resources/list} and
 * {@code resources/read} over a pluggable {@link MCPTransport}. {@code tools/*} and {@code
 * resources/*} are refused until the client has sent {@code initialize}. Tool calls are validated
 * against the tool's input schema before they run, and a tool failure is returned to the client as
 * a result flagged {@code isError} rather than as a protocol error.
 */
public class MCPServer implements MCPRequestHandler {

  private final MCPToolRegistry registry;
  private MCPTransport transport;
  private volatile boolean initialized;
  private volatile boolean started;
  private final String serverVersion;

  /**
   * Creates a server with an empty tool and resource registry.
   *
   * @param serverVersion the application version reported in serverInfo; the app passes its single
   *     source of truth (desktop: FrostWireUtils.getFrostWireVersion())
   * @param serverVersion the application version reported in serverInfo; the app passes its single
   *     source of truth (desktop: FrostWireUtils.getFrostWireVersion())
   */
  public MCPServer(String serverVersion) {
    this.registry = new MCPToolRegistry();
    this.serverVersion = serverVersion;
  }

  /**
   * Makes a tool available to clients. A tool with the same name replaces the previous one.
   *
   * @param tool the tool to register, not {@code null}
   * @throws IllegalArgumentException if {@code tool} is {@code null}
   */
  public void registerTool(MCPTool tool) {
    registry.registerTool(tool);
  }

  /**
   * Makes a resource available to clients. A resource with the same URI replaces the previous one.
   *
   * @param resource the resource to register, not {@code null}
   * @throws IllegalArgumentException if {@code resource} is {@code null}
   */
  public void registerResource(MCPResource resource) {
    registry.registerResource(resource);
  }

  /**
   * Sets the transport the server listens and sends notifications on. Must be called before {@link
   * #start()}.
   *
   * @param transport the transport to use
   */
  public void setTransport(MCPTransport transport) {
    this.transport = transport;
  }

  /**
   * Starts the transport, which delivers incoming requests to this server.
   *
   * @throws IllegalStateException if no transport was set
   */
  public void start() {
    if (transport == null) {
      throw new IllegalStateException("transport not set");
    }
    transport.start(this::handleRequest);
    started = true;
  }

  /**
   * Stops the transport (if any) and resets the server to the not initialized, not started state,
   * so a client must send {@code initialize} again after a restart.
   */
  public void stop() {
    if (transport != null) {
      transport.stop();
    }
    initialized = false;
    started = false;
  }

  /** Returns whether a client has completed the {@code initialize} request since the last start. */
  public boolean isInitialized() {
    return initialized;
  }

  /** Returns whether {@link #start()} was called and the server was not stopped since. */
  public boolean isStarted() {
    return started;
  }

  /**
   * Pushes a JSON-RPC notification to the connected client through the transport.
   *
   * @param method the notification method name
   * @param params the parameters, or {@code null} for none
   * @throws IllegalStateException if no transport was set
   */
  public void sendNotification(String method, JsonObject params) {
    if (transport == null) {
      throw new IllegalStateException("transport not set");
    }
    JsonObject notification = MCPJsonRpc.notification(method, params);
    transport.sendNotification(notification);
  }

  @Override
  public JsonObject handleRequest(JsonObject request) {
    if (request == null) {
      return MCPJsonRpc.errorResponse(null, MCPConstants.ERROR_PARSE, "Invalid JSON");
    }

    if (!request.has("method")) {
      return MCPJsonRpc.errorResponse(
          MCPJsonRpc.extractId(request),
          MCPConstants.ERROR_INVALID_REQUEST,
          "Missing method field");
    }

    String method;
    try {
      method = request.get("method").getAsString();
    } catch (Exception e) {
      return MCPJsonRpc.errorResponse(
          MCPJsonRpc.extractId(request),
          MCPConstants.ERROR_INVALID_REQUEST,
          "Invalid method field");
    }

    switch (method) {
      case "initialize":
        initialized = true;
        return handleInitialize(request);
      case "notifications/initialized":
        return null;
      case "tools/list":
        if (!initialized) {
          return MCPJsonRpc.errorResponse(
              MCPJsonRpc.extractId(request),
              MCPConstants.ERROR_INVALID_REQUEST,
              "Server not initialized");
        }
        return handleToolsList(request);
      case "tools/call":
        if (!initialized) {
          return MCPJsonRpc.errorResponse(
              MCPJsonRpc.extractId(request),
              MCPConstants.ERROR_INVALID_REQUEST,
              "Server not initialized");
        }
        return handleToolsCall(request);
      case "resources/list":
        if (!initialized) {
          return MCPJsonRpc.errorResponse(
              MCPJsonRpc.extractId(request),
              MCPConstants.ERROR_INVALID_REQUEST,
              "Server not initialized");
        }
        return handleResourcesList(request);
      case "resources/read":
        if (!initialized) {
          return MCPJsonRpc.errorResponse(
              MCPJsonRpc.extractId(request),
              MCPConstants.ERROR_INVALID_REQUEST,
              "Server not initialized");
        }
        return handleResourcesRead(request);
      case "ping":
        return handlePing(request);
      default:
        return MCPJsonRpc.errorResponse(
            MCPJsonRpc.extractId(request),
            MCPConstants.ERROR_METHOD_NOT_FOUND,
            "Method not found: " + method);
    }
  }

  private JsonObject handleInitialize(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);

    JsonObject capabilities = new JsonObject();
    JsonObject toolsCap = new JsonObject();
    toolsCap.addProperty("listChanged", false);
    capabilities.add("tools", toolsCap);
    JsonObject resourcesCap = new JsonObject();
    resourcesCap.addProperty("subscribe", true);
    resourcesCap.addProperty("listChanged", true);
    capabilities.add("resources", resourcesCap);

    JsonObject serverInfo = new JsonObject();
    serverInfo.addProperty("name", MCPConstants.SERVER_NAME);
    serverInfo.addProperty("version", serverVersion);

    JsonObject result = new JsonObject();
    result.addProperty("protocolVersion", MCPConstants.PROTOCOL_VERSION);
    result.add("capabilities", capabilities);
    result.add("serverInfo", serverInfo);

    return MCPJsonRpc.response(id, result);
  }

  private JsonObject handleToolsList(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);
    JsonArray toolsArray = new JsonArray();

    for (MCPTool tool : registry.getTools()) {
      JsonObject toolObj = new JsonObject();
      toolObj.addProperty("name", tool.name());
      toolObj.addProperty("description", tool.description());
      JsonObject schema = tool.inputSchema();
      toolObj.add("inputSchema", schema != null ? schema : new JsonObject());
      toolsArray.add(toolObj);
    }

    JsonObject result = new JsonObject();
    result.add("tools", toolsArray);
    return MCPJsonRpc.response(id, result);
  }

  /** The string value of {@code params.key}, or null when it is not a JSON string. */
  private static String stringParam(JsonObject params, String key) {
    JsonElement value = params.get(key);
    if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
      return value.getAsString();
    }
    return null;
  }

  private JsonObject handleToolsCall(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);
    if (request.has("params") && !request.get("params").isJsonObject()) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "params must be an object");
    }
    JsonObject params = request.has("params") ? request.getAsJsonObject("params") : null;

    if (params == null || !params.has("name")) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "Missing tool name in params");
    }

    String toolName = stringParam(params, "name");
    if (toolName == null) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "Tool name in params must be a string");
    }
    MCPTool tool = registry.getTool(toolName);

    if (tool == null) {
      return MCPJsonRpc.response(id, buildToolError("Tool not found: " + toolName));
    }

    JsonObject arguments = new JsonObject();
    if (params.has("arguments") && !params.get("arguments").isJsonNull()) {
      if (!params.get("arguments").isJsonObject()) {
        return MCPJsonRpc.response(id, buildToolError("arguments must be an object"));
      }
      arguments = params.getAsJsonObject("arguments");
    }

    String problem = MCPArguments.problem(toolName, tool.inputSchema(), arguments);
    if (problem != null) {
      return MCPJsonRpc.response(id, buildToolError(problem));
    }

    try {
      JsonObject toolResult = tool.execute(arguments);
      JsonArray contentArray = new JsonArray();
      if (toolResult != null) {
        JsonObject textItem = new JsonObject();
        textItem.addProperty("type", "text");
        textItem.addProperty("text", new com.google.gson.Gson().toJson(toolResult));
        contentArray.add(textItem);
      }
      JsonObject content = new JsonObject();
      content.add("content", contentArray);
      return MCPJsonRpc.response(id, content);
    } catch (Exception e) {
      return MCPJsonRpc.response(id, buildToolError("Tool execution failed: " + e.getMessage()));
    }
  }

  private JsonObject handleResourcesList(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);
    JsonArray resourcesArray = new JsonArray();

    for (MCPResource resource : registry.getResources()) {
      JsonObject resObj = new JsonObject();
      resObj.addProperty("uri", resource.uri());
      resObj.addProperty("name", resource.name());
      resObj.addProperty("description", resource.description());
      resObj.addProperty("mimeType", resource.mimeType());
      resourcesArray.add(resObj);
    }

    JsonObject result = new JsonObject();
    result.add("resources", resourcesArray);
    return MCPJsonRpc.response(id, result);
  }

  private JsonObject handleResourcesRead(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);
    if (request.has("params") && !request.get("params").isJsonObject()) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "params must be an object");
    }
    JsonObject params = request.has("params") ? request.getAsJsonObject("params") : null;

    if (params == null || !params.has("uri")) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "Missing resource uri in params");
    }

    String uri = stringParam(params, "uri");
    if (uri == null) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "Resource uri in params must be a string");
    }
    MCPResource resource = registry.getResource(uri);

    if (resource == null) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INVALID_PARAMS, "Resource not found: " + uri);
    }

    try {
      String content = resource.read();
      JsonObject textContent = new JsonObject();
      textContent.addProperty("uri", resource.uri());
      textContent.addProperty("mimeType", resource.mimeType());
      textContent.addProperty("text", content != null ? content : "");

      JsonArray contents = new JsonArray();
      contents.add(textContent);

      JsonObject result = new JsonObject();
      result.add("contents", contents);
      return MCPJsonRpc.response(id, result);
    } catch (Exception e) {
      return MCPJsonRpc.errorResponse(
          id, MCPConstants.ERROR_INTERNAL, "Failed to read resource: " + e.getMessage());
    }
  }

  private JsonObject handlePing(JsonObject request) {
    Object id = MCPJsonRpc.extractId(request);
    return MCPJsonRpc.response(id, new JsonObject());
  }

  private JsonObject buildToolError(String message) {
    JsonObject textItem = new JsonObject();
    textItem.addProperty("type", "text");
    textItem.addProperty("text", message);

    JsonArray content = new JsonArray();
    content.add(textItem);

    JsonObject result = new JsonObject();
    result.add("content", content);
    result.addProperty("isError", true);
    return result;
  }
}
