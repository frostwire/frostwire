/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.AndroidSearchEngineAdapter;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.SearchMediator;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.views.SearchInputView;
import com.frostwire.android.gui.views.SearchProgressView;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.frostclick.Slide;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.search.engines.SearchEngines;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class SearchFragmentTest {
  private MockedStatic<SearchMediator> mediators;
  private MockedStatic<ConfigurationManager> configurations;
  private MockedStatic<TransferManager> transferManagers;
  private MockedStatic<AndroidSearchEngines> engines;
  private MockedStatic<AndroidRelayStack> stacks;
  private SearchMediator mediator;
  private ConfigurationManager configuration;
  private TransferManager transferManager;
  private SearchEngine distributed;

  @Before
  public void setUp() {
    mediator = mock(SearchMediator.class);
    configuration = mock(ConfigurationManager.class);
    transferManager = mock(TransferManager.class);
    mediators = mockStatic(SearchMediator.class);
    configurations = mockStatic(ConfigurationManager.class);
    transferManagers = mockStatic(TransferManager.class);
    engines = mockStatic(AndroidSearchEngines.class);
    stacks = mockStatic(AndroidRelayStack.class);
    mediators.when(SearchMediator::instance).thenReturn(mediator);
    configurations.when(ConfigurationManager::instance).thenReturn(configuration);
    transferManagers.when(TransferManager::instance).thenReturn(transferManager);
    distributed = mock(SearchEngine.class);
    engines
        .when(() -> AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID))
        .thenReturn(distributed);
    when(configuration.getLastMediaTypeFilter()).thenReturn((int) Constants.FILE_TYPE_AUDIO);
  }

  @After
  public void tearDown() {
    mediators.close();
    configurations.close();
    transferManagers.close();
    stacks.close();
    engines.close();
  }

  private static SearchInputView input(SearchFragment f) {
    return f.requireView().findViewById(R.id.fragment_search_input);
  }

  private static SearchProgressView progress(SearchFragment f) {
    return f.requireView().findViewById(R.id.fragment_search_search_progress);
  }

  private static ProgressBar deepProgress(SearchFragment f) {
    return f.requireView().findViewById(R.id.fragment_search_deepsearch_progress);
  }

  private static ListView list(SearchFragment f) {
    return f.requireView().findViewById(R.id.fragment_search_list);
  }

  private static int visibleChildId(SearchFragment f) {
    FrameLayout frame = f.requireView().findViewById(R.id.fragment_search_framelayout);
    for (int i = 0; i < frame.getChildCount(); i++) {
      if (frame.getChildAt(i).getVisibility() == View.VISIBLE) {
        return frame.getChildAt(i).getId();
      }
    }
    return -1;
  }

  private ActivityController<FragmentTestHost> controller;

  private TestSearchFragment launch(List<Slide> slides) {
    TestSearchFragment fragment = new TestSearchFragment();
    TestSearchFragment.slidesFromServer = slides;
    controller = FragmentTestHost.launch(fragment);
    return fragment;
  }

  private static void search(SearchFragment f, String query) {
    SearchInputView input = input(f);
    input.setText(query);
    View box = input.findViewById(R.id.view_search_input_text_input);
    ((com.frostwire.android.gui.views.ClearableEditTextView) box)
        .getAutoCompleteTextView()
        .dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
    shadowOf(Looper.getMainLooper()).idle();
  }

  private static FileSearchResult fileResult(String name) {
    FileSearchResult r = mock(FileSearchResult.class);
    when(r.getFilename()).thenReturn(name);
    when(r.getDisplayName()).thenReturn(name);
    when(r.getSource()).thenReturn("test");
    when(r.getDetailsUrl()).thenReturn("https://example.com/" + name);
    when(r.getThumbnailUrl()).thenReturn(null);
    when(r.getSize()).thenReturn(1024L);
    when(r.getCreationTime()).thenReturn(0L);
    return r;
  }

  @Test
  public void startsShowingThePromotions() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    assertEquals(R.id.fragment_search_promos, visibleChildId(fragment));
    assertEquals(View.GONE, deepProgress(fragment).getVisibility());
    assertNull(fragment.getCurrentQuery());
    assertSame(fragment, SearchFragment.instance());
    verify(mediator, atLeastOnce()).setSearchListener(any());
  }

  @Test
  public void theHeaderIsTitledSearch() {
    TestSearchFragment fragment = new TestSearchFragment();
    ActivityController<FragmentTestHost> host = FragmentTestHost.launch(fragment);
    LinearLayout header = (LinearLayout) fragment.getHeader(host.get());
    assertEquals(
        fragment.getString(R.string.search),
        ((TextView) header.findViewById(R.id.view_search_header_text_title)).getText().toString());
    // five taps on the title is only counted, there are no interstitials to show
    for (int i = 0; i < 5; i++) {
      header.findViewById(R.id.view_search_header_text_title).performClick();
    }
  }

  @Test
  public void promotionsLoadedFromTheServerReplaceTheEmptyOnes() throws Exception {
    TestSearchFragment fragment = launch(new ArrayList<>());
    FragmentTestHost.settleUntil(() -> TestSearchFragment.loads > 0);
    assertTrue(TestSearchFragment.loads > 0);
  }

  @Test
  public void aQueryShowsTheSpinnerAndSearchesInTheBackground() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    search(fragment, "creative commons");

    assertEquals("creative commons", fragment.getCurrentQuery());
    verify(mediator).performSearch(eq("creative commons"), anyLong());
    assertEquals(R.id.fragment_search_search_progress, visibleChildId(fragment));
    assertEquals(View.VISIBLE, deepProgress(fragment).getVisibility());
  }

  @Test
  public void clearingTheQueryGoesBackToThePromotions() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    search(fragment, "creative commons");

    View box = input(fragment).findViewById(R.id.view_search_input_text_input);
    com.frostwire.android.gui.views.ClearableEditTextView clearable =
        (com.frostwire.android.gui.views.ClearableEditTextView) box;
    clearable.getOnActionListener().onClear(clearable);
    shadowOf(Looper.getMainLooper()).idle();

    assertNull(fragment.getCurrentQuery());
    verify(mediator).discardSearch();
    verify(mediator).stopEngines();
    assertEquals(R.id.fragment_search_promos, visibleChildId(fragment));
  }

  @Test
  public void aMagnetLinkIsDownloadedInsteadOfSearched() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    String magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=hi";
    search(fragment, magnet);

    verify(transferManager).downloadTorrent(eq(magnet), any());
    assertEquals(
        fragment.getString(R.string.torrent_url_added), ShadowToast.getTextOfLatestToast());
    assertNull(fragment.getCurrentQuery());
    assertEquals("", input(fragment).getText());
  }

  /** Opening the video download dialog respects the FrostClick preference. */
  @Test
  public void videoDialogSkipsFrostClickWhenDisabled() {
    SearchEngines registry = new SearchEngines(new AndroidSearchEngineAdapter());
    assertFalse(registry.byId(SearchEngineID.FROSTCLICK_ID).isEnabled());
    assertNull(SearchFragment.videoDialogPerformer(registry));
  }

  @Test
  public void aWebPageLinkStartsATellurideSearch() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    search(fragment, "https://example.com/some/video");

    verify(mediator).performTellurideSearch(eq("https://example.com/some/video"), anyLong());
    assertEquals(R.id.fragment_search_list, visibleChildId(fragment));
    assertEquals(View.VISIBLE, deepProgress(fragment).getVisibility());
    // an empty space so the clear button shows
    assertEquals(" ", input(fragment).getText());
  }

  @Test
  public void resultsFromTheSearchFillTheListAndTheCounters() throws Exception {
    TestSearchFragment fragment = launch(Collections.emptyList());
    ArgumentCaptor<SearchListener> listener = ArgumentCaptor.forClass(SearchListener.class);
    verify(mediator, atLeastOnce()).setSearchListener(listener.capture());
    when(mediator.isSearchFinished()).thenReturn(false);
    when(mediator.getCurrentSearchToken()).thenReturn(1L);
    search(fragment, "creative commons");

    List<FileSearchResult> results = new ArrayList<>();
    results.add(fileResult("creative commons song.mp3"));
    results.add(fileResult("creative commons album.mp3"));
    results.add(fileResult("creative commons talk.pdf"));
    listener.getValue().onResults(1, results);
    FragmentTestHost.settleUntil(() -> list(fragment).getAdapter().getCount() == 2);

    assertEquals(2, list(fragment).getAdapter().getCount());
    assertEquals(R.id.fragment_search_list, visibleChildId(fragment));
    // each tab's counter has its files
    assertEquals(
        View.VISIBLE,
        input(fragment).findViewById(R.id.view_search_input_tab_layout_file_type).getVisibility());

    // switching to the documents tab filters the same results
    input(fragment).selectTabByMediaType(Constants.FILE_TYPE_DOCUMENTS);
    FragmentTestHost.settleUntil(() -> list(fragment).getAdapter().getCount() == 1);
    assertEquals(1, list(fragment).getAdapter().getCount());
    // and the choice is remembered
    verify(configuration).setLastMediaTypeFilter(Constants.FILE_TYPE_DOCUMENTS);
  }

  @Test
  public void aStoppedSearchWithNoResultsShowsNoResults() throws Exception {
    TestSearchFragment fragment = launch(Collections.emptyList());
    ArgumentCaptor<SearchListener> listener = ArgumentCaptor.forClass(SearchListener.class);
    verify(mediator, atLeastOnce()).setSearchListener(listener.capture());
    when(mediator.getCurrentSearchToken()).thenReturn(7L);
    search(fragment, "nothing");
    when(mediator.isSearchFinished()).thenReturn(true);
    when(mediator.isSearchStopped()).thenReturn(true);

    // a stale token is ignored
    listener.getValue().onStopped(3);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.VISIBLE, deepProgress(fragment).getVisibility());

    listener.getValue().onStopped(7);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.GONE, deepProgress(fragment).getVisibility());
    assertEquals(R.id.fragment_search_search_progress, visibleChildId(fragment));
    // errors are only logged
    listener.getValue().onError(7, null);
  }

  @Test
  public void aPromotionWithoutADownloadMethodOpensItsWebPage() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    Slide slide = new Slide();
    slide.method = -1;
    slide.clickURL = "https://www.frostwire.com/promo";
    fragment.startPromotionDownload(slide);
    Intent intent =
        shadowOf((Application) ApplicationProvider.getApplicationContext())
            .getNextStartedActivity();
    assertNotNull(intent);
    assertEquals("https://www.frostwire.com/promo", intent.getDataString());

    // no method and no url: nothing happens
    Slide empty = new Slide();
    empty.method = -1;
    fragment.startPromotionDownload(empty);
    assertNull(
        shadowOf((Application) ApplicationProvider.getApplicationContext())
            .getNextStartedActivity());
    verify(transferManager, never()).downloadTorrent(anyString(), any());
  }

  /** The engines of the search before may answer until the new one has stopped them. */
  @Test
  public void resultsOfTheSearchBeforeStayOutOfANewOne() throws Exception {
    TestSearchFragment fragment = launch(Collections.emptyList());
    ArgumentCaptor<SearchListener> listener = ArgumentCaptor.forClass(SearchListener.class);
    verify(mediator, atLeastOnce()).setSearchListener(listener.capture());
    when(mediator.beginSearch()).thenReturn(2L);
    when(mediator.getCurrentSearchToken()).thenReturn(2L);
    search(fragment, "creative commons");
    verify(mediator).performSearch("creative commons", 2L);

    listener.getValue().onResults(1, Collections.singletonList(fileResult("old.mp3")));
    listener.getValue().onResults(2, Collections.singletonList(fileResult("new.mp3")));
    FragmentTestHost.settleUntil(() -> list(fragment).getAdapter().getCount() > 0);

    assertEquals(1, list(fragment).getAdapter().getCount());
    assertEquals(
        "new.mp3", ((SearchResult) list(fragment).getAdapter().getItem(0)).getDisplayName());
  }

  @Test
  public void theCancelButtonCancelsASearchInProgressAndRetriesAFinishedOne() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    when(mediator.isSearchFinished()).thenReturn(false);
    search(fragment, "creative commons");
    verify(mediator).performSearch(eq("creative commons"), anyLong());

    // searching: the button cancels
    fragment.requireView().findViewById(R.id.view_search_progress_button_cancel).performClick();
    shadowOf(Looper.getMainLooper()).idle();
    verify(mediator).discardSearch();
    verify(mediator).stopEngines();
    assertNull(fragment.getCurrentQuery());

    // finished with no results: the button retries the query still in the box
    when(mediator.isSearchFinished()).thenReturn(true);
    input(fragment).setText("creative commons");
    fragment.requireView().findViewById(R.id.view_search_progress_button_cancel).performClick();
    shadowOf(Looper.getMainLooper()).idle();
    verify(mediator, org.mockito.Mockito.times(2)).performSearch(eq("creative commons"), anyLong());
    assertEquals("creative commons", fragment.getCurrentQuery());

    // and with nothing in the box there is nothing to retry
    input(fragment).setText("   ");
    fragment.requireView().findViewById(R.id.view_search_progress_button_cancel).performClick();
    verify(mediator, org.mockito.Mockito.times(2)).performSearch(anyString(), anyLong());
  }

  @Test
  public void resumingWithResultsRestoresTheCountersAndTheSearchBox() throws Exception {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_DISTRACTION_FREE_SEARCH)).thenReturn(true);
    TestSearchFragment fragment = launch(Collections.emptyList());
    ArgumentCaptor<SearchListener> listener = ArgumentCaptor.forClass(SearchListener.class);
    verify(mediator, atLeastOnce()).setSearchListener(listener.capture());
    when(mediator.getCurrentSearchToken()).thenReturn(1L);
    search(fragment, "creative commons");
    List<FileSearchResult> results = new ArrayList<>();
    results.add(fileResult("creative commons song.mp3"));
    listener.getValue().onResults(1, results);
    FragmentTestHost.settleUntil(() -> list(fragment).getAdapter().getCount() == 1);

    input(fragment).hideTextInput();
    controller.pause().resume();
    shadowOf(Looper.getMainLooper()).idle();

    assertEquals(
        View.VISIBLE,
        input(fragment).findViewById(R.id.view_search_input_text_input).getVisibility());
    assertEquals(1, list(fragment).getAdapter().getCount());
  }

  @Test
  public void destroyingTheFragmentDetachesItFromTheSearch() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    assertSame(fragment, SearchFragment.instance());
    controller.pause().stop().destroy();
    verify(mediator).setSearchListener(null);
    assertNull(SearchFragment.instance());
  }

  @Test
  public void theSearchSpinnerHintsAtTheIceBridgeState() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    TextView hint = fragment.requireView().findViewById(R.id.view_search_progress_text_icebridge);

    // the distributed engine is off: no hint
    when(distributed.isEnabled()).thenReturn(false);
    search(fragment, "one");
    assertEquals(View.GONE, hint.getVisibility());

    // on but not ready, and the relay stack not allowed to start: not running
    when(distributed.isEnabled()).thenReturn(true);
    when(distributed.isReady()).thenReturn(false);
    stacks.when(AndroidRelayStack::isParticipationEnabled).thenReturn(false);
    search(fragment, "two");
    assertEquals(View.VISIBLE, hint.getVisibility());
    assertEquals(
        fragment.getString(R.string.search_icebridge_not_running), hint.getText().toString());

    // not ready but the stack is starting
    stacks.when(AndroidRelayStack::isParticipationEnabled).thenReturn(true);
    search(fragment, "two and a half");
    assertEquals(fragment.getString(R.string.search_icebridge_starting), hint.getText().toString());

    // ready: how many peers it reached
    when(distributed.isReady()).thenReturn(true);
    when(mediator.distributedPeersContacted()).thenReturn(3);
    search(fragment, "three");
    assertEquals(
        fragment.getString(R.string.search_icebridge_peers_contacted, 3),
        hint.getText().toString());
  }

  @Test
  public void swipingTheSearchScreenMovesToTheNextAndPreviousFileTypeTab() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    com.frostwire.android.gui.views.SwipeLayout swipe =
        fragment.requireView().findViewById(R.id.fragment_search_swipe);
    input(fragment).selectTabByMediaType(Constants.FILE_TYPE_AUDIO);

    swipe.getOnSwipeListener().onSwipeLeft();
    assertEquals(Constants.FILE_TYPE_VIDEOS, input(fragment).getSelectedFileType());

    swipe.getOnSwipeListener().onSwipeRight();
    assertEquals(Constants.FILE_TYPE_AUDIO, input(fragment).getSelectedFileType());

    // the tabs wrap around
    swipe.getOnSwipeListener().onSwipeRight();
    assertEquals(Constants.FILE_TYPE_TORRENTS, input(fragment).getSelectedFileType());
  }

  private static android.widget.AbsListView.OnScrollListener scrollListener(ListView list)
      throws Exception {
    java.lang.reflect.Field field =
        android.widget.AbsListView.class.getDeclaredField("mOnScrollListener");
    field.setAccessible(true);
    return (android.widget.AbsListView.OnScrollListener) field.get(list);
  }

  private static void setFirstVisiblePosition(ListView list, int position) throws Exception {
    java.lang.reflect.Field field =
        android.widget.AdapterView.class.getDeclaredField("mFirstPosition");
    field.setAccessible(true);
    field.setInt(list, position);
  }

  @Test
  public void withDistractionFreeSearchScrollingDownHidesTheSearchBoxAndScrollingUpShowsIt()
      throws Exception {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_DISTRACTION_FREE_SEARCH)).thenReturn(true);
    TestSearchFragment fragment = launch(Collections.emptyList());
    ArgumentCaptor<SearchListener> listener = ArgumentCaptor.forClass(SearchListener.class);
    verify(mediator, atLeastOnce()).setSearchListener(listener.capture());
    search(fragment, "creative commons");
    List<FileSearchResult> results = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      results.add(fileResult("creative commons song " + i + ".mp3"));
    }
    listener.getValue().onResults(1, results);
    FragmentTestHost.settleUntil(() -> list(fragment).getAdapter().getCount() == 20);

    ListView list = list(fragment);
    View box = input(fragment).findViewById(R.id.view_search_input_text_input);
    android.widget.AbsListView.OnScrollListener scroll = scrollListener(list);
    assertNotNull(scroll);

    // the user scrolls down through the results
    for (int first = 1; first <= 5; first++) {
      setFirstVisiblePosition(list, first);
      scroll.onScroll(list, first, 5, 20);
    }
    assertEquals(View.GONE, box.getVisibility());

    // and back up
    for (int first = 4; first >= 1; first--) {
      setFirstVisiblePosition(list, first);
      scroll.onScroll(list, first, 5, 20);
    }
    assertEquals(View.VISIBLE, box.getVisibility());

    // back at the top the box stays
    input(fragment).hideTextInput();
    setFirstVisiblePosition(list, 0);
    scroll.onScroll(list, 0, 5, 20);
    assertEquals(View.VISIBLE, box.getVisibility());
  }

  /** Scrolling down hid the search box; the user has to get it back without scrolling up. */
  private TestSearchFragment launchWithHiddenSearchBox() {
    TestSearchFragment fragment = launch(Collections.emptyList());
    input(fragment).selectTabByMediaType(Constants.FILE_TYPE_AUDIO);
    search(fragment, "creative commons");
    input(fragment).hideTextInput();
    return fragment;
  }

  private static void assertSearchBoxVisible(SearchFragment f) {
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(
        View.VISIBLE, input(f).findViewById(R.id.view_search_input_text_input).getVisibility());
  }

  @Test
  public void pickingAFileTypeBringsAHiddenSearchBoxBack() {
    TestSearchFragment fragment = launchWithHiddenSearchBox();
    input(fragment).selectTabByMediaType(Constants.FILE_TYPE_VIDEOS);
    assertSearchBoxVisible(fragment);
  }

  @Test
  public void cancellingBringsAHiddenSearchBoxBack() {
    when(mediator.isSearchFinished()).thenReturn(false);
    TestSearchFragment fragment = launchWithHiddenSearchBox();
    fragment.requireView().findViewById(R.id.view_search_progress_button_cancel).performClick();
    assertSearchBoxVisible(fragment);
  }

  @Test
  public void retryingBringsAHiddenSearchBoxBack() {
    when(mediator.isSearchFinished()).thenReturn(true);
    TestSearchFragment fragment = launchWithHiddenSearchBox();
    fragment.requireView().findViewById(R.id.view_search_progress_button_cancel).performClick();
    assertSearchBoxVisible(fragment);
  }

  /** Promotions come from here instead of the server. */
  public static class TestSearchFragment extends SearchFragment {
    static volatile List<Slide> slidesFromServer = Collections.emptyList();
    static volatile int loads;

    /** Background work runs where the test's mocks are, and never touches the network. */
    @Override
    void postInBackground(SystemUtils.HandlerThreadName thread, Runnable task) {
      task.run();
    }

    @Override
    List<Slide> loadSlidesInBackground() {
      loads++;
      return slidesFromServer;
    }
  }
}
