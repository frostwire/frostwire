/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo.ui.fragments;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.content.Intent;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.fragment.app.DialogFragment;
import com.andrew.apollo.ApolloServiceFixture;
import com.andrew.apollo.FakeMediaStore;
import com.andrew.apollo.adapters.SongAdapter;
import com.andrew.apollo.model.Song;
import com.andrew.apollo.ui.ApolloUiTestSupport;
import com.andrew.apollo.ui.FakeMediaProvider;
import com.andrew.apollo.ui.activities.AudioPlayerActivity;
import com.andrew.apollo.ui.fragments.profile.ApolloFragment;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;
import com.frostwire.android.gui.adapters.menu.CreateNewPlaylistMenuAction;
import com.frostwire.android.util.SystemUtils;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config.*;
import org.robolectric.shadows.ShadowToast;

/**
 * The play queue shown under the now-playing screen: a list whose rows can be tapped, dragged to a
 * new place, removed, saved as a playlist or cleared. The queue loader reads the service's queue on
 * its own thread, so the rows are put into the adapter directly.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34, application = Application.class)
public class QueueFragmentTest {

  @org.junit.Rule
  public final com.andrew.apollo.ui.ApolloUiTestSupport.CleanAppMessages cleanAppMessages =
      new com.andrew.apollo.ui.ApolloUiTestSupport.CleanAppMessages();

  private MockedStatic<MusicUtils> music;
  private final List<String> calls = new CopyOnWriteArrayList<>();

  @Before
  public void setUp() {
    ApolloUiTestSupport.installAll();
    FakeMediaProvider.install();
    music = ApolloUiTestSupport.mockMusicUtils(calls);
    music.when(MusicUtils::isStopped).thenReturn(false);
    music.when(MusicUtils::getQueue).thenReturn(new long[] {1, 2, 3});
  }

  @After
  public void tearDown() {
    music.closeOnDemand();
  }

  private QueueFragment queue(AudioPlayerActivity[] holder) {
    AudioPlayerActivity activity =
        Robolectric.buildActivity(AudioPlayerActivity.class, new Intent()).setup().get();
    ApolloUiTestSupport.settle();
    holder[0] = activity;
    QueueFragment fragment = activity.findFragment(QueueFragment.class);
    assertNotNull(fragment);
    List<Song> songs = new ArrayList<>();
    for (int i = 1; i <= 3; i++) {
      songs.add(new Song(i, "Song " + i, "Artist", "Album", 180));
    }
    fragment.getAdapter().unload();
    fragment.getAdapter().setDataList(songs);
    for (Song song : songs) {
      fragment.getAdapter().add(song);
    }
    fragment.getAdapter().notifyDataSetChanged();
    return fragment;
  }

  private QueueFragment queue() {
    return queue(new AudioPlayerActivity[1]);
  }

  @Test
  public void tappingARowMovesThePlaybackToIt() {
    QueueFragment queue = queue();

    queue.onItemClick(null, null, 2, 3);

    assertTrue(calls.toString(), calls.contains("setQueuePosition[2 3]"));
  }

  @Test
  public void removingARowDropsItFromTheQueue() {
    QueueFragment queue = queue();

    queue.remove(1);

    assertTrue(calls.toString(), calls.contains("removeQueueItem[1 2]"));
    assertEquals(-1, queue.getAdapter().getPosition(new Song(2, "Song 2", "Artist", "Album", 180)));
  }

  /** Other apps' files all have the id -1, and the same song can be queued twice. */
  @Test
  public void rowsWithTheSameIdAreToldApartByTheirPosition() {
    QueueFragment queue = queue();
    SongAdapter adapter = queue.getAdapter();
    Song song = new Song(1, "Song 1", "Artist", "Album", 180);
    Song file = new Song(-1, "a.mp3", null, null, 0);
    Song sameName = new Song(-1, "a.mp3", null, null, 0);
    file.mInMediaStore = sameName.mInMediaStore = false;
    List<Song> rows = List.of(song, file, song, sameName);
    adapter.unload();
    adapter.setDataList(rows);
    adapter.addAll(rows);
    assertEquals("also without a duration", 4, adapter.getCount());
    music.when(MusicUtils::getQueuePosition).thenReturn(3);

    int playing = colorOf(adapter, 3);
    assertNotEquals("only the file that plays", playing, colorOf(adapter, 1));
    assertEquals("no duration", "", textOf(adapter, 1, R.id.line_one_right));
    music.when(MusicUtils::getCurrentAudioId).thenReturn(1L);
    music.when(MusicUtils::getQueuePosition).thenReturn(2);
    assertEquals(playing, colorOf(adapter, 2));
    assertNotEquals("not the other copy of the song", playing, colorOf(adapter, 0));

    queue.drop(3, 0);
    assertSame(sameName, adapter.getItem(0));
    assertSame(file, adapter.getItem(2));
    queue.remove(3);
    assertTrue(calls.toString(), calls.contains("removeQueueItem[3 1]"));
    assertEquals(3, adapter.getCount());
    assertSame("the other copy stays", song, adapter.getItem(1));
  }

  private static TextView text(SongAdapter adapter, int row, int id) {
    return adapter.getView(row, null, new FrameLayout(adapter.getContext())).findViewById(id);
  }

  private static int colorOf(SongAdapter adapter, int row) {
    return text(adapter, row, R.id.line_one).getCurrentTextColor();
  }

  private static String textOf(SongAdapter adapter, int row, int id) {
    return text(adapter, row, id).getText().toString();
  }

  @Test
  public void aSongMediaStoreDoesNotHaveHasNoMenuOrDuration() {
    QueueFragment queue = queue();
    SongAdapter adapter = queue.getAdapter();
    Song file = new Song(-1, "a.mp3", null, null, 0);
    file.mInMediaStore = false;
    ApolloUiTestSupport.settle(); // the queue loader fills the same adapter
    adapter.setDataList(List.of(new Song(1, "Song 1", "Artist", "Album", 180), file));
    ContextMenu menu = mock(ContextMenu.class, RETURNS_DEEP_STUBS);
    View row = adapter.getView(1, null, new FrameLayout(adapter.getContext()));

    assertEquals("", row.<TextView>findViewById(R.id.line_one_right).getText().toString());

    queue.onCreateContextMenu(menu, row, new AdapterView.AdapterContextMenuInfo(row, 1, -1));
    verify(menu, never()).add(anyInt(), anyInt(), anyInt(), anyString());
    queue.onCreateContextMenu(menu, row, new AdapterView.AdapterContextMenuInfo(row, 0, 1));
    verify(menu, atLeastOnce()).add(anyInt(), anyInt(), anyInt(), anyString());
  }

  /** Each swipe rebuilt the text of all the rows, on the main thread (GitHub #1705). */
  @Test
  public void editingOneRowOfALongQueueDoesNotVisitTheOthers() throws Exception {
    QueueFragment queue = queue();
    AtomicInteger visits = new AtomicInteger();
    SongAdapter counting =
        new SongAdapter(queue.getActivity(), R.layout.edit_track_list_item) {
          @Override
          public Song getItem(int position) {
            visits.incrementAndGet();
            return super.getItem(position);
          }
        };
    List<Song> songs = new ArrayList<>();
    for (int i = 0; i < 5_000; i++) {
      songs.add(new Song(i, "Song " + i, "Artist", "Album", 180));
    }
    counting.setDataList(songs);
    counting.addAll(songs);
    Field adapter = ApolloFragment.class.getDeclaredField("mAdapter");
    adapter.setAccessible(true);
    adapter.set(queue, counting);

    visits.set(0);
    queue.remove(100);
    assertTrue("removing: " + visits, visits.get() < 10);
    assertEquals(4_999, counting.getCount());
    assertEquals("Song 101", counting.getItem(100).mSongName);

    visits.set(0);
    queue.drop(10, 20);
    assertTrue("moving: " + visits, visits.get() < 10);
    assertEquals("Song 10", counting.getItem(20).mSongName);

    visits.set(0);
    counting.removeItemsById(new long[] {500});
    assertTrue("deleting: " + visits, visits.get() < 10);
    assertEquals(4_998, counting.getCount());
  }

  @Test
  public void draggingARowMovesItInTheQueue() {
    QueueFragment queue = queue();

    queue.drop(0, 2);

    assertTrue(calls.toString(), calls.contains("moveQueueItem[0 2 1]"));
    assertEquals("Song 1", queue.getAdapter().getItem(2).mSongName);
  }

  @Test
  public void droppingPastTheEndLandsOnTheLastRow() {
    QueueFragment queue = queue();

    queue.drop(0, 10);

    assertTrue(calls.toString(), calls.contains("moveQueueItem[0 2 1]"));
  }

  @Test
  public void droppingARowWhereItWasChangesNothing() {
    QueueFragment queue = queue();

    queue.drop(1, 1);

    assertFalse(calls.toString(), calls.stream().anyMatch(c -> c.startsWith("moveQueueItem")));
  }

  @Test
  public void draggingFastNearTheEdgeScrollsAtOnce() {
    QueueFragment queue = queue();

    assertEquals(0.0f, queue.getSpeed(0f, 0), 0.001f);
    assertTrue(queue.getSpeed(0.5f, 0) > 0f);
    assertTrue(queue.getSpeed(0.9f, 0) > queue.getSpeed(0.5f, 0));
  }

  @Test
  public void theMenuClearsTheQueue() {
    AudioPlayerActivity[] holder = new AudioPlayerActivity[1];
    queue(holder);
    AudioPlayerActivity activity = holder[0];
    Menu menu = new MenuBuilder(activity);
    activity.onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu);

    MenuItem clear = menu.findItem(R.id.menu_player_clear_queue);
    assertNotNull(clear);
    assertTrue(activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, clear));

    assertTrue(calls.toString(), calls.contains("clearQueue[]"));
  }

  @Test
  public void theMenuSavesTheQueueAsAPlaylist() {
    AudioPlayerActivity[] holder = new AudioPlayerActivity[1];
    QueueFragment queue = queue(holder);
    AudioPlayerActivity activity = holder[0];
    Menu menu = new MenuBuilder(activity);
    activity.onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu);

    MenuItem save = menu.findItem(R.id.menu_player_save_queue);
    assertNotNull(save);
    assertTrue(activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, save));
    ApolloUiTestSupport.settle();

    assertTrue(queue.isAdded());
  }

  /** It offered to make a playlist, which was then empty. */
  @Test
  public void savingTheQueueWhenMediaStoreDoesNotAnswerMakesNoPlaylist() throws Exception {
    // the queue is read on another thread, where MusicUtils is not a mock
    ApolloServiceFixture fixture = ApolloServiceFixture.start();
    try {
      fixture.service.open(new long[] {2}, 0);
      saveWithAndWithoutMediaStore();
    } finally {
      fixture.stop();
      ApolloServiceFixture.noService();
    }
  }

  /** GitHub #1753: the queue was read later, on another thread. */
  @Test
  public void savingTheQueueSavesItAsItWasWhenTapped() throws Exception {
    ApolloServiceFixture fixture = ApolloServiceFixture.start();
    CountDownLatch busy = new CountDownLatch(1);
    try {
      fixture.service.open(new long[] {1, 2}, 0);
      AudioPlayerActivity[] holder = new AudioPlayerActivity[1];
      QueueFragment queue = queue(holder);
      Menu menu = new MenuBuilder(holder[0]);
      holder[0].onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu);
      FakeMediaStore.install();
      FakeMediaStore.onQuery =
          (u, p, s, a, o) ->
              FakeMediaStore.cursor(
                  p,
                  FakeMediaStore.row("_id", 1L),
                  FakeMediaStore.row("_id", 2L),
                  FakeMediaStore.row("_id", 3L));
      music.closeOnDemand(); // the queue is the service's from here on
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC,
          () -> {
            try {
              busy.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
              Thread.currentThread().interrupt();
            }
          });

      holder[0].onMenuItemSelected(
          Window.FEATURE_OPTIONS_PANEL, menu.findItem(R.id.menu_player_save_queue));
      fixture.service.open(new long[] {3}, 0);
      busy.countDown();
      settleWithBackground();

      assertArrayEquals(new long[] {3}, MusicUtils.getQueue());
      assertArrayEquals(
          new long[] {1, 2}, playlistDialog(queue).getArguments().getLongArray("file_descriptors"));
    } finally {
      busy.countDown();
      fixture.stop();
      ApolloServiceFixture.noService();
    }
  }

  private static void settleWithBackground() throws InterruptedException {
    CountDownLatch done = new CountDownLatch(1);
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, done::countDown);
    assertTrue(done.await(10, TimeUnit.SECONDS));
    ApolloUiTestSupport.settle();
  }

  private void saveWithAndWithoutMediaStore() throws Exception {
    AudioPlayerActivity[] holder = new AudioPlayerActivity[1];
    QueueFragment queue = queue(holder);
    AudioPlayerActivity activity = holder[0];
    Menu menu = new MenuBuilder(activity);
    activity.onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu);
    MenuItem save = menu.findItem(R.id.menu_player_save_queue);

    FakeMediaStore.install();
    FakeMediaStore.onQuery =
        (u, p, s, a, o) -> FakeMediaStore.cursor(p, FakeMediaStore.row("_id", 2L));
    activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, save);
    settleWithBackground();
    assertNotNull("it asks for a name", playlistDialog(queue));
    playlistDialog(queue).dismissNow();
    ShadowToast.reset();

    FakeMediaStore.onQuery = (u, p, s, a, o) -> null;
    activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, save);
    settleWithBackground();

    assertNull(playlistDialog(queue));
    assertEquals("Save queue: Error", ShadowToast.getTextOfLatestToast());
  }

  private static DialogFragment playlistDialog(QueueFragment queue) {
    queue.getParentFragmentManager().executePendingTransactions();
    return queue.getParentFragmentManager().getFragments().stream()
        .filter(CreateNewPlaylistMenuAction.CreateNewPlaylistDialog.class::isInstance)
        .map(DialogFragment.class::cast)
        .findFirst()
        .orElse(null);
  }

  @Test
  public void anotherMenuItemIsNotTheQueuesToHandle() {
    AudioPlayerActivity[] holder = new AudioPlayerActivity[1];
    queue(holder);
    AudioPlayerActivity activity = holder[0];
    Menu menu = new MenuBuilder(activity);
    activity.onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu);
    MenuItem other = menu.add(0, 12345, 0, "other");

    assertFalse(activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, other));
  }

  @Test
  public void refreshingTheQueueRestartsItsLoader() {
    QueueFragment queue = queue();

    queue.refreshQueue();
    queue.notifyAdapterDataSetChanged();
    ApolloUiTestSupport.settle();

    assertTrue(queue.isAdded());
  }

  /** Dropping a row that isn't there removed and inserted null, and still moved the real queue. */
  @Test
  public void droppingARowThatIsNotThereLeavesTheQueueAlone() {
    QueueFragment queue = queue();
    int rows = queue.getAdapter().getCount();

    queue.drop(7, 0);

    assertFalse(calls.toString(), calls.stream().anyMatch(c -> c.startsWith("moveQueueItem")));
    assertEquals(rows, queue.getAdapter().getCount());
    assertEquals("Song 1", queue.getAdapter().getItem(0).mSongName);
  }
}
