/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.frostwire.android.R;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.libtorrent.FakeTorrentHandle;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TorrentBuilder;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.transfers.TransferItem;
import com.frostwire.transfers.TransferState;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TransferDetailFilesFragmentTest {
  private static final String HASH = "0123456789abcdef0123456789abcdef01234567";
  private static final String OTHER_HASH = "89abcdef0123456789abcdef0123456789abcdef";

  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  private MockedStatic<SystemUtils> utils;
  private int openJobs;

  @Before
  public void setUp() {
    utils = mockStatic(SystemUtils.class, CALLS_REAL_METHODS);
    // background work (including the files' rows') runs right away, except the downloader's: the
    // tab base class looks the torrent handle up there, which needs libtorrent
    utils
        .when(() -> SystemUtils.postToHandler(any(), any()))
        .thenAnswer(
            invocation -> {
              if (invocation.getArgument(0) != SystemUtils.HandlerThreadName.DOWNLOADER) {
                ((Runnable) invocation.getArgument(1)).run();
              }
              openJobs++;
              return null;
            });
    allowBackgroundWorkOnTheTestThread(utils);
  }

  // (the background half of the rows runs on the test thread, which is the UI thread)
  private static void allowBackgroundWorkOnTheTestThread(MockedStatic<SystemUtils> utils) {
    utils
        .when(() -> SystemUtils.ensureBackgroundThreadOrCrash(any(String.class)))
        .thenAnswer(invocation -> null);
  }

  @After
  public void tearDown() {
    utils.close();
  }

  private static TransferItem item(String name, int progress, boolean complete) {
    TransferItem item = mock(TransferItem.class);
    when(item.getName()).thenReturn(name);
    when(item.getFile()).thenReturn(new File("/storage/downloads/" + name));
    when(item.getSize()).thenReturn(2048L);
    when(item.getDownloaded()).thenReturn(1024L);
    when(item.getProgress()).thenReturn(progress);
    when(item.isComplete()).thenReturn(complete);
    return item;
  }

  private static UIBittorrentDownload download(String hash, List<TransferItem> items) {
    UIBittorrentDownload d = mock(UIBittorrentDownload.class);
    when(d.getInfoHash()).thenReturn(hash);
    when(d.getDisplayName()).thenReturn("A Torrent");
    when(d.getState()).thenReturn(TransferState.DOWNLOADING);
    when(d.getSize()).thenReturn(4096L);
    when(d.getItems()).thenReturn(items);
    return d;
  }

  private static RecyclerView recycler(TransferDetailFilesFragment f) {
    return f.requireView().findViewById(R.id.fragment_transfer_detail_files_recycler_view);
  }

  private static String text(TransferDetailFilesFragment f, int id) {
    return ((TextView) f.requireView().findViewById(id)).getText().toString();
  }

  private static void layout(RecyclerView list) {
    list.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
    list.layout(0, 0, 1080, 4000);
  }

  private static TransferDetailFilesFragment launch() {
    TransferDetailFilesFragment fragment = new TransferDetailFilesFragment();
    FragmentTestHost.launch(fragment);
    return fragment;
  }

  private static int count(TransferDetailFilesFragment f) {
    RecyclerView.Adapter<?> adapter = recycler(f).getAdapter();
    return adapter == null ? -1 : adapter.getItemCount();
  }

  @Test
  public void aFreshTabHasNoFiles() {
    TransferDetailFilesFragment fragment = launch();
    assertEquals("", text(fragment, R.id.fragment_transfer_detail_files_file_number));
    assertEquals("", text(fragment, R.id.fragment_transfer_detail_files_size_all));
    // and nothing to refresh
    fragment.onTime();
    assertEquals(-1, count(fragment));
  }

  @Test
  public void bindingATransferLoadsItsFilesSortedByProgress() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("low.mp3", 10, false));
    items.add(item("done.pdf", 100, true));
    items.add(item("mid.txt", 50, false));
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 3);

    assertEquals(3, count(fragment));
    assertEquals(
        fragment.getString(R.string.n_files, 3),
        text(fragment, R.id.fragment_transfer_detail_files_file_number));
    assertEquals(
        UIUtils.getBytesInHuman(4096),
        text(fragment, R.id.fragment_transfer_detail_files_size_all));

    // the rows show the most progressed file first
    layout(recycler(fragment));
    assertEquals(3, recycler(fragment).getChildCount());
    View first = recycler(fragment).getChildAt(0);
    assertEquals(
        "done.pdf",
        ((TextView) first.findViewById(R.id.fragment_transfer_detail_files_file_name))
            .getText()
            .toString());
  }

  /**
   * The rows showed the progress of the moment the tab opened until they were scrolled away and
   * back.
   */
  @Test
  public void aTimerTickShowsTheNewProgressAskingOnce() throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent("a.txt", "b.txt", "c.txt"));
    setProgress(handle, 100, 1000, 500);
    TransferDetailFilesFragment fragment = launch();
    List<TransferItem> items = itemsOf(handle);
    UIBittorrentDownload d = download(HASH, items);
    when(d.peekItems()).thenReturn(items);
    open(fragment, d);
    assertEquals(Arrays.asList("b.txt 100%", "c.txt 50%", "a.txt 10%"), rows(fragment));
    int reads = handle.progressReads.get();

    // a.txt is now ahead of c.txt, but the rows stay where they are
    setProgress(handle, 1000, 1000, 600);
    fragment.onTime();
    FragmentTestHost.settleUntil(
        () -> {
          layout(recycler(fragment));
          return rows(fragment).contains("c.txt 60%");
        });

    assertEquals(Arrays.asList("b.txt 100%", "c.txt 60%", "a.txt 100%"), rows(fragment));
    assertEquals("one question for all files", reads + 1, handle.progressReads.get());
    View play =
        recycler(fragment)
            .getChildAt(2)
            .findViewById(R.id.fragment_transfer_detail_files_file_play_icon);
    assertEquals("a.txt arrived and can be opened", View.VISIBLE, play.getVisibility());
  }

  /** With thousands of files, one question for each took seconds. */
  @Test
  public void openingTheTabAsksForTheProgressOnce() throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent("a.txt", "b.txt", "c.txt"));
    TransferDetailFilesFragment fragment = launch();
    open(fragment, download(HASH, itemsOf(handle)));
    assertEquals(1, handle.progressReads.get());
  }

  /** The transfer makes a new list of the same files, for one when a tab is closed. */
  @Test
  public void theRowsKeepTheirPlacesInANewListOfTheSameFiles() throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent("a.txt", "b.txt", "c.txt"));
    setProgress(handle, 100, 1000, 500);
    // not stubbed again later: the open tab calls the mock from another thread
    AtomicReference<List<TransferItem>> cached = new AtomicReference<>(itemsOf(handle));
    UIBittorrentDownload d = download(HASH, cached.get());
    when(d.getItems()).thenAnswer(call -> cached.get());
    TransferDetailFilesFragment fragment = launch();
    open(fragment, d);

    setProgress(handle, 900, 1000, 500);
    cached.set(itemsOf(handle));
    fragment.onTime();
    FragmentTestHost.settleUntil(
        () -> {
          layout(recycler(fragment));
          return rows(fragment).contains("a.txt 90%");
        });

    assertEquals(Arrays.asList("b.txt 100%", "c.txt 50%", "a.txt 90%"), rows(fragment));
  }

  @Test
  public void filesReadForAnotherWrapperOfTheTransferAreShown() throws Exception {
    FakeTorrentHandle handle = new FakeTorrentHandle(torrent("a.txt", "b.txt", "c.txt"));
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, itemsOf(handle)));
    // before the files that were read reach the screen
    fragment.bindToTransfer(download(HASH, itemsOf(handle)));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 3);
    assertEquals(3, count(fragment));
  }

  private static void open(TransferDetailFilesFragment fragment, UIBittorrentDownload d)
      throws Exception {
    fragment.bindToTransfer(d);
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 3);
    layout(recycler(fragment));
    shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void aTorrentThatCannotBeReadIsAskedAgain() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("a.txt", 10, false));
    UIBittorrentDownload d = download(HASH, items);
    when(d.getItems()).thenThrow(new IllegalStateException("handle gone")).thenReturn(items);
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(d);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(-1, count(fragment));

    fragment.onTime();
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 1);
    assertEquals(1, count(fragment));
  }

  private TorrentInfo torrent(String... names) throws Exception {
    File folder = tmp.newFolder("album");
    for (String name : names) {
      Files.write(new File(folder, name).toPath(), new byte[1000]);
    }
    return TorrentInfo.bdecode(
        new TorrentBuilder()
            .path(folder)
            .flags(TorrentBuilder.V1_ONLY)
            .generate()
            .entry()
            .bencode());
  }

  private List<TransferItem> itemsOf(FakeTorrentHandle handle) {
    TorrentHandle th = new TorrentHandle(handle);
    FileStorage files = handle.metadata.files();
    List<TransferItem> items = new ArrayList<>();
    for (int i = 0; i < files.numFiles(); i++) {
      items.add(
          new BTDownloadItem(th, i, files.filePath(i), files.fileSize(i), null, tmp.getRoot()));
    }
    return items;
  }

  /** The torrent lists its files in the folder's order, which is not always by name. */
  private static void setProgress(FakeTorrentHandle handle, long a, long b, long c) {
    for (int i = 0; i < handle.progress.length; i++) {
      String path = handle.metadata.files().filePath(i);
      handle.progress[i] = path.endsWith("a.txt") ? a : path.endsWith("b.txt") ? b : c;
    }
  }

  private static List<String> rows(TransferDetailFilesFragment fragment) {
    List<String> rows = new ArrayList<>();
    for (int i = 0; i < recycler(fragment).getChildCount(); i++) {
      View row = recycler(fragment).getChildAt(i);
      TextView name = row.findViewById(R.id.fragment_transfer_detail_files_file_name);
      TextView percent = row.findViewById(R.id.fragment_transfer_detail_files_file_percentage);
      rows.add(name.getText() + " " + percent.getText());
    }
    return rows;
  }

  @Test
  public void recyclingACompleteRowClearsThePlayableFile() throws Exception {
    TransferDetailFilesFragment fragment = launch();
    List<TransferItem> items = new ArrayList<>();
    items.add(item("done.pdf", 100, true));
    items.add(item("partial.pdf", 10, false));
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 2);
    RecyclerView list = recycler(fragment);
    RecyclerView.Adapter<?> adapter = list.getAdapter();
    checkRebind(list, adapter);
  }

  private <T extends RecyclerView.ViewHolder> void checkRebind(
      RecyclerView list, RecyclerView.Adapter<T> adapter) {
    T holder = adapter.onCreateViewHolder(list, adapter.getItemViewType(0));
    adapter.onBindViewHolder(holder, 0);
    shadowOf(Looper.getMainLooper()).idle();
    View play = holder.itemView.findViewById(R.id.fragment_transfer_detail_files_file_play_icon);
    assertEquals(View.VISIBLE, play.getVisibility());
    adapter.onBindViewHolder(holder, 1);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(View.GONE, play.getVisibility());
    int before = openJobs;
    play.performClick();
    assertEquals(before, openJobs);
  }

  @Test
  public void aRowShowsItsProgressAndSize() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("half.txt", 50, false));
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 1);
    layout(recycler(fragment));
    shadowOf(Looper.getMainLooper()).idle();

    View row = recycler(fragment).getChildAt(0);
    assertEquals(
        "50%",
        ((TextView) row.findViewById(R.id.fragment_transfer_detail_files_file_percentage))
            .getText()
            .toString());
    assertEquals(
        UIUtils.getBytesInHuman(1024) + "/" + UIUtils.getBytesInHuman(2048),
        ((TextView) row.findViewById(R.id.fragment_transfer_detail_files_file_download_size))
            .getText()
            .toString());
    assertEquals(
        50,
        ((ProgressBar) row.findViewById(R.id.fragment_transfer_detail_files_file_progressbar))
            .getProgress());
    // not complete and with no bytes to preview: no play button
    assertEquals(
        View.GONE,
        row.findViewById(R.id.fragment_transfer_detail_files_file_play_icon).getVisibility());
  }

  @Test
  public void aCompleteFileOffersToOpenItAndTapsOpenIt() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("report.pdf", 100, true));
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 1);
    layout(recycler(fragment));
    shadowOf(Looper.getMainLooper()).idle();

    View play =
        recycler(fragment)
            .getChildAt(0)
            .findViewById(R.id.fragment_transfer_detail_files_file_play_icon);
    assertEquals(View.VISIBLE, play.getVisibility());
    int before = openJobs;
    // Binding already checked completion on the worker. A second check blocks on fileProgress.
    clearInvocations(items.get(0));
    play.performClick();
    verify(items.get(0), never()).isComplete();
    shadowOf(Looper.getMainLooper()).idle();
    // a tap posts one job to open the file
    assertEquals(before + 1, openJobs);
  }

  @Test
  public void aTimerTickWithNewItemsReplacesTheList() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("a.txt", 10, false));
    AtomicReference<List<TransferItem>> cached = new AtomicReference<>(items);
    UIBittorrentDownload d = download(HASH, items);
    when(d.getItems()).thenAnswer(call -> cached.get());
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(d);
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 1);

    // the same transfer, now cached with one more file
    List<TransferItem> more = new ArrayList<>(items);
    more.add(item("b.txt", 20, false));
    cached.set(more);
    fragment.onTime();
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 2);
    assertEquals(2, count(fragment));
    assertEquals(
        fragment.getString(R.string.n_files, 2),
        text(fragment, R.id.fragment_transfer_detail_files_file_number));
  }

  @Test
  public void anotherTransferStartsAFreshList() throws Exception {
    List<TransferItem> first = new ArrayList<>();
    first.add(item("a.txt", 10, false));
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, first));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 1);

    List<TransferItem> second = new ArrayList<>();
    second.add(item("x.txt", 1, false));
    second.add(item("y.txt", 2, false));
    second.add(item("z.txt", 3, false));
    fragment.bindToTransfer(download(OTHER_HASH, second));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 3);
    assertEquals(3, count(fragment));
  }

  @Test
  public void aHugeTorrentListsOnlyItsFirstPageAtFirst() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    for (int i = 0; i < 1200; i++) {
      items.add(item("file" + i + ".txt", i % 100, false));
    }
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 500);
    assertEquals(500, count(fragment));
    // the count line still says how many files the torrent has
    assertEquals(
        fragment.getString(R.string.n_files, 1200),
        text(fragment, R.id.fragment_transfer_detail_files_file_number));
  }

  /**
   * Scrolling to the end of the first page asked for the next one, but the request was dropped (it
   * checked a flag the request had just set), so torrents with 1000+ files stopped at 500.
   */
  @Test
  public void scrollingToTheEndOfAHugeTorrentsFirstPageLoadsTheNext() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    for (int i = 0; i < 1200; i++) {
      items.add(item("file" + i + ".txt", i % 100, false));
    }
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 500);

    recycler(fragment).scrollToPosition(499);
    layout(recycler(fragment));
    FragmentTestHost.settleUntil(() -> count(fragment) > 500);

    assertTrue("only the first page was loaded", count(fragment) > 500);
    assertTrue(count(fragment) <= 1200);
  }

  /**
   * The list used to be wrap_content inside a NestedScrollView: a layout pass bound every row, the
   * rows near the end of the page asked for the next one, and a large torrent loaded all of its
   * pages at once. With a real layout pass the list now binds only the rows on screen and stays at
   * its first page until the user scrolls.
   */
  @Test
  public void aLayoutPassOfAHugeTorrentDoesNotLoadTheRestOfItsPages() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    for (int i = 0; i < 1200; i++) {
      items.add(item("file" + i + ".txt", i % 100, false));
    }
    TransferDetailFilesFragment fragment = launch();
    fragment.bindToTransfer(download(HASH, items));
    FragmentTestHost.settleUntil(() -> count(fragment) >= 500);
    View root = fragment.requireView();
    for (int pass = 0; pass < 30; pass++) {
      root.measure(
          View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
      root.layout(0, 0, 1080, 1920);
      shadowOf(Looper.getMainLooper()).idle();
      Thread.sleep(10);
    }
    assertEquals(500, count(fragment));
    assertTrue(
        "only the rows on screen are bound",
        recycler(fragment).getChildCount() < 100 && recycler(fragment).getChildCount() > 0);
  }

  private static View firstRow(TransferDetailFilesFragment fragment, List<TransferItem> items)
      throws Exception {
    fragment.bindToTransfer(download(HASH, items));
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == items.size());
    layout(recycler(fragment));
    shadowOf(Looper.getMainLooper()).idle();
    return recycler(fragment).getChildAt(0);
  }

  /** Opening the file is the only thing to do with it, so a tap anywhere on its row does it. */
  @Test
  public void tappingACompleteFilesRowOpensIt() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("report.pdf", 100, true));
    File file = items.get(0).getFile();
    View row = firstRow(launch(), items);
    try (MockedStatic<UIUtils> ui = mockStatic(UIUtils.class, CALLS_REAL_METHODS)) {
      ui.when(() -> UIUtils.openFile(any(Context.class), any(File.class))).thenReturn(true);
      row.performClick();
      shadowOf(Looper.getMainLooper()).idle();
      ui.verify(() -> UIUtils.openFile(any(Context.class), eq(file)));
    }
  }

  /**
   * A file that was deleted from the phone (or never written) cannot be opened: the tap says so
   * instead of doing nothing.
   */
  @Test
  public void tappingARowWhoseFileIsGoneSaysSo() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("gone.webm", 0, false));
    TransferDetailFilesFragment fragment = launch();
    View row = firstRow(fragment, items);
    row.performClick();
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(
        fragment.getString(R.string.cant_open_file_does_not_exist, "gone.webm"),
        ShadowToast.getTextOfLatestToast());
  }

  /** The file type icon was tinted the dimmer icon gray (#B1B1B1 on black in dark mode). */
  @Test
  @Config(qualifiers = "night")
  public void theFileIconIsAsBrightAsTheFileNameInDarkMode() throws Exception {
    List<TransferItem> items = new ArrayList<>();
    items.add(item("set.webm", 0, false));
    TransferDetailFilesFragment fragment = launch();
    View row = firstRow(fragment, items);
    ImageView icon = row.findViewById(R.id.fragment_transfer_detail_files_file_type_icon);
    TextView name = row.findViewById(R.id.fragment_transfer_detail_files_file_name);
    int expected = ContextCompat.getColor(fragment.requireContext(), R.color.app_text_primary);
    assertEquals(0xFFF2F2F2, expected);
    assertEquals(expected, name.getCurrentTextColor());
    assertEquals(expected, ImageViewCompat.getImageTintList(icon).getDefaultColor());
  }
}
