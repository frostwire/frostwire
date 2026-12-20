/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.updates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.limegroup.gnutella.gui.HeartIcon;
import java.awt.Component;
import java.awt.Container;
import java.awt.Insets;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import javax.swing.text.DefaultCaret;
import org.junit.jupiter.api.Test;

/**
 * The update popup was a fixed-size JOptionPane: not resizable, and its text only broke at the
 * message's own line breaks. It is now a resizable window whose message wraps to its width.
 */
class UpdateMessageDialogTest {
  private static final String LONG =
      "<html><strong>A new version of FrostWire is available.</strong><br>"
          + "&#8226; Security update: the installers bundle OpenJDK 27.0.1.1 with the November 17"
          + " critical Java patch, so update even if you keep your own copy of Java.<br>"
          + "&#8226; New BitTorrent engine: libtorrent 2.1 through jlibtorrent 2.1.2.1 brings"
          + " upstream fixes for stalls and rechecks and smaller saved resume data.<br>";

  @Test
  void theMessageIsInAScrollPaneAboveOneButtonPerOption() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel panel =
              UpdateMessageDialog.content(LONG, new String[] {"Later", "Go to webpage"}, i -> {});
          List<Component> all = flatten(panel);
          assertTrue(all.stream().anyMatch(JScrollPane.class::isInstance));
          JEditorPane text =
              (JEditorPane)
                  all.stream().filter(JEditorPane.class::isInstance).findFirst().orElseThrow();
          assertFalse(text.isEditable());
          assertEquals(
              List.of("Later", "Go to webpage"),
              all.stream()
                  .filter(JButton.class::isInstance)
                  .map(c -> ((JButton) c).getText())
                  .filter(label -> !label.isEmpty())
                  .toList());
        });
  }

  @Test
  void clickingAButtonReportsItsIndex() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          List<Integer> chosen = new ArrayList<>();
          JPanel panel =
              UpdateMessageDialog.content(
                  LONG, new String[] {"Later", "Go to webpage"}, chosen::add);
          List<JButton> buttons =
              flatten(panel).stream()
                  .filter(JButton.class::isInstance)
                  .map(JButton.class::cast)
                  .filter(button -> !button.getText().isEmpty())
                  .toList();
          buttons.get(1).doClick();
          buttons.get(0).doClick();
          assertEquals(List.of(1, 0), chosen);
        });
  }

  @Test
  void theSeeThroughTextUsesTheLabelColorNotTheEditorColor() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Object oldLabel = UIManager.get("Label.foreground");
          Object oldEditor = UIManager.get("EditorPane.foreground");
          try {
            // The Dark theme: light labels, dark text for white editing surfaces.
            UIManager.put("Label.foreground", new ColorUIResource(0xE3EFF7));
            UIManager.put("EditorPane.foreground", new ColorUIResource(0x374552));
            JPanel panel = UpdateMessageDialog.content(LONG, new String[] {"Later"}, i -> {});
            JEditorPane text =
                (JEditorPane)
                    flatten(panel).stream()
                        .filter(JEditorPane.class::isInstance)
                        .findFirst()
                        .orElseThrow();
            assertEquals(0xE3EFF7, text.getForeground().getRGB() & 0xFFFFFF);
            text.updateUI();
            assertEquals(0xE3EFF7, text.getForeground().getRGB() & 0xFFFFFF);
          } finally {
            UIManager.put("Label.foreground", oldLabel);
            UIManager.put("EditorPane.foreground", oldEditor);
          }
        });
  }

  @Test
  void theButtonRowWidthCoversEveryButton() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel panel =
              UpdateMessageDialog.content(
                  LONG, new String[] {"Thanks, but not now", "Go to webpage"}, i -> {});
          int needed =
              flatten(panel).stream()
                  .filter(JButton.class::isInstance)
                  .filter(c -> !((JButton) c).getText().isEmpty())
                  .mapToInt(c -> c.getPreferredSize().width)
                  .sum();
          assertTrue(UpdateMessageDialog.buttonRowWidth(panel) >= needed);
        });
  }

  @Test
  void theTextWrapsWhenTheWindowIsNarrower() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JEditorPane text = new JEditorPane("text/html", LONG);
          int wide = UpdateMessageDialog.textHeightForWidth(text, 1400);
          int narrow = UpdateMessageDialog.textHeightForWidth(text, 300);
          assertTrue(narrow > wide, "narrow " + narrow + " should be taller than wide " + wide);
        });
  }

  @Test
  void theWindowIsResizableAndUpdateManagerUsesIt() throws Exception {
    Path root =
        Path.of(System.getProperty("user.dir")).resolve("src/main/java/com/frostwire/gui/updates");
    String dialog =
        Files.readString(root.resolve("UpdateMessageDialog.java"), StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    assertTrue(dialog.contains("dialog.setResizable(true)"));
    String manager =
        Files.readString(root.resolve("UpdateManager.java"), StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    assertTrue(manager.contains("UpdateMessageDialog.show(title,finalUpdateMessage,finalOptions)"));
    assertFalse(manager.contains("JOptionPane.showOptionDialog"));
  }

  /** Six paragraphs: far taller than any window limit at 540 px. */
  private static final String TALLER = "<html>" + (LONG + "<br>").repeat(6) + "</html>";

  @Test
  void aMessageTallerThanTheWindowKeepsItsFullWidthBesideTheScrollBar() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel panel =
              UpdateMessageDialog.content(TALLER, new String[] {"Later"}, i -> {}, () -> {}, 200);
          JScrollPane scroll = scrollOf(panel);
          layOut(panel);
          assertTrue(scroll.getVerticalScrollBar().isVisible(), "the message should scroll");
          // The text was measured at the window's width: the scroll bar sits beside it, not on it.
          assertEquals(
              UpdateMessageDialog.WIDTH, scroll.getViewport().getExtentSize().width, "text width");
        });
  }

  @Test
  void theWindowGrowsWithTheScreenBeforeItScrolls() {
    assertEquals(440, UpdateMessageDialog.maxTextHeight(500), "a small screen keeps the minimum");
    assertEquals(
        900 - UpdateMessageDialog.WINDOW_CHROME,
        UpdateMessageDialog.maxTextHeight(900),
        "a laptop screen lets the message use its height");
    assertEquals(720, UpdateMessageDialog.maxTextHeight(2160), "a tall screen stops at 720");
  }

  @Test
  void theWindowOpensAtTheTopOfTheMessage() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel panel =
              UpdateMessageDialog.content(TALLER, new String[] {"Later"}, i -> {}, () -> {}, 200);
          JEditorPane text = editorOf(panel);
          assertEquals(0, text.getCaretPosition());
          // Images that finish loading later must not drag the view to the end.
          assertEquals(
              DefaultCaret.NEVER_UPDATE, ((DefaultCaret) text.getCaret()).getUpdatePolicy());
        });
  }

  @Test
  void theMessageHasNoFrameAroundItInTheDefaultTheme() throws Exception {
    LookAndFeel old = UIManager.getLookAndFeel();
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            try {
              // Synth, as the Default theme: it frames every viewport unless told otherwise.
              UIManager.setLookAndFeel(new NimbusLookAndFeel());
            } catch (UnsupportedLookAndFeelException e) {
              throw new IllegalStateException(e);
            }
            JPanel panel = UpdateMessageDialog.content(LONG, new String[] {"Later"}, i -> {});
            JScrollPane scroll = scrollOf(panel);
            scroll.updateUI();
            Border border = scroll.getViewportBorder();
            assertNotNull(border);
            assertEquals(new Insets(0, 0, 0, 0), border.getBorderInsets(scroll));
            assertFalse(border instanceof UIResource, "a theme switch would put the frame back");
          });
    } finally {
      SwingUtilities.invokeAndWait(
          () -> {
            try {
              UIManager.setLookAndFeel(old);
            } catch (UnsupportedLookAndFeelException e) {
              throw new IllegalStateException(e);
            }
          });
    }
  }

  @Test
  void aHeartOppositeTheButtonsOpensTheDonationPage() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          List<String> donated = new ArrayList<>();
          List<Integer> chosen = new ArrayList<>();
          JPanel panel =
              UpdateMessageDialog.content(
                  LONG,
                  new String[] {"Later", "Go to webpage"},
                  chosen::add,
                  () -> donated.add("give"),
                  440);
          JButton heart = UpdateMessageDialog.heartOf(panel);
          assertTrue(heart.getIcon() instanceof HeartIcon);
          assertEquals("Donate", heart.getAccessibleContext().getAccessibleName());
          heart.doClick();
          assertEquals(List.of("give"), donated);
          assertEquals(List.of(), chosen, "the heart chooses no option");
          // It sits on the left, the options on the right, and Enter still means the last option.
          layOut(panel);
          JButton[] options = UpdateMessageDialog.buttonsOf(panel);
          assertEquals(2, options.length);
          assertEquals("Go to webpage", options[1].getText());
          assertTrue(
              SwingUtilities.convertPoint(heart, 0, 0, panel).x
                  < SwingUtilities.convertPoint(options[0], 0, 0, panel).x);
          assertTrue(UpdateMessageDialog.GIVE_URL.startsWith("https://www.frostwire.com/give"));
        });
  }

  private static JScrollPane scrollOf(JPanel panel) {
    return (JScrollPane)
        flatten(panel).stream().filter(JScrollPane.class::isInstance).findFirst().orElseThrow();
  }

  private static JEditorPane editorOf(JPanel panel) {
    return (JEditorPane)
        flatten(panel).stream().filter(JEditorPane.class::isInstance).findFirst().orElseThrow();
  }

  /** Lays the panel out at its preferred size, as pack() would, without a window. */
  private static void layOut(Container container) {
    container.setSize(container.getPreferredSize());
    layOutTree(container);
  }

  private static void layOutTree(Container container) {
    container.doLayout();
    for (Component child : container.getComponents()) {
      if (child instanceof Container inner) {
        layOutTree(inner);
      }
    }
  }

  private static List<Component> flatten(Component component) {
    List<Component> all = new ArrayList<>();
    all.add(component);
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        all.addAll(flatten(child));
      }
    }
    assertNotNull(all);
    return all;
  }
}
