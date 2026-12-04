package org.limewire.setting;

import java.util.Properties;

/**
 * Provides a boolean setting value. As a subclass of <code>Setting</code>, the setting has a key.
 *
 * <p>You can create a <code>BooleanSetting</code> object with a {@link
 * SettingsFactory#createBooleanSetting(String, boolean)}.
 */
public final class BooleanSettingImpl extends AbstractSetting implements BooleanSetting {
  /** Current value of the setting. */
  private boolean value;

  /**
   * Creates a new `BooleanSetting` instance with the specified key and default value.
   *
   * @param key the constant key to use for the setting
   * @param defaultBool the default value to use for the setting
   */
  BooleanSettingImpl(Properties defaultProps, Properties props, String key, boolean defaultBool) {
    super(defaultProps, props, key, String.valueOf(defaultBool));
  }

  /* (non-Javadoc)
   * @see org.limewire.setting.BooleanSetting#getValue()
   */
  /** Returns the current value. */
  public boolean getValue() {
    return value;
  }

  /* (non-Javadoc)
   * @see org.limewire.setting.BooleanSetting#setValue(boolean)
   */
  /**
   * Stores the new value and notifies the setting's listeners if it differs from the old one.
   *
   * @param bool the new value
   */
  public void setValue(boolean bool) {
    setValueInternal(String.valueOf(bool));
  }

  /**
   * Load value from property string value
   *
   * @param sValue property string value
   */
  protected void loadValue(String sValue) {
    value = Boolean.parseBoolean(sValue.trim());
  }

  /* (non-Javadoc)
   * @see org.limewire.setting.BooleanSetting#invert()
   */
  /**
   * Sets the value to the opposite of the current one, saving it like {@link #setValue(boolean)}.
   */
  public void invert() {
    setValue(!getValue());
  }
}
