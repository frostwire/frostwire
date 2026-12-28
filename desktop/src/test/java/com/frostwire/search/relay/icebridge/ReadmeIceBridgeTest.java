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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The IceBridge section of the root README describes the server as it is. */
class ReadmeIceBridgeTest {
  private static final Path REPO = Path.of(System.getProperty("user.dir")).getParent();
  private static final String CONTROL_HANDLER =
      "common/src/main/java/com/frostwire/search/relay/icebridge/control/ControlHandler.java";

  @Test
  void endpointTableListsEveryRoute() throws IOException {
    Set<String> routes =
        find(
            Files.readString(REPO.resolve(CONTROL_HANDLER)),
            "HttpMethod\\.(\\w+)\\s*&&\\s*\"(/\\w+)\"\\.equals\\(path\\)",
            "%1$s %2$s");
    assertTrue(routes.contains("GET /health"), routes.toString());

    assertEquals(routes, find(readme(), "(?m)^\\| `(/\\w+)` \\| (\\w+) \\|", "%2$s %1$s"));
  }

  @Test
  void exampleCreatesATokenInTheFileTheServerReads() throws IOException {
    List<String[]> commands =
        Pattern.compile("(?m)^java -jar icebridge\\.jar ((?:.*\\\\\\n)*.*)")
            .matcher(readme())
            .results()
            .map(m -> m.group(1).replace("\\\n", " ").trim().split("\\s+"))
            .toList();
    assertEquals(2, commands.size());
    assertTrue(Arrays.asList(commands.get(0)).contains("--generate-token"));

    IceBridgeConfig token = IceBridgeServer.parseArgs(commands.get(0));
    IceBridgeConfig server = IceBridgeServer.parseArgs(commands.get(1));
    assertEquals(token.authTokensFile(), server.authTokensFile());
    assertEquals("icebridge-tokens.txt", server.authTokensFile().getName());
    assertEquals(6889, server.rudpPort());
  }

  private static String readme() throws IOException {
    return Files.readString(REPO.resolve("README.md")).replace("\r\n", "\n");
  }

  private static Set<String> find(String text, String regex, String format) {
    Set<String> found = new TreeSet<>();
    Matcher matcher = Pattern.compile(regex).matcher(text);
    while (matcher.find()) {
      found.add(format.formatted(matcher.group(1), matcher.group(2)));
    }
    return found;
  }
}
