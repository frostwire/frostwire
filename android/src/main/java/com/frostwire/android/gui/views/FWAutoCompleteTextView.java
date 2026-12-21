package com.frostwire.android.gui.views;

import android.content.Context;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.frostwire.android.gui.util.UIUtils;

/**
 * AppCompat auto-complete text field that can bring up the soft keyboard after the user pastes text
 * into it, see {@link #setShowKeyboardOnPaste(boolean)}. Off by default.
 */
public class FWAutoCompleteTextView
    extends androidx.appcompat.widget.AppCompatAutoCompleteTextView {
  private boolean showKeyboardOnPaste;

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   * @param defStyle default style attribute
   */
  public FWAutoCompleteTextView(Context context, AttributeSet attrs, int defStyle) {
    super(context, attrs, defStyle);
  }

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public FWAutoCompleteTextView(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  /**
   * Creates the field from code.
   *
   * @param context the context
   */
  public FWAutoCompleteTextView(Context context) {
    super(context);
  }

  /**
   * Handles a text context menu action (cut, copy, paste, ...) like the superclass, and after a
   * paste shows the soft keyboard when {@link #isShowKeyboardOnPaste()} is true.
   *
   * @param id id of the selected context menu item
   * @return whether the superclass consumed the action
   */
  public boolean onTextContextMenuItem(int id) {
    // Do your thing:
    boolean consumed = super.onTextContextMenuItem(id);
    if (id == android.R.id.paste) {
      onTextPaste();
    }
    return consumed;
  }

  /**
   * Answers an accessibility request like the superclass, except the screen position of characters
   * while the field has no text layout, which Android 12 crashes on (frostwire/frostwire#1708, see
   * {@link FrostWireViewInflater}).
   *
   * @param info the node to add the data to
   * @param extraDataKey the key of the requested data
   * @param arguments the arguments of the request
   */
  @Override
  public void addExtraDataToAccessibilityNodeInfo(
      @NonNull AccessibilityNodeInfo info,
      @NonNull String extraDataKey,
      @Nullable Bundle arguments) {
    if (!FrostWireViewInflater.hasNoCharacterLocations(this, extraDataKey)) {
      super.addExtraDataToAccessibilityNodeInfo(info, extraDataKey, arguments);
    }
  }

  /**
   * Sets whether the soft keyboard is shown after the user pastes text into the field.
   *
   * @param show true to show the keyboard after a paste
   */
  public void setShowKeyboardOnPaste(boolean show) {
    showKeyboardOnPaste = show;
  }

  /** Returns whether the soft keyboard is shown after the user pastes text into the field. */
  public boolean isShowKeyboardOnPaste() {
    return showKeyboardOnPaste;
  }

  private void onTextPaste() {
    if (showKeyboardOnPaste) {
      UIUtils.showKeyboard(getContext(), this);
    }
  }
}
