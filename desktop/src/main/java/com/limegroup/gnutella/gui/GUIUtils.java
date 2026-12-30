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

package com.limegroup.gnutella.gui;

import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.util.FontWarmUps;
import com.frostwire.util.Logger;
import com.frostwire.util.MediaSource;
import com.frostwire.util.OSUtils;
import com.frostwire.util.PlaybackUtil;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.table.TableModel;
import org.apache.commons.io.FilenameUtils;
import org.limewire.util.CommonUtils;

/** This class serves as a holder for any static gui convenience methods. */
public final class GUIUtils {
  /**
   * Name of the character encoding used by default when text is read or written by the GUI classes.
   */
  public static final String DEFAULT_ENCODING = "UTF8";

  /**
   * The English locale ({@code en}) with no country, used as the fallback for comparisons and
   * lookups that must not depend on the user's language.
   */
  public static final Locale LOCALE_ENGLISH = new Locale.Builder().setLanguage("en").build();

  private static final Logger LOG = Logger.getLogger(GUIUtils.class);
  private static final HyperlinkListener HYPER_LISTENER;

  /** Localizable Number Format constant for the current default locale set at init time. */
  private static NumberFormat NUMBER_FORMAT0; // localized "#,##0"

  private static NumberFormat NUMBER_FORMAT1; // localized "#,##0.0"

  /**
   * A full datetime format, built on first use: the first SimpleDateFormat in the JVM loads the
   * calendar and date format data, and this class is initialized on the EDT while the splash window
   * is built.
   */
  private static volatile DateFormat FULL_DATETIME_FORMAT;

  /** Localizable constants */
  private static String GENERAL_UNIT_KILOBYTES;

  private static String GENERAL_UNIT_MEGABYTES;
  private static String GENERAL_UNIT_GIGABYTES;
  private static String GENERAL_UNIT_TERABYTES;
  /* ambiguous name: means kilobytes/second, not kilobits/second! */
  private static String GENERAL_UNIT_KBPSEC;

  /** An action that disposes the parent window. Constructed lazily. */
  private static Action ACTION_DISPOSE;

  static {
    HYPER_LISTENER =
        he -> {
          if (he.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
            URL url = he.getURL();
            if (url != null) GUIMediator.openURL(url.toExternalForm());
          }
        };
    resetLocale();
  }

  /** Make sure the constructor is never called. */
  private GUIUtils() {}

  static void resetLocale() {
    NUMBER_FORMAT0 = NumberFormat.getNumberInstance(GUIMediator.getLocale());
    NUMBER_FORMAT0.setMaximumFractionDigits(0);
    NUMBER_FORMAT0.setMinimumFractionDigits(0);
    NUMBER_FORMAT0.setGroupingUsed(true);
    NUMBER_FORMAT1 = NumberFormat.getNumberInstance(GUIMediator.getLocale());
    NUMBER_FORMAT1.setMaximumFractionDigits(1);
    NUMBER_FORMAT1.setMinimumFractionDigits(1);
    NUMBER_FORMAT1.setGroupingUsed(true);
    FULL_DATETIME_FORMAT = null;
    GENERAL_UNIT_KILOBYTES = I18n.tr("KB");
    GENERAL_UNIT_MEGABYTES = I18n.tr("MB");
    GENERAL_UNIT_GIGABYTES = I18n.tr("GB");
    GENERAL_UNIT_TERABYTES = I18n.tr("TB");
    GENERAL_UNIT_KBPSEC = I18n.tr("KB/s");
  }

  /**
   * Converts the passed in number of bytes into a byte-size string. Group digits with
   * locale-dependant thousand separator if needed, but with "KB", or "MB" or "GB" or "TB"
   * locale-dependant unit at the end, and a limited precision of 4 significant digits.
   *
   * @param bytes the number of bytes to convert to a size String.
   * @return a String representing the number of kilobytes that the <code>bytes</code> argument
   *     evaluates to, with "KB"/"MB"/"GB"/TB" appended at the end. If the input value is negative,
   *     the string returned will be "? KB".
   * @see GUIUtils#rate2speed(double) GUIUtils.rate2speed() if you want to deal with download speeds
   */
  public static String getBytesInHuman(double bytes) {
    if (bytes < 0) {
      return "? " + GENERAL_UNIT_KILOBYTES;
    }
    long unitValue; // the multiple associated with the unit
    String unitName; // one of localizable units
    if (bytes < 0xA00000) { // below 10MB, use KB
      unitValue = 0x400;
      unitName = GENERAL_UNIT_KILOBYTES;
    } else if (bytes < 0x280000000L) { // below 10GB, use MB
      unitValue = 0x100000;
      unitName = GENERAL_UNIT_MEGABYTES;
    } else if (bytes < 0xA0000000000L) { // below 10TB, use GB
      unitValue = 0x40000000;
      unitName = GENERAL_UNIT_GIGABYTES;
    } else { // at least 10TB, use TB
      unitValue = 0x10000000000L;
      unitName = GENERAL_UNIT_TERABYTES;
    }
    NumberFormat numberFormat; // one of localizable formats
    if (bytes * 100 / unitValue < 99995)
      // return a minimum "100.0xB", and maximum "999.9xB"
      numberFormat = NUMBER_FORMAT1; // localized "#,##0.0"
    else
      // return a minimum "1,000xB"
      numberFormat = NUMBER_FORMAT0; // localized "#,##0"
    try {
      return numberFormat.format(bytes / unitValue) + " " + unitName;
    } catch (ArithmeticException ae) {
      return "0 " + unitName;
      // internal java error, just return 0.
    }
  }

  /** Converts an rate into a human readable and localized KB/s speed. */
  public static String rate2speed(double rate) {
    return NUMBER_FORMAT0.format(rate) + " " + GENERAL_UNIT_KBPSEC;
  }

  /**
   * Builds the full datetime format now, off the EDT: the first date cell would build it while
   * painting, and its {@code SimpleDateFormat} loads the date format data for the app's language
   * from the JDK. {@code JdkWarmUp} warms the OS format locale, which is not the app's when the
   * user picked another language (Icebase #eb4413b6ce97, frostwire/frostwire#1563).
   */
  static void warmUpDateTimeFormat() {
    getFullDateTimeFormat().format(new java.util.Date(0));
  }

  /** Gets the full datetime formatter. */
  public static DateFormat getFullDateTimeFormat() {
    DateFormat format = FULL_DATETIME_FORMAT;
    if (format == null) {
      format = new SimpleDateFormat("EEE, MMM. d, yyyy h:mm a", GUIMediator.getLocale());
      FULL_DATETIME_FORMAT = format;
    }
    return format;
  }

  /**
   * Shows {@code text} in bold through the label's font, not through HTML: an HTML label is parsed
   * into a view and every glyph measured on the EDT whenever its text, font or graphics
   * configuration changes, e.g. each time it is added to a container (frostwire/frostwire#1502).
   */
  public static void setBoldText(JLabel label, String text) {
    label.setFont(FontWarmUps.boldLabelFont(label.getFont()));
    label.setText(text);
  }

  /** Sets the child components of a component to all be either opaque or not opaque. */
  public static void setOpaque(boolean op, JComponent c) {
    c.setOpaque(op);
    Component[] cs = c.getComponents();
    for (Component component : cs) {
      if (component instanceof JComponent
          && !(component instanceof JTextField)
          && (!(component instanceof JButton))) {
        ((JComponent) component).setOpaque(op);
        setOpaque(op, (JComponent) component);
      }
    }
  }

  /**
   * Determines if a font can display up to a point in the string.
   *
   * <p>Returns -1 if it can display the whole string.
   */
  static boolean canDisplay(Font f, String s) {
    int upTo = f.canDisplayUpTo(s);
    return upTo >= s.length() || upTo == -1;
  }

  /** Adds a hide action to a JDialog. */
  public static void addHideAction(JDialog jd) {
    addHideAction((JComponent) jd.getContentPane());
  }

  /**
   * Adds an action to hide a window / dialog.
   *
   * <p>On OSX, this is done by typing 'Command-W'. On all other platforms, this is done by hitting
   * 'ESC'.
   */
  public static void addHideAction(JComponent jc) {
    InputMap map = jc.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    map.put(getHideKeystroke(), "limewire.hideWindow");
    jc.getActionMap().put("limewire.hideWindow", getDisposeAction());
  }

  /** Gets the keystroke for hiding a window according to the platform. */
  private static KeyStroke getHideKeystroke() {
    if (OSUtils.isMacOSX())
      return KeyStroke.getKeyStroke(KeyEvent.VK_W, ThemeMediator.menuShortcutKeyMask());
    else return KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
  }

  /**
   * Binds a key stroke to the given action for the component. The action is triggered when the key
   * is pressed and the keyboard focus is withing the specified scope.
   *
   * @param c component for which the key binding is installed
   * @param key the key that triggers the action
   * @param a the action
   */
  private static void bindKeyToAction(JComponent c, KeyStroke key, Action a, int focusScope) {
    InputMap inputMap = c.getInputMap(focusScope);
    ActionMap actionMap = c.getActionMap();
    if (inputMap != null && actionMap != null) {
      inputMap.put(key, a);
      actionMap.put(a, a);
    }
  }

  /**
   * Convenience wrapper for {@link #bindKeyToAction(JComponent, KeyStroke, Action, int)
   * bindKeyToAction(c, key, a, JComponentn.WHEN_FOCUSED)}.
   */
  static void bindKeyToAction(JComponent c, KeyStroke key, Action a) {
    bindKeyToAction(c, key, a, JComponent.WHEN_FOCUSED);
  }

  /** Returns (possibly constructing) the ESC action. */
  public static Action getDisposeAction() {
    if (ACTION_DISPOSE == null) {
      ACTION_DISPOSE =
          new AbstractAction() {
            /** */
            public void actionPerformed(ActionEvent ae) {
              Window parent;
              if (ae.getSource() instanceof Window) parent = (Window) ae.getSource();
              else parent = SwingUtilities.getWindowAncestor((Component) ae.getSource());
              if (parent != null)
                parent.dispatchEvent(new WindowEvent(parent, WindowEvent.WINDOW_CLOSING));
            }
          };
    }
    return ACTION_DISPOSE;
  }

  /**
   * Fixes the InputMap to have the correct KeyStrokes registered for actions on various OS's.
   *
   * <p>Currently, this fixes OSX to use the 'meta' key instead of hard-coding it to use the
   * 'control' key for actions such as 'select all', etc..
   */
  public static void fixInputMap(JComponent jc) {
    InputMap map = jc.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    if (OSUtils.isMacOSX()) {
      replaceAction(map, 'A'); // select all
      replaceAction(map, 'C'); // copy
      replaceAction(map, 'V'); // paste
      replaceAction(map, 'X'); // cut
    }
  }

  /** Moves the action for the specified character from the 'ctrl' mask to the 'meta' mask. */
  private static void replaceAction(InputMap map, char c) {
    KeyStroke ctrl = KeyStroke.getKeyStroke("control pressed " + c);
    KeyStroke meta = KeyStroke.getKeyStroke("meta pressed " + c);
    if (ctrl == null || meta == null) return;
    Object action = map.get(ctrl);
    if (action != null) {
      map.remove(ctrl);
      map.put(meta, action);
    }
  }

  /** Returns the sole hyperlink listener. */
  static HyperlinkListener getHyperlinkListener() {
    return HYPER_LISTENER;
  }

  /**
   * Returns a <code>MouseListener</code> that changes the cursor and notifies <code>actionListener
   * </code> on click.
   */
  static MouseListener getURLInputListener(final ActionListener actionListener) {
    return new MouseAdapter() {
      public void mouseEntered(MouseEvent e) {
        JComponent comp = (JComponent) e.getComponent();
        comp.getTopLevelAncestor().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      }

      public void mouseExited(MouseEvent e) {
        JComponent comp = (JComponent) e.getComponent();
        comp.getTopLevelAncestor().setCursor(Cursor.getDefaultCursor());
      }

      public void mouseClicked(MouseEvent e) {
        actionListener.actionPerformed(new ActionEvent(e.getComponent(), 0, null));
      }
    };
  }

  /**
   * Returns a <code>MouseListener</code> that changes the cursor and opens <code>url</code> on
   * click.
   */
  static MouseListener getURLInputListener(final String url) {
    return getURLInputListener(e -> GUIMediator.openURL(url));
  }

  /** Determines if the Start On Startup option is available. */
  public static boolean shouldShowStartOnStartupWindow() {
    // System.out.println("********START UP DEBUG: GUIUtils is going to verify mac or windows");
    return !CommonUtils.isPortable()
        && (OSUtils.isMacOSX() || WindowsUtils.isLoginStatusAvailable());
  }

  /** Convert a color object to a hex string */
  static String colorToHex(Color colorCode) {
    int r = colorCode.getRed();
    int g = colorCode.getGreen();
    int b = colorCode.getBlue();
    return toHex(r) + toHex(g) + toHex(b);
  }

  /** Returns the int as a hex string. */
  private static String toHex(int i) {
    String hex = Integer.toHexString(i).toUpperCase();
    if (hex.length() == 1) return "0" + hex;
    else return hex;
  }

  /** Convert a hex string to a color object */
  public static Color hexToColor(String hexString) {
    int decimalColor;
    decimalColor = Integer.parseInt(hexString, 16);
    return new Color(decimalColor);
  }

  /**
   * Launches file or enqueues it. If <code>audioLaunched</code> is true and the playlist is visible
   * the file is enqueued instead of played.
   *
   * @return if audio has been launched in limewire's player
   */
  public static boolean launchOrEnqueueFile(final File file, boolean audioLaunched) {
    return launchFile(file, audioLaunched);
  }

  /**
   * Internal launch of a song to play.
   *
   * @param file - song to play
   * @param isPlaying - if true and playOneTime != true, will enqueue the song to the playlist
   *     rather
   */
  private static boolean launchFile(final File file, boolean isPlaying) {
    String extension = FilenameUtils.getExtension(file.getName());
    if (extension != null && extension.toLowerCase().contains("torrent")) {
      GUIMediator.instance().openTorrentFile(file, true);
      return false;
    }
    if (GUIMediator.isPlaylistVisible()) {
      // by name: this runs on the EDT, and playInOS opens the file off it and reports a missing
      // one (Icebase #60d22d3398dd, frostwire/frostwire#1581)
      if (PlaybackUtil.isPlayableFile(file.getName())) {
        if (!isPlaying) {
          // playInOS hands the file to Launcher, which opens it off the EDT itself.
          SwingUtilities.invokeLater(() -> GUIMediator.instance().playInOS(new MediaSource(file)));
        }
        return true;
      }
    }
    GUIMediator.launchFile(file);
    return false;
  }

  /**
   * Sets the location of `dialog` so it appears centered regarding the main application or centered
   * on the screen if the main application is not visible.
   */
  public static void centerOnScreen(JDialog dialog) {
    if (GUIMediator.isAppVisible()) {
      dialog.setLocationRelativeTo(GUIMediator.getAppFrame());
    } else {
      dialog.setLocation(GUIMediator.getScreenCenterPoint(dialog));
    }
  }

  /**
   * Restricts the size of a component by setting its minimum size and maximum size to the value of
   * its preferred size.
   */
  public static void restrictSize(JComponent component, SizePolicy sizePolicy) {
    switch (sizePolicy) {
      case RESTRICT_HEIGHT:
        int height = component.getPreferredSize().height;
        int width = component.getPreferredSize().width;
        component.setMinimumSize(new Dimension(width, height));
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        break;
      case RESTRICT_BOTH:
        height = component.getPreferredSize().height;
        width = component.getPreferredSize().width;
        component.setMinimumSize(new Dimension(width, height));
        component.setMaximumSize(new Dimension(width, height));
        break;
      case RESTRICT_NONE:
        component.setMinimumSize(null);
        component.setMaximumSize(null);
    }
    if (false) {
      component.putClientProperty(SizePolicy.class, sizePolicy);
    }
  }

  /**
   * Using a little reflection here for a lack of any better way to access locale-specific char
   * codes for menu mnemonics. We could at least defer this in the future.
   *
   * @param str the key for the locale-specific char resource to look up -- the key as it appears in
   *     the locale-specific properties file
   * @return the code for the passed-in key as defined in `java.awt.event.KeyEvent`, or -1 if no key
   *     code could be found
   */
  private static int getCodeForCharKey(String str) {
    int charCode = -1;
    String charStr = str.toUpperCase(Locale.US);
    if (charStr.length() > 1) return -1;
    try {
      Field charField = KeyEvent.class.getField("VK_" + charStr);
      charCode = charField.getInt(KeyEvent.class);
    } catch (NoSuchFieldException | SecurityException | IllegalAccessException e) {
      LOG.error("can't get key for: " + charStr, e);
    }
    return charCode;
  }

  private static int getAmpersandPosition(String text) {
    int index = -1;
    while ((index = text.indexOf('&', index + 1)) != -1) {
      if (index < text.length() - 1 && Character.isLetterOrDigit(text.charAt(index + 1))) {
        break;
      }
    }
    return index;
  }

  /**
   * Removes the mnemonic marker from a menu or button label: the first ampersand that is followed
   * by a letter or digit is dropped; other ampersands are kept.
   *
   * @param text the label, for example {@code "&Search"}
   * @return the label without the marker, for example {@code "Search"}; unchanged when it has none
   */
  public static String stripAmpersand(String text) {
    int index = getAmpersandPosition(text);
    if (index >= 0) {
      return text.substring(0, index) + text.substring(index + 1);
    }
    return text;
  }

  /**
   * Returns the {@code java.awt.event.KeyEvent} {@code VK_} code of the mnemonic of a label, the
   * character that follows its marker ampersand (see {@link #stripAmpersand(String)}).
   *
   * @param text the label, for example {@code "&Search"}
   * @return the key code, or -1 when the label has no marker or the character has no {@code VK_}
   *     constant
   */
  public static int getMnemonicKeyCode(String text) {
    // parse out mnemonic key
    int index = getAmpersandPosition(text);
    if (index >= 0) {
      return GUIUtils.getCodeForCharKey(text.substring(index + 1, index + 2));
    }
    return -1;
  }

  /**
   * It will adjust the column width to match the widest element. (You might not want to use this
   * for every column, consider some columns might be really long)
   */
  public static void adjustColumnWidth(
      TableModel model, int columnIndex, int maxWidth, int rightPadding, JTable table) {
    if (columnIndex > model.getColumnCount() - 1) {
      // invalid column index
      return;
    }
    if (!model.getColumnClass(columnIndex).equals(String.class)) {
      return;
    }
    String longestValue = "";
    for (int row = 0; row < model.getRowCount(); row++) {
      String strValue = (String) model.getValueAt(row, columnIndex);
      if (strValue != null && strValue.length() > longestValue.length()) {
        longestValue = strValue;
      }
    }
    Graphics g = table.getGraphics();
    try {
      int suggestedWidth =
          (int) g.getFontMetrics(table.getFont()).getStringBounds(longestValue, g).getWidth();
      table
          .getColumnModel()
          .getColumn(columnIndex)
          .setPreferredWidth((Math.min(suggestedWidth, maxWidth)) + rightPadding);
    } catch (Exception e) {
      table.getColumnModel().getColumn(columnIndex).setPreferredWidth(maxWidth);
      e.printStackTrace();
    }
  }

  /**
   * Gives a panel a titled border inside a one-line border in the theme's light border color, and
   * marks it so the theme paints it with the dark box background. Call it on the EDT.
   *
   * @param panel the panel to decorate
   * @param title the already localized title
   */
  public static void setTitledBorderOnPanel(JPanel panel, String title) {
    Border titleBorder = BorderFactory.createTitledBorder(title);
    Border lineBorder = BorderFactory.createLineBorder(ThemeMediator.LIGHT_BORDER_COLOR);
    Border border = BorderFactory.createCompoundBorder(lineBorder, titleBorder);
    panel.setBorder(border);
    panel.putClientProperty(ThemeMediator.SKIN_PROPERTY_DARK_BOX_BACKGROUND, Boolean.TRUE);
  }

  /** How {@link #restrictSize(JComponent, SizePolicy)} limits the size of a component. */
  public enum SizePolicy {
    /** Removes the minimum and maximum size so the layout manager decides. */
    RESTRICT_NONE,
    /**
     * Pins the height to the preferred height; the width may grow without limit and the minimum
     * width is the preferred width.
     */
    RESTRICT_HEIGHT,
    /** Pins both width and height to the preferred size. */
    RESTRICT_BOTH
  }

  /**
   * An {@code Icon} of a given size that paints nothing, used as a transparent placeholder to
   * reserve space. Its {@code toString()} is the name given at construction.
   */
  public static class EmptyIcon implements Icon {
    private final String name;
    private final int width;
    private final int height;

    /**
     * Creates an invisible icon.
     *
     * @param name the text returned by {@code toString()}
     * @param width the icon width in pixels
     * @param height the icon height in pixels
     */
    public EmptyIcon(String name, int width, int height) {
      this.name = name;
      this.width = width;
      this.height = height;
    }

    /** Paints nothing. */
    public void paintIcon(Component c, Graphics g, int x, int y) {}

    /** Returns the width, in pixels, given at construction. */
    public int getIconWidth() {
      return width;
    }

    /** Returns the height, in pixels, given at construction. */
    public int getIconHeight() {
      return height;
    }

    /** Returns the name given at construction. */
    public String toString() {
      return name;
    }
  }

  /**
   * Reads the text currently on a clipboard.
   *
   * @param clipboard the clipboard to read
   * @return the text; null when the clipboard is empty, unavailable, or does not hold text; an
   *     empty string when an unexpected error occurs while reading (for example an X11 error)
   */
  public static String extractStringContentFromClipboard(Clipboard clipboard) {
    try {
      Transferable data;
      try {
        // check if there's anything in the clipboard
        data = clipboard.getContents(null);
      } catch (IllegalStateException isx) {
        // we can't use the clipboard, give up.
        return null;
      }
      // is there anything in the clipboard?
      if (data == null) return null;
      // then, check if the data in the clipboard is text
      if (!data.isDataFlavorSupported(DataFlavor.stringFlavor)) return null;
      // next, extract the content into a string
      String contents = null;
      try {
        contents = (String) data.getTransferData(DataFlavor.stringFlavor);
      } catch (IOException iox) {
        LOG.info("problem occured while trying to parse clipboard, do nothing", iox);
      } catch (UnsupportedFlavorException ufx) {
        LOG.error("UnsupportedFlavor??", ufx);
      }
      return contents;
    } catch (Throwable e) {
      // X11 related error reported from bug manager
    }
    return "";
  }
}
