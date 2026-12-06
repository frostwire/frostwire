/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.settings.ConnectionSettings;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class I2pDiagnosticsTest {
  private boolean savedEnabled;

  @BeforeEach
  void save() {
    savedEnabled = ConnectionSettings.I2P_ENABLED.getValue();
    I2pEventLog.instance().clear();
  }

  @AfterEach
  void restore() {
    ConnectionSettings.I2P_ENABLED.setValue(savedEnabled);
    I2pEventLog.instance().clear();
  }

  @Test
  void theLogKeepsTheNewestLinesAndHandsOutOnlyWhatIsNew() {
    I2pEventLog log = new I2pEventLog(3);
    for (int i = 1; i <= 5; i++) {
      log.info(I2pEventLog.Source.ENGINE, "line " + i);
    }
    List<I2pEventLog.Entry> kept = log.snapshot();
    assertEquals(
        List.of("line 3", "line 4", "line 5"), kept.stream().map(I2pEventLog.Entry::text).toList());
    long lastId = kept.get(2).id();
    log.warn(I2pEventLog.Source.EXTERNAL, "line 6");
    List<I2pEventLog.Entry> news = log.since(lastId, 10);
    assertEquals(1, news.size());
    assertEquals(I2pEventLog.Level.WARN, news.get(0).level());
    assertTrue(news.get(0).format().contains("WARN EXTERNAL line 6"));
    assertEquals(1, log.since(0, 1).size(), "limit keeps the newest");
  }

  @Test
  void aBrokenListenerDoesNotStopTheWriter() {
    I2pEventLog log = new I2pEventLog(10);
    log.addListener(
        e -> {
          throw new IllegalStateException("broken");
        });
    log.info(I2pEventLog.Source.ENGINE, "still logged");
    assertEquals(1, log.snapshot().size());
  }

  @Test
  void theModeFollowsTheChoiceWhenTheBuiltInRouterIsNotRunning() {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    assertEquals(I2pDiagnostics.Mode.EXTERNAL, I2pDiagnostics.instance().mode());
    assertTrue(
        I2pDiagnostics.instance()
            .samTarget()
            .endsWith(":" + ConnectionSettings.I2P_PORT.getValue()));
    ConnectionSettings.I2P_ENABLED.setValue(false);
    assertEquals(I2pDiagnostics.Mode.OFF, I2pDiagnostics.instance().mode());
    assertNull(I2pDiagnostics.instance().samTarget());
    assertNull(I2pDiagnostics.instance().probeNow(), "no router to probe when I2P is off");
  }

  @Test
  void aProbeIsLoggedWhenTheAnswerChangesAndNotWhenItRepeats() {
    I2pDiagnostics d = I2pDiagnostics.instance();
    var closed = new I2pRouterProbe.Result(I2pRouterProbe.Outcome.SAM_OFF_CONSOLE_UP, "");
    var ok = new I2pRouterProbe.Result(I2pRouterProbe.Outcome.SAM_OK, "3.3");
    d.record(I2pDiagnostics.Mode.EXTERNAL, "127.0.0.1:7656", closed);
    d.record(I2pDiagnostics.Mode.EXTERNAL, "127.0.0.1:7656", closed);
    assertEquals(1, I2pEventLog.instance().snapshot().size());
    var first = I2pEventLog.instance().snapshot().get(0);
    assertEquals(I2pEventLog.Level.ERROR, first.level());
    assertEquals(I2pEventLog.Source.EXTERNAL, first.source());
    assertTrue(first.text().contains("SAM bridge is off"), first.text());

    d.record(I2pDiagnostics.Mode.EXTERNAL, "127.0.0.1:7656", ok);
    assertEquals(2, I2pEventLog.instance().snapshot().size());
    assertTrue(I2pEventLog.instance().snapshot().get(1).text().contains("SAM 3.3"));
  }

  @Test
  void theSupportReportHasVersionsStateSettingsAndTheLog() {
    I2pEventLog.instance().error(I2pEventLog.Source.ENGINE, "needle-in-the-log");
    String report = I2pDiagnostics.instance().supportReport(50);
    assertTrue(report.contains("FrostWire I2P report"));
    assertTrue(report.contains("FrostWire: "));
    assertTrue(report.contains("Java: "));
    assertTrue(report.contains("mode: "));
    assertTrue(report.contains("externalPort: "));
    assertTrue(report.contains("defaultNetworkForNewTorrents: "));
    assertTrue(report.contains("needle-in-the-log"));
    Map<String, Object> s = I2pDiagnostics.instance().snapshot();
    assertTrue(s.containsKey("builtInState") && s.containsKey("lastProbeOutcome"));
  }

  @Test
  void theRouterLogTailReportsOnlyNewCompleteLinesAndFollowsRotation(@TempDir File dir)
      throws Exception {
    I2pRouterLogTail tail = new I2pRouterLogTail(dir);
    assertTrue(tail.poll().isEmpty(), "no log yet");
    File log = new File(dir, "log-router-0.txt");
    Files.writeString(log.toPath(), "old line from an earlier run\n");
    assertTrue(tail.poll().isEmpty(), "the first look starts at the end");
    Files.writeString(
        log.toPath(),
        "old line from an earlier run\n2026/12/06 10:00:00.000 WARN  [x] something odd\n2026/12/06 10:00:01.000 INFO half",
        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
    List<String> lines = tail.poll();
    assertEquals(1, lines.size(), "an unfinished line waits for its end: " + lines);
    assertEquals(I2pEventLog.Level.WARN, I2pRouterLogTail.levelOf(lines.get(0)));
    Files.writeString(
        log.toPath(),
        Files.readString(log.toPath()) + " line\n",
        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
    assertEquals(1, tail.poll().size());
    assertTrue(tail.poll().isEmpty(), "nothing new");
    assertEquals(
        I2pEventLog.Level.ERROR, I2pRouterLogTail.levelOf("2026/12/06 10:00:00.000 ERROR [x] bad"));
    assertFalse(I2pRouterLogTail.levelOf("2026/12/06 INFO ok") != I2pEventLog.Level.INFO);
  }
}
