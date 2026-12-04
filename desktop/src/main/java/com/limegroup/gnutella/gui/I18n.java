package com.limegroup.gnutella.gui;

import java.util.Locale;
import org.xnap.commons.i18n.I18nFactory;

/**
 * Static entry point for translating user-visible text. The English source string is the lookup key
 * into the {@code org.limewire.i18n.Messages} bundles (gettext-style, through xnap-commons), so an
 * untranslated or unknown string is returned as is.
 */
public class I18n {
  private static final String BASENAME = "org.limewire.i18n.Messages";
  private static final org.xnap.commons.i18n.I18n i18n = I18nFactory.getI18n(I18n.class, BASENAME);

  /**
   * Switches the language used by every later call to the {@code tr} methods, reloading the message
   * bundle for the locale.
   *
   * @param locale the new language
   */
  public static void setLocale(Locale locale) {
    i18n.setResources(BASENAME, locale, ClassLoader.getSystemClassLoader());
  }

  /**
   * Translates a string.
   *
   * @param text the English source text, used as the key
   * @return the translation for the current locale, or {@code text} when there is none
   */
  public static String tr(String text) {
    return i18n.tr(text);
  }

  /**
   * Returns the translation of a text in the given locale if available.
   *
   * <p>This allows you to look up a translation for a specific locale. Should be used with care
   * since the whole hierarchy for the message bundle might be loaded.
   *
   * @param text the text to translate
   * @param locale the locale to look up the translation for
   */
  static String trl(String text, Locale locale) {
    org.xnap.commons.i18n.I18n i18n =
        I18nFactory.getI18n(I18n.class, BASENAME, locale, I18nFactory.NO_CACHE);
    return i18n.tr(text);
  }

  /**
   * Translates a string and fills its placeholders with {@code MessageFormat}. Single quotes in
   * {@code text} are doubled first so that they are printed literally instead of being read as
   * quoting.
   *
   * @param text the English source text with {@code {0}}-style placeholders
   * @param args the values for the placeholders
   * @return the translated, formatted text
   */
  public static String tr(String text, Object... args) {
    return i18n.tr(text.replace("'", "''"), args);
  }

  /**
   * Translates a string that has a translator comment, which disambiguates identical English texts
   * that need different translations.
   *
   * @param comment the context comment, part of the lookup key
   * @param text the English source text
   * @return the translation, or {@code text} when there is none
   */
  @SuppressWarnings("unused")
  public static String trc(String comment, String text) {
    return i18n.trc(comment, text);
  }

  /**
   * Translates a text that has a singular and a plural form, choosing the form that the current
   * language uses for {@code number}.
   *
   * @param singularText the English singular form
   * @param pluralText the English plural form
   * @param number the quantity that decides the form
   * @return the translation of the matching form
   */
  @SuppressWarnings("unused")
  public static String trn(String singularText, String pluralText, long number) {
    return i18n.trn(singularText, pluralText, number);
  }

  /**
   * Like {@link #trn(String, String, long)} and then fills the placeholders with {@code
   * MessageFormat}; single quotes in both English forms are doubled first.
   *
   * @param singularText the English singular form, with {@code {0}}-style placeholders
   * @param pluralText the English plural form
   * @param number the quantity that decides the form
   * @param args the values for the placeholders
   * @return the translated, formatted text
   */
  @SuppressWarnings("unused")
  public static String trn(String singularText, String pluralText, long number, Object... args) {
    return i18n.trn(singularText.replace("'", "''"), pluralText.replace("'", "''"), number, args);
  }
}
