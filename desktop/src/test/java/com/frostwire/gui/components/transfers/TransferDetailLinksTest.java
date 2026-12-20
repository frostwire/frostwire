/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.font.TextAttribute;
import java.util.Arrays;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import org.junit.jupiter.api.Test;

/**
 * The transfer details' "hide" and "Save location" links were HTML labels ({@code <html><a
 * href='#'>}), so setting their text built an HTML view on the EDT, the first time loading Swing's
 * HTML and CSS support, and froze the window (Icebase #f60b533f6b41, frostwire/frostwire#1571).
 * They must be plain text drawn as links.
 */
class TransferDetailLinksTest {

  @Test
  void missingMagnetClearsThePreviousLinkUntilAReplacementIsAvailable() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JLabel label = new JLabel();
          JButton button = new JButton();
          var copied = new java.util.ArrayList<String>();
          var link = new TransferDetailGeneral.MagnetLink(label, button, copied::add);
          String first = "magnet:?xt=urn:btih:" + "a".repeat(40);
          link.update(first);
          assertEquals(first.substring(0, 49) + "...", label.getText());
          button.doClick(0);
          for (String missing : new String[] {null, "", " "}) {
            link.update(missing);
            assertEquals("", label.getText());
            assertFalse(button.isEnabled());
            button.doClick(0);
          }
          link.update("magnet:?xt=next");
          assertEquals("magnet:?xt=next", label.getText());
          button.doClick(0);
          assertEquals(java.util.List.of(first, "magnet:?xt=next"), copied);
        });
  }

  @Test
  void theHideLinkIsPlainUnderlinedTextThatHidesTheDetailsOnClick() throws Exception {
    MouseAdapter hide = new MouseAdapter() {};
    SwingUtilities.invokeAndWait(
        () -> {
          JLabel link = TransferDetailComponent.hideLink(hide);
          assertIsAPlainLink(link);
          assertTrue(
              Arrays.asList(link.getMouseListeners()).contains(hide), "a click no longer hides");
        });
  }

  @Test
  void theSaveLocationLinkIsPlainUnderlinedText() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> assertIsAPlainLink(TransferDetailGeneral.saveLocationLink()));
  }

  @Test
  void theTransferDetailPanesSetNoHtmlLinks() throws Exception {
    for (String file :
        new String[] {"TransferDetailComponent.java", "TransferDetailGeneral.java"}) {
      String source = TransferDetailRevalidationTest.readSource(file);
      assertFalse(source.contains("\"<html><a"), file + " still builds an HTML link");
    }
  }

  /**
   * Icebase #91036d0315e4: the Save location click called BTDownload.getName(), a libtorrent
   * status() round-trip, on the EDT.
   */
  @Test
  void clickingTheSaveLocationOpensTheResolvedFileWithoutQueryingTheTransfer() {
    java.io.File target = new java.io.File("/downloads/some torrent");
    java.util.concurrent.atomic.AtomicReference<java.io.File> opened =
        new java.util.concurrent.atomic.AtomicReference<>();
    MouseAdapter click = TransferDetailGeneral.openOnClick(target, opened::set);
    click.mouseClicked(null);
    assertEquals(target, opened.get());
  }

  @Test
  void theSaveLocationClickListenerDoesNotCallTheTransferGetters() throws Exception {
    String source =
        TransferDetailRevalidationTest.readSource("TransferDetailGeneral.java")
            .replaceAll("\\s+", "");
    int at = source.indexOf("publicvoidmouseClicked(");
    assertTrue(at > 0);
    String body = source.substring(at, source.indexOf("}", at));
    assertFalse(body.contains("getName()"), "click listener queries the transfer name");
    assertFalse(body.contains("getSavePath()"), "click listener queries the save path");
  }

  private static void assertIsAPlainLink(JLabel link) {
    assertNull(link.getClientProperty(BasicHTML.propertyKey), "the link built an HTML view");
    assertFalse(link.getText().contains("<"), link.getText());
    assertEquals(
        TextAttribute.UNDERLINE_ON, link.getFont().getAttributes().get(TextAttribute.UNDERLINE));
    assertEquals(Cursor.HAND_CURSOR, link.getCursor().getType());
  }
}
