package com.frostwire.gui.searchfield;

import java.awt.*;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicBorders.MarginBorder;

/**
 * Layout manager and border installed on a {@link JTextField} that hosts buddy components (see
 * {@link BuddySupport}). As a border it wraps the text field's original border and grows its insets
 * by the widths of the visible left and right buddies plus a 5 pixel gap on the right, so the text
 * is never painted under a buddy. As a layout manager it places the left buddies from the left edge
 * and the right buddies from the right edge, each vertically centered. The text field's {@code
 * border} property is watched so a border set later by the look-and-feel is wrapped again.
 *
 * <p>Layout and border calls run on the EDT like any other Swing painting and layout.
 */
public class BuddyLayoutAndBorder extends CompoundBorder
    implements LayoutManager, Border, PropertyChangeListener, UIResource {
  private static final int LEFT_BUDDY_GAP = 4;
  private static final int RIGHT_BUDDY_PADDING = 5;

  private JTextField textField;
  private Border borderDelegate;

  /**
   * Installs a {@link BuddyLayoutAndBorder} as a layout and border of the given text field.
   * Registers a {@link PropertyChangeListener} to wrap any subsequently set border on the text
   * field.
   */
  void install(JTextField textField) {
    uninstall();
    this.textField = textField;
    textField.setLayout(this);
    replaceBorderIfNecessary();
    textField.addPropertyChangeListener("border", this);
  }

  /**
   * Returns the text field's original border that this object wraps and paints, or {@code null} if
   * the field had none or this object is not installed.
   */
  public Border getBorderDelegate() {
    return borderDelegate;
  }

  /**
   * Wraps and replaces the text fields default border with this object, to honor the button margins
   * and sizes of the search, clear and popup buttons and the layout style.
   */
  void replaceBorderIfNecessary() {
    Border original = textField.getBorder();
    if (!(original instanceof BuddyLayoutAndBorder)) {
      borderDelegate = original;
      textField.setBorder(this);
    }
  }

  /** Does nothing. */
  public void addLayoutComponent(String name, Component comp) {}

  /** Returns the same size as {@link #preferredLayoutSize(Container)}. */
  public Dimension minimumLayoutSize(Container parent) {
    return preferredLayoutSize(parent);
  }

  /**
   * Returns the height of the tallest buddy plus the real border insets and the outer margin, and a
   * width made only of those insets and margin (the buddies' own widths are accounted for by {@link
   * #getBorderInsets(Component)}). The text field's UI combines this with its own preferred size.
   */
  public Dimension preferredLayoutSize(Container parent) {
    Dimension d = new Dimension();
    // height of highest buddy.
    for (Component c : BuddySupport.getLeft(textField)) {
      d.height = Math.max(d.height, c.getPreferredSize().height);
    }
    for (Component c : BuddySupport.getRight(textField)) {
      d.height = Math.max(d.height, c.getPreferredSize().height);
    }
    Insets insets = getRealBorderInsets();
    d.height += insets.top + insets.bottom;
    d.width += insets.left + insets.right;
    Insets outerMargin = BuddySupport.getOuterMargin(textField);
    if (outerMargin != null) {
      d.width += outerMargin.left + outerMargin.right;
      d.height += outerMargin.bottom + outerMargin.top;
    }
    return d;
  }

  /** Does nothing. */
  public void removeLayoutComponent(Component comp) {}

  /**
   * Positions the visible buddies inside the area left by the border insets and the outer margin:
   * left buddies are packed from the left edge, right buddies from the right edge after a 5 pixel
   * padding, each at its preferred size and centered vertically. Invisible buddies are skipped.
   */
  public void layoutContainer(Container parent) {
    Rectangle visibleRect = getVisibleRect();
    Dimension size;
    for (Component comp : BuddySupport.getLeft(textField)) {
      if (!comp.isVisible()) {
        continue;
      }
      size = comp.getPreferredSize();
      comp.setBounds(visibleRect.x, centerY(visibleRect, size), size.width, size.height);
      visibleRect.x += size.width;
      visibleRect.width -= size.width;
    }
    // Add 5-pixel padding before right-side components to prevent them from being flushed to border
    visibleRect.width -= RIGHT_BUDDY_PADDING;
    for (Component comp : BuddySupport.getRight(textField)) {
      if (!comp.isVisible()) {
        continue;
      }
      size = comp.getPreferredSize();
      comp.setBounds(
          visibleRect.x + visibleRect.width - size.width,
          centerY(visibleRect, size),
          size.width,
          size.height);
      visibleRect.width -= size.width;
    }
  }

  private int centerY(Rectangle rect, Dimension size) {
    return (int) (rect.getCenterY() - (size.height / 2));
  }

  /**
   * @return the rectangle allocated by the text field, including the space allocated by the child
   *     components left and right, the text fields original border insets and the outer margin.
   */
  private Rectangle getVisibleRect() {
    Rectangle alloc = SwingUtilities.getLocalBounds(textField);
    substractInsets(alloc, getRealBorderInsets());
    substractInsets(alloc, BuddySupport.getOuterMargin(textField));
    return alloc;
  }

  private void substractInsets(Rectangle alloc, Insets insets) {
    if (insets != null) {
      alloc.x += insets.left;
      alloc.y += insets.top;
      alloc.width -= insets.left + insets.right;
      alloc.height -= insets.top + insets.bottom;
    }
  }

  /**
   * Returns the {@link Insets} of the original {@link Border} plus the space required by the child
   * components.
   *
   * @see javax.swing.border.Border#getBorderInsets(java.awt.Component)
   */
  public Insets getBorderInsets(Component c) {
    Insets insets = null;
    if (borderDelegate != null) {
      // Original insets are cloned to make it work in Mac OS X Aqua LnF.
      // Seems that this LnF uses a shared insets instance which should
      // not be modified.
      // Include margin here
      insets = (Insets) borderDelegate.getBorderInsets(textField).clone();
    } else {
      insets = new Insets(0, 0, 0, 0);
    }
    // somehow this happens sometimes
    if (textField == null) {
      return insets;
    }
    boolean hasVisibleLeft = false;
    for (Component comp : BuddySupport.getLeft(textField)) {
      if (comp.isVisible()) {
        insets.left += comp.getPreferredSize().width;
        hasVisibleLeft = true;
      }
    }
    if (hasVisibleLeft) {
      insets.left += LEFT_BUDDY_GAP;
    }
    for (Component comp : BuddySupport.getRight(textField)) {
      insets.right += comp.isVisible() ? comp.getPreferredSize().width : 0;
    }
    // Add 5-pixel padding to the right to prevent text from touching the buttons
    insets.right += RIGHT_BUDDY_PADDING;
    Insets outerMargin = BuddySupport.getOuterMargin(textField);
    if (outerMargin != null) {
      insets.left += outerMargin.left;
      insets.right += outerMargin.right;
      insets.top += outerMargin.top;
      insets.bottom += outerMargin.bottom;
    }
    return insets;
  }

  /**
   * Returns the insets of the original border (without the margin! Beware of {@link
   * MarginBorder}!).
   *
   * @return the insets of the border delegate
   */
  public Insets getRealBorderInsets() {
    if (borderDelegate == null) {
      return new Insets(0, 0, 0, 0);
    }
    // Cloned like in getBorderInsets: a look and feel may share the instance, and this mutates it.
    Insets insets = (Insets) borderDelegate.getBorderInsets(textField).clone();
    // for some reason, all LnFs add the margin to the insets.
    // we want the insets without the margin, so substract the margin here!!
    // TODO: consider checking, if the current border really includes the
    // margin. Consider:
    // 1. Not only MarginBorder adds margin
    // 2. Calling getBorderInsets(null) is not appropriate, since some
    // Borders can't handle null values.
    Insets margin = textField.getMargin();
    if (margin != null) {
      insets.left -= margin.left;
      insets.right -= margin.right;
      insets.top -= margin.top;
      insets.bottom -= margin.bottom;
    }
    return insets;
  }

  /**
   * Returns whether the wrapped border is opaque, or {@code false} when there is no wrapped border.
   */
  public boolean isBorderOpaque() {
    if (borderDelegate == null) {
      return false;
    }
    return borderDelegate.isBorderOpaque();
  }

  /** Paints the wrapped border, if any; this object draws nothing of its own. */
  public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
    if (borderDelegate != null) {
      borderDelegate.paintBorder(c, g, x, y, width, height);
    }
  }

  /**
   * Called when the text field's {@code border} property changes; wraps the new border unless it is
   * already this object.
   */
  public void propertyChange(PropertyChangeEvent evt) {
    replaceBorderIfNecessary();
  }

  /**
   * Detaches from the text field: removes the border listener, restores the wrapped border and
   * clears the layout manager. Does nothing when not installed.
   */
  public void uninstall() {
    if (textField != null) {
      textField.removePropertyChangeListener("border", this);
      if (textField.getBorder() == this) {
        textField.setBorder(borderDelegate);
      }
      textField.setLayout(null);
      textField = null;
    }
  }

  @Override
  public String toString() {
    return String.format(
        "%s (%s): %s", getClass().getName(), getBorderInsets(null), borderDelegate);
  }

  @Override
  public Border getInsideBorder() {
    return borderDelegate;
  }
}
