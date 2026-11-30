/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Reads what the native Telluride library answers. Free of Android types, so a fuzzer can run it.
 */
final class TellurideAnswer {
  private static final String ERROR_PREFIX = "{\"type\":\"error\"";

  private TellurideAnswer() {}

  /**
   * The message of Telluride's error object ({@code {"type":"error","message":...}}): "" when it
   * has no usable message, null when {@code json} is not an error object at all (a video's
   * metadata, null). Never throws: the text is whatever a site made Telluride say.
   */
  static String errorMessage(String json) {
    if (json == null || !json.startsWith(ERROR_PREFIX)) {
      return null;
    }
    try {
      JsonObject object = JsonParser.parseString(json).getAsJsonObject();
      JsonElement message = object.get("message");
      return message != null && message.isJsonPrimitive() ? message.getAsString() : "";
    } catch (RuntimeException e) {
      return "";
    }
  }
}
