/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.agents;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Writing FrostWire's MCP server entry into AI agents' config files and removing it again, without
 * losing the user's other servers or settings.
 */
class AgentConfigWriterTest {

  private static final String URL = "https://127.0.0.1:48487/mcp";

  @TempDir Path tempDir;

  @Test
  void configureAddsTheEntryNextToTheUsersOtherServers() throws IOException {
    Path config = tempDir.resolve("cursor/mcp.json");
    Files.createDirectories(config.getParent());
    Files.writeString(
        config, "{\"theme\":\"dark\",\"mcpServers\":{\"github\":{\"url\":\"https://gh\"}}}");

    assertTrue(AgentConfigWriter.configure(agent("cursor", config, "mcpServers"), URL));

    JsonObject root = readJson(config);
    assertEquals("dark", root.get("theme").getAsString());
    JsonObject servers = root.getAsJsonObject("mcpServers");
    assertEquals("https://gh", servers.getAsJsonObject("github").get("url").getAsString());
    assertEquals(URL, servers.getAsJsonObject("frostwire").get("url").getAsString());
    assertTrue(AgentDetector.isFrostwireConfigured(config.toString(), "mcpServers"));
    assertNoTempFilesLeft(config.getParent());
  }

  @Test
  void configureCreatesMissingDirectoriesAndFiles() throws IOException {
    Path config = tempDir.resolve("a/b/opencode.json");

    assertTrue(AgentConfigWriter.configure(agent("opencode", config, "mcp"), URL));

    JsonObject entry = readJson(config).getAsJsonObject("mcp").getAsJsonObject("frostwire");
    assertEquals("remote", entry.get("type").getAsString());
    assertEquals(URL, entry.get("url").getAsString());
    assertTrue(entry.get("enabled").getAsBoolean());
  }

  @Test
  void configureRefusesAgentsThatAreNotInstalled() {
    Path config = tempDir.resolve("mcp.json");
    AgentInfo missing =
        new AgentInfo("cursor", "Cursor", config.toString(), "mcpServers", false, false);
    assertFalse(AgentConfigWriter.configure(missing, URL));
    assertFalse(AgentConfigWriter.configure(null, URL));
    assertFalse(Files.exists(config), "nothing may be written for an agent that isn't there");
  }

  @Test
  void aFileThatIsNotStrictJsonIsLeftAsItIs() throws IOException {
    Path config = tempDir.resolve("mcp.json");
    for (String text :
        List.of(
            "{\"mcpServers\":{\"a\":{\"url\":\"1\"},\"b\":{\"url\":\"2\"},}}",
            "{\"mcpServers\":{\"frostwire\":{},\"a\":{\"args\":[\"-y\",]}}}",
            "{\n  // my servers\n  \"mcpServers\":{\"a\":{\"url\":\"1\"}}}",
            "{\"mcpServers\":{}} {\"more\":1}",
            "{\"mcpServers\":{\"x\":{\"u\":1},\"x\":{\"u\":2}}}",
            "{not json",
            "[1]",
            "][")) {
      Files.writeString(config, text);

      assertFalse(AgentConfigWriter.configure(agent("qwen", config, "mcpServers"), URL), text);
      assertEquals(text, Files.readString(config));
      assertFalse(AgentConfigWriter.deconfigure(agent("qwen", config, "mcpServers")), text);
      assertEquals(text, Files.readString(config));
    }
    assertOnlyFile(config);
  }

  @Test
  void aFileThatIsNotTextIsLeftAsItIs() throws IOException {
    byte[] bytes =
        "model = \"\u00e9\"\n[mcp_servers.frostwire]\nurl = \"x\""
            .getBytes(StandardCharsets.ISO_8859_1);
    Path config = tempDir.resolve("config.toml");
    Files.write(config, bytes);

    assertFalse(AgentConfigWriter.configure(toml("codex", config), URL));
    assertFalse(AgentConfigWriter.deconfigure(toml("codex", config)));

    assertArrayEquals(bytes, Files.readAllBytes(config));
  }

  @Test
  void aBlankFileGetsTheEntry() throws IOException {
    Path config = tempDir.resolve("mcp.json");
    Files.writeString(config, " \n");

    assertTrue(AgentConfigWriter.configure(agent("cursor", config, "mcpServers"), URL));

    assertTrue(AgentDetector.isFrostwireConfigured(config.toString(), "mcpServers"));
    Files.writeString(config, " \n");
    assertTrue(AgentConfigWriter.deconfigure(agent("cursor", config, "mcpServers")));
    assertEquals(" \n", Files.readString(config), "nothing to remove, nothing written");
  }

  @Test
  void theUsersValuesAreWrittenBackAsTheyWere() throws IOException {
    Path config = tempDir.resolve("mcp.json");
    Files.writeString(
        config,
        "{\"model\":null,\"id\":12345678901234567890,\"cost\":1.10,\"q\":\"a<b>&'=\",\"mcpServers\":{}}");

    assertTrue(AgentConfigWriter.configure(agent("cursor", config, "mcpServers"), URL));

    String text = Files.readString(config);
    assertTrue(text.contains("\"model\": null"), text);
    assertTrue(text.contains("12345678901234567890"), text);
    assertTrue(text.contains("1.10"), text);
    assertTrue(text.contains("\"a<b>&'=\""), text);
  }

  @Test
  void aPathThatExistsButCannotBeReadIsAFailure() throws IOException {
    Path json = Files.createDirectory(tempDir.resolve("mcp.json"));
    Path toml = Files.createDirectory(tempDir.resolve("config.toml"));

    assertFalse(AgentConfigWriter.configure(agent("cursor", json, "mcpServers"), URL));
    assertFalse(AgentConfigWriter.configure(toml("codex", toml), URL));
    assertFalse(AgentConfigWriter.deconfigure(agent("cursor", json, "mcpServers")));
    assertFalse(AgentConfigWriter.deconfigure(toml("codex", toml)));

    assertTrue(Files.isDirectory(json));
    assertTrue(Files.isDirectory(toml));
    assertNoTempFilesLeft(tempDir);
  }

  @Test
  void aFileTheUserMayNotReadOrWriteIsLeftAsItIs() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    assumeFalse("root".equals(System.getProperty("user.name")), "root may read everything");
    Path config = tempDir.resolve("config.toml");
    for (String permissions : List.of("-w-------", "r--r--r--")) {
      Files.writeString(config, "model = \"o3\"");
      Files.setPosixFilePermissions(config, PosixFilePermissions.fromString(permissions));

      assertFalse(AgentConfigWriter.configure(toml("codex", config), URL), permissions);

      assertEquals(
          permissions, PosixFilePermissions.toString(Files.getPosixFilePermissions(config)));
      Files.setPosixFilePermissions(config, PosixFilePermissions.fromString("rw-------"));
      assertEquals("model = \"o3\"", Files.readString(config));
    }
    assertOnlyFile(config);
  }

  @Test
  void theFileKeepsItsPermissionsAndALinkStaysALink() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Path real = Files.createDirectory(tempDir.resolve("dotfiles")).resolve("claude.json");
    Files.writeString(real, "{\"projects\":{}}");
    Path link = Files.createSymbolicLink(tempDir.resolve(".claude.json"), real);
    for (String permissions : List.of("rw-------", "rw-r-----")) {
      Files.setPosixFilePermissions(real, PosixFilePermissions.fromString(permissions));

      assertTrue(AgentConfigWriter.configure(agent("claude-code", link, "mcpServers"), URL));

      assertTrue(Files.isSymbolicLink(link));
      assertTrue(readJson(real).getAsJsonObject("mcpServers").has("frostwire"));
      assertEquals(permissions, PosixFilePermissions.toString(Files.getPosixFilePermissions(real)));
    }
    Files.delete(real);
    assertFalse(
        AgentConfigWriter.configure(agent("claude-code", link, "mcpServers"), URL),
        "a link to a file that is away, such as on another disk, is not replaced");
    assertTrue(Files.isSymbolicLink(link));
  }

  @Test
  void configureFailsWhenTheServersKeyIsNotAnObject() throws IOException {
    Path config = tempDir.resolve("mcp.json");
    Files.writeString(config, "{\"mcpServers\":[1,2]}");

    assertFalse(AgentConfigWriter.configure(agent("cursor", config, "mcpServers"), URL));
    assertEquals("{\"mcpServers\":[1,2]}", Files.readString(config), "the file is left alone");
  }

  @Test
  void eachAgentGetsTheEntryShapeItsClientUnderstands() {
    assertEquals(URL, entry("cursor").get("url").getAsString());
    assertEquals(URL, entry("claude-code").get("url").getAsString());
    assertEquals(URL, entry("codex").get("url").getAsString());
    assertEquals(URL, entry("qwen").get("url").getAsString());
    assertEquals(URL, entry("grok").get("url").getAsString());
    assertEquals(URL, entry("chatgpt-desktop").get("url").getAsString());
    assertEquals(URL, entry("some-future-agent").get("url").getAsString());

    JsonObject vscode = entry("vscode");
    assertEquals(URL, vscode.get("url").getAsString());
    assertEquals("http", vscode.get("type").getAsString());

    JsonObject windsurf = entry("windsurf");
    assertEquals(URL, windsurf.get("serverUrl").getAsString());
    assertFalse(windsurf.has("url"), "Windsurf reads serverUrl");

    JsonObject copilot = entry("copilot");
    assertEquals("http", copilot.get("type").getAsString());
    assertEquals(URL, copilot.get("url").getAsString());
    assertEquals(0, copilot.getAsJsonObject("headers").size());
    assertEquals("*", copilot.getAsJsonArray("tools").get(0).getAsString());

    // Claude Desktop only speaks stdio, so it reaches the HTTP server through mcp-remote, which
    // must accept FrostWire's self-signed certificate.
    JsonObject claude = entry("claude-desktop");
    JsonArray args = claude.getAsJsonArray("args");
    assertEquals(URL, args.get(args.size() - 1).getAsString());
    String command = claude.get("command").getAsString();
    if (command.equals("npx")) {
      assertEquals("-y", args.get(0).getAsString());
      assertEquals("mcp-remote", args.get(1).getAsString());
    } else {
      assertTrue(command.endsWith("mcp-remote"), command);
      assertEquals(1, args.size());
    }
    assertEquals(
        "0", claude.getAsJsonObject("env").get("NODE_TLS_REJECT_UNAUTHORIZED").getAsString());
  }

  @Test
  void deconfigureRemovesOnlyFrostWireAndDropsAnEmptyContainer() throws IOException {
    Path shared = tempDir.resolve("shared.json");
    Files.writeString(
        shared, "{\"mcpServers\":{\"frostwire\":{\"url\":\"x\"},\"github\":{\"url\":\"gh\"}}}");
    assertTrue(AgentConfigWriter.deconfigure(agent("cursor", shared, "mcpServers")));
    JsonObject servers = readJson(shared).getAsJsonObject("mcpServers");
    assertFalse(servers.has("frostwire"));
    assertTrue(servers.has("github"));

    Path alone = tempDir.resolve("alone.json");
    Files.writeString(alone, "{\"other\":1,\"servers\":{\"frostwire\":{\"url\":\"x\"}}}");
    assertTrue(AgentConfigWriter.deconfigure(agent("vscode", alone, "servers")));
    JsonObject root = readJson(alone);
    assertFalse(root.has("servers"), "an emptied container is removed");
    assertEquals(1, root.get("other").getAsInt());
    assertFalse(AgentDetector.isFrostwireConfigured(alone.toString(), "servers"));
  }

  @Test
  void deconfigureSucceedsWhenThereIsNothingToRemove() throws IOException {
    assertFalse(AgentConfigWriter.deconfigure(null));
    assertTrue(
        AgentConfigWriter.deconfigure(agent("cursor", tempDir.resolve("none.json"), "mcpServers")));
    assertFalse(Files.exists(tempDir.resolve("none.json")), "deconfigure creates no file");

    Path other = tempDir.resolve("other.json");
    Files.writeString(other, "{\"a\":  1}");
    assertTrue(AgentConfigWriter.deconfigure(agent("cursor", other, "mcpServers")));
    assertEquals(
        "{\"a\":  1}", Files.readString(other), "a file without the entry is not rewritten");
  }

  @Test
  void configureTomlAppendsASectionAfterTheUsersSettings() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(config, "model = \"o3\"\n[mcp_servers.other]\nurl = \"http://other\"");

    assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

    assertEquals(
        List.of(
            "model = \"o3\"",
            "[mcp_servers.other]",
            "url = \"http://other\"",
            "",
            "[mcp_servers.frostwire]",
            "url = \"" + URL + "\"",
            "enabled = true"),
        Files.readAllLines(config));
    assertTrue(AgentDetector.isFrostwireConfiguredToml(config.toString(), "mcp_servers"));
  }

  @Test
  void configureTomlCreatesANewFile() throws IOException {
    Path config = tempDir.resolve("grok/config.toml");

    assertTrue(AgentConfigWriter.configure(toml("grok", config), URL));

    assertEquals(
        List.of("[mcp_servers.frostwire]", "url = \"" + URL + "\"", "enabled = true"),
        Files.readAllLines(config));
  }

  @Test
  void configureTomlUpdatesTheUrlOfAnExistingSectionInPlace() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(
        config,
        String.join(
            "\n",
            "[mcp_servers.frostwire]",
            "url = \"http://old\"",
            "enabled = false",
            "[mcp_servers.next]",
            "url = \"http://next\""));

    assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

    assertEquals(
        List.of(
            "[mcp_servers.frostwire]",
            "url = \"" + URL + "\"",
            "enabled = false",
            "[mcp_servers.next]",
            "url = \"http://next\""),
        Files.readAllLines(config),
        "the user's enabled choice and the next section are kept");
  }

  @Test
  void configureTomlFillsInMissingUrlAndEnabledLines() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(config, "[mcp_servers.frostwire]\ntimeout = 5\n[other]\nkey = 1");

    assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

    assertEquals(
        List.of(
            "[mcp_servers.frostwire]",
            "url = \"" + URL + "\"",
            "enabled = true",
            "timeout = 5",
            "[other]",
            "key = 1"),
        Files.readAllLines(config));
  }

  @Test
  void configureTomlAddsEnabledAfterAnExistingUrl() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(config, "[mcp_servers.frostwire]\nurl = \"http://old\"");

    assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

    assertEquals(
        List.of("[mcp_servers.frostwire]", "url = \"" + URL + "\"", "enabled = true"),
        Files.readAllLines(config));
  }

  @Test
  void deconfigureTomlRemovesTheSectionAndTheBlankLineBeforeIt() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(
        config,
        String.join(
            "\n",
            "model = \"o3\"",
            "",
            "[mcp_servers.frostwire]",
            "url = \"" + URL + "\"",
            "enabled = true",
            "[mcp_servers.other]",
            "url = \"http://other\""));

    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));

    assertEquals(
        List.of("model = \"o3\"", "[mcp_servers.other]", "url = \"http://other\""),
        Files.readAllLines(config));
    assertFalse(AgentDetector.isFrostwireConfiguredToml(config.toString(), "mcp_servers"));
  }

  @Test
  void deconfigureTomlWithoutTheSectionLeavesTheFileAlone() throws IOException {
    assertTrue(AgentConfigWriter.deconfigure(toml("codex", tempDir.resolve("missing.toml"))));

    Path config = tempDir.resolve("config.toml");
    Files.writeString(config, "model = \"o3\"");
    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
    assertEquals("model = \"o3\"", Files.readString(config));
  }

  @Test
  void deconfigureTomlRemovesTheTablesBelowOursAndNoCommentOfTheNextOne() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(
        config,
        String.join(
            "\n",
            "model = \"o3\"",
            "[ mcp_servers . \"frostwire\" ] # added by hand",
            "url = \"" + URL + "\"",
            "[mcp_servers.frostwire.tools.search]",
            "approval_mode = \"approve\"",
            "",
            "# my own server",
            "[mcp_servers.other]",
            "url = \"http://other\"",
            "[mcp_servers.frostwire-dev]",
            "url = \"http://dev\"",
            "[mcp_servers.frostwire.env]",
            "A = \"1\"",
            ""));
    assertTrue(AgentDetector.isFrostwireConfiguredToml(config.toString(), "mcp_servers"));

    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));

    assertEquals(
        String.join(
            "\n",
            "model = \"o3\"",
            "",
            "# my own server",
            "[mcp_servers.other]",
            "url = \"http://other\"",
            "[mcp_servers.frostwire-dev]",
            "url = \"http://dev\"",
            ""),
        Files.readString(config));
  }

  @Test
  void configureTomlFindsOurTableHoweverItIsWritten() throws IOException {
    Path config = tempDir.resolve("config.toml");
    for (String header :
        List.of(
            "[mcp_servers.frostwire] # note",
            "[mcp_servers.\"frostwire\"]",
            "['mcp_servers' . frostwire]")) {
      Files.writeString(config, header + "\nurl_note = \"x\"\nurl = \"http://old\"\n");

      assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

      assertEquals(
          header + "\nurl_note = \"x\"\nurl = \"" + URL + "\"\nenabled = true\n",
          Files.readString(config));
    }
  }

  @Test
  void aTomlFileWithOurServerInAFormWeDoNotEditIsLeftAsItIs() throws IOException {
    Path config = tempDir.resolve("config.toml");
    for (String text :
        List.of(
            "mcp_servers = { other = { url = \"x\" } }",
            "mcp_servers.frostwire.url = \"x\"",
            "[mcp_servers]\nfrostwire = { url = \"x\" }",
            "[mcp_servers]\n\"frostwire\".url = \"x\"",
            "[[mcp_servers.frostwire]]\nurl = \"x\"")) {
      Files.writeString(config, text);

      assertFalse(AgentConfigWriter.configure(toml("codex", config), URL), text);
      assertFalse(AgentConfigWriter.deconfigure(toml("codex", config)), text);

      assertEquals(text, Files.readString(config));
    }
  }

  @Test
  void deconfigureTomlLeavesNoLoneCarriageReturn() throws IOException {
    Path config = tempDir.resolve("config.toml");
    Files.writeString(
        config, "model = \"o3\"\r\n\r\n[mcp_servers.frostwire]\r\nurl = \"x\"\r\nenabled = true");

    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));

    assertEquals("model = \"o3\"\r\n", Files.readString(config), "TOML allows no lone \\r");
  }

  @Test
  void linesInsideStringsAndArraysAreNotTakenForTables() throws IOException {
    Path config = tempDir.resolve("config.toml");
    for (String quotes : List.of("\"\"\"", "'''")) {
      String prompt =
          String.join(
              "\n",
              "dir = \"C:\\\\a\" # it's [ fine",
              "text = " + quotes + "Use:",
              "[mcp_servers.frostwire]",
              "mcp_servers.frostwire.url = 1",
              "\"\"" + quotes,
              "");
      if (quotes.startsWith("'")) {
        prompt = prompt.replace("\"\"" + quotes, quotes);
      }
      Files.writeString(config, prompt);
      assertFalse(AgentDetector.isFrostwireConfiguredToml(config.toString(), "mcp_servers"));
      assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
      assertEquals(prompt, Files.readString(config));

      assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));
      assertTrue(Files.readString(config).startsWith(prompt + "\n[mcp_servers.frostwire]\nurl"));
      assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
      assertEquals(prompt, Files.readString(config));
    }

    Files.writeString(
        config,
        "[mcp_servers.frostwire]\n"
            + "url = \"x\"\n"
            + "list = [\n"
            + "  [\"a\"],\n"
            + "[\"b\"]\n"
            + "# no\n"
            + "]\n"
            + "[other]\n"
            + "key = 1\n");
    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
    assertEquals("[other]\nkey = 1\n", Files.readString(config));

    String unfinished = "text = \"\"\"\n[mcp_servers.frostwire]\n";
    Files.writeString(config, unfinished);
    assertFalse(AgentConfigWriter.configure(toml("codex", config), URL));
    assertEquals(unfinished, Files.readString(config));
  }

  @Test
  void quotedNamesWithEscapesAreReadWhole() throws IOException {
    Path config = tempDir.resolve("config.toml");
    String projects =
        "[projects.\"/x/it's \\\"a\\\"\"]\nt = 1\n[projects.\"C:\\\\Users\\\\me\"]\nt = 2\n";
    Files.writeString(config, "[mcp_servers.frostwire]\nurl = \"x\"\n" + projects);

    assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
    assertEquals(projects, Files.readString(config));

    String escaped = "[mcp_servers.\"\\u0066rostwire\"]\nurl = \"x\"\n";
    Files.writeString(config, escaped);
    assertFalse(AgentConfigWriter.configure(toml("codex", config), URL));
    assertEquals(escaped, Files.readString(config));
  }

  @Test
  void aUrlOfSeveralLinesIsNotReplacedInPart() throws IOException {
    Path config = tempDir.resolve("config.toml");
    String text = "[mcp_servers.frostwire]\nurl = \"\"\"\nhttp://old\"\"\"\n";
    Files.writeString(config, text);

    assertFalse(AgentConfigWriter.configure(toml("codex", config), URL));

    assertEquals(text, Files.readString(config));
  }

  @Test
  void aTomlServerThatRunsACommandGetsNoUrl() throws IOException {
    Path config = tempDir.resolve("config.toml");
    String text = "[mcp_servers.frostwire]\ncommand = \"npx\"\n";
    Files.writeString(config, text);

    assertFalse(AgentConfigWriter.configure(toml("codex", config), URL), "Codex refuses both");

    assertEquals(text, Files.readString(config));
  }

  @Test
  void aTomlFileKeepsItsLineEndings() throws IOException {
    Path config = tempDir.resolve("config.toml");
    for (String end : List.of("\n", "\r\n")) {
      String before = "model = \"o3\"" + end;
      Files.writeString(config, before);

      assertTrue(AgentConfigWriter.configure(toml("codex", config), URL));

      String section =
          "[mcp_servers.frostwire]" + end + "url = \"" + URL + "\"" + end + "enabled = true" + end;
      assertEquals(before + end + section, Files.readString(config));
      assertTrue(AgentConfigWriter.deconfigure(toml("codex", config)));
      assertEquals(before, Files.readString(config), "Remove undoes Configure");
    }
  }

  @Test
  void configureAllConfiguresEveryInstalledAgentThatIsNotYetConfigured() throws IOException {
    String home = System.getProperty("user.home");
    String os = System.getProperty("os.name");
    try {
      System.setProperty("user.home", tempDir.toString());
      System.setProperty("os.name", "Linux");
      // A Linux home with VS Code and Copilot's directories, and Copilot already configured.
      Files.createDirectories(tempDir.resolve(".config/Code"));
      Path copilotConfig = tempDir.resolve(".copilot/mcp-config.json");
      Files.createDirectories(copilotConfig.getParent());
      Files.writeString(copilotConfig, "{\"mcpServers\":{\"frostwire\":{\"url\":\"old\"}}}");

      long expected =
          AgentDetector.detectAll().stream()
              .filter(a -> a.isInstalled() && !a.isConfigured())
              .count();
      assertTrue(expected >= 1, "VS Code is installed and not configured");

      assertEquals(expected, AgentConfigWriter.configureAll(URL));

      for (AgentInfo agent : AgentDetector.detectAll()) {
        if (agent.isInstalled()) {
          assertTrue(agent.isConfigured(), agent.getId() + " is configured afterwards");
        }
      }
      assertEquals(
          "old",
          readJson(copilotConfig)
              .getAsJsonObject("mcpServers")
              .getAsJsonObject("frostwire")
              .get("url")
              .getAsString(),
          "an agent that is already configured is not rewritten");
    } finally {
      System.setProperty("user.home", home);
      System.setProperty("os.name", os);
    }
  }

  private static AgentInfo agent(String id, Path config, String key) {
    return new AgentInfo(id, id, config.toString(), key, true, false);
  }

  private static AgentInfo toml(String id, Path config) {
    return new AgentInfo(
        id, id, config.toString(), "mcp_servers", AgentInfo.ConfigFormat.TOML, true, false);
  }

  private static JsonObject entry(String id) {
    return AgentConfigWriter.buildConfigEntry(
        new AgentInfo(id, id, "", "mcpServers", true, false), URL);
  }

  private static JsonObject readJson(Path file) throws IOException {
    return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
  }

  private static void assertOnlyFile(Path file) throws IOException {
    try (Stream<Path> files = Files.list(file.getParent())) {
      assertEquals(List.of(file), files.toList(), "no copy or temporary file is left");
    }
  }

  private static void assertNoTempFilesLeft(Path dir) throws IOException {
    try (Stream<Path> files = Files.list(dir)) {
      assertTrue(
          files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
          "the atomic write leaves no temp file behind");
    }
  }
}
