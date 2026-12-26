/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * The transfer detail panels refresh every second. A refresh whose texts keep their sizes must not
 * ask for a layout: each request invalidates the hierarchy up to the main window, whose next
 * validate pass re-lays out every tab (frostwire/frostwire#1342).
 *
 * <p>Check the graph bounds on the real panel and the refresh paths in source. The behavior of the
 * labels themselves is covered by SizeStableLabelTest.
 */
class TransferDetailRevalidationTest {

  @Test
  void commentHeightIsMeasuredAtThePreferredWidthEvenBeforeFirstLayout() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var panel = new TransferDetailGeneral();
          var layout = (BorderLayout) panel.getLayout();
          var scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
          var comment = findChild(scroll, JTextArea.class);
          comment.setText("comment ".repeat(256));
          int height = scroll.getPreferredSize().height;

          // Measure the extra height at the intended wrap width with this platform's font.
          var reference = new JTextArea(comment.getText());
          reference.setFont(comment.getFont());
          reference.setLineWrap(true);
          reference.setWrapStyleWord(true);
          reference.setBorder(comment.getBorder());
          reference.setSize(300, 1);
          var empty = new TransferDetailGeneral();
          var emptyLayout = (BorderLayout) empty.getLayout();
          int limit =
              emptyLayout.getLayoutComponent(BorderLayout.CENTER).getPreferredSize().height
                  + reference.getPreferredSize().height;
          assertTrue(height <= limit, "Requested " + height + " pixels, expected at most " + limit);
        });
  }

  @Test
  void generalGraphFitsInsideNarrowViewport() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          var panel = new TransferDetailGeneral();
          panel.setSize(900, 600);
          layoutTree(panel);
          var layout = (BorderLayout) panel.getLayout();
          var viewport =
              ((JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER)).getViewport();
          assertTrue(viewport.getViewSize().width <= viewport.getExtentSize().width);
          Component graph = findChild(panel, SpeedGraph.class);
          var bounds =
              SwingUtilities.convertRectangle(graph.getParent(), graph.getBounds(), viewport);
          assertTrue(
              bounds.width >= 280 && bounds.x >= 0 && bounds.getMaxX() <= viewport.getWidth(),
              bounds.toString());
        });
  }

  private static void layoutTree(Container parent) {
    parent.doLayout();
    for (Component child : parent.getComponents()) {
      if (child instanceof Container container) layoutTree(container);
    }
  }

  private static <T extends Component> T findChild(Container parent, Class<T> type) {
    for (Component child : parent.getComponents()) {
      if (type.isInstance(child)) return type.cast(child);
      if (child instanceof Container container) {
        T match = findChild(container, type);
        if (match != null) return match;
      }
    }
    return null;
  }

  private static final Pattern SET_TEXT = Pattern.compile("(\\w+)\\.setText\\(");

  @Test
  void generalTabRefreshOnlySetsSizeStableLabels() throws Exception {
    String source = readSource("TransferDetailGeneral.java");
    assertRefreshSetsOnlySizeStableLabels(source, methodBody(source, "public void updateData("));
  }

  /**
   * The Pieces tab asked for a layout of itself and of the hive on every refresh. The hive asks for
   * one when its cubes' layout changes (see HexHivePanelTest), and the labels are size-stable.
   */
  @Test
  void piecesTabRefreshDoesNotRevalidate() throws Exception {
    String source = readSource("TransferDetailPieces.java");
    String refresh = methodBody(source, "public void updateData(");
    assertFalse(refresh.contains("revalidate()"), "the Pieces refresh must not force a layout");
    assertRefreshSetsOnlySizeStableLabels(
        source,
        methodBody(source, "private void updatePieceSizeLabel(")
            + methodBody(source, "private void updateTotalPiecesLabel("));
  }

  /**
   * A label whose text is HTML parses it and builds a View tree, measured with the stylesheet, on
   * every new text. The labels whose text changes from one refresh to the next (progress, piece
   * counts) set plain text; bold comes from the font (frostwire/frostwire#1362).
   */
  @Test
  void labelsThatChangeEveryRefreshSetNoHtml() throws Exception {
    String general = readSource("TransferDetailGeneral.java");
    String pieces = readSource("TransferDetailPieces.java");
    String source = general + pieces;
    for (String label :
        List.of("completionPercentageLabel", "totalPiecesLabel", "pieceSizeLabel")) {
      Matcher calls = Pattern.compile(label + "\\.setText\\(([^;]*)\\);").matcher(source);
      int found = 0;
      while (calls.find()) {
        found++;
        assertFalse(calls.group(1).contains("<html"), label + " is set to HTML: " + calls.group(1));
      }
      assertTrue(found > 0, label + ".setText not found");
    }
  }

  /**
   * The torrent's comment was an HTML label: every transfer shown in the details parsed an HTML
   * document on the EDT (Icebase #7096f9cbb47f, #c6a0a2b70d9a), and the .torrent author's markup
   * was rendered. It is plain text in a wrapping text area (frostwire/frostwire#1362).
   */
  @Test
  void theCommentIsPlainText() throws Exception {
    String general = readSource("TransferDetailGeneral.java");
    assertFalse(general.contains("commentLabel"), "the comment is no longer a label");
    assertTrue(general.contains("commentText = new JTextArea()"));
    Matcher calls = Pattern.compile("setCommentText\\(([^;]*)\\);").matcher(general);
    int found = 0;
    while (calls.find()) {
      found++;
      assertFalse(
          calls.group(1).contains("<html"), "the comment is set to HTML: " + calls.group(1));
    }
    assertTrue(found > 0, "setCommentText not found");
  }

  private static void assertRefreshSetsOnlySizeStableLabels(String source, String refresh) {
    Set<String> updated = new TreeSet<>();
    Matcher matcher = SET_TEXT.matcher(refresh);
    while (matcher.find()) {
      updated.add(matcher.group(1));
    }
    assertFalse(updated.isEmpty(), "the refresh must set label texts");
    for (String label : updated) {
      assertTrue(
          source.contains(label + " = new SizeStableLabel()"),
          label + " is set on every refresh, it must be a SizeStableLabel");
    }
  }

  /** The text of the method whose declaration starts with {@code signature}, braces balanced. */
  static String methodBody(String source, String signature) {
    int start = source.indexOf(signature);
    assertTrue(start >= 0, signature + " not found");
    int open = source.indexOf('{', start);
    int depth = 0;
    for (int i = open; i < source.length(); i++) {
      char c = source.charAt(i);
      if (c == '{') {
        depth++;
      } else if (c == '}' && --depth == 0) {
        return source.substring(open, i + 1);
      }
    }
    throw new AssertionError("unbalanced braces after " + signature);
  }

  static String readSource(String fileName) throws Exception {
    String relative = "src/main/java/com/frostwire/gui/components/transfers/" + fileName;
    Path path = Path.of(relative);
    if (!Files.exists(path)) {
      path = Path.of("desktop", relative);
    }
    return Files.readString(path);
  }
}
