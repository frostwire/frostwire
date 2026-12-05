/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Checks a tool call's arguments against the tool's own input schema before the tool runs, so a
 * client (often a model guessing parameter names) gets an answer it can recover from, such as
 * {@code missing required parameter 'keywords' (string); the call had: limit, query}, instead of a
 * Gson stack message about a null element. Checks that required properties are present and that
 * each given property has the declared JSON type; anything the schema does not declare is left
 * alone.
 */
final class MCPArguments {
  private MCPArguments() {}

  /** The reason the arguments do not fit {@code schema}, or null when they do. */
  static String problem(String toolName, JsonObject schema, JsonObject arguments) {
    if (schema == null || !schema.has("properties") || !schema.get("properties").isJsonObject()) {
      return null;
    }
    JsonObject properties = schema.getAsJsonObject("properties");
    List<String> problems = new ArrayList<>();
    if (schema.has("required") && schema.get("required").isJsonArray()) {
      for (JsonElement name : schema.getAsJsonArray("required")) {
        if (!name.isJsonPrimitive()) {
          continue; // a malformed schema entry is not the caller's problem
        }
        String key = name.getAsString();
        JsonElement value = arguments.get(key);
        if (value == null || value.isJsonNull()) {
          problems.add("missing required parameter '" + key + "'" + typeOf(properties, key));
        }
      }
    }
    for (String key : properties.keySet()) {
      JsonElement value = arguments.get(key);
      if (value == null || value.isJsonNull()) {
        continue;
      }
      String declared = declaredType(properties, key);
      if (declared != null && !matches(declared, value)) {
        problems.add(
            "parameter '" + key + "' must be " + declared + " but is " + actualType(value));
      }
    }
    if (problems.isEmpty()) {
      return null;
    }
    return "Invalid arguments for "
        + toolName
        + ": "
        + String.join("; ", problems)
        + ". The call had: "
        + (arguments.size() == 0
            ? "no parameters"
            : String.join(", ", new TreeSet<>(arguments.keySet())))
        + ". Accepted parameters: "
        + describe(properties, schema.get("required"))
        + ".";
  }

  private static String typeOf(JsonObject properties, String key) {
    String type = declaredType(properties, key);
    return type == null ? "" : " (" + type + ")";
  }

  private static String declaredType(JsonObject properties, String key) {
    JsonElement property = properties.get(key);
    if (property == null || !property.isJsonObject()) {
      return null;
    }
    JsonElement type = property.getAsJsonObject().get("type");
    return type != null && type.isJsonPrimitive() ? type.getAsString() : null;
  }

  private static boolean matches(String type, JsonElement value) {
    switch (type) {
      case "string":
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
      case "boolean":
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
      case "integer":
        return value.isJsonPrimitive()
            && value.getAsJsonPrimitive().isNumber()
            && isWholeLong(value.getAsJsonPrimitive());
      case "number":
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
      case "array":
        return value.isJsonArray();
      case "object":
        return value.isJsonObject();
      default:
        return true;
    }
  }

  /** Whether a JSON number is an integer that fits a long: 1.5 and 1e300 are not. */
  private static boolean isWholeLong(com.google.gson.JsonPrimitive number) {
    try {
      java.math.BigDecimal d = number.getAsBigDecimal();
      return d.signum() == 0
          || (d.stripTrailingZeros().scale() <= 0
              && d.compareTo(java.math.BigDecimal.valueOf(Long.MIN_VALUE)) >= 0
              && d.compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) <= 0);
    } catch (NumberFormatException notANumber) {
      return false;
    }
  }

  private static String actualType(JsonElement value) {
    if (value.isJsonArray()) {
      return "an array";
    }
    if (value.isJsonObject()) {
      return "an object";
    }
    JsonElement primitive = value;
    if (primitive.getAsJsonPrimitive().isBoolean()) {
      return "a boolean";
    }
    return primitive.getAsJsonPrimitive().isNumber() ? "a number" : "a string";
  }

  private static String describe(JsonObject properties, JsonElement required) {
    List<String> names = new ArrayList<>();
    if (required instanceof JsonArray) {
      for (JsonElement r : (JsonArray) required) {
        if (r.isJsonPrimitive()) {
          names.add(r.getAsString());
        }
      }
    }
    List<String> parts = new ArrayList<>();
    for (String key : properties.keySet()) {
      String type = declaredType(properties, key);
      parts.add(
          key
              + (type == null
                  ? ""
                  : " (" + type + (names.contains(key) ? ", required" : "") + ")"));
    }
    return String.join(", ", parts);
  }
}
