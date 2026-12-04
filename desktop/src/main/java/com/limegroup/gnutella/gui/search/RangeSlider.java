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

package com.limegroup.gnutella.gui.search;

import javax.swing.*;
import javax.swing.plaf.SliderUI;

/**
 * Slider with two thumbs that select a lower and an upper bound of a range, used by the results
 * filters. Both thumbs share the same minimum and maximum (0 to 100 by default); the lower value is
 * kept at least 1 below the upper one. The plain {@code getValue}/{@code setValue} of {@link
 * JSlider} are neutralized: use the lower and upper accessors. Swing component: use on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class RangeSlider extends JSlider {
  private int thumbNum;
  private BoundedRangeModel[] sliderModels;

  /** Creates a slider with two thumbs, the lower at 0 and the upper at 100. */
  public RangeSlider() {
    createThumbs(2);
    updateUI();
  }

  /** Returns the position of the lower thumb. */
  public int getLowerValue() {
    return getValueAt(0);
  }

  /** Moves the lower thumb to {@code newValue}, limited to one below the upper thumb. */
  public void setLowerValue(int newValue) {
    setValueAt(newValue, 0);
  }

  /** Returns the position of the upper thumb. */
  public int getUpperValue() {
    return getValueAt(1);
  }

  /** Moves the upper thumb to {@code newValue}, limited to one above the lower thumb. */
  public void setUpperValue(int newValue) {
    setValueAt(newValue, 1);
  }

  /** Returns the number of thumbs, always 2. */
  public int getThumbNum() {
    return thumbNum;
  }

  /**
   * Returns the position of a thumb.
   *
   * @param index 0 for the lower thumb, 1 for the upper thumb
   */
  public int getValueAt(int index) {
    return getModelAt(index).getValue();
  }

  /**
   * Moves a thumb, keeping the lower thumb at least 1 below the upper one, and fires the model
   * change.
   *
   * @param newValue the requested position
   * @param index 0 for the lower thumb, 1 for the upper thumb
   */
  public void setValueAt(int newValue, int index) {
    if (index == 0) {
      newValue = Math.min(getValueAt(1) - 1, newValue);
    }
    if (index == 1) {
      newValue = Math.max(getValueAt(0) + 1, newValue);
    }
    getModelAt(index).setValue(newValue);
    getModelAt(index)
        .setRangeProperties(
            newValue, getExtent(), getMinimum(), getMaximum(), getValueIsAdjusting());
  }

  @Override
  public int getMinimum() {
    return getModelAt(0).getMinimum();
  }

  @Override
  public void setMinimum(int minimum) {
    int oldMin = getModelAt(0).getMinimum();
    for (BoundedRangeModel model : sliderModels) {
      model.setMinimum(minimum);
    }
    firePropertyChange("minimum", Integer.valueOf(oldMin), Integer.valueOf(minimum));
  }

  @Override
  public int getMaximum() {
    return getModelAt(0).getMaximum();
  }

  @Override
  public void setMaximum(int maximum) {
    int oldMax = getModelAt(0).getMaximum();
    for (BoundedRangeModel model : sliderModels) {
      model.setMaximum(maximum);
    }
    firePropertyChange("maximum", Integer.valueOf(oldMax), Integer.valueOf(maximum));
  }

  @Override
  public int getValue() {
    return 0; // returns a dummy value
  }

  @Override
  public void setValue(int n) {
    // ignore
  }

  /**
   * Returns the model of a thumb.
   *
   * @param index 0 for the lower thumb, 1 for the upper thumb
   */
  public BoundedRangeModel getModelAt(int index) {
    return sliderModels[index];
  }

  @Override
  public void updateUI() {
    // The first call comes from JSlider’s ctor, before we’ve built the models.
    if (sliderModels == null) {
      return; // Too early – exit silently.
    }

    if (UIManager.getLookAndFeel() instanceof javax.swing.plaf.synth.SynthLookAndFeel) {
      setUI(new com.frostwire.gui.theme.SkinRangeSliderUI(this));
    } else {
      setUI((SliderUI) UIManager.getUI(this)); // FlatLaf, Metal, etc.
    }
  }

  private void createThumbs(int n) {
    thumbNum = n;
    sliderModels = new BoundedRangeModel[n];
    for (int i = 0; i < n; i++) {
      sliderModels[i] = new DefaultBoundedRangeModel(50, 0, 0, 100);
    }
    sliderModels[0].setValue(0);
    sliderModels[1].setValue(100);
  }
}
