package com.limegroup.gnutella.gui;

import com.frostwire.gui.theme.IconRepainter;
import com.frostwire.gui.theme.ThemeMediator;
import com.limegroup.gnutella.gui.actions.LimeAction;
import com.limegroup.gnutella.settings.UISettings;
import java.awt.*;
import java.beans.PropertyChangeListener;
import javax.swing.*;

/** A JButton that uses an Icon. */
public class IconButton extends JButton {
  private static final Color HOVER = new Color(68, 157, 214, 40);
  private static final Color PRESSED = new Color(68, 157, 214, 76);

  @Override
  protected void paintComponent(Graphics g) {
    ButtonModel model = getModel();
    if (isEnabled()
        && !isContentAreaFilled()
        && (model.isRollover() || (model.isArmed() && model.isPressed()))) {
      Graphics2D background = (Graphics2D) g.create();
      try {
        background.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        background.setColor(model.isArmed() && model.isPressed() ? PRESSED : HOVER);
        background.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
      } finally {
        background.dispose();
      }
    }
    super.paintComponent(g);
  }

  private String message;
  private String iconName;
  private String rollOverIconName;
  private boolean horizontalText;
  private boolean useTransparentBackground;
  private int resizedWidth = -1;
  private int resizedHeight = -1;

  /**
   * The super constructors of JButton call {@link #updateUI()} before we had a chance to set our
   * values. So ignore these calls in {@link #updateButton()}.
   */
  private final boolean initialized;

  private PropertyChangeListener listener = null;
  private boolean iconOnly;

  private boolean brightenIfDarkTheme;

  /**
   * @param text
   * @param iconName
   * @param horizontalTextPlacement - if true, text will be displayed to the right of the icon.
   */
  IconButton(String text, String iconName, boolean horizontalTextPlacement) {
    this(text, iconName);
    horizontalText = horizontalTextPlacement;
    useTransparentBackground = true;
  }

  /** Constructs a new IconButton with the given text & icon name. */
  IconButton(String text, String iconName) {
    this(text, iconName, ButtonRow.Artwork.DEFAULT);
  }

  IconButton(String text, String iconName, ButtonRow.Artwork artwork) {
    this.artwork = artwork;
    setRolloverEnabled(true);
    this.iconName = iconName;
    this.message = text;
    initialized = true;
    useTransparentBackground = true;
    updateButton();
  }

  /** Constructs a new IconButton with the an icon only. */
  IconButton(String iconName, boolean brightenIfDarkTheme) {
    setRolloverEnabled(true);
    this.iconName = iconName;
    this.message = "";
    this.iconOnly = true;
    this.brightenIfDarkTheme = brightenIfDarkTheme;
    initialized = true;
    useTransparentBackground = true;
    updateButton();
  }

  /**
   * Creates an icon-only button whose icon is scaled to a fixed size.
   *
   * @param iconName the name of the icon, resolved by the {@code IconManager}
   * @param w the icon width in pixels
   * @param h the icon height in pixels
   */
  public IconButton(String iconName, int w, int h) {
    this(iconName, false);
    resizedWidth = w;
    resizedHeight = h;
    updateButton();
  }

  /**
   * Constructs an IconButton for an action.
   *
   * <p>Actions must provide a value for the key {@link LimeAction#ICON_NAME} and can provide a
   * short name which is shown below the icon with {@link LimeAction#SHORT_NAME}. If the short name
   * is not provided it'll fall back on {@link Action#NAME}.
   *
   * @param action
   */
  public IconButton(Action action) {
    this(action, ButtonRow.Artwork.DEFAULT);
  }

  IconButton(Action action, ButtonRow.Artwork artwork) {
    super(action);
    this.artwork = artwork;
    setRolloverEnabled(true);
    initialized = true;
    useTransparentBackground = true;
    updateButton();
  }

  /** Overridden for internal reasons, no API changes. */
  public void setAction(Action a) {
    Action oldAction = getAction();
    if (oldAction != null) {
      oldAction.removePropertyChangeListener(getListener());
    }
    super.setAction(a);
    setButtonFromAction(a);
    a.addPropertyChangeListener(getListener());
  }

  /**
   * Chooses where the text goes relative to the icon: true to place it to the right of the icon,
   * false (default) to place it below the icon. Takes effect the next time the button is refreshed,
   * for example on a UI update.
   *
   * @param useHorizontalText true for text trailing the icon
   */
  protected void setHorizontalText(boolean useHorizontalText) {
    horizontalText = useHorizontalText;
  }

  /**
   * Chooses whether the button, when it has an icon, is painted without border and content area
   * (true, the default) or with them (false). Takes effect the next time the button is refreshed,
   * for example on a UI update.
   *
   * @param transparentBackground true to paint no border or button background
   */
  protected void setUseTransparentBackground(boolean transparentBackground) {
    useTransparentBackground = transparentBackground;
  }

  private void setButtonFromAction(Action action) {
    iconName = (String) action.getValue(LimeAction.ICON_NAME);
    rollOverIconName = (String) action.getValue(LimeAction.ICON_NAME_ROLLOVER);
    message = (String) action.getValue(LimeAction.SHORT_NAME);
    // fall back on Action.NAME
    if (message == null) {
      message = (String) action.getValue(Action.NAME);
    }
    updateButton();
  }

  private PropertyChangeListener getListener() {
    if (listener == null) {
      listener =
          evt -> {
            // JButton already tracks enabled state and selects the disabled icon itself.
            if (!"enabled".equals(evt.getPropertyName())) {
              setButtonFromAction((Action) evt.getSource());
            }
          };
    }
    return listener;
  }

  /** Updates the UI, possibly changing the icons or text. */
  public void updateUI() {
    super.updateUI();
    updateButton();
  }

  /** Updates the text of the icon. */
  public void setText(String text) {
    message = text;
    updateButton();
  }

  private ButtonRow.Artwork artwork = ButtonRow.Artwork.DEFAULT;

  /** Updates the button. */
  private void updateButton() {
    if (!initialized) return;
    DesktopGlyph glyph =
        switch (artwork) {
          case TRANSFERS -> DesktopGlyph.transferAction(iconName);
          case LIBRARY -> DesktopGlyph.libraryAction(iconName);
          case SEARCH -> DesktopGlyph.searchAction(iconName);
          case DEFAULT -> null;
        };
    if (glyph != null) {
      boolean small = UISettings.SMALL_ICONS.getValue();
      Icon icon = glyph.toolbar(small, ThemeMediator.isDarkLafThemeOn(), false);
      setIcon(icon);
      setDisabledIcon(glyph.toolbar(small, false, true));
      setRolloverIcon(icon);
      configurePresentation(icon);
      return;
    }
    Icon icon = IconManager.instance().getIconForButton(iconName);
    if (icon == null) {
      super.setText(message);
      setVerticalTextPosition(SwingConstants.CENTER);
      setHorizontalTextPosition(SwingConstants.CENTER);
      setContentAreaFilled(true);
      setBorderPainted(true);
      setOpaque(true);
    } else {
      if (resizedWidth > 0 && resizedHeight > 0) {
        icon = ImageManipulator.resize(icon, resizedWidth, resizedHeight);
      }
      if (brightenIfDarkTheme) {
        icon = IconRepainter.brightenIfDarkTheme(icon);
      }
      setIcon(icon);
      Icon rollover = IconManager.instance().getIconForButton(rollOverIconName);
      if (rollover == null) {
        rollover = IconManager.instance().getRolloverIconForButton(iconName);
      }
      if (resizedHeight > 0 && resizedWidth > 0) {
        rollover = ImageManipulator.resize(rollover, resizedWidth, resizedHeight);
      }
      if (rollover != null && brightenIfDarkTheme) {
        rollover = IconRepainter.brightenIfDarkTheme(rollover);
      }
      setRolloverIcon(rollover);
      configurePresentation(icon);
    }
  }

  private void configurePresentation(Icon icon) {
    if (!horizontalText) {
      setVerticalTextPosition(SwingConstants.BOTTOM);
      setHorizontalTextPosition(SwingConstants.CENTER);
    } else {
      setVerticalTextPosition(SwingConstants.CENTER);
      setHorizontalTextPosition(SwingConstants.TRAILING);
    }
    if (useTransparentBackground) {
      setBorderPainted(false);
      setOpaque(false);
      setContentAreaFilled(false);
    } else {
      setBorderPainted(true);
      setOpaque(false);
      setContentAreaFilled(true);
    }
    if (!iconOnly
        && UISettings.TEXT_WITH_ICONS.getValue()
        && message != null
        && !message.isEmpty()) {
      super.setText(message);
      setPreferredSize(null);
    } else {
      super.setText(null);
      int height = icon.getIconHeight();
      int width = icon.getIconWidth();
      if (message == null || !message.isEmpty()) {
        height += 15;
        width += 15;
      }
      setPreferredSize(new Dimension(width, height));
    }
  }
}
