package com.limegroup.gnutella.gui.tables;

import java.util.Objects;
import javax.swing.*;

/**
 * Default implementation of IconAndNameHolder.
 *
 * <p>Stores an Icon and a String so that both can be displayed in a single column.
 */
public final class IconAndNameHolderImpl
    implements IconAndNameHolder, Comparable<IconAndNameHolderImpl> {
  private final Icon _icon;
  private final String _name;

  /**
   * Creates a holder.
   *
   * @param icon the icon shown before the name; may be null
   * @param name the text; may be null
   */
  public IconAndNameHolderImpl(Icon icon, String name) {
    _icon = icon;
    _name = name;
  }

  /**
   * Orders holders by name using {@link AbstractTableMediator#compare(Object, Object)}, so the
   * comparison ignores case and accents and sorts nulls first.
   */
  public int compareTo(IconAndNameHolderImpl o) {
    return AbstractTableMediator.compare(_name, o._name);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof IconAndNameHolderImpl)) {
      return false;
    }
    IconAndNameHolderImpl other = (IconAndNameHolderImpl) o;
    // Icons have no value equality; shared icon instances compare by identity.
    return _icon == other._icon && Objects.equals(_name, other._name);
  }

  @Override
  public int hashCode() {
    int result = System.identityHashCode(_icon);
    result = 31 * result + Objects.hashCode(_name);
    return result;
  }

  /** Returns the icon given at construction, possibly null. */
  public Icon getIcon() {
    return _icon;
  }

  /** Returns the name given at construction, possibly null. */
  public String getName() {
    return _name;
  }

  /** Returns the name, so the holder prints as its text. */
  public String toString() {
    return _name;
  }
}
