/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.agents;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Adds and removes FrostWire's MCP server entry in the configuration files of the agents found by
 * {@link AgentDetector}. JSON files get a {@code frostwire} object under the agent's config key;
 * TOML files get a {@code [<configKey>.frostwire]} table. Other entries of the file are preserved,
 * JSON files are rewritten atomically, and failures are reported as {@code false} rather than
 * thrown.
 */
public class AgentConfigWriter {

  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

  /**
   * Registers FrostWire in the agent's configuration file, creating the file and its parent
   * directories if needed. Does nothing for an agent that is not installed.
   *
   * @param agent the agent to configure; {@code null} gives {@code false}
   * @param mcpUrl the URL of FrostWire's MCP endpoint that the agent should connect to
   * @return {@code true} if the entry was written, {@code false} if the agent is {@code null} or
   *     not installed or the write failed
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
      File parentDir = configFile.getParentFile();
      if (parentDir != null && !parentDir.exists()) {
        parentDir.mkdirs();
      }

      JsonObject root = readConfigFile(configFile);
      if (root == null) {
        root = new JsonObject();
      }

      String configKey = agent.getConfigKey();
      JsonObject container = root.getAsJsonObject(configKey);
      if (container == null) {
        container = new JsonObject();
        root.add(configKey, container);
      }

      JsonObject entry = buildConfigEntry(agent, mcpUrl);
      container.add("frostwire", entry);

      return writeConfigFileAtomic(configFile, root);
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Removes FrostWire's entry from the agent's configuration file; other entries are kept, and the
   * servers object is dropped from a JSON file if it becomes empty.
   *
   * @param agent the agent to clean up; {@code null} gives {@code false}
   * @return {@code true} if the entry is gone (including when the file or entry did not exist),
   *     {@code false} on failure
   */
  public static boolean deconfigure(AgentInfo agent) {
    if (agent == null) {
      return false;
    }
    if (agent.getConfigFormat() == AgentInfo.ConfigFormat.TOML) {
      return deconfigureToml(agent);
    }
    File configFile = new File(agent.getConfigFilePath());
    if (!configFile.exists()) {
      return true;
    }

    try {
      JsonObject root = readConfigFile(configFile);
      if (root == null) {
        return true;
      }

      String configKey = agent.getConfigKey();
      JsonObject container = root.getAsJsonObject(configKey);
      if (container != null && container.has("frostwire")) {
        container.remove("frostwire");
        if (container.size() == 0) {
          root.remove(configKey);
        }
      }

      return writeConfigFileAtomic(configFile, root);
    } catch (Exception e) {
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

  static boolean configureToml(AgentInfo agent, String mcpUrl) {
    File configFile = new File(agent.getConfigFilePath());
    try {
      File parentDir = configFile.getParentFile();
      if (parentDir != null && !parentDir.exists()) {
        parentDir.mkdirs();
      }

      List<String> lines = new ArrayList<>();
      if (configFile.exists() && configFile.canRead()) {
        try (BufferedReader br =
            new BufferedReader(
                new InputStreamReader(new FileInputStream(configFile), StandardCharsets.UTF_8))) {
          String line;
          while ((line = br.readLine()) != null) {
            lines.add(line);
          }
        }
      }

      String sectionHeader = "[" + agent.getConfigKey() + ".frostwire]";
      String urlLine = "url = \"" + mcpUrl + "\"";

      int sectionIndex = -1;
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).trim().equals(sectionHeader)) {
          sectionIndex = i;
          break;
        }
      }

      if (sectionIndex >= 0) {
        int urlIndex = -1;
        int enabledIndex = -1;
        int firstPropAfter = sectionIndex + 1;
        for (int i = sectionIndex + 1; i < lines.size(); i++) {
          String trimmed = lines.get(i).trim();
          if (trimmed.startsWith("[")) {
            break;
          }
          if (urlIndex < 0 && trimmed.startsWith("url")) {
            urlIndex = i;
          }
          if (enabledIndex < 0 && trimmed.startsWith("enabled")) {
            enabledIndex = i;
          }
        }
        if (urlIndex >= 0) {
          lines.set(urlIndex, urlLine);
        } else {
          lines.add(sectionIndex + 1, urlLine);
        }
        if (enabledIndex < 0) {
          // find position after url (or first prop)
          int insertPos = sectionIndex + 1;
          for (int i = sectionIndex + 1; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("url")) {
              insertPos = i + 1;
              break;
            }
            if (t.startsWith("[")) break;
            insertPos = i + 1;
          }
          if (insertPos > lines.size()) insertPos = lines.size();
          // avoid adding dup
          boolean hasEn = false;
          for (int i = sectionIndex + 1; i < lines.size(); i++) {
            if (lines.get(i).trim().startsWith("enabled")) {
              hasEn = true;
              break;
            }
            if (lines.get(i).trim().startsWith("[")) break;
          }
          if (!hasEn) {
            lines.add(insertPos, "enabled = true");
          }
        }
      } else {
        if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) {
          lines.add("");
        }
        lines.add(sectionHeader);
        lines.add(urlLine);
        lines.add("enabled = true");
      }

      return writeTomlFileAtomic(configFile, lines);
    } catch (Exception e) {
      return false;
    }
  }

  static boolean deconfigureToml(AgentInfo agent) {
    File configFile = new File(agent.getConfigFilePath());
    if (!configFile.exists()) {
      return true;
    }

    try {
      List<String> lines = new ArrayList<>();
      try (BufferedReader br =
          new BufferedReader(
              new InputStreamReader(new FileInputStream(configFile), StandardCharsets.UTF_8))) {
        String line;
        while ((line = br.readLine()) != null) {
          lines.add(line);
        }
      }

      String sectionHeader = "[" + agent.getConfigKey() + ".frostwire]";
      int sectionIndex = -1;
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).trim().equals(sectionHeader)) {
          sectionIndex = i;
          break;
        }
      }

      if (sectionIndex < 0) {
        return true;
      }

      int removeEnd = sectionIndex + 1;
      while (removeEnd < lines.size()) {
        String trimmed = lines.get(removeEnd).trim();
        if (trimmed.startsWith("[")) {
          break;
        }
        removeEnd++;
      }

      lines.subList(sectionIndex, removeEnd).clear();

      if (sectionIndex > 0
          && sectionIndex <= lines.size()
          && lines.get(sectionIndex - 1).trim().isEmpty()) {
        lines.remove(sectionIndex - 1);
      }

      return writeTomlFileAtomic(configFile, lines);
    } catch (Exception e) {
      return false;
    }
  }

  static boolean writeTomlFileAtomic(File file, List<String> lines) {
    File parentDir = file.getParentFile();
    if (parentDir != null && !parentDir.exists()) {
      parentDir.mkdirs();
    }

    File tempFile = null;
    try {
      tempFile = File.createTempFile("fwmcp", ".tmp", parentDir);
      try (OutputStreamWriter writer =
          new OutputStreamWriter(new FileOutputStream(tempFile), StandardCharsets.UTF_8)) {
        for (int i = 0; i < lines.size(); i++) {
          writer.write(lines.get(i));
          if (i < lines.size() - 1) {
            writer.write(System.lineSeparator());
          }
        }
        writer.flush();
      }
      Files.move(
          tempFile.toPath(),
          file.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
      return true;
    } catch (Exception atomicEx) {
      if (tempFile != null && tempFile.exists()) {
        try {
          Files.copy(tempFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
          return true;
        } catch (Exception copyEx) {
          return false;
        } finally {
          tempFile.delete();
        }
      }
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

  static JsonObject readConfigFile(File file) {
    if (!file.exists() || !file.canRead()) {
      return null;
    }
    try (InputStreamReader reader =
        new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
      return JsonParser.parseReader(reader).getAsJsonObject();
    } catch (Exception e) {
      backupCorruptedFile(file);
      return null;
    }
  }

  static boolean writeConfigFileAtomic(File file, JsonObject root) {
    File parentDir = file.getParentFile();
    if (parentDir != null && !parentDir.exists()) {
      parentDir.mkdirs();
    }

    File tempFile = null;
    try {
      tempFile = File.createTempFile("fwmcp", ".tmp", parentDir);

      try (OutputStreamWriter writer =
          new OutputStreamWriter(new FileOutputStream(tempFile), StandardCharsets.UTF_8)) {
        GSON.toJson(root, writer);
        writer.flush();
      }

      Files.move(
          tempFile.toPath(),
          file.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
      return true;
    } catch (Exception atomicEx) {
      if (tempFile != null && tempFile.exists()) {
        try {
          Files.copy(tempFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
          return true;
        } catch (Exception copyEx) {
          return false;
        } finally {
          tempFile.delete();
        }
      }
      return false;
    }
  }

  static void backupCorruptedFile(File file) {
    if (!file.exists()) {
      return;
    }
    try {
      String baseName = file.getName();
      File backup = new File(file.getParentFile(), baseName + ".bak." + System.currentTimeMillis());
      Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
    } catch (Exception ignored) {
    }
  }
}
