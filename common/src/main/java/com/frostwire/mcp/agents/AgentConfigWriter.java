/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.agents;

import com.frostwire.util.Logger;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.List;

/**
 * Adds and removes FrostWire's MCP server entry in the configuration files of the agents found by
 * {@link AgentDetector}. JSON files get a {@code frostwire} object under the agent's config key;
 * TOML files get a {@code [<configKey>.frostwire]} table. These files belong to the user: other
 * entries are preserved, a file is replaced whole or not at all, and one that can't be read, isn't
 * strict JSON (a comment or an extra comma would be lost) or can't be written is left as it is.
 * Failures are logged and reported as {@code false} rather than thrown.
 */
public class AgentConfigWriter {

  private static final Logger LOG = Logger.getLogger(AgentConfigWriter.class);
  private static final Gson GSON =
      new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create();

  /**
   * Registers FrostWire in the agent's configuration file, creating the file and its parent
   * directories if needed. Does nothing for an agent that is not installed.
   *
   * @param agent the agent to configure; {@code null} gives {@code false}
   * @param mcpUrl the URL of FrostWire's MCP endpoint that the agent should connect to
   * @return {@code true} if the entry was written, {@code false} if the agent is {@code null} or
   *     not installed or its file was left as it was, see the class description
   */
  public static boolean configure(AgentInfo agent, String mcpUrl) {
    if (agent == null || !agent.isInstalled()) {
      return false;
    }
    if (agent.getConfigFormat() == AgentInfo.ConfigFormat.TOML) {
      return configureToml(agent, mcpUrl);
    }
    File configFile = new File(agent.getConfigFilePath());
    try {
      JsonObject root = readConfigFile(configFile);

      String configKey = agent.getConfigKey();
      JsonObject container = root.getAsJsonObject(configKey);
      if (container == null) {
        container = new JsonObject();
        root.add(configKey, container);
      }

      JsonObject entry = buildConfigEntry(agent, mcpUrl);
      container.add("frostwire", entry);

      replaceFile(configFile, GSON.toJson(root));
      return true;
    } catch (Exception e) {
      LOG.warn("configure() left " + configFile + " as it was", e);
      return false;
    }
  }

  /**
   * Removes FrostWire's entry from the agent's configuration file; other entries are kept, and the
   * servers object is dropped from a JSON file if it becomes empty.
   *
   * @param agent the agent to clean up; {@code null} gives {@code false}
   * @return {@code true} if the entry is gone (including when the file or entry did not exist),
   *     {@code false} if the file was left as it was, see the class description
   */
  public static boolean deconfigure(AgentInfo agent) {
    if (agent == null) {
      return false;
    }
    if (agent.getConfigFormat() == AgentInfo.ConfigFormat.TOML) {
      return deconfigureToml(agent);
    }
    File configFile = new File(agent.getConfigFilePath());
    try {
      JsonObject root = readConfigFile(configFile);

      String configKey = agent.getConfigKey();
      JsonObject container = root.getAsJsonObject(configKey);
      if (container == null || !container.has("frostwire")) {
        return true;
      }
      container.remove("frostwire");
      if (container.size() == 0) {
        root.remove(configKey);
      }

      replaceFile(configFile, GSON.toJson(root));
      return true;
    } catch (Exception e) {
      LOG.warn("deconfigure() left " + configFile + " as it was", e);
      return false;
    }
  }

  /**
   * Registers FrostWire in every agent that is installed and not yet configured.
   *
   * @param mcpUrl the URL of FrostWire's MCP endpoint
   * @return the number of agents that were configured successfully
   */
  public static int configureAll(String mcpUrl) {
    List<AgentInfo> agents = AgentDetector.detectAll();
    int count = 0;
    for (AgentInfo agent : agents) {
      if (agent.isInstalled() && !agent.isConfigured()) {
        if (configure(agent, mcpUrl)) {
          count++;
        }
      }
    }
    return count;
  }

  private static boolean configureToml(AgentInfo agent, String mcpUrl) {
    File configFile = new File(agent.getConfigFilePath());
    try {
      String text = readText(configFile);
      replaceFile(configFile, new TomlServerTable(text, agent.getConfigKey()).withUrl(mcpUrl));
      return true;
    } catch (Exception e) {
      LOG.warn("configureToml() left " + configFile + " as it was", e);
      return false;
    }
  }

  private static boolean deconfigureToml(AgentInfo agent) {
    File configFile = new File(agent.getConfigFilePath());
    try {
      TomlServerTable table = new TomlServerTable(readText(configFile), agent.getConfigKey());
      if (table.exists()) {
        replaceFile(configFile, table.without());
      }
      return true;
    } catch (Exception e) {
      LOG.warn("deconfigureToml() left " + configFile + " as it was", e);
      return false;
    }
  }

  static JsonObject buildConfigEntry(AgentInfo agent, String mcpUrl) {
    JsonObject entry = new JsonObject();
    switch (agent.getId()) {
      case "claude-desktop":
        String mcpRemotePath = AgentDetector.findCommandPath("mcp-remote");
        if (mcpRemotePath != null) {
          entry.addProperty("command", mcpRemotePath);
          JsonArray args = new JsonArray();
          args.add(mcpUrl);
          entry.add("args", args);
          JsonObject env = new JsonObject();
          env.addProperty("NODE_TLS_REJECT_UNAUTHORIZED", "0");
          entry.add("env", env);
        } else {
          entry.addProperty("command", "npx");
          JsonArray args = new JsonArray();
          args.add("-y");
          args.add("mcp-remote");
          args.add(mcpUrl);
          entry.add("args", args);
          JsonObject env = new JsonObject();
          env.addProperty("NODE_TLS_REJECT_UNAUTHORIZED", "0");
          entry.add("env", env);
        }
        break;
      case "cursor":
        entry.addProperty("url", mcpUrl);
        break;
      case "vscode":
        entry.addProperty("url", mcpUrl);
        entry.addProperty("type", "http");
        break;
      case "windsurf":
        entry.addProperty("serverUrl", mcpUrl);
        break;
      case "claude-code":
        entry.addProperty("url", mcpUrl);
        break;
      case "copilot":
        entry.addProperty("type", "http");
        entry.addProperty("url", mcpUrl);
        entry.add("headers", new JsonObject());
        JsonArray tools = new JsonArray();
        tools.add("*");
        entry.add("tools", tools);
        break;
      case "codex":
        entry.addProperty("url", mcpUrl);
        break;
      case "opencode":
        entry.addProperty("type", "remote");
        entry.addProperty("url", mcpUrl);
        entry.addProperty("enabled", true);
        break;
      case "qwen":
        entry.addProperty("url", mcpUrl);
        break;
      case "grok":
        entry.addProperty("url", mcpUrl);
        break;
      case "chatgpt-desktop":
        entry.addProperty("url", mcpUrl);
        break;
      default:
        entry.addProperty("url", mcpUrl);
        break;
    }
    return entry;
  }

  /** Returns the file's object, an empty one for a missing or blank file. Anything else throws. */
  private static JsonObject readConfigFile(File file) throws IOException {
    String text = readText(file);
    if (text.trim().isEmpty()) {
      return new JsonObject();
    }
    JsonReader reader = new JsonReader(new StringReader(text));
    // Lenient reading accepts comments and extra commas, which writing the file again would drop.
    reader.setStrictness(Strictness.STRICT);
    JsonObject root = readValue(reader).getAsJsonObject();
    if (reader.peek() != JsonToken.END_DOCUMENT) {
      throw new IOException("there is more text after the JSON object");
    }
    return root;
  }

  /** Reads one value. A key that is there twice throws, since only one of them could be kept. */
  private static JsonElement readValue(JsonReader reader) throws IOException {
    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
      JsonObject object = new JsonObject();
      reader.beginObject();
      while (reader.hasNext()) {
        String name = reader.nextName();
        if (object.has(name)) {
          throw new IOException("a key is there twice at " + reader.getPath());
        }
        object.add(name, readValue(reader));
      }
      reader.endObject();
      return object;
    }
    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
      JsonArray array = new JsonArray();
      reader.beginArray();
      while (reader.hasNext()) {
        array.add(readValue(reader));
      }
      reader.endArray();
      return array;
    }
    return JsonParser.parseReader(reader);
  }

  /**
   * Returns the file's text, empty when there is no file. Throws when there is one that can't be
   * read or isn't UTF-8, and for a link to a file that isn't there.
   */
  static String readText(File file) throws IOException {
    Path path = file.toPath();
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
      return "";
    }
    return StandardCharsets.UTF_8
        .newDecoder()
        .decode(ByteBuffer.wrap(Files.readAllBytes(path)))
        .toString();
  }

  /**
   * Replaces the file's text, or creates the file and its folder. The text is written to a new file
   * that then takes the place of the old one, so a full disk can't leave half of it. The
   * permissions of the old file are kept, and a link goes on pointing to the file that is replaced.
   */
  private static void replaceFile(File file, String text) throws IOException {
    Path target = file.getAbsoluteFile().toPath();
    boolean exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
    if (exists) {
      target = target.toRealPath();
      if (!Files.isWritable(target)) {
        throw new AccessDeniedException(target.toString());
      }
    } else {
      Files.createDirectories(target.getParent());
    }
    // Only the user can read it: these files can hold access tokens.
    Path temp = Files.createTempFile(target.getParent(), "fwmcp", ".tmp");
    try {
      Files.write(temp, text.getBytes(StandardCharsets.UTF_8));
      PosixFileAttributeView view = Files.getFileAttributeView(temp, PosixFileAttributeView.class);
      if (exists && view != null) {
        view.setPermissions(Files.getPosixFilePermissions(target));
      }
      try {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
