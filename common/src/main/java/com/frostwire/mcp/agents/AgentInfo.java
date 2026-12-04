/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.agents;

/**
 * Describes an AI agent application on this computer that can use MCP servers: its identity, where
 * its MCP configuration file is, how that file is formatted, and whether the app is installed and
 * already configured with the FrostWire server.
 */
public class AgentInfo {
  /** File format of an agent's MCP configuration. */
  public enum ConfigFormat {
    /** A JSON file; the servers are entries of the object under {@link #getConfigKey()}. */
    JSON,
    /**
     * A TOML file; FrostWire's server is the {@code [<configKey>.frostwire]} table with a {@code
     * url} line.
     */
    TOML
  }

  private final String id;
  private final String name;
  private final String configFilePath;
  private final String configKey;
  private final ConfigFormat configFormat;
  private final boolean installed;
  private final boolean configured;

  /**
   * Creates the description of an agent.
   *
   * @param id stable identifier, for example {@code cursor}
   * @param name display name
   * @param configFilePath absolute path of the MCP configuration file, empty when unknown
   * @param configKey name of the object or table prefix that holds the MCP servers in that file
   * @param configFormat format of the configuration file
   * @param installed whether the agent application was found
   * @param configured whether the file already has a {@code frostwire} entry
   */
  public AgentInfo(
      String id,
      String name,
      String configFilePath,
      String configKey,
      ConfigFormat configFormat,
      boolean installed,
      boolean configured) {
    this.id = id;
    this.name = name;
    this.configFilePath = configFilePath;
    this.configKey = configKey;
    this.configFormat = configFormat;
    this.installed = installed;
    this.configured = configured;
  }

  /**
   * Creates the description of an agent whose configuration file is JSON.
   *
   * @param id stable identifier, for example {@code cursor}
   * @param name display name
   * @param configFilePath absolute path of the MCP configuration file, empty when unknown
   * @param configKey name of the object that holds the MCP servers in that file
   * @param installed whether the agent application was found
   * @param configured whether the file already has a {@code frostwire} entry
   */
  public AgentInfo(
      String id,
      String name,
      String configFilePath,
      String configKey,
      boolean installed,
      boolean configured) {
    this(id, name, configFilePath, configKey, ConfigFormat.JSON, installed, configured);
  }

  /**
   * Returns the stable identifier of the agent, for example {@code claude-code} or {@code cursor}.
   */
  public String getId() {
    return id;
  }

  /** Returns the display name of the agent, for example {@code Claude Code}. */
  public String getName() {
    return name;
  }

  /**
   * Returns the absolute path of the agent's MCP configuration file for this operating system; the
   * file may not exist yet, and the string is empty when the agent has no known location here.
   */
  public String getConfigFilePath() {
    return configFilePath;
  }

  /**
   * Returns the name of the object (JSON) or table prefix (TOML) in the configuration file that
   * holds the MCP servers, for example {@code mcpServers}, {@code servers} or {@code mcp_servers}.
   */
  public String getConfigKey() {
    return configKey;
  }

  /** Returns the format of the configuration file. */
  public ConfigFormat getConfigFormat() {
    return configFormat;
  }

  /**
   * Returns whether the agent application was found on this computer (an app bundle, executable or
   * command on the path).
   */
  public boolean isInstalled() {
    return installed;
  }

  /** Returns whether the configuration file already has a {@code frostwire} server entry. */
  public boolean isConfigured() {
    return configured;
  }
}
