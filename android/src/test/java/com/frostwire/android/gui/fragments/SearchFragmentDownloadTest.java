/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.os.Looper;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.SearchMediator;
import com.frostwire.android.gui.dialogs.NewTransferDialog;
import com.frostwire.android.gui.transfers.HttpSlideSearchResult;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.frostclick.Slide;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SearchResult;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.engines.SearchEngineID;
import java.lang.ref.WeakReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Starting a download from the search screen: from a promotion, with or without the dialog. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class SearchFragmentDownloadTest {

  /**
   * A result the test holds strongly, so the garbage collector can not clear a weak reference to
   * it.
   */
  private HttpSlideSearchResult heldResult;

  private MockedStatic<SearchMediator> mediators;
  private MockedStatic<ConfigurationManager> configurations;
  private MockedStatic<TransferManager> transferManagers;
  private MockedStatic<AndroidSearchEngines> engines;
  private MockedStatic<AndroidRelayStack> stacks;
  private MockedStatic<SystemUtils> system;
  private SearchMediator mediator;
  private ConfigurationManager configuration;
  private TransferManager transferManager;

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
    system = mockStatic(SystemUtils.class, CALLS_REAL_METHODS);
    mediators.when(SearchMediator::instance).thenReturn(mediator);
    configurations.when(ConfigurationManager::instance).thenReturn(configuration);
    transferManagers.when(TransferManager::instance).thenReturn(transferManager);
    engines
        .when(() -> AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID))
        .thenReturn(mock(SearchEngine.class));
    when(configuration.getLastMediaTypeFilter()).thenReturn((int) Constants.FILE_TYPE_AUDIO);
    // the download runs where the mocks are
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            i -> {
              ((Runnable) i.getArgument(1)).run();
              return null;
            });
    system
        .when(() -> SystemUtils.postToUIThreadAtFront(any(Runnable.class)))
        .thenAnswer(
            i -> {
              ((Runnable) i.getArgument(0)).run();
              return null;
            });
  }

  @After
  public void tearDown() {
    system.close();
    mediators.close();
    configurations.close();
    transferManagers.close();
    stacks.close();
    engines.close();
  }

  private SearchFragmentTest.TestSearchFragment launch() {
    SearchFragmentTest.TestSearchFragment fragment = new SearchFragmentTest.TestSearchFragment();
    SearchFragmentTest.TestSearchFragment.slidesFromServer = java.util.Collections.emptyList();
    FragmentTestHost.launch(fragment);
    return fragment;
  }

  private static Slide httpSlide() {
    Slide slide = new Slide();
    slide.method = Slide.DOWNLOAD_METHOD_HTTP;
    slide.title = "Free album";
    slide.httpDownloadURL = "https://example.com/album.zip";
    return slide;
  }

  @Test
  public void aWebPromotionIsDownloadedRightAwayWhenTheNewTransferDialogIsOff() {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG))
        .thenReturn(false);
    SearchFragmentTest.TestSearchFragment fragment = launch();

    fragment.startPromotionDownload(httpSlide());
    shadowOf(Looper.getMainLooper()).idle();

    ArgumentCaptor<SearchResult> downloaded = ArgumentCaptor.forClass(SearchResult.class);
    verify(transferManager).download(downloaded.capture());
    assertEquals("Free album", downloaded.getValue().getDisplayName());
  }

  @Test
  public void aWebPromotionAsksFirstWhenTheNewTransferDialogIsOn() {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG))
        .thenReturn(true);
    SearchFragmentTest.TestSearchFragment fragment = launch();

    fragment.startPromotionDownload(httpSlide());
    shadowOf(Looper.getMainLooper()).idle();

    assertNotNull(fragment.getChildFragmentManager().findFragmentByTag(NewTransferDialog.TAG));
    verify(transferManager, never()).download(any());
  }

  @Test
  public void confirmingTheNewTransferDialogStartsTheDownloadAndMarksTheResultOpened() {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG))
        .thenReturn(true);
    SearchFragmentTest.TestSearchFragment fragment = launch();
    // The dialog only holds its result weakly, and the garbage collector may clear it before the
    // click on a busy runner (a flaky failure on CI): the test holds the result itself.
    heldResult = new HttpSlideSearchResult(httpSlide());
    NewTransferDialog.srRef = new WeakReference<>(heldResult);

    fragment.onDialogClick(NewTransferDialog.TAG, Dialog.BUTTON_POSITIVE);
    shadowOf(Looper.getMainLooper()).idle();

    verify(transferManager).download(heldResult);
    verify(mediator).markOpened(eq(heldResult), any());
  }

  /**
   * The result is only weakly held while the dialog is open, and the garbage collector can clear it
   * at any time. onDialogClick used to check it and then read it twice, so a clear in between
   * started the download, or marked as opened, a null (a flaky failure of the test above on CI). It
   * reads the reference once now: this reference hands the result out one time and then behaves as
   * if it was cleared.
   */
  @Test
  public void aWeaklyHeldResultIsReadOnceWhenTheNewTransferDialogIsConfirmed() {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG))
        .thenReturn(true);
    SearchFragmentTest.TestSearchFragment fragment = launch();
    // held by the test: a result that only the dialog's weak reference holds can be collected
    // before it is read (the first version of this test failed that way on CI)
    heldResult = new HttpSlideSearchResult(httpSlide());
    final FileSearchResult result = heldResult;
    NewTransferDialog.srRef =
        new WeakReference<FileSearchResult>(result) {
          private boolean handedOut;

          @Override
          public FileSearchResult get() {
            if (handedOut) {
              return null;
            }
            handedOut = true;
            return result;
          }
        };

    fragment.onDialogClick(NewTransferDialog.TAG, Dialog.BUTTON_POSITIVE);
    shadowOf(Looper.getMainLooper()).idle();

    verify(transferManager).download(result);
    verify(mediator).markOpened(eq(result), any());
  }

  @Test
  public void decliningTheNewTransferDialogOrOtherDialogsStartsNothing() {
    SearchFragmentTest.TestSearchFragment fragment = launch();

    fragment.onDialogClick(NewTransferDialog.TAG, Dialog.BUTTON_NEGATIVE);
    fragment.onDialogClick("some other dialog", Dialog.BUTTON_POSITIVE);
    shadowOf(Looper.getMainLooper()).idle();

    verify(transferManager, never()).download(any());
  }

  @Test
  public void aTorrentPromotionStartsTheTorrentWithoutTheDialog() {
    when(configuration.getBoolean(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG))
        .thenReturn(true);
    SearchFragmentTest.TestSearchFragment fragment = launch();
    Slide slide = new Slide();
    slide.method = Slide.DOWNLOAD_METHOD_TORRENT;
    slide.title = "Free torrent";
    slide.torrent = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567";

    fragment.startPromotionDownload(slide);
    shadowOf(Looper.getMainLooper()).idle();

    verify(transferManager).downloadTorrent(eq(slide.torrent), any(), eq("Free torrent"), isNull());
    assertNull(fragment.getChildFragmentManager().findFragmentByTag(NewTransferDialog.TAG));
  }

  @Test
  public void aPromotionWithAnUnknownMethodAndNoPageDoesNothing() {
    SearchFragmentTest.TestSearchFragment fragment = launch();
    Slide slide = new Slide();
    slide.method = 99;

    fragment.startPromotionDownload(slide);

    verify(transferManager, never()).download(any());
    verify(transferManager, never()).downloadTorrent(anyString(), any());
  }
}
