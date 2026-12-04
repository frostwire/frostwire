/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Avery King (generic-pers0n)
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

package com.frostwire.gui.searchfield;

import com.frostwire.util.Logger;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.*;

/**
 * Keeps the "buddy" components (buttons such as search, clear and popup) that are laid out inside
 * the left and right ends of a {@link JTextField}. The buddy lists and the outer margin are stored
 * as client properties of the text field; the actual layout and border adjustment is done by {@link
 * BuddyLayoutAndBorder}. Adding buddies installs the prompt-capable text UI through {@link
 * TextUIWrapper}.
 */
public class BuddySupport {
  private static final Logger LOG = Logger.getLogger(BuddySupport.class);
  private static final String OUTER_MARGIN = "outerMargin";

  static void addLeft(Component c, JTextField textField) {
    add(c, Position.LEFT, textField);
  }

  // Add a buddy component to the right side of the text field.
  static void addRight(Component c, JTextField textField) {
    add(c, Position.RIGHT, textField);
  }

  // Adds a buddy component to the specified position of the text field.
  private static void add(Component c, Position pos, JTextField textField) {
    TextUIWrapper.getDefaultWrapper().install(textField, true);
    List<Component> leftBuddies = buddies(Position.LEFT, textField);
    List<Component> rightBuddies = buddies(Position.RIGHT, textField);
    // ensure buddies are added
    setLeft(textField, leftBuddies);
    setRight(textField, rightBuddies);
    // check if the component is already here
    if (leftBuddies.contains(c) || rightBuddies.contains(c)) {
      throw new IllegalStateException("Component already added.");
    }
    if (Position.LEFT == pos) {
      leftBuddies.add(c);
    } else {
      rightBuddies.add(0, c);
    }
    addToComponentHierarchy(c, pos, textField);
  }

  private static void setRight(JTextField textField, List<Component> rightBuddies) {
    set(rightBuddies, Position.RIGHT, textField);
  }

  private static void setLeft(JTextField textField, List<Component> leftBuddies) {
    set(leftBuddies, Position.LEFT, textField);
  }

  private static void set(List<Component> buddies, Position pos, JTextField textField) {
    textField.putClientProperty(pos, buddies);
  }

  private static void addToComponentHierarchy(Component c, Position pos, JTextField textField) {
    try {
      textField.add(c, pos.constraint);
    } catch (NullPointerException e) {
      LOG.error(
          "BuddySupport.addToComponentHierarchy: Attempted to add null component to hierarchy.");
    }
  }

  static List<Component> getLeft(JTextField textField) {
    return getBuddies(Position.LEFT, textField);
  }

  static List<Component> getRight(JTextField textField) {
    return getBuddies(Position.RIGHT, textField);
  }

  private static List<Component> getBuddies(Position pos, JTextField textField) {
    return Collections.unmodifiableList(buddies(pos, textField));
  }

  @SuppressWarnings("unchecked")
  private static List<Component> buddies(Position pos, JTextField textField) {
    List<Component> buddies = (List<Component>) textField.getClientProperty(pos);
    if (buddies != null) {
      return buddies;
    }
    return new ArrayList<>();
  }

  /**
   * Removes every left and right buddy from {@code textField} and from its component hierarchy and
   * clears the stored buddy lists.
   */
  public static void removeAll(JTextField textField) {
    List<Component> left = buddies(Position.LEFT, textField);
    for (Component c : left) {
      textField.remove(c);
    }
    left.clear();
    List<Component> right = buddies(Position.RIGHT, textField);
    for (Component c : right) {
      textField.remove(c);
    }
    right.clear();
  }

  static void setOuterMargin(JTextField buddyField, Insets margin) {
    buddyField.putClientProperty(OUTER_MARGIN, margin);
  }

  static Insets getOuterMargin(JTextField buddyField) {
    return (Insets) buddyField.getClientProperty(OUTER_MARGIN);
  }

  static void ensureBuddiesAreInComponentHierarchy(JTextField textField) {
    for (Component c : BuddySupport.getLeft(textField)) {
      try {
        addToComponentHierarchy(c, Position.LEFT, textField);
      } catch (Throwable e) {
        LOG.error("BuddySupport.ensureBuddiesAreInComponentHierarchy: ", e);
      }
    }
    for (Component c : BuddySupport.getRight(textField)) {
      try {
        addToComponentHierarchy(c, Position.RIGHT, textField);
      } catch (Throwable e) {
        LOG.error("BuddySupport.ensureBuddiesAreInComponentHierarchy: ", e);
      }
    }
  }

  /** Create a gap to insert between to buddies. */
  static Component createGap(int width) {
    return Box.createHorizontalStrut(width);
  }

  /** Side of the text field on which a buddy component is placed. */
  public enum Position {
    /** Buddy placed at the leading edge of the text field, before the text. */
    LEFT(BorderLayout.LINE_START),
    /** Buddy placed at the trailing edge of the text field, after the text. */
    RIGHT(BorderLayout.LINE_END);

    private final Object constraint;

    Position(Object c) {
      this.constraint = c;
    }

    Object constraint() {
      return constraint;
    }
  }
}
