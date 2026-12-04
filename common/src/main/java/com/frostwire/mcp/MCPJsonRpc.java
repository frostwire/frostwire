/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Builders and classifiers for the JSON-RPC 2.0 messages of the MCP server, on Gson {@link
 * JsonObject}s. A request has {@code method} and {@code id}, a notification has {@code method} but
 * no {@code id}, and a response has {@code result} or {@code error} and no {@code method}.
 */
public final class MCPJsonRpc {

  private static final String JSONRPC = "2.0";
  private static final String KEY_JSONRPC = "jsonrpc";
  private static final String KEY_ID = "id";
  private static final String KEY_METHOD = "method";
  private static final String KEY_PARAMS = "params";
  private static final String KEY_RESULT = "result";
  private static final String KEY_ERROR = "error";
  private static final String KEY_CODE = "code";
  private static final String KEY_MESSAGE = "message";
  private static final String KEY_DATA = "data";

  private MCPJsonRpc() {}

  /**
   * Builds a JSON-RPC request.
   *
   * @param id the request id: a {@code Number}, {@code String} or {@code Boolean} is kept as such,
   *     any other object is sent as its string form, {@code null} becomes JSON null
   * @param method the method name
   * @param params the parameters object, omitted when {@code null}
   */
  public static JsonObject request(Object id, String method, JsonObject params) {
    JsonObject req = new JsonObject();
    req.addProperty(KEY_JSONRPC, JSONRPC);
    addId(req, id);
    req.addProperty(KEY_METHOD, method);
    if (params != null) {
      req.add(KEY_PARAMS, params);
    }
    return req;
  }

  /**
   * Builds a successful JSON-RPC response.
   *
   * @param id the id of the request being answered, encoded as in {@link #request}
   * @param result the result object; JSON null is sent when it is {@code null}
   */
  public static JsonObject response(Object id, JsonObject result) {
    JsonObject resp = new JsonObject();
    resp.addProperty(KEY_JSONRPC, JSONRPC);
    addId(resp, id);
    resp.add(KEY_RESULT, result != null ? result : JsonNull.INSTANCE);
    return resp;
  }

  /**
   * Builds a JSON-RPC error response without extra data.
   *
   * @param id the id of the request being answered, encoded as in {@link #request}
   * @param code the error code, see {@link MCPConstants}
   * @param message short human readable description
   */
  public static JsonObject errorResponse(Object id, int code, String message) {
    return errorResponse(id, code, message, null);
  }

  /**
   * Builds a JSON-RPC error response.
   *
   * @param id the id of the request being answered, encoded as in {@link #request}
   * @param code the error code, see {@link MCPConstants}
   * @param message short human readable description
   * @param data extra error details, omitted when {@code null}
   */
  public static JsonObject errorResponse(Object id, int code, String message, JsonObject data) {
    JsonObject resp = new JsonObject();
    resp.addProperty(KEY_JSONRPC, JSONRPC);
    addId(resp, id);
    JsonObject error = new JsonObject();
    error.addProperty(KEY_CODE, code);
    error.addProperty(KEY_MESSAGE, message);
    if (data != null) {
      error.add(KEY_DATA, data);
    }
    resp.add(KEY_ERROR, error);
    return resp;
  }

  /**
   * Builds a JSON-RPC notification, a message that carries no id and expects no response.
   *
   * @param method the method name
   * @param params the parameters object, omitted when {@code null}
   */
  public static JsonObject notification(String method, JsonObject params) {
    JsonObject notif = new JsonObject();
    notif.addProperty(KEY_JSONRPC, JSONRPC);
    notif.addProperty(KEY_METHOD, method);
    if (params != null) {
      notif.add(KEY_PARAMS, params);
    }
    return notif;
  }

  /**
   * Returns whether the message is a request: it has both {@code method} and {@code id}. {@code
   * null} gives {@code false}.
   */
  public static boolean isRequest(JsonObject msg) {
    return msg != null && msg.has(KEY_METHOD) && msg.has(KEY_ID);
  }

  /**
   * Returns whether the message is a response: it has no {@code method} and has {@code result} or
   * {@code error}. {@code null} gives {@code false}.
   */
  public static boolean isResponse(JsonObject msg) {
    return msg != null && !msg.has(KEY_METHOD) && (msg.has(KEY_RESULT) || msg.has(KEY_ERROR));
  }

  /**
   * Returns whether the message is a notification: it has {@code method} but no {@code id}. {@code
   * null} gives {@code false}.
   */
  public static boolean isNotification(JsonObject msg) {
    return msg != null && msg.has(KEY_METHOD) && !msg.has(KEY_ID);
  }

  /**
   * Returns the id of a request as a {@code Number}, {@code String} or {@code Boolean} according to
   * its JSON type; any other JSON value is returned as its JSON text. Returns {@code null} when the
   * request is {@code null}, has no {@code id} or its id is JSON null.
   */
  public static Object extractId(JsonObject request) {
    if (request == null || !request.has(KEY_ID)) {
      return null;
    }
    JsonElement idElement = request.get(KEY_ID);
    if (idElement.isJsonNull()) {
      return null;
    }
    if (idElement.isJsonPrimitive()) {
      JsonPrimitive prim = idElement.getAsJsonPrimitive();
      if (prim.isNumber()) {
        return prim.getAsNumber();
      }
      if (prim.isString()) {
        return prim.getAsString();
      }
      if (prim.isBoolean()) {
        return prim.getAsBoolean();
      }
    }
    return idElement.toString();
  }

  private static void addId(JsonObject obj, Object id) {
    if (id == null) {
      obj.add(KEY_ID, JsonNull.INSTANCE);
    } else if (id instanceof Number) {
      obj.addProperty(KEY_ID, (Number) id);
    } else if (id instanceof String) {
      obj.addProperty(KEY_ID, (String) id);
    } else if (id instanceof Boolean) {
      obj.addProperty(KEY_ID, (Boolean) id);
    } else {
      obj.addProperty(KEY_ID, id.toString());
    }
  }
}
