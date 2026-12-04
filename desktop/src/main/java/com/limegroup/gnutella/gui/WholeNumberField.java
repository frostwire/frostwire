package com.limegroup.gnutella.gui;

import java.awt.*;
import java.text.NumberFormat;
import java.text.ParseException;
import java.util.Locale;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.PlainDocument;

/**
 * A text field that accepts only decimal digits, for entering a non-negative whole number. Commas
 * in thousands positions are dropped silently; any other character is dropped with a beep. Values
 * are formatted with US number format.
 */
public class WholeNumberField extends LimeTextField {
  /** */
  private final Toolkit toolkit;

  private final NumberFormat integerFormatter;

  WholeNumberField(int value, int columns) {
    super(columns);
    toolkit = Toolkit.getDefaultToolkit();
    integerFormatter = NumberFormat.getNumberInstance(Locale.US);
    integerFormatter.setParseIntegerOnly(true);
    setValue(value);
  }

  WholeNumberField(int columns) {
    super(columns);
    toolkit = Toolkit.getDefaultToolkit();
    integerFormatter = NumberFormat.getNumberInstance(Locale.US);
    integerFormatter.setParseIntegerOnly(true);
  }

  /**
   * Returns the number in the field as an {@code int}, or 0 (with a beep) when the text cannot be
   * parsed, for example when the field is empty.
   */
  public int getValue() {
    int retVal = 0;
    try {
      retVal = integerFormatter.parse(getText()).intValue();
    } catch (ParseException e) {
      // This should never happen because insertString allows
      // only properly formatted data to get in the field.
      toolkit.beep();
    }
    return retVal;
  }

  /**
   * Replaces the text of the field with the given number, formatted with thousands separators.
   *
   * @param value the number to show
   */
  public void setValue(int value) {
    setText(integerFormatter.format(value));
  }

  /** Creates the document model that filters out non-digit input. */
  protected Document createDefaultModel() {
    return new WholeNumberDocument();
  }

  /** Document that keeps only digits of inserted text. */
  protected class WholeNumberDocument extends PlainDocument {
    /**
     * Inserts only the digit characters of {@code str} at {@code offs}. Commas in positions that
     * look like thousands separators are ignored silently; any other non-digit makes the toolkit
     * beep and is discarded.
     *
     * @param offs the offset at which to insert
     * @param str the text to insert; null is ignored
     * @param a the attributes of the inserted content
     * @throws BadLocationException if {@code offs} is not a valid position
     */
    public void insertString(int offs, String str, AttributeSet a) throws BadLocationException {
      if (str == null) return;
      char[] source = str.toCharArray();
      char[] result = new char[source.length];
      int j = 0;
      for (int i = 0; i < result.length; i++) {
        if (Character.isDigit(source[i])) result[j++] = source[i];
        else {
          // Don't beep on the stupid comma's it puts in.
          if (source[i] == ',' && (((result.length - i) % 4) == 0) && (result.length != i - 1))
            continue;
          toolkit.beep();
          // System.err.println("insertString: " + source[i]);
        }
      }
      super.insertString(offs, new String(result, 0, j), a);
    }
  }
}
