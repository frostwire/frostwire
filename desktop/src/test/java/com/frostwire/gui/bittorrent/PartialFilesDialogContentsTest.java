/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.util.FontWarmUps;
import com.limegroup.gnutella.gui.MultiLineLabel;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import javax.swing.table.AbstractTableModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The file selection dialog read its torrent through jlibtorrent on the EDT: two JNI calls per file
 * when built, and the file count on every table row count (Icebase #d83c2b866deb,
 * frostwire/frostwire#1473). It now gets the title and file list read beforehand, off the EDT.
 */
class PartialFilesDialogContentsTest {

  /** A two-file torrent: "pack/a.txt" (3 bytes) and "pack/sub/b.mp3" (5 bytes). */
  private static final String TWO_FILES =
      "d4:infod5:filesld6:lengthi3e4:pathl5:a.txteed6:lengthi5e4:pathl3:sub5:b.mp3eee"
          + "4:name4:pack12:piece lengthi16384e6:pieces20:xxxxxxxxxxxxxxxxxxxxee";

  @Test
  void componentMeasurementsUseKeptMetricsAndPreparedLetters(@TempDir Path home) throws Exception {
    Process child =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + home,
                "-Xmx512m",
                "--enable-native-access=ALL-UNNAMED",
                "-Djava.awt.headless=true",
                "--add-opens=java.desktop/sun.font=ALL-UNNAMED",
                "-cp",
                System.getProperty("java.class.path"),
                FontFixture.class.getName())
            .redirectErrorStream(true)
            .start();
    String log = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(0, child.waitFor(), log);
  }

  /** Isolate Swing defaults and the JDK's per-metrics Latin-1 advance cache. */
  static final class FontFixture {
    private static JLabel title;

    public static void main(String[] args) throws Exception {
      UIManager.setLookAndFeel(new NimbusLookAndFeel());
      UIManager.put(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
      var defaults = UIManager.getLookAndFeelDefaults();
      defaults.put("Label.font", new Font(Font.SERIF, Font.PLAIN, 12));
      defaults.put("Button.font", new Font(Font.DIALOG, Font.PLAIN, 12));
      defaults.put("Table.font", new Font(Font.DIALOG, Font.PLAIN, 17));
      var early =
          FontWarmUps.class.getDeclaredMethod(
              "warmUpWelcome", javax.swing.UIDefaults.class, String.class);
      early.setAccessible(true);
      early.invoke(null, UIManager.getDefaults(), "Welcome");
      FontWarmUps.keepUiFonts();
      Field field = FontWarmUps.class.getDeclaredField("keptMetrics");
      field.setAccessible(true);
      List<?> held = (List<?>) field.get(null);
      String data = TWO_FILES.replace("pack", "péx").replace("5:a.txt", "6:ø.txt");
      var contents =
          PartialFilesDialog.contentsOf(TorrentInfo.bdecode(data.getBytes(StandardCharsets.UTF_8)));
      SwingUtilities.invokeAndWait(() -> title = PartialFilesDialog.titleLabel(contents.title()));
      SwingUtilities.invokeAndWait(
          () -> {
            JTable table = new JTable(1, 1);
            FontMetrics cell = checkHeld(held, table);
            FontMetrics heading = checkHeld(held, title);
            // Read before layout or paint has had a chance to fill the cache.
            boolean fileReady = cached(cell, 'ø');
            boolean titleReady = cached(heading, 'é');
            PartialFilesDialog.applyPreferredWidth(
                table, 0, contents.fileWidthCandidates(), 620, 10);
            title.getPreferredSize();
            table.setValueAt(contents.files()[0].path, 0, 0);
            JComponent renderer =
                (JComponent) table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
            checkHeld(held, renderer);
            renderer.setSize(180, 25);
            var g = new BufferedImage(180, 25, BufferedImage.TYPE_INT_RGB).createGraphics();
            try {
              renderer.paint(g);
            } finally {
              g.dispose();
            }
            checkHeld(held, new JButton("Next", UIManager.getIcon("Tree.leafIcon")));
            JTextArea description = new JTextArea("Welcome");
            description.setFont(new Font(Font.DIALOG, Font.PLAIN, 12));
            checkHeld(held, description);
            MultiLineLabel welcome = new MultiLineLabel("Welcome", 400);
            welcome.setFont(welcome.getFont().deriveFont(16f));
            System.out.println("file ready " + fileReady + ", title ready " + titleReady);
            if (!cached(welcome.getFontMetrics(welcome.getFont()), 'W')) {
              throw new AssertionError("cold welcome text before first layout");
            }
            checkHeld(held, welcome);
            if (!fileReady || !titleReady) {
              throw new AssertionError("cold Latin-1 advances before first layout");
            }
          });
    }

    private static FontMetrics checkHeld(List<?> held, JComponent component) {
      FontMetrics metrics = component.getFontMetrics(component.getFont());
      var context = metrics.getFontRenderContext();
      String key =
          component.getClass()
              + " "
              + metrics.getFont()
              + " "
              + context.getAntiAliasingHint()
              + " "
              + context.getFractionalMetricsHint();
      System.out.println(key);
      if (held.stream().noneMatch(entry -> entry == metrics)) {
        throw new AssertionError(key);
      }
      if (!(component instanceof JTable || component == title)) {
        component.getPreferredSize();
      }
      return metrics;
    }

    private static boolean cached(FontMetrics metrics, char letter) {
      try {
        Field advances = metrics.getClass().getDeclaredField("advCache");
        advances.setAccessible(true);
        return ((float[]) advances.get(metrics))[letter] > 0;
      } catch (ReflectiveOperationException e) {
        throw new AssertionError(e);
      }
    }
  }

  @Test
  void contentsHoldTheTitleAndEveryFile() {
    TorrentInfo torrent = TorrentInfo.bdecode(TWO_FILES.getBytes(StandardCharsets.US_ASCII));

    PartialFilesDialog.Contents contents = PartialFilesDialog.contentsOf(torrent);

    assertEquals("pack", contents.title());
    assertEquals(2, contents.files().length);
    assertTrue(contents.files()[0].path.endsWith("a.txt"), contents.files()[0].path);
    assertEquals(3, contents.files()[0].size);
    assertTrue(contents.files()[1].path.endsWith("b.mp3"), contents.files()[1].path);
    assertEquals(5, contents.files()[1].size);
    assertTrue(contents.files()[0].selected, "every file starts selected");
    assertTrue(contents.fileWidthCandidates().length > 0);
    assertTrue(contents.fileWidthCandidates().length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    assertTrue(contents.typeWidthCandidates().length > 0);
    assertTrue(contents.typeWidthCandidates().length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
  }

  @Test
  void largeTorrentChoosesBoundedWidthCandidatesKeepingLongAndWideNames() {
    TorrentFileInfo[] files = new TorrentFileInfo[10_000];
    for (int i = 0; i < files.length; i++) {
      files[i] = new TorrentFileInfo("pack/file_" + i + ".bin", i + 1L, true);
    }
    String longNarrow = "pack/" + "i".repeat(90) + ".txt";
    String shorterWide = "pack/" + "W".repeat(70) + ".mp3";
    String cjk = "pack/" + "日本語のテスト".repeat(8) + ".mkv";
    files[100] = new TorrentFileInfo(longNarrow, 10L, true);
    files[5_000] = new TorrentFileInfo(shorterWide, 20L, true);
    files[9_500] = new TorrentFileInfo(cjk, 30L, true);

    String[] fileCandidates = PartialFilesDialog.fileWidthCandidates(files);
    String[] typeCandidates = PartialFilesDialog.typeWidthCandidates(files);

    assertTrue(fileCandidates.length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    assertTrue(typeCandidates.length <= PartialFilesDialog.MAX_WIDTH_CANDIDATES);
    List<String> chosen = List.of(fileCandidates);
    assertTrue(chosen.contains(longNarrow), "kept longest narrow name");
    assertTrue(chosen.contains(shorterWide), "kept shorter wide Latin name");
    assertTrue(chosen.contains(cjk), "kept wide ideographic name");
  }

  @Test
  void applyPreferredWidthMeasuresAtMostMaxCandidatesWithoutScanningModel() {
    AtomicInteger modelReads = new AtomicInteger();
    JTable table =
        new JTable(
            new AbstractTableModel() {
              @Override
              public int getRowCount() {
                return 10_000;
              }

              @Override
              public int getColumnCount() {
                return 4;
              }

              @Override
              public Object getValueAt(int rowIndex, int columnIndex) {
                modelReads.incrementAndGet();
                return "row-" + rowIndex;
              }
            });
    String[] tooMany = new String[50];
    for (int i = 0; i < tooMany.length; i++) {
      tooMany[i] = "file_" + i;
    }
    String wide = "W".repeat(40);
    tooMany[0] = wide;
    int expected = Math.min(table.getFontMetrics(table.getFont()).stringWidth(wide), 620) + 10;

    int measured = PartialFilesDialog.applyPreferredWidth(table, 2, tooMany, 620, 10);

    assertEquals(PartialFilesDialog.MAX_WIDTH_CANDIDATES, measured);
    assertEquals(0, modelReads.get(), "width calculation must not scan table rows");
    assertEquals(expected, table.getColumnModel().getColumn(2).getPreferredWidth());
  }

  @Test
  void theDialogKeepsNoTorrentAndBothCallersReadItsContentsFirst() throws IOException {
    String dialog = source("PartialFilesDialog.java");
    assertFalse(dialog.contains("privatefinalTorrentInfo"), "the dialog keeps a TorrentInfo");
    assertTrue(
        dialog.contains("PartialFilesDialog(JFrameframe,Contentscontents,Stringname)"),
        "the dialog is built from Contents");

    String mediator = source("BTDownloadMediator.java");
    String read =
        mediator.substring(
            mediator.indexOf("privatestaticOpenedTorrentFilereadTorrentFile("),
            mediator.indexOf("static<T>voidreadThenShow("));
    assertTrue(read.contains("PartialFilesDialog.contentsOf("), "read on the background queue");

    String fetcher = source("TorrentFetcherDownload.java");
    String download = fetcher.substring(fetcher.indexOf("privatevoiddownloadTorrent("));
    int contents = download.indexOf("PartialFilesDialog.contentsOf(");
    int onEdt = download.indexOf("GUIMediator.safeInvokeLater(");
    assertTrue(contents >= 0 && contents < onEdt, "read on the fetcher's thread, before the EDT");
  }

  @Test
  void tablePaintDoesNotScanAllRowsWithAdjustColumnWidth() throws IOException {
    String dialog = source("PartialFilesDialog.java");
    assertFalse(
        dialog.contains("GUIUtils.adjustColumnWidth("),
        "PartialFilesDialog still scans all rows with GUIUtils.adjustColumnWidth on the EDT");
  }

  private static String source(String file) throws IOException {
    return Files.readString(Path.of("src/main/java/com/frostwire/gui/bittorrent/" + file))
        .replaceAll("\\s+", "");
  }
}
