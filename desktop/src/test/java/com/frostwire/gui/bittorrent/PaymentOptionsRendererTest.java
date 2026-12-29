/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.bittorrent.PaymentOptions;
import com.limegroup.gnutella.gui.tables.TableActionLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The PayPal icon of a torrent works only when its publisher gave the address of a web page. */
class PaymentOptionsRendererTest {
  @Test
  void thePaypalIconIsForWebPagesOnly() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          PaymentOptionsRenderer renderer = new PaymentOptionsRenderer();
          JTable table = new JTable(1, 1);
          renderer.updateUIData(new PaymentOptions(null, null), table, 0, 0);

          assertTrue(paypalWorks(renderer, table, "https://paypal.me/x"));
          assertFalse(paypalWorks(renderer, table, "file:///C:/Windows/notepad.exe"));
          assertFalse(paypalWorks(renderer, table, "calc.exe"));
          assertFalse(paypalWorks(renderer, table, null));
        });
  }

  private static boolean paypalWorks(PaymentOptionsRenderer renderer, JTable table, String url) {
    renderer.updateUIData(new PaymentOptions(null, url), table, 0, 0);
    return ((TableActionLabel) renderer.getComponent(1)).isActionEnabled();
  }
}
