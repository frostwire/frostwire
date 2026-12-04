/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter (@marcelinkaaa)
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
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.LinearLayout;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.ClearableEditTextView.OnActionListener;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Ref;
import com.google.android.material.tabs.TabLayout;

/**
 * The search box of the Search tab: a {@link ClearableEditTextView} plus a tab row to pick the file
 * type (audio, videos, pictures, applications, documents, torrents, in that order) with a result
 * counter on each tab. Pressing Enter or picking a suggestion starts a search with the last media
 * type filter and reports it to the {@link OnSearchListener}. When it gets focus it shows the
 * keyboard and may auto-paste a magnet link or URL from the clipboard. Use on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class SearchInputView extends LinearLayout {
  private final TextInputClickListener textInputListener;
  private final SuggestionsAdapter adapter;
  private ClearableEditTextView textInput;
  private View dummyFocusView;
  private OnSearchListener onSearchListener;
  private TabLayout tabLayout;
  private final SparseArray<FileTypeTab> toFileTypeTab;
  private int selectedFileType = Constants.FILE_TYPE_TORRENTS;

  private enum FileTypeTab {
    TAB_AUDIO(Constants.FILE_TYPE_AUDIO, 0),
    TAB_VIDEOS(Constants.FILE_TYPE_VIDEOS, 1),
    TAB_PICTURES(Constants.FILE_TYPE_PICTURES, 2),
    TAB_APPLICATIONS(Constants.FILE_TYPE_APPLICATIONS, 3),
    TAB_DOCUMENTS(Constants.FILE_TYPE_DOCUMENTS, 4),
    TAB_TORRENTS(Constants.FILE_TYPE_TORRENTS, 5);

    final byte fileType;
    final int position;

    FileTypeTab(byte fileType, int position) {
      this.fileType = fileType;
      this.position = position;
    }

    static FileTypeTab at(int position) {
      return FileTypeTab.values()[position];
    }
  }

  /**
   * Constructor used by the layout inflater.
   *
   * @param context the context
   * @param set attributes from the layout XML
   */
  public SearchInputView(Context context, AttributeSet set) {
    super(context, set);
    this.textInputListener = new TextInputClickListener(this);
    this.adapter = new SuggestionsAdapter(context);
    toFileTypeTab = new SparseArray<>();
    toFileTypeTab.put(Constants.FILE_TYPE_AUDIO, FileTypeTab.TAB_AUDIO);
    toFileTypeTab.put(Constants.FILE_TYPE_VIDEOS, FileTypeTab.TAB_VIDEOS);
    toFileTypeTab.put(Constants.FILE_TYPE_PICTURES, FileTypeTab.TAB_PICTURES);
    toFileTypeTab.put(Constants.FILE_TYPE_APPLICATIONS, FileTypeTab.TAB_APPLICATIONS);
    toFileTypeTab.put(Constants.FILE_TYPE_DOCUMENTS, FileTypeTab.TAB_DOCUMENTS);
    toFileTypeTab.put(Constants.FILE_TYPE_TORRENTS, FileTypeTab.TAB_TORRENTS);
  }

  /**
   * Sets whether the soft keyboard is shown after the user pastes text into the search field.
   *
   * @param show true to show the keyboard after a paste
   */
  public void setShowKeyboardOnPaste(boolean show) {
    textInput.setShowKeyboardOnPaste(show);
  }

  /**
   * Sets the listener told about searches, file type changes and clears.
   *
   * @param listener the listener, or null for none
   */
  public void setOnSearchListener(OnSearchListener listener) {
    this.onSearchListener = listener;
  }

  /** Returns whether the search field has no text. */
  public boolean isEmpty() {
    return textInput.getText().length() == 0;
  }

  /** Returns the text typed in the search field, empty if none. */
  public String getText() {
    return textInput.getText();
  }

  /**
   * Sets the hint of the search field. The view itself resets it to its default hint whenever a
   * file type tab is picked or a search starts.
   *
   * @param hint the hint text
   */
  public void setHint(String hint) {
    textInput.setHint(hint);
  }

  /**
   * Replaces the text of the search field. Does not start a search.
   *
   * @param text the new text
   */
  public void setText(String text) {
    textInput.setText(text);
  }

  /** Makes the search field visible. */
  public void showTextInput() {
    textInput.setVisibility(View.VISIBLE);
  }

  /** Hides the search field (GONE); the file type tabs stay. */
  public void hideTextInput() {
    textInput.setVisibility(View.GONE);
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();

    View.inflate(getContext(), R.layout.view_searchinput, this);

    if (isInEditMode()) {
      return;
    }

    textInput = findViewById(R.id.view_search_input_text_input);
    textInput.setOnKeyListener(textInputListener);
    textInput.setOnActionListener(textInputListener);
    textInput.setOnItemClickListener(textInputListener);
    textInput.setOnFocusChangeListener(
        (v, hasFocus) -> {
          if (hasFocus) {
            showTextInput();
            UIUtils.showKeyboard(getContext(), v);
            UIUtils.autoPasteMagnetOrURL(getContext(), textInput);
          } else {
            hideSoftInput(textInput);
          }
        });

    if (!Constants.IS_GOOGLE_PLAY_DISTRIBUTION || Constants.IS_BASIC_AND_DEBUG) {
      textInput.setAdapter(adapter);
    }

    updateHint();

    tabLayout = findViewById(R.id.view_search_input_tab_layout_file_type);
    TabLayout.OnTabSelectedListener tabSelectedListener =
        new TabLayout.OnTabSelectedListener() {
          @Override
          public void onTabSelected(TabLayout.Tab tab) {
            tabItemFileTypeClick(FileTypeTab.at(tab.getPosition()).fileType);
          }

          @Override
          public void onTabUnselected(TabLayout.Tab tab) {}

          @Override
          public void onTabReselected(TabLayout.Tab tab) {
            tabItemFileTypeClick(FileTypeTab.at(tab.getPosition()).fileType);
          }
        };
    tabLayout.addOnTabSelectedListener(tabSelectedListener);
    setFileTypeCountersVisible(false);
    dummyFocusView = findViewById(R.id.view_search_input_linearlayout_dummy);
  }

  private void startSearch(View v) {
    hideSoftInput(v);
    textInput.setListSelection(-1);
    post(() -> textInput.dismissDropDown());
    adapter.discardLastResult();
    String query = textInput.getText().trim();
    if (query.length() > 0) {
      int mediaTypeId = ConfigurationManager.instance().getLastMediaTypeFilter();
      tabItemFileTypeClick(mediaTypeId);
      onSearch(query, mediaTypeId);
    }
    dummyFocusView.requestFocus();
  }

  private void onSearch(String query, int mediaTypeId) {
    selectTabByMediaType((byte) mediaTypeId);
    if (onSearchListener != null) {
      onSearchListener.onSearch(this, query, mediaTypeId);
    }
  }

  private void onMediaTypeSelected(int mediaTypeId) {
    if (onSearchListener != null) {
      selectedFileType = mediaTypeId;
      onSearchListener.onMediaTypeSelected(this, mediaTypeId);
    }
  }

  private void onClear() {
    if (onSearchListener != null) {
      onSearchListener.onClear(this);
    }
    showTextInput();
  }

  private void hideSoftInput(View v) {
    InputMethodManager manager =
        (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    if (manager != null) {
      manager.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }
  }

  private void updateHint() {
    Context context = getContext();
    final String searchFiles = context.getString(R.string.search_label) + " ";
    final String orEnterYTorSCUrl = context.getString(R.string.or_enter_url);
    textInput.setHint(searchFiles + " " + orEnterYTorSCUrl);
  }

  /**
   * Selects the tab of a file type and remembers it as the selected file type. Does nothing visible
   * if the type is unknown or the view was not inflated.
   *
   * @param mediaTypeId one of the {@code Constants.FILE_TYPE_*} values
   */
  public void selectTabByMediaType(final byte mediaTypeId) {
    selectedFileType = mediaTypeId;
    if (toFileTypeTab != null) {
      FileTypeTab fileTypeTab = toFileTypeTab.get(mediaTypeId);
      if (fileTypeTab != null && tabLayout != null) {
        TabLayout.Tab tab = tabLayout.getTabAt(fileTypeTab.position);
        if (tab != null) {
          tab.select();
        }
      }
    }
  }

  /**
   * Selects the tab next to the selected one, wrapping around at the ends (six tabs), and records
   * its file type as the selected one. Used to swipe between file types.
   *
   * @param right true for the next tab to the right, false for the previous one
   */
  public void switchToThe(boolean right) {
    int currentTabPosition = tabLayout.getSelectedTabPosition();
    int nextTabPosition = (right ? ++currentTabPosition : --currentTabPosition) % 6;
    if (nextTabPosition == -1) {
      nextTabPosition = 5;
    }
    TabLayout.Tab tabAt = tabLayout.getTabAt(nextTabPosition);
    selectedFileType = FileTypeTab.at(nextTabPosition).fileType;
    if (tabAt != null) {
      tabAt.select();
    }
  }

  /**
   * Returns the file type of the selected tab, as a {@code Constants.FILE_TYPE_*} value. Starts as
   * torrents.
   */
  public int getSelectedFileType() {
    return selectedFileType;
  }

  private void tabItemFileTypeClick(final int fileType) {
    updateHint();
    onMediaTypeSelected(fileType);
  }

  /** Callbacks of a {@link SearchInputView}. */
  public interface OnSearchListener {
    /**
     * Called when the user starts a search, with a non-empty trimmed query.
     *
     * @param v the search view
     * @param query the query text
     * @param mediaTypeId the media type filter applied, a {@code Constants.FILE_TYPE_*} value
     */
    void onSearch(View v, String query, int mediaTypeId);

    /**
     * Called when a file type tab is selected or reselected.
     *
     * @param v the search view
     * @param mediaTypeId the {@code Constants.FILE_TYPE_*} value of the tab
     */
    void onMediaTypeSelected(View v, int mediaTypeId);

    /**
     * Called when the user presses the clear button of the search field.
     *
     * @param v the search view
     */
    void onClear(View v);
  }

  /**
   * Shows a result count on the tab of a file type: the number, or {@code +1k} above 999. The tab
   * is updated on the UI thread (posted at the front of its queue), so this can be called from any
   * thread.
   *
   * @param fileType one of the {@code Constants.FILE_TYPE_*} values
   * @param numFiles number of results for that type
   */
  public void updateFileTypeCounter(byte fileType, int numFiles) {
    try {
      String attemptBelow1k;
      try {
        attemptBelow1k = String.valueOf(numFiles);
      } catch (Throwable t) {
        attemptBelow1k = "0";
      }
      final String numFilesStr = (numFiles > 999) ? "+1k" : attemptBelow1k;

      SystemUtils.postToUIThreadAtFront(
          () -> {
            if (tabLayout == null) {
              return;
            }
            int position = toFileTypeTab.get(fileType).position;
            TabLayout.Tab tabAt = tabLayout.getTabAt(position);
            if (tabAt != null) {
              tabAt.setText(numFilesStr);
            }
          });
    } catch (Throwable e) {
      // NPE
    }
  }

  /**
   * Shows or hides the row of file type tabs with their counters. Must be called on the UI thread:
   * a visibility change from another thread races the measure pass (frostwire/frostwire#1384), so
   * it is enforced with {@code ensureUIThreadOrCrash}.
   *
   * @param fileTypeCountersVisible true to show the tabs
   */
  public void setFileTypeCountersVisible(boolean fileTypeCountersVisible) {
    // A visibility change off the main thread races measure() on every ancestor and makes it
    // throw "did not set the measured dimension" (frostwire/frostwire#1384).
    SystemUtils.ensureUIThreadOrCrash("SearchInputView::setFileTypeCountersVisible");
    TabLayout tabLayout = findViewById(R.id.view_search_input_tab_layout_file_type);
    tabLayout.setVisibility(fileTypeCountersVisible ? View.VISIBLE : View.GONE);
  }

  private static final class TextInputClickListener extends ClickAdapter<SearchInputView>
      implements OnItemClickListener, OnActionListener {

    public TextInputClickListener(SearchInputView owner) {
      super(owner);
    }

    @Override
    public boolean onKey(SearchInputView owner, View v, int keyCode, KeyEvent event) {
      if (keyCode == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_UP) {
        owner.startSearch(v);
        return true;
      }
      return false;
    }

    @Override
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
      if (Ref.alive(ownerRef)) {
        SearchInputView owner = ownerRef.get();
        owner.startSearch(owner.textInput);
      }
    }

    @Override
    public void onClear(View v) {
      if (Ref.alive(ownerRef)) {
        ownerRef.get().onClear();
      }
    }
  }
}
