/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.frostwire.gui.bittorrent;

import com.frostwire.gui.AlphaIcon;
import com.frostwire.gui.theme.IconRepainter;
import com.frostwire.transfers.TransferState;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.search.FWAbstractJPanelTableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;

/**
 * Table cell renderer of the Seeding column: one icon that is solid while the BitTorrent transfer
 * is seeding, a spinner while it is pausing and faded when it cannot seed. Clicking it asks the
 * transfer to start seeding. Painting only reads the {@code SeedingHolder} that the data line
 * computed off the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TransferSeedingRenderer extends FWAbstractJPanelTableCellRenderer {
  // Lazy-loaded icons to avoid EDT blocking during class loading
  private static ImageIcon seed_solid;
  private static AlphaIcon seed_faded;
  private static ImageIcon loading;
  private static volatile boolean iconsLoaded = false;

  /** Lazy load icons on first access to avoid EDT blocking during class loading */
  private static synchronized void ensureIconsLoaded() {
    if (iconsLoaded) {
      return;
    }
    try {
      seed_solid =
          (ImageIcon)
              IconRepainter.brightenIfDarkTheme(
                  GUIMediator.getThemeImage("transfers_seeding_over"));
      seed_faded = new AlphaIcon(seed_solid, 0.5f);
      loading =
          (ImageIcon)
              IconRepainter.brightenIfDarkTheme(
                  GUIMediator.getThemeImage("indeterminate_small_progress"));
      iconsLoaded = true;
    } catch (Exception e) {
      e.printStackTrace();
    }
  }

  private JLabel labelSeed;
  private BTDownload dl;

  /**
   * Creates the renderer and its icon label; the theme icons are loaded on first use. Create it on
   * the EDT.
   */
  public TransferSeedingRenderer() {
    setupUI();
  }

  private void setupUI() {
    ensureIconsLoaded(); // Ensure icons are loaded on first use
    setLayout(new GridBagLayout());
    GridBagConstraints c;
    c = new GridBagConstraints();
    c.anchor = GridBagConstraints.LINE_START;
    c.gridx = GridBagConstraints.RELATIVE;
    c.ipadx = 3;
    c.insets = new Insets(2, 5, 2, 5);
    labelSeed = new JLabel(seed_faded);
    labelSeed.setOpaque(false);
    labelSeed.setDoubleBuffered(true);
    labelSeed.setToolTipText(
        I18n.tr(
            "SEED this torrent transfer so others can download it. The more seeds, the faster the downloads."));
    labelSeed.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              if (dl.getState().equals(TransferState.DOWNLOADING)) {
                return;
              }
              BittorrentDownload.RendererHelper.onSeedTransfer(dl, false);
              labelSeed.setIcon(loading);
            }
          }
        });
    add(labelSeed, c);
    setEnabled(true);
  }

  @Override
  protected void updateUIData(Object dataHolder, JTable table, int row, int column) {
    updateUIData((SeedingHolder) dataHolder);
  }

  private void updateUIData(SeedingHolder seedingHolder) {
    if (seedingHolder != null) {
      dl = seedingHolder.getDl();
      labelSeed.setVisible(true);
      labelSeed.setIcon(
          switch (seedIcon(dl instanceof BittorrentDownload, seedingHolder)) {
            case SOLID -> seed_solid;
            case LOADING -> loading;
            case FADED -> seed_faded;
          });
    }
  }

  enum SeedIcon {
    FADED,
    SOLID,
    LOADING
  }

  /**
   * Picks the seeding icon from state precomputed off the EDT (see {@link
   * SeedingHolder#setSeedingState}); renderers run for every painted row and must not query the
   * transfer, whose getters call into libtorrent.
   */
  static SeedIcon seedIcon(boolean isBittorrent, SeedingHolder holder) {
    if (!isBittorrent || !holder.canShare()) {
      return SeedIcon.FADED;
    }
    if (holder.isPausing()) {
      return SeedIcon.LOADING;
    }
    return holder.isSeeding() ? SeedIcon.SOLID : SeedIcon.FADED;
  }
}
