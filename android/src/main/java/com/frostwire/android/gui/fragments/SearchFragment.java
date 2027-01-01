/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter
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

package com.frostwire.android.gui.fragments;

import static com.frostwire.android.util.SystemUtils.HandlerThreadName.SEARCH_PERFORMER;
import static com.frostwire.android.util.SystemUtils.ensureUIThreadOrCrash;
import static com.frostwire.android.util.SystemUtils.getApplicationContext;
import static com.frostwire.android.util.SystemUtils.postToHandler;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.Telluride;
import com.frostwire.android.core.TellurideCourierSearchPerformer;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.SearchMediator;
import com.frostwire.android.gui.adapters.PromotionDownloader;
import com.frostwire.android.gui.adapters.SearchResultListAdapter;
import com.frostwire.android.gui.adapters.SearchResultListAdapter.FilteredSearchResults;
import com.frostwire.android.gui.dialogs.HandpickedTorrentDownloadDialogOnFetch;
import com.frostwire.android.gui.dialogs.NewTransferDialog;
import com.frostwire.android.gui.dialogs.TellurideSearchResultDownloadDialog;
import com.frostwire.android.gui.tasks.AsyncDownloadSoundcloudFromUrl;
import com.frostwire.android.gui.tasks.AsyncStartDownload;
import com.frostwire.android.gui.transfers.HttpSlideSearchResult;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.util.DirectionDetectorScrollListener;
import com.frostwire.android.gui.util.ScrollListeners.ComposedOnScrollListener;
import com.frostwire.android.gui.util.ScrollListeners.FastScrollDisabledWhenIdleOnScrollListener;
import com.frostwire.android.gui.util.SearchResultUtils;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractDialog;
import com.frostwire.android.gui.views.AbstractDialog.OnDialogClickListener;
import com.frostwire.android.gui.views.AbstractFragment;
import com.frostwire.android.gui.views.PromotionsView;
import com.frostwire.android.gui.views.SearchInputView;
import com.frostwire.android.gui.views.SearchProgressView;
import com.frostwire.android.gui.views.SwipeLayout;
import com.frostwire.android.offers.FWBannerView;
import com.frostwire.android.offers.HeaderBanner;
import com.frostwire.android.offers.Offers;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.frostclick.Slide;
import com.frostwire.frostclick.SlideList;
import com.frostwire.frostclick.TorrentPromotionSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchManager;
import com.frostwire.search.SearchResult;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.search.engines.SearchEngines;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.search.torrent.AbstractTorrentSearchResult;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.JsonUtils;
import com.frostwire.util.Logger;
import com.frostwire.util.Ref;
import com.frostwire.util.UrlUtils;
import com.frostwire.util.http.HttpClient;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Search screen: the search box with file type tabs and counters, the promotions grid shown
 * before any search, the list of results with its progress and cancel controls, and the banners
 * around it. It starts searches (text queries, or page URLs handed to Telluride), receives results
 * through a search listener, and starts downloads of results and promotions. Most methods must run
 * on the main thread.
 *
 * @author gubatron
 * @author aldenml
 */
public class SearchFragment extends AbstractFragment
    implements MainFragment,
        OnDialogClickListener,
        SearchProgressView.CurrentQueryReporter,
        PromotionDownloader {
  private static final Logger LOG = Logger.getLogger(SearchFragment.class);

  @SuppressLint("StaticFieldLeak")
  private static SearchFragment lastInstance = null;

  private SearchResultListAdapter adapter;
  private List<Slide> slides;
  private SearchInputView searchInput;
  private ProgressBar deepSearchProgress;
  private PromotionsView promotions;
  private SearchProgressView searchProgress;
  private ListView list;
  private String currentQuery;
  private final FileTypeCounter fileTypeCounter;
  private OnClickListener headerClickListener;
  private HeaderBanner headerBanner;
  private FWBannerView supportBanner;
  private final AtomicBoolean cancelling = new AtomicBoolean(false);
  private final Runnable iceBridgeHintTicker = this::onIceBridgeHintTick;

  /**
   * Creates the fragment with the {@code fragment_search} layout and records it as the instance
   * returned by {@link #instance()}; required by the FragmentManager.
   */
  public SearchFragment() {
    super(R.layout.fragment_search);
    fileTypeCounter = new FileTypeCounter();
    currentQuery = null;
    lastInstance = this;
  }

  /**
   * Returns the most recently created search fragment, or null before one exists or after it was
   * destroyed. A static reference: use it only from the main thread and do not keep it.
   */
  public static SearchFragment instance() {
    return lastInstance;
  }

  @Override
  public void onViewCreated(android.view.View view, Bundle savedInstanceState) {
    super.onViewCreated(view, savedInstanceState);
    setupAdapter();
    setupPromoSlides();
    lastInstance = this;
  }

  /** Runs {@code task} on one of the app's background threads, a test runs it on its own. */
  void postInBackground(SystemUtils.HandlerThreadName thread, Runnable task) {
    postToHandler(thread, task);
  }

  private void setupPromoSlides() {
    if (slides != null) {
      promotions.setSlides(slides);
    } else {
      // async(this, SearchFragment::loadSlidesInBackground, SearchFragment::onSlidesLoaded);
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.SEARCH_PERFORMER,
          () -> {
            final List<Slide> slides = loadSlidesInBackground();
            SystemUtils.postToUIThread(() -> onSlidesLoaded(slides));
          });
    }
  }

  /** Reads the promotions from the server, off the main thread; a test returns its own. */
  List<Slide> loadSlidesInBackground() {
    SystemUtils.ensureBackgroundThreadOrCrash("SearchFragment::loadSlidesInBackground");
    try {
      HttpClient http = HttpClientFactory.getInstance(HttpClientFactory.HttpContext.SEARCH);
      String url =
          String.format(
              "%s&from=android&fw=%s&sdk=%s",
              Constants.SERVER_PROMOTIONS_URL,
              Constants.FROSTWIRE_VERSION_STRING,
              Build.VERSION.SDK_INT);
      LOG.info("SearchFragment::loadSlidesInBackground() @ " + url);
      String json = http.get(url);
      SlideList slides = JsonUtils.toObject(json, SlideList.class);
      // yes, these requests are done only once per session.
      return slides != null ? slides.slides : null;
    } catch (Throwable e) {
      LOG.error("Error loading slides from url", e);
    }
    return null;
  }

  private void onSlidesLoaded(List<Slide> result) {
    if (result != null && !result.isEmpty()) {
      slides = result;
    } else {
      slides = new ArrayList<>(0);
    }
    promotions.setSlides(slides);
    promotions.invalidate();
  }

  @Override
  public View getHeader(FragmentActivity activity) {
    LayoutInflater inflater = LayoutInflater.from(activity);
    @SuppressLint("InflateParams")
    LinearLayout header = (LinearLayout) inflater.inflate(R.layout.view_search_header, null, false);
    TextView title = header.findViewById(R.id.view_search_header_text_title);
    title.setText(R.string.search);
    title.setOnClickListener(getHeaderClickListener());
    return header;
  }

  @Override
  public void onResume() {
    super.onResume();
    lastInstance = this;
    // getHeader was conceived for quick update of main fragments headers,
    // mainly in a functional style, but it is ill suited to extract from
    // it a mutable state, like filterButton.
    // As a result, you will get multiple NPE during the normal lifestyle
    // of the fragmentRef, since getHeader is not guaranteed to be called
    // at the right time during a full resume of the fragmentRef.
    // TODO: refactor this
    if (isAdded() && getActivity() != null) { // best effort
      // this will happen due to the call to onTabReselected on full resume
      // and this is only solving the NPE, the drawback is that it will
      // create a few orphan view objects to be GC'ed soon.
      // it is a poor solution overall, but the right one requires
      // a big refactor.
      getHeader(getActivity());
    }
    ConfigurationManager CM = ConfigurationManager.instance();
    setupAdapter();
    if (adapter != null && (adapter.getCount() > 0 || adapter.getTotalCount() > 0)) {
      refreshFileTypeCounters(true, fileTypeCounter.fsr);
      searchInput.selectTabByMediaType((byte) CM.getLastMediaTypeFilter());
      // Resume with results: never leave the query box stuck GONE after a prior
      // distraction-free scroll hide (clear / re-search would be unreachable).
      showSearchBox();
    } else {
      setupPromoSlides();
    }

    if (list != null) {
      list.setOnScrollListener(new FastScrollDisabledWhenIdleOnScrollListener());
    }

    if (list != null && CM.getBoolean(Constants.PREF_KEY_GUI_DISTRACTION_FREE_SEARCH)) {
      list.setOnScrollListener(
          new ComposedOnScrollListener(
              new FastScrollDisabledWhenIdleOnScrollListener(),
              new DirectionDetectorScrollListener(new ScrollDirectionListener(this))));
    }
    if (headerBanner != null) {
      if (getCurrentQuery() == null || Offers.disabledAds()) {
        headerBanner.setBannerViewVisibility(HeaderBanner.VisibleBannerType.ALL, false);
      }
    }
    if (getCurrentQuery() == null) {
      searchInput.setFileTypeCountersVisible(false);
    }
  }

  @Override
  public void onDestroy() {
    SearchMediator.instance().setSearchListener(null);
    destroyHeaderBanner();
    destroyPromotionsBanner();
    super.onDestroy();
    lastInstance = null;
  }

  /** Destroys the header banner view, if there is one, releasing its resources. */
  public void destroyHeaderBanner() {
    if (headerBanner != null) {
      headerBanner.onDestroy();
    }
  }

  /**
   * Destroys the promotions banner and the support banner, if they exist. The support banner
   * reference is cleared so it is not used again.
   */
  public void destroyPromotionsBanner() {
    if (promotions != null) {
      promotions.destroyPromotionsBanner();
    }
    if (supportBanner != null) {
      supportBanner.destroy();
      supportBanner = null;
    }
  }

  @Override
  public void onShow() {}

  @Override
  protected void initComponents(final View view, Bundle savedInstanceState) {
    headerBanner = findView(view, R.id.fragment_header_banner);
    searchInput = findView(view, R.id.fragment_search_input);
    searchInput.setShowKeyboardOnPaste(true);
    searchInput.setOnSearchListener(new SearchInputOnSearchListener((LinearLayout) view, this));
    deepSearchProgress = findView(view, R.id.fragment_search_deepsearch_progress);
    deepSearchProgress.setVisibility(View.GONE);
    promotions = findView(view, R.id.fragment_search_promos);
    // Click Listeners of the inner promos need this reference because there's too much logic
    // on starting a download already here. See PromotionsView.setupView()
    promotions.setPromotionDownloader(this);
    searchProgress = findView(view, R.id.fragment_search_search_progress);
    searchProgress.setCurrentQueryReporter(this);
    searchProgress.setCancelOnClickListener(new OnCancelSearchListener(Ref.weak(this)));
    list = findView(view, R.id.fragment_search_list);
    SwipeLayout swipe = findView(view, R.id.fragment_search_swipe);
    swipe.setOnSwipeListener(
        new SwipeLayout.OnSwipeListener() {
          @Override
          public void onSwipeLeft() {
            switchToThe(true);
          }

          @Override
          public void onSwipeRight() {
            switchToThe(false);
          }
        });
    switchView(view, R.id.fragment_search_promos);
    supportBanner = findView(view, R.id.fragment_search_support_banner);
    if (supportBanner != null) {
      supportBanner.setCompactMode(true);
      supportBanner.setVisibility(View.GONE);
    }
  }

  /**
   * Information dialog telling the user that YouTube downloads are not supported in the Google Play
   * ("basic") distribution.
   */
  public static class NotAvailableDialog extends AbstractDialog {
    /** Public no-argument constructor required by the FragmentManager. */
    public NotAvailableDialog() {
      super(R.layout.dialog_default);
    }

    @Override
    protected void initComponents(Dialog dlg, Bundle savedInstanceState) {
      TextView defaultDialogTitle = findView(dlg, R.id.dialog_default_title);
      defaultDialogTitle.setText(R.string.information);

      TextView defaultDialogText = findView(dlg, R.id.dialog_default_text);
      defaultDialogText.setText(R.string.yt_not_supported_on_basic);

      Button button = findView(dlg, R.id.dialog_default_button_no);
      button.setVisibility(View.GONE);

      Button okButton = findView(dlg, R.id.dialog_default_button_yes);
      okButton.setText(R.string.ok);
      okButton.setOnClickListener((l) -> dismiss());
    }
  }

  /**
   * Searches a web page URL with Telluride instead of the regular search engines, selecting the
   * videos tab and showing the results list. In the Google Play distribution (non-debug) YouTube
   * URLs are rejected with a {@link NotAvailableDialog} and the search is cancelled. The actual
   * search runs on the SEARCH_PERFORMER handler thread; this method itself prepares the UI and so
   * must be called on the main thread.
   *
   * @param pageUrl URL of the page to extract media from, for example a video page
   */
  public void performTellurideSearch(String pageUrl) {
    boolean itsYTURL = pageUrl.contains("youtube.com/") || pageUrl.contains("youtu.be/");
    if (itsYTURL && Constants.IS_GOOGLE_PLAY_DISTRIBUTION && !BuildConfig.DEBUG) {
      cancelSearch();
      searchInput.setText("");
      NotAvailableDialog dialog = new NotAvailableDialog();
      AppCompatActivity activity = (AppCompatActivity) getActivity();
      dialog.show(activity.getSupportFragmentManager());
      return;
    }
    searchInput.selectTabByMediaType(Constants.FILE_TYPE_VIDEOS);
    setupAdapter();

    // manually prepare UI for telluride results
    final long token = SearchMediator.instance().beginSearch(); // before the list is cleared
    View view = getView();
    switchView(view, R.id.fragment_search_search_progress);
    adapter.clear();
    fileTypeCounter.clear();
    adapter.setFileType(Constants.FILE_TYPE_VIDEOS, false, null);
    fileTypeCounter.clear();
    refreshFileTypeCounters(false, fileTypeCounter.fsr);
    deepSearchProgress.setVisibility(View.VISIBLE);

    showSupportBanner();

    postInBackground(
        SEARCH_PERFORMER, () -> SearchMediator.instance().performTellurideSearch(pageUrl, token));
    searchInput.setText(" "); // an empty space so the 'x' button is shown.
    switchView(view, R.id.fragment_search_list);
  }

  /**
   * Call on the UI thread as soon as the user submits a query — before background performSearch —
   * so promotions are replaced by a searching spinner immediately.
   *
   * @return the token of the new search
   */
  private long prepareUIForSearch(int fileType) {
    SystemUtils.ensureUIThreadOrCrash("SearchFragment::prepareForSearch");
    // Ensure the box is visible for clear / edit after a prior distraction-free hide.
    showSearchBox();
    currentQuery = searchInput.getText();
    final long token = SearchMediator.instance().beginSearch(); // before the list is cleared
    if (adapter != null) {
      adapter.clear();
    }
    fileTypeCounter.clear();
    refreshFileTypeCounters(false, fileTypeCounter.fsr);
    // Immediate feedback: leave promos, show spinner + Cancel (not Retry / no-results).
    if (searchProgress != null) {
      searchProgress.setProgressEnabled(true);
      startIceBridgeHintTicker();
    }
    if (deepSearchProgress != null) {
      deepSearchProgress.setVisibility(View.VISIBLE);
    }
    switchView(getView(), R.id.fragment_search_search_progress);
    showSupportBanner();
    if (adapter != null) {
      // The adapter shows the filtered list when it's ready; the counters were reset above.
      adapter.setFileType(fileType, false, null);
    }
    return token;
  }

  private void startMagnetDownload(String magnet) {
    UIUtils.showLongMessage(getActivity(), R.string.torrent_url_added);
    TransferManager.instance()
        .downloadTorrent(
            magnet,
            new HandpickedTorrentDownloadDialogOnFetch((AppCompatActivity) getActivity(), false));
  }

  private void setupAdapter() {
    SearchMediator.instance().setSearchListener(new SearchFragmentSearchEngineListener(this));
    if (adapter == null) {
      adapter =
          new SearchResultListAdapter(getActivity()) {
            @Override
            protected void searchResultClicked(SearchResult sr) {
              // Telluride Preliminary Search Results (YouTube)
              if (SearchResultUtils.isYouTubeSearchResult(sr)) {
                startTellurideDownloadDialog(sr, getString(R.string.analyzing_downloadable_files));
              } else {
                startTransfer(sr, getString(R.string.download_added_to_queue));
              }
            }
          };
      // Distributed results whose holder publishes a catalog offer a
      // "Browse Shared Torrents" long-press action; other rows stay as they were.
      adapter.setShowMenuOnLongClick(true);
    }
    list.setAdapter(adapter);
  }

  /** The adapter has shown a new filtered list: update the counters and leave the promos. */
  private void onFilteredSearchResults() {
    SystemUtils.ensureUIThreadOrCrash("SearchFragment::onFilteredSearchResults");
    // No search (cleared, or a tab swipe on the promos): keep the promos and hidden tabs.
    if (isAdded() && currentQuery != null) {
      try {
        refreshFileTypeCounters(true, fileTypeCounter.fsr);
        showSearchView(getView());
      } catch (Throwable t) {
        if (BuildConfig.DEBUG) {
          throw t;
        }
        LOG.error("onSearchResults() " + t.getMessage(), t);
      }
    }
  }

  private static final class ScrollDirectionListener
      implements DirectionDetectorScrollListener.ScrollDirectionListener {
    private final WeakReference<SearchFragment> searchFragmentWeakReference;

    ScrollDirectionListener(SearchFragment searchFragment) {
      searchFragmentWeakReference = Ref.weak(searchFragment);
    }

    @Override
    public void onScrollUp() {
      if (Ref.alive(searchFragmentWeakReference)) {
        searchFragmentWeakReference.get().onSearchScrollUp();
      }
    }

    @Override
    public void onScrollDown() {
      if (Ref.alive(searchFragmentWeakReference)) {
        searchFragmentWeakReference.get().onSearchScrollDown();
      }
    }
  }

  private void onSearchScrollDown() {
    // Never hide when the list does not scroll — the user cannot scroll up
    // to recover the search box / clear control (stuck after IA or short result sets).
    if (list != null) {
      int first = list.getFirstVisiblePosition();
      int last = list.getLastVisiblePosition();
      int total = list.getCount();
      if (total > 0 && first == 0 && last >= total - 1) {
        return;
      }
      // Already at top: keep the search box visible so clear / new search work.
      if (first == 0) {
        showSearchBox();
        return;
      }
    }
    hideSearchBox();
  }

  private void onSearchScrollUp() {
    showSearchBox();
  }

  private void showSearchBox() {
    if (searchInput != null) {
      searchInput.showTextInput();
    }
  }

  private void hideSearchBox() {
    if (searchInput != null) {
      searchInput.hideTextInput();
    }
  }

  /**
   * Updates the per-type result counters on the search tabs. Throws (crashes the app) if not called
   * on the main thread.
   *
   * @param fileTypeCountersVisible true to show the counters, false to hide them
   * @param fsr the filter snapshot whose per-type totals ({@code numApplications}, {@code
   *     numAudio}, ...) are displayed
   */
  public void refreshFileTypeCounters(boolean fileTypeCountersVisible, FilteredSearchResults fsr) {
    ensureUIThreadOrCrash("SearchFragment::refreshFileTypeCounters");
    searchInput.setFileTypeCountersVisible(fileTypeCountersVisible);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_APPLICATIONS, fsr.numApplications);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_AUDIO, fsr.numAudio);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_DOCUMENTS, fsr.numDocuments);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_PICTURES, fsr.numPictures);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_TORRENTS, fsr.numTorrents);
    searchInput.updateFileTypeCounter(Constants.FILE_TYPE_VIDEOS, fsr.numVideo);
  }

  private void cancelSearch() {
    if (cancelling.get()) {
      // avoid loops
      return;
    }
    cancelling.set(true);
    SystemUtils.ensureUIThreadOrCrash("SearchFragment::cancelSearch");
    SearchMediator.instance().discardSearch(); // before the list is cleared
    adapter.clear();
    fileTypeCounter.clear();
    postInBackground(SEARCH_PERFORMER, () -> SearchMediator.instance().stopEngines());
    searchInput.setFileTypeCountersVisible(false);
    hideSupportBanner();
    currentQuery = null;
    stopIceBridgeHintTicker();
    searchProgress.setProgressEnabled(false);
    headerBanner.setBannerViewVisibility(HeaderBanner.VisibleBannerType.ALL, false);
    refreshFileTypeCounters(false, fileTypeCounter.fsr);
    showSearchBox();
    showSearchView(getView());
    UIUtils.forceShowKeyboard(getContext());
    cancelling.set(false);
  }

  private void showSupportBanner() {
    if (supportBanner == null) {
      return;
    }
    supportBanner.setCompactMode(true);
    if (!supportBanner.isLoaded()) {
      supportBanner.loadMaxBanner();
    } else {
      supportBanner.setVisibility(View.VISIBLE);
    }
  }

  private void hideSupportBanner() {
    if (supportBanner == null) {
      return;
    }
    supportBanner.setVisibility(View.GONE);
  }

  private void showSearchView(View view) {
    ensureUIThreadOrCrash("SearchFragment::showSearchView");
    if (SearchMediator.instance() == null) {
      switchView(view, R.id.fragment_search_promos);
      LOG.info(
          "SearchFragment::showSearchView no search instance available, going back to promos.");
      return;
    }

    boolean searchFinished = SearchMediator.instance().isSearchFinished();
    boolean searchStopped = SearchMediator.instance().isSearchStopped();
    // Only treat as cancelled when the user (or cancelSearch) actively stopped —
    // not when a finished empty search should show the no-results/Retry screen.
    boolean searchCancelled =
        cancelling.get() || (searchStopped && !searchFinished && adapter.getTotalCount() == 0);
    boolean adapterHasResults = adapter != null && adapter.getTotalCount() > 0;

    if (searchCancelled && currentQuery == null) {
      switchView(view, R.id.fragment_search_promos);
      if (searchProgress != null) {
        searchProgress.setProgressEnabled(false);
      }
      if (deepSearchProgress != null) {
        deepSearchProgress.setVisibility(View.GONE);
      }
      return;
    }

    if (adapterHasResults) {
      switchView(view, R.id.fragment_search_list);
      if (deepSearchProgress != null) {
        deepSearchProgress.setVisibility(searchFinished ? View.GONE : View.VISIBLE);
      }
    } else {
      switchView(view, R.id.fragment_search_search_progress);
      if (deepSearchProgress != null) {
        deepSearchProgress.setVisibility(
            searchFinished || searchStopped ? View.GONE : View.VISIBLE);
      }
    }
    // Progress spinner vs "No results" + Retry — must use setProgressEnabled (not View.setEnabled).
    if (searchProgress != null) {
      boolean searching = !searchFinished && !searchStopped;
      searchProgress.setProgressEnabled(searching);
      if (searching) {
        startIceBridgeHintTicker();
      } else {
        stopIceBridgeHintTicker();
      }
    }
  }

  private void startIceBridgeHintTicker() {
    if (searchProgress == null) {
      return;
    }
    searchProgress.removeCallbacks(iceBridgeHintTicker);
    refreshIceBridgeHint();
    searchProgress.postDelayed(iceBridgeHintTicker, 400);
  }

  private void stopIceBridgeHintTicker() {
    if (searchProgress != null) {
      searchProgress.removeCallbacks(iceBridgeHintTicker);
      searchProgress.setIceBridgeHint(null);
    }
  }

  private void onIceBridgeHintTick() {
    if (!isAdded() || searchProgress == null) {
      return;
    }
    SearchMediator mediator = SearchMediator.instance();
    boolean searching =
        mediator != null && !mediator.isSearchFinished() && !mediator.isSearchStopped();
    refreshIceBridgeHint();
    if (searching) {
      searchProgress.postDelayed(iceBridgeHintTicker, 400);
    }
  }

  private void refreshIceBridgeHint() {
    if (searchProgress == null) {
      return;
    }
    if (!AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID).isEnabled()) {
      searchProgress.setIceBridgeHint(null);
      return;
    }
    if (!AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID).isReady()) {
      if (AndroidRelayStack.isParticipationEnabled()) {
        searchProgress.setIceBridgeHint(getString(R.string.search_icebridge_starting));
      } else {
        searchProgress.setIceBridgeHint(getString(R.string.search_icebridge_not_running));
      }
      return;
    }
    int peers = SearchMediator.instance().distributedPeersContacted();
    searchProgress.setIceBridgeHint(getString(R.string.search_icebridge_peers_contacted, peers));
  }

  private void switchView(View v, int id) {
    if (v != null) {
      FrameLayout frameLayout = findView(v, R.id.fragment_search_framelayout);
      int childCount = frameLayout.getChildCount();
      for (int i = 0; i < childCount; i++) {
        View childAt = frameLayout.getChildAt(i);
        childAt.setVisibility((childAt.getId() == id) ? View.VISIBLE : View.INVISIBLE);
      }
    }
  }

  private OnClickListener getHeaderClickListener() {
    if (headerClickListener == null) {
      headerClickListener =
          new OnClickListener() {
            private int clickCount = 0;

            @Override
            public void onClick(View v) {
              clickCount++;
              LOG.info("header.onClick() - clickCount => " + clickCount);
              if (clickCount % 5 == 0) {
                Offers.showInterstitial(
                    getActivity(), Offers.PLACEMENT_INTERSTITIAL_MAIN, false, false);
              }
            }
          };
    }
    return headerClickListener;
  }

  @Override
  public void onDialogClick(String tag, int which) {
    if (tag.equals(NewTransferDialog.TAG) && which == Dialog.BUTTON_POSITIVE) {
      // read once: the result is only weakly held while the dialog is open
      FileSearchResult sr = Ref.get(NewTransferDialog.srRef);
      if (sr != null) {
        startDownload(this.getActivity(), sr, getString(R.string.download_added_to_queue));
        SearchMediator.instance().markOpened(sr, adapter);
      }
    }
  }

  static ISearchPerformer videoDialogPerformer(SearchEngines engines) {
    return engines
        .byId(SearchEngineID.FROSTCLICK_ID)
        .getPerformerIfEnabled(1, "https://plus.youtube.com");
  }

  private void startTellurideDownloadDialog(final SearchResult sr, final String toastMessage) {
    // Only proceed if this is a YouTube result
    if (!SearchResultUtils.isYouTubeSearchResult(sr)) {
      startTransfer(sr, getString(R.string.download_added_to_queue));
      return;
    }

    // Show a toast message on the UI thread
    SystemUtils.postToUIThread(() -> UIUtils.showShortMessage(getActivity(), toastMessage));

    // Perform download-related operations on a background thread
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.DOWNLOADER,
        () -> {
          List<TellurideSearchResult> formats = Telluride.video(sr.getDetailsUrl());

          // Return to the UI thread to display the dialog
          SystemUtils.postToUIThread(
              () -> {
                // Guard against fragment being detached before the callback runs
                if (!isAdded()) {
                  LOG.warn(
                      "SearchFragment.startTellurideDownloadDialog: Fragment detached before dialog could be shown");
                  return;
                }
                Context ctx = getContext() != null ? getContext() : getApplicationContext();
                TellurideSearchResultDownloadDialog dlg =
                    TellurideSearchResultDownloadDialog.newInstance(ctx, formats);

                FragmentManager fragmentManager = null;
                try {
                  fragmentManager = getParentFragmentManager();
                } catch (IllegalStateException e) {
                  LOG.warn(
                      "SearchFragment.startTellurideDownloadDialog: getParentFragmentManager() failed, trying activity");
                }

                if (fragmentManager == null && getActivity() != null) {
                  fragmentManager = getActivity().getSupportFragmentManager();
                }

                if (fragmentManager != null) {
                  String dialogTag = "TELLURIDE_SEARCH_RESULT_DOWNLOAD_DIALOG";

                  // Check if the dialog is already shown
                  if (fragmentManager.findFragmentByTag(dialogTag) != null) {
                    LOG.warn("TellurideSearchResultDownloadDialog is already shown.");
                    return;
                  }

                  // Check if the FragmentManager is in a valid state
                  if (!fragmentManager.isStateSaved()) {
                    dlg.show(fragmentManager, dialogTag);
                  } else {
                    LOG.warn("Cannot show dialog, FragmentManager state already saved.");
                  }
                }
                SearchManager.getInstance()
                    .perform(videoDialogPerformer(AndroidSearchEngines.registry()));
              });
        });
  }

  private void startTransfer(final SearchResult sr, final String toastMessage) {
    if (!(sr instanceof AbstractTorrentSearchResult || sr instanceof TorrentPromotionSearchResult)
        && ConfigurationManager.instance()
            .getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG)) {
      if (sr instanceof FileSearchResult) {
        try {
          NewTransferDialog dlg = NewTransferDialog.newInstance((FileSearchResult) sr, false, this);
          dlg.show(
              getChildFragmentManager(), AbstractDialog.getSuggestedTAG(NewTransferDialog.class));
        } catch (IllegalStateException e) {
          // android.app.FragmentManagerImpl.checkStateLoss:1323 -> java.lang.IllegalStateException:
          // Can not perform this action after onSaveInstanceState
          // just start the download then if the dialog crapped out.
          onDialogClick(NewTransferDialog.TAG, Dialog.BUTTON_POSITIVE);
        }
      }
    } else {
      if (isVisible()) {
        startDownload(getActivity(), sr, toastMessage);
      }
    }
  }

  /**
   * Starts downloading a search result in the background, showing a "fetching torrent" toast first
   * for torrent results. The work runs on the DOWNLOADER handler thread via {@code
   * AsyncStartDownload}.
   *
   * @param ctx context used for toasts and, for torrents, expected to be an {@code
   *     AppCompatActivity}; held weakly
   * @param sr the result to download
   * @param message text toasted when the transfer was added, or null for none
   */
  public static void startDownload(Context ctx, SearchResult sr, String message) {
    if (sr instanceof AbstractTorrentSearchResult) {
      UIUtils.showShortMessage(ctx, R.string.fetching_torrent_ellipsis);
    }
    new AsyncStartDownload(ctx, sr, message);
  }

  /**
   * Starts the download of a clicked promotion: torrent and HTTP slides become the matching search
   * result and are downloaded; a slide with no supported download method just opens its click URL
   * in a browser, if it has one. Called from promotion clicks, on the main thread.
   *
   * @param slide the promotion that was clicked
   */
  public void startPromotionDownload(Slide slide) {
    SearchResult sr;
    switch (slide.method) {
      case Slide.DOWNLOAD_METHOD_TORRENT:
        sr = new TorrentPromotionSearchResult(slide);
        break;
      case Slide.DOWNLOAD_METHOD_HTTP:
        sr = new HttpSlideSearchResult(slide);
        break;
      default:
        sr = null;
        break;
    }
    if (sr == null) {
      // check if there is a URL available to open a web browser.
      if (slide.clickURL != null) {
        Intent i = new Intent("android.intent.action.VIEW", Uri.parse(slide.clickURL));
        try {
          getActivity().startActivity(i);
        } catch (Throwable t) {
          // some devices incredibly may have no apps to handle this intent.
        }
      }
      return;
    }
    String stringDownloadingPromo;
    try {
      stringDownloadingPromo = getString(R.string.downloading_promotion, sr.getDisplayName());
    } catch (Throwable e) {
      stringDownloadingPromo = getString(R.string.azureus_manager_item_downloading);
    }
    startTransfer(sr, stringDownloadingPromo);
  }

  @Override
  public String getCurrentQuery() {
    return currentQuery;
  }

  private void switchToThe(boolean right) {
    searchInput.switchToThe(right);
  }

  /**
   * Tells the search progress view whether data is currently flowing. Throws (crashes the app) if
   * not called on the main thread.
   *
   * @param value true when search data is being received
   */
  public void setDataUp(boolean value) {
    SystemUtils.ensureUIThreadOrCrash("SearchFragment::setDataUp");
    searchProgress.setDataUp(value);
  }

  private static class SearchFragmentSearchEngineListener implements SearchListener {
    SearchFragment searchFragment;

    SearchFragmentSearchEngineListener(SearchFragment searchFragment) {
      this.searchFragment = searchFragment;
    }

    @Override
    public void onResults(long token, final List<? extends SearchResult> newResults) {
      if (searchFragment.adapter == null) {
        LOG.info(
            "SearchFragment::onResults aborted. Check your logic searchFragment.adapter is null");
        return;
      }
      final int fileType = searchFragment.searchInput.getSelectedFileType();
      // Add new newResults to the adapter

      if (!searchFragment.adapter.addResultsIf(
          () -> token == SearchMediator.instance().getCurrentSearchToken(), newResults)) {
        return;
      }
      searchFragment.adapter.sortByKeywordsRelevance(searchFragment.currentQuery);

      // Sets the file type in the adapter and filters search results by file type
      searchFragment.adapter.setFileType(
          fileType,
          fsr -> {
            // fsr counts every result so far, not only this batch: replace, don't add.
            searchFragment.fileTypeCounter.updateFilteredSearchResults(fsr);
            searchFragment.onFilteredSearchResults();
          });
    }

    @Override
    public void onError(long token, SearchError error) {
      LOG.error("Some error in search stream: " + error);
      // Telluride says why a pasted link found nothing (a site that only a browser can open):
      // an empty list alone looks like a bug.
      if (error != null
          && error.code() == TellurideCourierSearchPerformer.ERROR_CODE
          && searchFragment.isAdded()
          && token == SearchMediator.instance().getCurrentSearchToken()) {
        SystemUtils.postToUIThread(
            () -> UIUtils.showLongMessage(searchFragment.getActivity(), error.message()));
      }
    }

    @Override
    public void onStopped(long token) {
      if (!searchFragment.isAdded()) {
        return;
      }
      // Ignore stale tokens from a previous search that was superseded.
      if (token != SearchMediator.instance().getCurrentSearchToken()
          && SearchMediator.instance().getCurrentSearchToken() != 0) {
        return;
      }
      searchFragment
          .getActivity()
          .runOnUiThread(
              () -> {
                try {
                  if (searchFragment.searchProgress != null) {
                    searchFragment.searchProgress.setProgressEnabled(false);
                  }
                  if (searchFragment.deepSearchProgress != null) {
                    searchFragment.deepSearchProgress.setVisibility(View.GONE);
                  }
                  // Keep the query and show No results / Retry — do NOT cancelSearch()
                  // (which wiped the query and snapped back to promotions, so users
                  // thought search never started while Distributed was still in flight).
                  if (searchFragment.adapter != null
                      && searchFragment.adapter.getTotalCount() == 0) {
                    searchFragment.showSearchView(searchFragment.getView());
                  }
                } catch (Throwable t) {
                  if (BuildConfig.DEBUG) {
                    throw t;
                  }
                  LOG.error("onStopped() " + t.getMessage(), t);
                }
              });
    }
  }

  private static final class SearchInputOnSearchListener
      implements SearchInputView.OnSearchListener {
    private final WeakReference<LinearLayout> rootViewRef;
    private final WeakReference<SearchFragment> fragmentRef;

    SearchInputOnSearchListener(LinearLayout rootView, SearchFragment fragment) {
      this.rootViewRef = Ref.weak(rootView);
      this.fragmentRef = Ref.weak(fragment);
    }

    public void onSearch(View v, String query, int mediaTypeId) {
      if (!Ref.alive(fragmentRef) || !Ref.alive(rootViewRef)) {
        return;
      }
      SearchFragment fragment = fragmentRef.get();
      fragment.headerBanner.updateComponents();
      fragment.searchInput.selectTabByMediaType((byte) mediaTypeId);
      if (query.contains("://m.soundcloud.com/") || query.contains("://soundcloud.com/")) {
        fragment.cancelSearch();
        new AsyncDownloadSoundcloudFromUrl(fragment.getActivity(), query);
        fragment.searchInput.setText("");
      } else if (UrlUtils.isTorrentLink(query)) {
        // Any valid magnet form, not only "magnet:?xt=urn:btih:..." (frostwire/frostwire#1513).
        fragment.startMagnetDownload(UrlUtils.normalizeTorrentLink(query));
        fragment.currentQuery = null;
        fragment.searchInput.setText("");
      } else if (query.startsWith("http")) {
        // URls that are no torrents, Telluride Search
        fragment.performTellurideSearch(query);
      } else {
        // UI first so promotions disappear and the spinner shows immediately;
        // Distributed / mesh results can take many seconds.
        final long token = fragment.prepareUIForSearch(mediaTypeId);
        fragment.postInBackground(
            SEARCH_PERFORMER, () -> SearchMediator.instance().performSearch(query, token));
      }
    }

    public void onMediaTypeSelected(View view, int mediaTypeId) {
      if (!Ref.alive(fragmentRef)) {
        return;
      }
      SearchFragment fragment = fragmentRef.get();
      // File-type tabs remain visible after distraction-free hide of the text
      // field — tapping a tab should restore the query box for clear / re-search.
      fragment.showSearchBox();
      if (fragment.adapter.getFileType() != mediaTypeId) {
        fragment.postInBackground(
            SystemUtils.HandlerThreadName.CONFIG_MANAGER,
            () -> ConfigurationManager.instance().setLastMediaTypeFilter(mediaTypeId));
        fragment.adapter.setFileType(
            mediaTypeId,
            false,
            filtered -> {
              // This call may have superseded an onResults one: take the counters from here too.
              fragment.fileTypeCounter.updateFilteredSearchResults(filtered);
              fragment.onFilteredSearchResults();
            });
      } else {
        fragment.showSearchView(rootViewRef.get());
      }
    }

    public void onClear(View v) {
      if (!Ref.alive(fragmentRef)) {
        return;
      }
      SearchFragment fragment = fragmentRef.get();
      fragment.cancelSearch();
    }
  }

  private static final class FileTypeCounter {
    private final FilteredSearchResults fsr = new FilteredSearchResults();

    public void updateFilteredSearchResults(FilteredSearchResults newFsr) {
      clear();
      add(newFsr);
    }

    public void add(final FilteredSearchResults fsr) {
      this.fsr.numAudio += fsr.numAudio;
      this.fsr.numApplications += fsr.numApplications;
      this.fsr.numDocuments += fsr.numDocuments;
      this.fsr.numPictures += fsr.numPictures;
      this.fsr.numTorrents += fsr.numTorrents;
      this.fsr.numVideo += fsr.numVideo;
      this.fsr.numFilteredAudio += fsr.numFilteredAudio;
      this.fsr.numFilteredApplications += fsr.numFilteredApplications;
      this.fsr.numFilteredDocuments += fsr.numFilteredDocuments;
      this.fsr.numFilteredPictures += fsr.numFilteredPictures;
      this.fsr.numFilteredTorrents += fsr.numFilteredTorrents;
      this.fsr.numFilteredVideo += fsr.numFilteredVideo;
    }

    public void clear() {
      this.fsr.numAudio = 0;
      this.fsr.numApplications = 0;
      this.fsr.numDocuments = 0;
      this.fsr.numPictures = 0;
      this.fsr.numTorrents = 0;
      this.fsr.numVideo = 0;
      this.fsr.numFilteredAudio = 0;
      this.fsr.numFilteredApplications = 0;
      this.fsr.numFilteredDocuments = 0;
      this.fsr.numFilteredPictures = 0;
      this.fsr.numFilteredTorrents = 0;
      this.fsr.numFilteredVideo = 0;
      this.fsr.clear();
    }
  }

  private static final class OnCancelSearchListener implements OnClickListener {

    private final WeakReference<SearchFragment> searchFragmentRef;

    OnCancelSearchListener(WeakReference<SearchFragment> sfr) {
      this.searchFragmentRef = sfr;
    }

    @Override
    public void onClick(View view) {
      if (!Ref.alive(searchFragmentRef)) {
        return;
      }
      SearchFragment searchFragment = searchFragmentRef.get();
      if (searchFragment == null) {
        return;
      }
      SearchInputView searchInput = searchFragment.searchInput;
      SearchResultListAdapter adapter = searchFragment.adapter;
      SearchProgressView searchProgress = searchFragment.searchProgress;
      // retry
      if (SearchMediator.instance().isSearchFinished()) {
        final String query = searchInput.getText();
        if (query == null || query.trim().isEmpty()) {
          return;
        }
        final long token = searchFragment.prepareUIForSearch(adapter.getFileType());
        searchFragment.postInBackground(
            SEARCH_PERFORMER, () -> SearchMediator.instance().performSearch(query, token));
      }
      // cancel
      else {
        searchFragment.cancelSearch();
      }
    }
  }
}
