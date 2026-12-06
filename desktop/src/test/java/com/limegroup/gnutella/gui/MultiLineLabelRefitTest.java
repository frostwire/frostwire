/*
 * Created by Angel Leon (@gubatron)
 * Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ComponentListener;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** A restricted label that re-wraps into fewer lines gives back the blank lines. */
class MultiLineLabelRefitTest {

  @Test
  void aRestrictedLabelShrinksWhenItRewrapsIntoFewerLines() throws Exception {
    int[] heights = new int[2];
    SwingUtilities.invokeAndWait(
        () -> {
          MultiLineLabel label =
              new MultiLineLabel(
                  "FrostWire has its own I2P router built in: start it from the I2P badge in the"
                      + " status bar or from here, there is nothing else to install.",
                  415,
                  true);
          GUIUtils.restrictSize(label, GUIUtils.SizePolicy.RESTRICT_HEIGHT);
          heights[0] = label.getMinimumSize().height;
          javax.swing.JPanel parent = new javax.swing.JPanel();
          parent.setLayout(new javax.swing.BoxLayout(parent, javax.swing.BoxLayout.Y_AXIS));
          parent.add(label);
          // addNotify, which hooks the label to its parent's resizes, needs a peer
          parent.addNotify();
          parent.setSize(2000, 200);
          parent.doLayout();
          for (ComponentListener l : parent.getComponentListeners()) {
            l.componentResized(null);
          }
          heights[1] = label.getMinimumSize().height;
        });
    assertTrue(heights[0] > 30, "it wraps into several lines at 415 px: " + heights[0]);
    assertTrue(heights[1] < heights[0], "one line on a wide window: " + heights[1]);
  }
}
