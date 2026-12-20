package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.*;

import com.limegroup.gnutella.gui.actions.LimeAction;
import java.awt.event.ActionEvent;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class IconButtonTest {
  @Test
  void enablingTransferActionKeepsArtworkButChangingIconRefreshesIt() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          Action action =
              new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {}
              };
          action.putValue(LimeAction.ICON_NAME, "DOWNLOAD_PAUSE");
          class TransferButton extends IconButton {
            int iconUpdates;

            TransferButton(Action source) {
              super(source, ButtonRow.Artwork.TRANSFERS);
            }

            @Override
            public void setIcon(Icon icon) {
              super.setIcon(icon);
              iconUpdates++;
            }
          }
          TransferButton button = new TransferButton(action);
          Icon pause = button.getIcon();
          assertNotNull(pause);
          int initialUpdates = button.iconUpdates;
          action.setEnabled(false);
          assertFalse(button.isEnabled());
          action.setEnabled(true);
          assertTrue(button.isEnabled());
          assertEquals(initialUpdates, button.iconUpdates);
          action.putValue(LimeAction.ICON_NAME, "DOWNLOAD_KILL");
          assertNotSame(pause, button.getIcon());
        });
  }
}
