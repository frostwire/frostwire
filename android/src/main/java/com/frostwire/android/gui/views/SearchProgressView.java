/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;

/**
 * Feedback area of the Search tab: a spinner with a Cancel button while a search runs, and, once it
 * stops, the Retry button, a no-results message and, when a query was made, hints such as trying
 * other keywords or filters, a no-data-connection message or (Google Play builds) a link to
 * FrostWire Plus. Layout is inflated from {@code view_search_progress}. Use on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class SearchProgressView extends LinearLayout {

  private ProgressBar progressbar;
  private Button buttonCancel;
  private TextView textNoResults;
  private TextView textSearching;
  private TextView textIceBridge;
  private TextView textTryOtherKeywordsOrFilters;
  private TextView textTryFrostWirePlus;
  private TextView textNoDataConnection;

  private boolean progressEnabled;
  private CurrentQueryReporter currentQueryReporter;
  private boolean isDataUp = true;

  /**
   * Constructor used by the layout inflater. The view starts with the progress off.
   *
   * @param context the context
   * @param attrs attributes from the layout XML
   */
  public SearchProgressView(Context context, AttributeSet attrs) {
    super(context, attrs);
    // Start "off" so the first setProgressEnabled(true) always runs startProgress()
    // and shows the spinner (previously defaulted true and no-op'd the first call).
    this.progressEnabled = false;
  }

  /**
   * Tells the view whether the device has a data connection; when false the no-data-connection
   * message is shown instead of the keyword hints after a failed search.
   *
   * @param value true if the data connection is up
   */
  public void setDataUp(boolean value) {
    isDataUp = value;
  }

  /**
   * Switches between the searching state and the idle state. Enabling always re-applies the
   * searching UI (spinner, Cancel label, hides the no-results texts). Disabling shows the Retry
   * label and the no-results feedback, plus the retry hints if a current query is reported.
   *
   * @param enabled true while a search is running
   */
  public void setProgressEnabled(boolean enabled) {
    // Always re-apply UI when enabling so a second search after Retry/Cancel
    // reliably shows the spinner even if the flag was already true.
    if (enabled) {
      this.progressEnabled = true;
      startProgress();
    } else if (this.progressEnabled) {
      this.progressEnabled = false;
      stopProgress();
    } else {
      // Already stopped — still refresh no-results labels if inflated.
      stopProgress();
    }
  }

  /**
   * Sets the listener of the Cancel/Retry button. Call after the view has been inflated.
   *
   * @param l the listener
   */
  public void setCancelOnClickListener(OnClickListener l) {
    buttonCancel.setOnClickListener(l);
  }

  private void showRetryViews() {
    if (textTryOtherKeywordsOrFilters != null && isDataUp) {
      textTryOtherKeywordsOrFilters.setVisibility(View.VISIBLE);
    }
    if (Constants.IS_GOOGLE_PLAY_DISTRIBUTION && textTryFrostWirePlus != null && isDataUp) {
      textTryFrostWirePlus.setVisibility(View.VISIBLE);
    }
    if (!isDataUp) {
      textNoDataConnection.setVisibility(VISIBLE);
    }
  }

  private void hideRetryViews() {
    if (textTryOtherKeywordsOrFilters != null) {
      textTryOtherKeywordsOrFilters.setVisibility(View.GONE);
    }
    if (textTryFrostWirePlus != null) {
      textTryFrostWirePlus.setVisibility(View.GONE);
    }
    if (isDataUp && textNoDataConnection != null) {
      textNoDataConnection.setVisibility(GONE);
    }
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();

    View.inflate(getContext(), R.layout.view_search_progress, this);

    if (isInEditMode()) {
      return;
    }

    progressbar = findViewById(R.id.view_search_progress_progressbar);
    buttonCancel = findViewById(R.id.view_search_progress_button_cancel);
    textNoResults = findViewById(R.id.view_search_progress_text_no_results_feedback);
    textSearching = findViewById(R.id.view_search_progress_text_searching);
    textIceBridge = findViewById(R.id.view_search_progress_text_icebridge);
    textTryOtherKeywordsOrFilters =
        findViewById(R.id.view_search_progress_try_other_keywords_or_filters);
    textNoDataConnection = findViewById(R.id.view_search_progress_no_data_connection);
    textTryFrostWirePlus = findViewById(R.id.view_search_progress_try_frostwire_plus);
    textTryFrostWirePlus.setPaintFlags(
        textTryFrostWirePlus.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);

    if (Constants.IS_GOOGLE_PLAY_DISTRIBUTION && textTryFrostWirePlus != null) {
      initTryFrostWirePlusListener();
    }
    // Hidden idle state until a search starts.
    if (progressbar != null) {
      progressbar.setVisibility(View.GONE);
    }
    if (textSearching != null) {
      textSearching.setVisibility(View.GONE);
    }
    setIceBridgeHint(null);
  }

  /**
   * Shows a line of text about the IceBridge network search, or hides it when the hint is null or
   * empty. It is also cleared whenever the progress stops.
   *
   * @param hint the text to show, or null to hide it
   */
  public void setIceBridgeHint(CharSequence hint) {
    if (textIceBridge == null) {
      return;
    }
    if (hint == null || hint.length() == 0) {
      textIceBridge.setVisibility(View.GONE);
    } else {
      textIceBridge.setText(hint);
      textIceBridge.setVisibility(View.VISIBLE);
    }
  }

  private void initTryFrostWirePlusListener() {
    textTryFrostWirePlus.setOnClickListener(
        v -> UIUtils.openURL(getContext(), Constants.FROSTWIRE_MORE_RESULTS));
  }

  private void startProgress() {
    if (progressbar == null) {
      return;
    }
    progressbar.setVisibility(View.VISIBLE);
    buttonCancel.setText(android.R.string.cancel);
    if (textNoResults != null) {
      textNoResults.setVisibility(View.GONE);
    }
    if (textSearching != null) {
      textSearching.setVisibility(View.VISIBLE);
    }
    hideRetryViews();
  }

  private void stopProgress() {
    if (progressbar == null) {
      return;
    }
    progressbar.setVisibility(View.GONE);
    buttonCancel.setText(R.string.retry);
    if (textSearching != null) {
      textSearching.setVisibility(View.GONE);
    }
    setIceBridgeHint(null);
    if (textNoResults != null) {
      textNoResults.setVisibility(View.VISIBLE);
    }

    if (currentQueryReporter != null && currentQueryReporter.getCurrentQuery() != null) {
      showRetryViews();
    } else {
      hideRetryViews();
    }
  }

  @Override
  public void setOnTouchListener(OnTouchListener l) {
    final int childCount = getChildCount();
    for (int i = 0; i < childCount; i++) {
      getChildAt(i).setOnTouchListener(l);
    }
    super.setOnTouchListener(l);
  }

  /**
   * Sets the source of the current query, used when the progress stops to decide whether the retry
   * hints are shown (only if there is a query).
   *
   * @param currentQueryReporter the reporter
   */
  public void setCurrentQueryReporter(CurrentQueryReporter currentQueryReporter) {
    this.currentQueryReporter = currentQueryReporter;
  }

  /** Tells a {@link SearchProgressView} which query is being searched. */
  public interface CurrentQueryReporter {
    /** Returns the query of the current search, or null if there is none. */
    String getCurrentQuery();
  }
}
