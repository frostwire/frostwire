package com.frostwire.gui.theme;

import java.beans.PropertyChangeListener;
import javax.swing.*;

/**
 * A popup menu that adds {@link SkinMenuItem} items for actions and {@link Separator} for
 * separators, so everything in it uses FrostWire's menu delegates. Used for the context menus of
 * the transfers, library and peers tables, among others.
 */
public class SkinPopupMenu extends JPopupMenu {
  /** */
  @Override
  public void addSeparator() {
    add(new SkinPopupMenu.Separator());
  }

  @Override
  public JMenuItem add(Action a) {
    SkinMenuItem mi = createActionComponent(a);
    mi.setAction(a);
    add(mi);
    return mi;
  }

  @Override
  protected SkinMenuItem createActionComponent(Action a) {
    SkinMenuItem mi =
        new SkinMenuItem() {
          /** */
          protected PropertyChangeListener createActionPropertyChangeListener(Action a) {
            PropertyChangeListener pcl = createActionChangeListener(this);
            if (pcl == null) {
              pcl = super.createActionPropertyChangeListener(a);
            }
            return pcl;
          }
        };
    mi.setHorizontalTextPosition(JButton.TRAILING);
    mi.setVerticalTextPosition(JButton.CENTER);
    return mi;
  }

  /** A popup menu-specific separator. */
  public static class Separator extends JSeparator {
    /** Creates a horizontal separator. */
    public Separator() {
      super(JSeparator.HORIZONTAL);
    }

    /**
     * Returns the name of the L&amp;F class that renders this component.
     *
     * @return the string "PopupMenuSeparatorUI"
     * @see JComponent#getUIClassID
     * @see UIDefaults#getUI
     */
    public String getUIClassID() {
      return "PopupMenuSeparatorUI";
    }
  }
}
