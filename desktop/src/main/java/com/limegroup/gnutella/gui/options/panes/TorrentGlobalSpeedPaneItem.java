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

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.SessionLimits;
import com.frostwire.gui.theme.PlatformFonts;
import com.limegroup.gnutella.gui.GUIUtils;
import com.limegroup.gnutella.gui.GUIUtils.SizePolicy;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.LabeledComponent;
import com.limegroup.gnutella.gui.MultiLineLabel;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.awt.*;
import java.text.NumberFormat;
import java.util.Hashtable;
import java.util.function.Consumer;
import javax.swing.*;

/**
 * Options page with two sliders for the global BitTorrent download and upload speed limits, in
 * KB/s, where the top of the range means unlimited.
 */
public final class TorrentGlobalSpeedPaneItem extends AbstractPaneItem {
  private static final String TITLE_DOWNLOAD_SPEED = I18n.tr("BitTorrent Global Tranfer Speeds");
  private static final String DESCRIPTION_DOWNLOAD_SPEED =
      I18n.tr(
          "Set the Maximum BitTorrent transfer speeds in KB/s.\nTip: Use your keyboard arrows for more precision");

  /** The wrap width of the upload note, the same as the page description's. */
  private static final int DESCRIPTION_WIDTH = 415;

  private static final int MAX_SLIDER_VALUE = (100 * 1024) + 1;
  private static final String DESCRIPTION_UPLOAD_SPEED =
      I18n.tr("Set the Maximum BitTorrent upload speed in KB/s.")
          + "\n"
          + I18n.tr(
              "Note: Too low upload speeds (leeching) could be penalized by some trackers, resulting in slower downloads.");
  private final JLabel DOWNLOAD_SLIDER_LABEL = new JLabel();
  private final JLabel UPLOAD_SLIDER_LABEL = new JLabel();

  /** Speeds in Kilobytes/sec From 1Kb to 100Mb - 101 == Unlimited. */
  private final JSlider DOWNLOAD_SLIDER = new JSlider(1, MAX_SLIDER_VALUE);

  /** Speeds in Kilobytes/sec From 1Kb to 100Mb - 101 == Unlimited. */
  private final JSlider UPLOAD_SLIDER = new JSlider(1, MAX_SLIDER_VALUE);

  /** Builds the page with the download and upload sliders and their labels. */
  public TorrentGlobalSpeedPaneItem() {
    super(TITLE_DOWNLOAD_SPEED, DESCRIPTION_DOWNLOAD_SPEED);
    DOWNLOAD_SLIDER.setMajorTickSpacing(1024);
    Hashtable<Integer, JLabel> labelTable = new Hashtable<>();
    JLabel label1 = new JLabel(I18n.tr("Min speed"));
    JLabel label2 = new JLabel(I18n.tr("Max speed"));
    Font font = PlatformFonts.sansSerif(Font.BOLD, 10);
    label1.setFont(font);
    label2.setFont(font);
    labelTable.put(1, label1);
    labelTable.put(101 * 1024, label2);
    DOWNLOAD_SLIDER.setLabelTable(labelTable);
    DOWNLOAD_SLIDER.setPaintLabels(true);
    DOWNLOAD_SLIDER.addChangeListener(
        e -> updateSpeedLabel(DOWNLOAD_SLIDER, DOWNLOAD_SLIDER_LABEL));
    String LABEL_DOWNLOAD_SPEED = I18n.tr("Download Speed:");
    LabeledComponent comp =
        new LabeledComponent(
            LABEL_DOWNLOAD_SPEED,
            DOWNLOAD_SLIDER_LABEL,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    add(DOWNLOAD_SLIDER);
    add(getVerticalSeparator());
    add(comp.getComponent());
    ///
    UPLOAD_SLIDER.setMajorTickSpacing(1024);
    Hashtable<Integer, JLabel> labelTableUp = new Hashtable<>();
    JLabel label1Up = new JLabel(I18n.tr("Min speed"));
    JLabel label2Up = new JLabel(I18n.tr("Max speed"));
    label1Up.setFont(font);
    label2Up.setFont(font);
    labelTableUp.put(1, label1Up);
    labelTableUp.put(101 * 1024, label2Up);
    UPLOAD_SLIDER.setLabelTable(labelTableUp);
    UPLOAD_SLIDER.setPaintLabels(true);
    UPLOAD_SLIDER.addChangeListener(e -> updateSpeedLabel(UPLOAD_SLIDER, UPLOAD_SLIDER_LABEL));
    String LABEL_UPLOAD_SPEED = I18n.tr("Upload Speed:");
    LabeledComponent compUp =
        new LabeledComponent(
            LABEL_UPLOAD_SPEED,
            UPLOAD_SLIDER_LABEL,
            LabeledComponent.LEFT_GLUE,
            LabeledComponent.LEFT);
    // Wraps like the page description: a one-line HTML label made the page wider than the dialog.
    JComponent DESCRIPTION_UPLOAD_SPEED_LABEL =
        new MultiLineLabel(DESCRIPTION_UPLOAD_SPEED, DESCRIPTION_WIDTH, true /* resizable */);
    GUIUtils.restrictSize(DESCRIPTION_UPLOAD_SPEED_LABEL, SizePolicy.RESTRICT_HEIGHT);
    //
    add(DESCRIPTION_UPLOAD_SPEED_LABEL);
    add(UPLOAD_SLIDER);
    add(getVerticalSeparator());
    add(compUp.getComponent());
  }

  private void updateSpeedLabel(JSlider slider, JLabel label) {
    float value = slider.getValue();
    NumberFormat formatter = NumberFormat.getInstance();
    formatter.setMaximumFractionDigits(2);
    String labelText = formatter.format(value) + " KB/s";
    if (value > 100 * 1024) {
      label.setText(I18n.tr("Unlimited"));
    } else {
      label.setText(labelText);
    }
  }

  @Override
  public void initOptions() {
    // From the engine's cache: the session can take seconds to answer (frostwire/frostwire#1529)
    SessionLimits limits = BTEngine.getInstance().sessionLimits();
    int storedDownloadSpeed = limits.downloadRateLimit() / 1024;
    if (storedDownloadSpeed == 0) {
      DOWNLOAD_SLIDER.setValue(101 * 1024);
      DOWNLOAD_SLIDER_LABEL.setText(I18n.tr("Unlimited"));
    } else {
      DOWNLOAD_SLIDER.setValue(storedDownloadSpeed);
    }
    updateSpeedLabel(DOWNLOAD_SLIDER, DOWNLOAD_SLIDER_LABEL);
    int storedUploadSpeed = limits.uploadRateLimit() / 1024;
    if (storedUploadSpeed == 0) {
      UPLOAD_SLIDER.setValue(101 * 1024);
      UPLOAD_SLIDER_LABEL.setText(I18n.tr("Unlimited"));
    } else {
      UPLOAD_SLIDER.setValue(storedUploadSpeed);
    }
    updateSpeedLabel(UPLOAD_SLIDER, UPLOAD_SLIDER_LABEL);
  }

  /** Where the engine's work runs; see {@link TorrentConnectionPaneItem#background}. */
  static Consumer<Runnable> background = BackgroundQueuedExecutorService::schedule;

  @Override
  public boolean applyOptions() {
    int newUpload = UPLOAD_SLIDER.getValue();
    int newDownload = DOWNLOAD_SLIDER.getValue();
    // normalize to azureus world if you have to.
    if (newUpload == MAX_SLIDER_VALUE) {
      newUpload = 0;
    }
    if (newDownload == MAX_SLIDER_VALUE) {
      newDownload = 0;
    }
    final int downloadBytesPerSecond = newDownload * 1024;
    final int uploadBytesPerSecond = newUpload * 1024;
    // The session can take seconds to answer: not on the EDT (frostwire/frostwire#1546)
    background.accept(
        () -> {
          BTEngine.getInstance().downloadRateLimit(downloadBytesPerSecond);
          BTEngine.getInstance().uploadRateLimit(uploadBytesPerSecond);
        });
    DOWNLOAD_SLIDER.setValue((newDownload == 0) ? MAX_SLIDER_VALUE : newDownload);
    UPLOAD_SLIDER.setValue((newUpload == 0) ? MAX_SLIDER_VALUE : newUpload);
    updateSpeedLabel(UPLOAD_SLIDER, UPLOAD_SLIDER_LABEL);
    updateSpeedLabel(DOWNLOAD_SLIDER, DOWNLOAD_SLIDER_LABEL);
    return false;
  }

  @Override
  public boolean isDirty() {
    // return storedDownloadSpeed != DOWNLOAD_SLIDER.getValue() || storedUploadSpeed !=
    // UPLOAD_SLIDER.getValue();
    return false;
  }
}
