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

package com.frostwire.android.gui.views;

import android.content.Context;
import android.content.res.TypedArray;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.ReplacementTransformationMethod;
import android.util.AttributeSet;
import android.view.View;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.AutoCompleteTextView;
import android.widget.Filterable;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.RelativeLayout;
import com.frostwire.android.R;

/**
 * Search-box style text field: a {@link FWAutoCompleteTextView} with a magnifier icon that is
 * swapped for a clear button as soon as there is text. Newlines in the text are displayed as zero
 * width characters, so the field always looks single line. The layout ({@code
 * view_clearable_edittext}) is inflated in {@code onFinishInflate}, so the accessors that forward
 * to the inner text field only work after the view has been inflated. The initial hint comes from
 * the {@code clearable_hint} XML attribute. Use on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class ClearableEditTextView extends RelativeLayout {

  private FWAutoCompleteTextView input;
  private ImageView imageSearch;
  private ImageButton buttonClear;

  private OnActionListener listener;
  private final String hint;

  /**
   * Constructor used by the layout inflater; reads the {@code clearable_hint} attribute.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public ClearableEditTextView(Context context, AttributeSet attrs) {
    super(context, attrs);

    TypedArray arr = context.obtainStyledAttributes(attrs, R.styleable.ClearableEditTextView);
    hint = arr.getString(R.styleable.ClearableEditTextView_clearable_hint);
    arr.recycle();
  }

  /**
   * Sets whether the soft keyboard is shown after the user pastes text into the field.
   *
   * @param show true to show the keyboard after a paste
   */
  public void setShowKeyboardOnPaste(boolean show) {
    input.setShowKeyboardOnPaste(show);
  }

  /** Returns whether the soft keyboard is shown after the user pastes text into the field. */
  public boolean isShowKeyboardOnPaste() {
    return input.isShowKeyboardOnPaste();
  }

  /** Returns the listener told when the clear button is pressed, or null if none was set. */
  public OnActionListener getOnActionListener() {
    return listener;
  }

  /**
   * Sets the listener told when the user presses the clear button, after the text was emptied.
   *
   * @param listener the listener, or null for none
   */
  public void setOnActionListener(OnActionListener listener) {
    this.listener = listener;
  }

  @Override
  public OnFocusChangeListener getOnFocusChangeListener() {
    return input.getOnFocusChangeListener();
  }

  @Override
  public void setOnFocusChangeListener(OnFocusChangeListener l) {
    input.setOnFocusChangeListener(l);
  }

  @Override
  public void setOnKeyListener(OnKeyListener l) {
    input.setOnKeyListener(l);
  }

  /** Returns the listener of the field's auto-complete suggestions, or null if none was set. */
  public OnItemClickListener getOnItemClickListener() {
    return input.getOnItemClickListener();
  }

  /**
   * Sets the listener called when the user picks one of the auto-complete suggestions.
   *
   * @param l the listener
   */
  public void setOnItemClickListener(OnItemClickListener l) {
    input.setOnItemClickListener(l);
  }

  /**
   * Sets the adapter that provides the auto-complete suggestions of the field.
   *
   * @param adapter a filterable list adapter
   */
  public <T extends ListAdapter & Filterable> void setAdapter(T adapter) {
    input.setAdapter(adapter);
  }

  /** Returns the text currently typed in the field, never null (empty when there is none). */
  public String getText() {
    return input.getText().toString();
  }

  /**
   * Replaces the text of the field, which also swaps the magnifier icon for the clear button when
   * the text is not empty.
   *
   * @param text the new text
   */
  public void setText(String text) {
    input.setText(text);
  }

  /**
   * Selects an entry of the suggestions drop-down.
   *
   * @param position position in the suggestions list; -1 clears the selection
   */
  public void setListSelection(int position) {
    input.setListSelection(position);
  }

  /** Closes the suggestions drop-down if it is showing. */
  public void dismissDropDown() {
    input.dismissDropDown();
  }

  /** Selects all the text of the field. */
  public void selectAll() {
    input.selectAll();
  }

  @Override
  public void setFocusableInTouchMode(boolean focusableInTouchMode) {
    super.setFocusable(focusableInTouchMode);
    input.setFocusableInTouchMode(focusableInTouchMode);
  }

  @Override
  public void setFocusable(boolean focusable) {
    super.setFocusable(focusable);
    input.setFocusable(focusable);
  }

  /** Returns the inner text field, to configure it directly. Null before the view is inflated. */
  public AutoCompleteTextView getAutoCompleteTextView() {
    return input;
  }

  /** Returns the hint of the text field (initially the {@code clearable_hint} attribute). */
  public String getHint() {
    return (String) input.getHint();
  }

  /**
   * Sets the hint shown while the field is empty.
   *
   * @param hint the hint text
   */
  public void setHint(String hint) {
    input.setHint(hint);
  }

  /**
   * This textview comes by default with a magnifier "search" icon. Use this after only after the
   * view has been inflated.
   */
  public void replaceSearchIconDrawable(int drawableId) {
    imageSearch.setImageResource(drawableId);
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();

    View.inflate(getContext(), R.layout.view_clearable_edittext, this);

    input = findViewById(R.id.view_clearable_edit_text_input);
    input.setHint(hint);
    input.setTransformationMethod(new SingleLineTransformationMethod());
    input.addTextChangedListener(
        new TextWatcher() {
          public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (s.length() > 0) {
              imageSearch.setVisibility(View.GONE);
              buttonClear.setVisibility(View.VISIBLE);
            } else {
              imageSearch.setVisibility(View.VISIBLE);
              buttonClear.setVisibility(View.GONE);
            }
            // ClearableEditTextView.this.onTextChanged(s.toString());
            input.setListSelection(-1);
          }

          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void afterTextChanged(Editable s) {}
        });

    // workaround for android issue: http://code.google.com/p/android/issues/detail?id=2516
    // the comment http://code.google.com/p/android/issues/detail?id=2516#c9
    // seems a little overkill for this situation, but it could work for a general situation.
    input.setOnTouchListener(
        (v, event) -> {
          input.requestFocusFromTouch();
          return false;
        });

    imageSearch = findViewById(R.id.view_clearable_edit_text_image_search);
    imageSearch.setVisibility(RelativeLayout.VISIBLE);

    buttonClear = findViewById(R.id.view_clearable_edit_text_button_clear);
    buttonClear.setVisibility(RelativeLayout.GONE);
    buttonClear.setOnClickListener(
        v -> {
          input.setText("");
          onClear();
        });
  }

  private void onClear() {
    if (listener != null) {
      listener.onClear(this);
    }
  }

  /** Callbacks for the actions of a {@link ClearableEditTextView}. */
  public interface OnActionListener {

    // all implementations are empty
    // void onTextChanged(View v, String str);

    /**
     * Called when the user presses the clear button, after the text was emptied.
     *
     * @param v the {@link ClearableEditTextView} that was cleared
     */
    void onClear(View v);
  }

  private static class SingleLineTransformationMethod extends ReplacementTransformationMethod {

    private static final char[] ORIGINAL = new char[] {'\n', '\r'};
    private static final char[] REPLACEMENT = new char[] {'\uFEFF', '\uFEFF'};

    protected char[] getOriginal() {
      return ORIGINAL;
    }

    protected char[] getReplacement() {
      return REPLACEMENT;
    }
  }
}
