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

package com.frostwire.gui.library;

import com.frostwire.gui.PerformanceMode;
import com.frostwire.gui.library.tags.TagsReader;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.util.BackgroundExecutorService;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.*;

/**
 * The cover art box under the Library's folder tree. It draws the cover of the selected audio file,
 * read from its tags on a background thread, or a default cover. In Lite performance mode the tags
 * are read only when the user clicks the panel. Pixels are painted from a 350 by 350 off-screen
 * image, and updates to it happen on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public final class LibraryCoverArtPanel extends JPanel {
  private final BufferedImage background;
  private volatile Image defaultCoverArt;
  private Image coverArtImage;
  private TagsReader tagsReader;
  private boolean componentListenerAdded = false;

  /** Lite: a file is selected whose cover is read only once the user clicks. EDT only. */
  private boolean coverPending;

  LibraryCoverArtPanel() {
    background = new BufferedImage(350, 350, BufferedImage.TYPE_INT_ARGB);
    defaultCoverArt = null;
    setTagsReader(null);
    // Defer component listener setup to avoid loading anonymous class on EDT
    SwingUtilities.invokeLater(this::ensureComponentListenerAdded);
  }

  private void ensureComponentListenerAdded() {
    if (!componentListenerAdded) {
      addComponentListener(
          new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
              setPrivateImage(coverArtImage);
            }
          });
      addMouseListener(
          new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
              coverRequested();
            }
          });
      componentListenerAdded = true;
      BackgroundExecutorService.schedule(
          () -> {
            defaultCoverArt = GUIMediator.getThemeImage("default_cover_art").getImage();
            if (tagsReader == null) {
              showImage(defaultCoverArt);
            }
          });
    }
  }

  /**
   * Chooses the file whose cover to show next, without loading it. Setting an equal reader again is
   * a no-op.
   *
   * @param reader reader of the selected file, or null for none
   * @return this panel, for chaining
   */
  public LibraryCoverArtPanel setTagsReader(TagsReader reader) {
    if (this.tagsReader != null && reader != null && this.tagsReader.equals(reader)) {
      return this;
    }
    this.tagsReader = reader;
    return this;
  }

  /**
   * Forgets the current file and shows the default cover; the image is fetched on a background
   * thread and painted on the EDT.
   */
  public void setDefault() {
    this.tagsReader = null;
    BackgroundExecutorService.schedule(
        () -> {
          Image image = retrieveImage();
          showImage(image);
        });
  }

  @Override
  public void paint(Graphics g) {
    super.paint(g);
    g.drawImage(background, 0, 0, null);
  }

  /**
   * Shows the cover of the selected file. In Lite the file's tags are read only when the user asks
   * for the cover by clicking the panel (frostwire/frostwire#1555); until then it shows the default
   * cover.
   */
  public void showCoverFor(TagsReader reader) {
    setTagsReader(reader);
    if (PerformanceMode.isLite()) {
      coverPending = true;
      setToolTipText(I18n.tr("Click to show the cover art"));
      if (coverArtImage != defaultCoverArt) {
        showImage(defaultCoverArt);
      }
    } else {
      coverPending = false;
      setToolTipText(null);
      asyncRetrieveImage();
    }
  }

  /** The user clicked the panel: in Lite, read the selected file's cover now. */
  void coverRequested() {
    if (coverPending && tagsReader != null) {
      coverPending = false;
      setToolTipText(null);
      asyncRetrieveImage();
    }
  }

  /**
   * Reads the cover of the current file from its tags on a background thread and shows it on the
   * EDT. Needs a reader set with {@link #setTagsReader}: without one it only prints a warning.
   */
  public void asyncRetrieveImage() {
    if (tagsReader == null) {
      System.err.println(
          "LibraryCoverArtPanel.asyncFetchImage() aborted. No tagsReader set. Check your logic");
      return;
    }
    BackgroundExecutorService.schedule(
        () -> {
          Image image = retrieveImage();
          if (tagsReader.getFile() != null) {
            showImage(image);
          }
        });
  }

  /** Synchronous. */
  private Image retrieveImage() {
    if (tagsReader == null || tagsReader.getFile() == null) {
      return defaultCoverArt;
    }
    return tagsReader.getArtwork();
  }

  /**
   * Draws a cover loaded off the EDT. The drawing goes to the EDT so it never races paint() over
   * the shared background image.
   */
  void showImage(Image image) {
    SwingUtilities.invokeLater(() -> setPrivateImage(image));
  }

  BufferedImage background() {
    return background;
  }

  /**
   * EDT only. Never calls Toolkit.sync(): repaint() is asynchronous and background is a software
   * image, so sync() would only block the EDT until the GPU drains its queue.
   */
  private void setPrivateImage(Image image) {
    coverArtImage = image;
    if (coverArtImage == null) {
      coverArtImage = defaultCoverArt;
    }
    Graphics2D g2 = background.createGraphics();
    g2.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g2.setBackground(new Color(255, 255, 255, 0));
    g2.clearRect(0, 0, getWidth(), getHeight());
    g2.drawImage(coverArtImage, 0, 0, getWidth(), getHeight(), null);
    g2.dispose();
    repaint();
  }
}
