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

package com.frostwire.search.relay.icebridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.relay.PeerDiscovery;
import com.frostwire.search.relay.RelayConstants;
import com.frostwire.search.relay.icebridge.client.IncomingSearchRequestHandler;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The files people set up their own relay with. A setting always wins over the limits of the
 * relay's role, so a copy of a limit in one of them goes on after {@link IceBridgeTopology}
 * changes.
 */
class IceBridgeSetupFilesTest {
  private static final Path REPO = Path.of(System.getProperty("user.dir")).getParent();
  private static final List<String> ROLE_LIMITS =
      List.of(
          "MESH_FANOUT",
          "SEARCH_PEER_FANOUT",
          "MESH_HOP_TTL",
          "SEARCH_TTL",
          "SOFT_MAX",
          "LEAF_UP_CONNECTIONS");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "desktop/.env.example",
        "desktop/scripts/icebridge-run-local.sh",
        "desktop/scripts/icebridge-systemd-install.sh"
      })
  void theLimitsOfTheRoleAreLeftToTheServer(String file) throws IOException {
    String settings =
        read(file)
            .lines()
            .filter(line -> !line.stripLeading().startsWith("#"))
            .collect(Collectors.joining("\n"));
    for (String limit : ROLE_LIMITS) {
      assertFalse(settings.contains(limit + "="), file + " sets " + limit);
    }
  }

  @Test
  void theGuideDescribesTheServerAsItIs() throws IOException {
    String guide = read("ICEBRIDGE.md");
    assertTrue(
        guide.contains("(" + PeerDiscovery.DEFAULT_PROBE_CONCURRENCY + " at a time"),
        "probes at a time");
    assertEquals(
        IncomingSearchRequestHandler.MULTI_HOP_FORWARDING_ENABLED,
        guide.contains("**Multi-hop search**: enabled"));
    String installer = read("desktop/scripts/icebridge-systemd-install.sh");
    for (String name : List.of("FORCE_ENV", "icebridge-token.once", "icebridge-tokens.txt")) {
      assertTrue(!guide.contains(name) || installer.contains(name), "the installer has no " + name);
    }
  }

  @Test
  void theGuideSaysWhatRelaysCanReadAndWhereTheIdentityIs() throws IOException {
    String guide = read("ICEBRIDGE.md");
    assertTrue(guide.contains("signed but **not encrypted**"), "what relays can read");
    for (String settings : List.of("~/.frostwire5", "~/Library/Preferences/FrostWire5")) {
      String identity = RelayConstants.identityFile(new File(settings)).getPath();
      assertTrue(guide.contains(identity.replace('\\', '/')), identity);
    }
  }

  @Test
  void theHelpDoesNotSayThatPortZeroTurnsTheMeshOff() {
    ByteArrayOutputStream help = new ByteArrayOutputStream();
    IceBridgeServer.printHelp(new PrintStream(help, true, StandardCharsets.UTF_8));
    String rudp =
        help.toString(StandardCharsets.UTF_8)
            .lines()
            .filter(line -> line.contains("--rudp-port"))
            .findFirst()
            .orElseThrow();
    assertTrue(rudp.contains("0 = any free port"), rudp);
  }

  /** The installer's own checks: its settings parser, folders and service unit. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  @Timeout(60)
  void theInstallerPassesItsChecks() throws Exception {
    Path output = Files.createTempFile("icebridge-config-test", ".log");
    try {
      ProcessBuilder builder =
          new ProcessBuilder(
              "bash", REPO.resolve("desktop/src/test/scripts/icebridge-config-test.sh").toString());
      builder.environment().keySet().removeIf(key -> key.startsWith("ICEBRIDGE_"));
      Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
      try {
        assertTrue(process.waitFor(50, TimeUnit.SECONDS), "still running");
      } finally {
        process.destroyForcibly();
      }
      assertEquals(0, process.exitValue(), Files.readString(output));
    } finally {
      Files.delete(output);
    }
  }

  private static String read(String file) throws IOException {
    return Files.readString(REPO.resolve(file)).replace("\r\n", "\n");
  }
}
