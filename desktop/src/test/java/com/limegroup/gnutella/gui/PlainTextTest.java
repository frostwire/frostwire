/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.LocaleLabel;
import com.limegroup.gnutella.gui.tables.DefaultTableBevelledCellRenderer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.ElementIterator;
import javax.swing.text.StyleConstants;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import org.junit.jupiter.api.Test;

/**
 * A name that starts with {@code <html>} was drawn as a web page, which loaded any picture it named
 * from a stranger's server.
 */
class PlainTextTest {

  private static final String NAME = "<html><b>name</b>";
  private static final Path SOURCES = Path.of("src/main/java");

  /** These show only our own text, or numbers and keys. */
  private static final List<String> OWN_TEXT =
      List.of(
          "SortHeaderRenderer.java",
          "LanguageFlagFactory.java",
          "TorrentNetworkChoice.java",
          "MCPSettingsPaneItem.java",
          "KarmaSettingsPaneItem.java");

  @Test
  void namesInTablesAreNotWebPages() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          assertNotNull(webPage(new JLabel(NAME)), "Swing draws this name as a web page");

          JTable table = PlainText.table(new DefaultTableModel(new Object[][] {{NAME}}, NAMES));
          JComponent cell = (JComponent) table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
          assertEquals(NAME, ((JLabel) cell).getText());
          assertNull(webPage(cell));

          cell =
              (JComponent)
                  new DefaultTableBevelledCellRenderer()
                      .getTableCellRendererComponent(table, NAME, false, false, 0, 0);
          assertEquals(NAME, ((JLabel) cell).getText());
          assertNull(webPage(cell));

          LocaleLabel label = new LocaleLabel();
          label.setText(new LocaleLabel.LocaleString(NAME));
          assertEquals(NAME, label.getText());
          assertNull(webPage(label));
        });
  }

  /** The error window only draws HTML; a server's or a file's text in it must stay text. */
  @Test
  void errorTextIsNotAWebPage() throws Exception {
    String text = "Could not open:\n<img src=\"http://127.0.0.1/x.png\"> & <b>more</b>";
    SwingUtilities.invokeAndWait(
        () -> {
          assertNotNull(picture(text), "this pane loads the picture");
          assertNull(picture(PlainText.toHtml(text)));
          try {
            Document shown = errorWindow(PlainText.toHtml(text)).getDocument();
            // Swing keeps a line break as a space in the text of the document.
            assertEquals(text.replace("\n", " "), shown.getText(0, shown.getLength()).strip());
          } catch (BadLocationException e) {
            throw new AssertionError(e);
          }
        });
    assertEquals("", PlainText.toHtml(null));
    assertEquals("a<br>b", PlainText.toHtml("a\nb"));
    String service =
        Files.readString(SOURCES.resolve("com/limegroup/gnutella/gui/MessageService.java"));
    assertTrue(service.contains("showHtmlError(PlainText.toHtml(message));"));
  }

  private static JEditorPane errorWindow(String html) {
    JEditorPane pane = new JEditorPane();
    pane.setContentType("text/html");
    pane.setText(html);
    return pane;
  }

  private static Element picture(String html) {
    HTMLDocument document = (HTMLDocument) errorWindow(html).getDocument();
    ElementIterator elements = new ElementIterator(document);
    for (Element e = elements.next(); e != null; e = elements.next()) {
      if (e.getAttributes().getAttribute(StyleConstants.NameAttribute) == HTML.Tag.IMG) {
        return e;
      }
    }
    return null;
  }

  /** A new table or renderer must say that it draws names as they are, or be listed above. */
  @Test
  void everyTableAndRendererDrawsPlainText() throws IOException {
    Pattern renderer = Pattern.compile("(extends|new)\\s+Default(Table|List|Tree)CellRenderer\\b");
    List<String> unsafe = new ArrayList<>();
    try (Stream<Path> files = Files.walk(SOURCES)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        String name = file.getFileName().toString();
        String code = Files.readString(file);
        // FilePane's table has a renderer of its own, covered by the second check.
        if (code.contains("new JTable(")
            && !List.of("PlainText.java", "FilePane.java").contains(name)
            && !OWN_TEXT.contains(name)) {
          unsafe.add(name + ": use PlainText.table");
        }
        if (renderer.matcher(code).find()
            && !code.contains("PlainText.only(")
            && !OWN_TEXT.contains(name)) {
          unsafe.add(name + ": use PlainText.only");
        }
      }
    }
    assertEquals(List.of(), unsafe);
  }

  private static final Object[] NAMES = {"Name"};

  private static Object webPage(JComponent component) {
    return component.getClientProperty(BasicHTML.propertyKey);
  }
}
