/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options.panes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.mcp.desktop.EngineContext;
import com.frostwire.mcp.desktop.tools.ipfilter.IPFilterAddTool;
import com.frostwire.mcp.desktop.tools.ipfilter.IPFilterClearTool;
import com.frostwire.mcp.desktop.tools.ipfilter.IPFilterImportTool;
import com.frostwire.tests.BrokenBodyServer;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange;
import com.limegroup.gnutella.gui.options.panes.ipfilter.SavedIPFilter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import javax.swing.JButton;
import javax.swing.JTextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.limewire.util.CommonUtils;

/** Options &gt; IP Filter, built for real, headless, and used as a person does. */
@Timeout(60)
class IPFilterPaneItemTest {
  private static final IPRange BEFORE = new IPRange("before", "10.0.0.1", "10.0.0.9");

  @TempDir Path home;
  private String originalHome;
  private EngineContext engine;
  private PaneSupport.Errors errors;
  private IPFilterPaneItem pane;

  @BeforeEach
  @Timeout(60) // the one of the class is for the tests only
  void openThePageWithOneSavedRange() throws Exception {
    originalHome = System.getProperty("user.home");
    System.setProperty("user.home", home.toString());
    File settings = CommonUtils.getUserSettingsDir();
    if (!settings.toPath().startsWith(home)) {
      System.setProperty("user.home", originalHome);
      assumeTrue(false, "the settings folder is fixed for this JVM: " + settings);
    }
    Files.createDirectories(settings.toPath());
    engine = EngineContext.install(home.resolve("engine").toFile());
    errors = new PaneSupport.Errors();
    SavedIPFilter.add(List.of(BEFORE));
    pane = PaneSupport.onEdt(IPFilterPaneItem::new);
    PaneSupport.onEdt(pane::initOptions);
    waitForRows(1);
  }

  @AfterEach
  void restore() {
    if (engine != null) {
      errors.close();
      engine.close();
    }
    System.setProperty("user.home", originalHome);
  }

  @Test
  void aSecondListIsAddedToTheFirst() throws Exception {
    importList(Files.writeString(home.resolve("a.p2p"), p2p("A", 1, 300)));
    assertEquals(301, rows().size());
    importList(Files.writeString(home.resolve("b.p2p"), p2p("B", 2, 3)));
    assertEquals(304, rows().size());
    importList(home.resolve("b.p2p"));

    assertEquals(List.of(), errors.shown);
    assertEquals(304, rows().size(), "the same list again adds nothing");
    assertEquals(rows(), SavedIPFilter.load());
    assertEquals("before", rows().get(0).description());
  }

  @Test
  void aDamagedListIsReportedAndThePageCanBeUsedAgain() throws Exception {
    ByteArrayOutputStream gzip = new ByteArrayOutputStream();
    try (GZIPOutputStream out = new GZIPOutputStream(gzip)) {
      out.write(p2p("A", 1, 5000).getBytes());
    }
    Path list = home.resolve("a.gz");
    Files.write(list, Arrays.copyOf(gzip.toByteArray(), gzip.size() / 2));

    importList(list);
    assertEquals(1, errors.shown.size(), errors.shown::toString);
    importList(home.resolve("there is no such file"));
    assertEquals(2, errors.shown.size(), errors.shown::toString);

    assertEquals(List.of(BEFORE), SavedIPFilter.load());
    Files.write(list, gzip.toByteArray());
    importList(list);
    assertEquals(5001, SavedIPFilter.load().size());
  }

  @Test
  void aListWhoseDownloadBreaksIsReportedAndNotImported() throws Exception {
    Path temp = CommonUtils.getUserSettingsDir().toPath().resolve("downloaded_blocklist.temp");
    try (BrokenBodyServer server = new BrokenBodyServer(p2p("A", 1, 300))) {
      int failures = 0;
      for (String address :
          List.of(
              server.url("/length"),
              server.url("/chunked"),
              server.url("/gzip"),
              "http://127.0.0.1:1/",
              "httplist.p2p")) {
        importList(address);
        assertEquals(++failures, errors.shown.size(), address);
        assertEquals(List.of(BEFORE), SavedIPFilter.load(), address);
        assertFalse(Files.exists(temp), address);
      }
      importList(server.url("/whole"));
      assertEquals(failures, errors.shown.size(), errors.shown::toString);
      waitForRows(301);
    }
  }

  @Test
  void aDownloadThatCannotBeWrittenIsReported() throws Exception {
    Path temp = CommonUtils.getUserSettingsDir().toPath().resolve("downloaded_blocklist.temp");
    Files.createDirectories(temp.resolve("not a file"));
    try (BrokenBodyServer server = new BrokenBodyServer(p2p("A", 1, 300))) {
      importList(server.url("/whole"));
    }
    assertEquals(1, errors.shown.size(), errors.shown::toString);
    assertEquals(List.of(BEFORE), SavedIPFilter.load());
  }

  @Test
  void rangesAreAddedEditedRemovedAndClearedByHand() throws Exception {
    IPRange added = new IPRange("by hand", "192.0.2.1", "192.0.2.2");
    PaneSupport.onEdt(() -> pane.onRangeManuallyAdded(added));
    waitForRows(2);
    IPRange edited = new IPRange("corrected", "192.0.2.1", "192.0.2.3");
    PaneSupport.onEdt(() -> pane.onRangeManuallyAdded(edited));
    PaneSupport.onEdt(() -> pane.onRangeEdited(added, edited));
    PaneSupport.onEdt(() -> pane.onRangeRemoved(BEFORE));
    PaneSupport.onEdt(() -> pane.onRangeManuallyAdded(edited));
    importList(Files.writeString(home.resolve("b.p2p"), p2p("B", 2, 3)));

    assertEquals("corrected", rows().get(0).description());
    assertEquals(4, rows().size(), "a range that is saved already is not shown twice");
    assertEquals(rows(), SavedIPFilter.load());

    click("Clear IP Block List");
    waitUntilUsable();
    assertEquals(List.of(), SavedIPFilter.load());
    assertEquals(0, rows().size());
    assertEquals(List.of(), errors.shown);
  }

  /** The rows that were being added stayed, though nothing was saved any more. */
  @Test
  void clearingWhileALongListIsShownLeavesNothing() throws Exception {
    List<IPRange> many = new ArrayList<>();
    for (int i = 0; i < 100_000; i++) {
      String ip = "12." + (i >> 16) + "." + (i >> 8 & 255) + "." + (i & 255);
      many.add(new IPRange("", ip, ip));
    }
    SavedIPFilter.add(many);
    pane.onRangeRemoved(BEFORE);
    Thread agent = new Thread(IPFilterTableMediator::showSavedRanges);
    agent.start();
    click("Clear IP Block List");
    waitUntilUsable();
    agent.join();

    assertEquals(0, rows().size());
    assertEquals(0, SavedIPFilter.load().size());
  }

  @Test
  void whatAnAgentChangesIsShown() throws Exception {
    JsonObject range = new JsonObject();
    range.addProperty("start", "192.0.2.1");
    range.addProperty("end", "192.0.2.2");
    new IPFilterAddTool().execute(range);
    new IPFilterAddTool().execute(range);
    assertEquals(2, rows().size());

    JsonObject file = new JsonObject();
    Path list = Files.writeString(home.resolve("a.p2p"), p2p("A", 1, 5));
    file.addProperty("path", list.toString());
    new IPFilterImportTool().execute(file);
    assertEquals(7, rows().size());

    new IPFilterClearTool().execute(new JsonObject());
    assertEquals(0, rows().size());
  }

  @Test
  void aSortedTableStaysSorted() throws Exception {
    IPFilterTableMediator.IPFilterModel model = IPFilterTableMediator.getInstance().getDataModel();
    IPRange last = new IPRange("z", "192.0.2.1", "192.0.2.1");
    IPRange first = new IPRange("a", "192.0.2.2", "192.0.2.2");
    SavedIPFilter.add(List.of(last, first));
    PaneSupport.onEdt(() -> model.sort(0));
    try {
      IPFilterTableMediator.showSavedRanges();
      waitForRows(List.of(first, BEFORE, last));

      SavedIPFilter.edit(first, new IPRange("m", "192.0.2.2", "192.0.2.2"));
      IPFilterTableMediator.showSavedRanges();
      waitForRows(List.of(BEFORE, first, last));
      assertEquals("m", rows().get(1).description());
    } finally {
      PaneSupport.onEdt(model::unsort);
    }
    IPFilterTableMediator.showSavedRanges();
    assertEquals(SavedIPFilter.load(), rows());
  }

  @Test
  void onlyTheLinesOfAListThatAreNoRangeAreLeftOut() throws Exception {
    Path list = home.resolve("a.p2p");
    importList(Files.writeString(list, "bad:-1.1.1.9\n" + p2p("A", 1, 5) + "worse:-\n"));
    assertEquals(List.of(), errors.shown);
    assertEquals(6, rows().size());

    importList(Files.writeString(list, "a:x-y\nb:x-y\nc:x-y\n"));
    assertEquals(1, errors.shown.size(), "a list without any range");
    assertEquals(6, rows().size());
  }

  @Test
  void aFailedSaveIsReportedAndTheTableShowsWhatIsSaved() throws Exception {
    Path saved = CommonUtils.getUserSettingsDir().toPath().resolve("ip_filter.db");
    byte[] before = Files.readAllBytes(saved);
    Files.delete(saved);
    Files.createDirectories(saved.resolve("not a file"));

    importList(Files.writeString(home.resolve("a.p2p"), p2p("A", 1, 5)));
    assertEquals(List.of("IP Filter: Save failed"), errors.shown);

    Files.delete(saved.resolve("not a file"));
    Files.delete(saved);
    Files.write(saved, before);
    IPRange none = new IPRange("no range", "10.0.0.9", "10.0.0.1");
    PaneSupport.onEdt(() -> pane.onRangeEdited(BEFORE, none));
    importList(Files.writeString(home.resolve("b.p2p"), p2p("B", 2, 3)));
    assertEquals(2, errors.shown.size());
    assertEquals(4, rows().size());
    assertEquals(BEFORE, rows().get(0), "the edit that failed is taken back");
  }

  private static String p2p(String name, int net, int size) {
    StringBuilder list = new StringBuilder();
    for (int i = 0; i < size; i++) {
      String ip = "11." + net + "." + (i >> 8) + "." + (i & 255);
      list.append(name).append(':').append(ip).append('-').append(ip).append('\n');
    }
    return list.toString();
  }

  private void importList(Path list) throws Exception {
    importList(list.toString());
  }

  private void importList(String address) throws Exception {
    PaneSupport.onEdt(
        () -> PaneSupport.only(pane.getContainer(), JTextField.class).setText(address));
    click("Import");
    waitUntilUsable();
  }

  private void click(String text) throws Exception {
    JButton button =
        PaneSupport.all(pane.getContainer(), JButton.class).stream()
            .filter(b -> text.equals(b.getText()))
            .findFirst()
            .orElseThrow();
    PaneSupport.onEdt(() -> button.doClick());
  }

  private boolean usable() throws Exception {
    return PaneSupport.onEdt(
        () ->
            PaneSupport.all(pane.getContainer(), JButton.class).stream()
                .filter(b -> "Add IP Range Manually".equals(b.getText()))
                .allMatch(JButton::isEnabled));
  }

  private void waitUntilUsable() throws Exception {
    while (!usable()) {
      Thread.sleep(5);
    }
  }

  private void waitForRows(int count) throws Exception {
    while (rows().size() != count) {
      Thread.sleep(5);
    }
  }

  private static void waitForRows(List<IPRange> expected) throws Exception {
    while (!rows().equals(expected)) {
      Thread.sleep(5);
    }
  }

  private static List<IPRange> rows() throws Exception {
    return PaneSupport.onEdt(
        () -> {
          IPFilterTableMediator.IPFilterModel model =
              IPFilterTableMediator.getInstance().getDataModel();
          List<IPRange> rows = new ArrayList<>();
          for (int i = 0; i < model.getRowCount(); i++) {
            rows.add(model.get(i).getInitializeObject());
          }
          return rows;
        });
  }
}
