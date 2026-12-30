/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.test.core.app.ApplicationProvider;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.FWFileDescriptor;
import com.frostwire.android.core.player.CoreMediaPlayer;
import com.frostwire.android.core.player.EphemeralPlaylist;
import com.frostwire.android.gui.Librarian;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.views.ClearableEditTextView;
import com.frostwire.android.util.SystemUtils;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@SuppressWarnings("deprecation")
public class UIUtilsBehaviorTest {
  private MockedStatic<SystemUtils> system;
  private final List<Runnable> background = new ArrayList<>();
  private final List<Runnable> ui = new ArrayList<>();
  private Application app;

  @Before
  public void setUp() {
    app = ApplicationProvider.getApplicationContext();
    system = mockStatic(SystemUtils.class);
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            call -> {
              background.add(call.getArgument(1));
              return null;
            });
    system
        .when(() -> SystemUtils.postToUIThread(any(Runnable.class)))
        .thenAnswer(
            call -> {
              ui.add(call.getArgument(0));
              return null;
            });
  }

  @After
  public void tearDown() {
    system.close();
  }

  @Test
  public void bytesAndSpeedsAreFormattedForHumans() {
    assertEquals("0 B", UIUtils.getBytesInHuman(0));
    assertEquals("1 B", UIUtils.getBytesInHuman(1));
    assertEquals("2.0 KB", UIUtils.getBytesInHuman(2048));
    assertEquals("3.0 MB", UIUtils.getBytesInHuman(3 * 1024 * 1024));
    assertEquals("1.5 GB", UIUtils.getBytesInHuman(1.5 * 1024 * 1024 * 1024));
    assertEquals("2.0 TB", UIUtils.getBytesInHuman(2.0 * 1024 * 1024 * 1024 * 1024));
    assertTrue(UIUtils.rate2speed(1234.4).endsWith(" KB/s"));
    assertTrue(UIUtils.rate2speed(1234.4).startsWith("1"));
  }

  /** Another peer can send any number as the size of a file. */
  @Test
  public void sizesThatNoFileHasAreFormattedToo() {
    assertEquals("2,048 TB", UIUtils.getBytesInHuman(2 * Math.pow(1024, 5)));
    assertEquals("8,388,608 TB", UIUtils.getBytesInHuman(Long.MAX_VALUE));
    assertEquals("0 B", UIUtils.getBytesInHuman(-1));
  }

  @Test
  public void mimeTypesAndAudioDetection() {
    assertEquals("audio/mpeg", UIUtils.getMimeType("/x/song.mp3"));
    assertTrue(UIUtils.isAudioFile("/x/song.MP3"));
    assertTrue(UIUtils.isAudioFile("/x/voice.amr"));
    assertTrue(UIUtils.isAudioFile("/x/song.flac"));
    assertTrue(UIUtils.isAudioFile("/x/tune.midi"));
    assertFalse(UIUtils.isAudioFile("/x/movie.webm"));
    assertFalse(UIUtils.isAudioFile("/x/movie.mp4"));
    assertFalse(UIUtils.isAudioFile(null));
  }

  @Test
  public void fileUrisUseTheProviderOnlyWhenAsked() {
    File file = new File("/storage/emulated/0/Download/a.txt");
    assertEquals(Uri.fromFile(file), UIUtils.getFileUri(app, file, false));
    assertEquals(Uri.fromFile(file), UIUtils.getFileUri(app, file.getPath(), false));
    assertEquals(Uri.fromFile(file), UIUtils.getFileUri(app, file.getPath()));
    assertEquals(Uri.fromFile(file), UIUtils.getFileUri(app, file));
    system.when(SystemUtils::hasNougatOrNewer).thenReturn(true);
    Uri provided = UIUtils.getFileUri(app, file, true);
    assertEquals("content", provided.getScheme());
    assertTrue(provided.getAuthority().endsWith(".fileprovider"));
  }

  @Test
  public void filesOnAMemoryCardCanBeShared() {
    File video = new File("/storage/1A2B-3C4D/Videos/a.mp4");
    assertEquals("content", UIUtils.getFileUri(app, video, true).getScheme());
  }

  /**
   * Read from the list itself: FileProvider remembers the folders of the first test that asks it.
   */
  @Test
  public void noPrivateFolderIsSharedAndNoEntryHidesAnother() throws Exception {
    java.util.Set<String> names = new java.util.HashSet<>();
    java.util.Set<String> folders = new java.util.HashSet<>();
    try (android.content.res.XmlResourceParser list = app.getResources().getXml(R.xml.file_paths)) {
      int event;
      while ((event = list.next()) != android.content.res.XmlResourceParser.END_DOCUMENT) {
        if (event != android.content.res.XmlResourceParser.START_TAG
            || list.getName().equals("paths")) {
          continue;
        }
        String name = list.getAttributeValue(null, "name");
        String path = list.getAttributeValue(null, "path");
        assertTrue(
            list.getName() + " " + path,
            list.getName().startsWith("external-")
                || (list.getName().equals("root-path") && path.equals("/storage/")));
        assertTrue("two entries are named " + name, names.add(name));
        assertTrue("two entries for " + path, folders.add(list.getName() + path));
      }
    }
    assertTrue("the name the music player knows", names.contains("external"));
  }

  @Test
  public void shortAndLongMessagesShowToastsOnTheUiThread() {
    UIUtils.showShortMessage(app, "hello");
    assertEquals("hello", ShadowToast.getTextOfLatestToast());
    assertEquals(Toast.LENGTH_SHORT, ShadowToast.getLatestToast().getDuration());
    UIUtils.showLongMessage(app, "longer");
    assertEquals(Toast.LENGTH_LONG, ShadowToast.getLatestToast().getDuration());
    UIUtils.showShortMessage(app, R.string.dismiss);
    assertEquals(app.getString(R.string.dismiss), ShadowToast.getTextOfLatestToast());
    UIUtils.showLongMessage(app, R.string.dismiss);
    assertEquals(Toast.LENGTH_LONG, ShadowToast.getLatestToast().getDuration());
    UIUtils.showLongMessage(app, R.string.dismiss, new Object[0]);
    UIUtils.showShortMessage(app, R.string.dismiss, new Object[0]);
    int shown = ShadowToast.shownToastCount();
    UIUtils.showToastMessage(null, "ignored", Toast.LENGTH_SHORT);
    UIUtils.showToastMessage(app, null, Toast.LENGTH_SHORT);
    assertEquals(shown, ShadowToast.shownToastCount());
  }

  @Test
  public void theShutdownIntentTargetsTheMainActivity() {
    ShadowApplication shadow = Shadows.shadowOf(app);
    UIUtils.sendShutdownIntent(app);
    Intent shutdown = shadow.getNextStartedActivity();
    assertEquals(MainActivity.class.getName(), shutdown.getComponent().getClassName());
    assertTrue(UIUtils.isShutdownIntent(shutdown));
    assertTrue((shutdown.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
    assertFalse(UIUtils.isShutdownIntent(null));
    assertFalse(UIUtils.isShutdownIntent(new Intent()));
  }

  @Test
  public void broadcastActionCarriesByteExtras() {
    ShadowApplication shadow = Shadows.shadowOf(app);
    UIUtils.broadcastAction(app, "test.ACTION", new UIUtils.IntentByteExtra("k", (byte) 7));
    Intent sent = shadow.getBroadcastIntents().get(shadow.getBroadcastIntents().size() - 1);
    assertEquals("test.ACTION", sent.getAction());
    assertEquals(7, sent.getByteExtra("k", (byte) 0));
    int count = shadow.getBroadcastIntents().size();
    UIUtils.broadcastAction(app, "test.PLAIN");
    assertEquals(count + 1, shadow.getBroadcastIntents().size());
    UIUtils.broadcastAction(null, "x");
    UIUtils.broadcastAction(app, null);
    assertEquals(count + 1, shadow.getBroadcastIntents().size());
  }

  @Test
  public void openUrlLaunchesABrowsableViewIntentFromTheBackground() {
    UIUtils.openURL(app, "  https://www.frostwire.com/  ");
    assertEquals(1, background.size());
    assertNull(Shadows.shadowOf(app).peekNextStartedActivity());
    background.get(0).run();
    Intent launched = Shadows.shadowOf(app).getNextStartedActivity();
    assertEquals(Intent.ACTION_VIEW, launched.getAction());
    assertEquals("https://www.frostwire.com/", launched.getDataString());
    assertTrue(launched.hasCategory(Intent.CATEGORY_BROWSABLE));
    assertTrue((launched.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
  }

  /** Search results bring their links from websites. */
  @Test
  public void openUrlRefusesWhatIsNeitherAWebPageNorAMagnet() {
    for (String url :
        new String[] {"market://details?id=x", "file:///sdcard/a.apk", "tel:123", "a/b.html"}) {
      ui.clear();
      UIUtils.openURL(app, url);
      assertTrue(url, background.isEmpty());
      assertEquals("a toast is queued for " + url, 1, ui.size());
    }
  }

  @Test
  public void openUrlOpensTheMagnetOfADistributedResult() {
    String magnet = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789";
    UIUtils.openURL(app, magnet);
    background.get(0).run();
    assertEquals(magnet, Shadows.shadowOf(app).getNextStartedActivity().getDataString());
  }

  @Test
  public void openUrlIgnoresMissingOrBlankInput() {
    UIUtils.openURL(null, "https://x");
    UIUtils.openURL(app, null);
    UIUtils.openURL(app, "   ");
    assertTrue(background.isEmpty());
  }

  /**
   * Starting anything through an activity walks its views, which only the main thread may do: the
   * walk crashed when the screen changed under it.
   */
  public static class ViewsOnMainThreadOnlyActivity extends Activity {
    @Override
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
      throw new AssertionError("started through the activity from a background thread");
    }
  }

  @Test
  public void openUrlFromAnActivityLeavesItsViewsAlone() {
    Activity activity =
        Robolectric.buildActivity(ViewsOnMainThreadOnlyActivity.class).create().get();
    UIUtils.openURL(new ContextWrapper(activity), "https://www.frostwire.com/");
    background.get(0).run();
    Intent launched = Shadows.shadowOf(app).getNextStartedActivity();
    assertEquals("https://www.frostwire.com/", launched.getDataString());
    assertTrue((launched.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
  }

  @Test
  public void openFileFromAnActivityLeavesItsViewsAlone() throws Exception {
    File doc = File.createTempFile("doc", ".txt");
    try {
      Activity activity =
          Robolectric.buildActivity(ViewsOnMainThreadOnlyActivity.class).create().get();
      UIUtils.openFile(activity, doc.getAbsolutePath(), "text/plain", false);
      background.get(0).run();
      assertEquals("no error toast", 0, ui.size());
      Intent launched = Shadows.shadowOf(app).getNextStartedActivity();
      assertEquals(Uri.fromFile(doc), launched.getData());
      assertTrue((launched.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    } finally {
      doc.delete();
    }
  }

  @Test
  public void openUrlTellsTheUserWhenNoBrowserExists() {
    Context context = mock(Context.class);
    when(context.getApplicationContext()).thenReturn(context);
    org.mockito.Mockito.doThrow(new ActivityNotFoundException("none"))
        .when(context)
        .startActivity(any(Intent.class));
    UIUtils.openURL(context, "https://www.frostwire.com/");
    background.get(0).run();
    assertEquals("an error toast is queued for the UI thread", 1, ui.size());
  }

  @Test
  public void clickUrlOpensTheUrlOnClick() {
    View view = new View(app);
    UIUtils.setupClickUrl(view, "https://www.frostwire.com/");
    view.performClick();
    assertEquals(1, background.size());
  }

  @Test
  public void diceRollThresholdsAreHonoured() {
    ConfigurationManager cm = mock(ConfigurationManager.class);
    when(cm.getInt("never")).thenReturn(0);
    when(cm.getInt("always")).thenReturn(100);
    when(cm.getInt("negative")).thenReturn(-5);
    when(cm.getInt("half")).thenReturn(50);
    assertFalse(UIUtils.diceRollPassesThreshold(cm, "never"));
    assertFalse(UIUtils.diceRollPassesThreshold(cm, "negative"));
    assertTrue(UIUtils.diceRollPassesThreshold(cm, "always"));
    int passes = 0;
    for (int i = 0; i < 400; i++) {
      if (UIUtils.diceRollPassesThreshold(cm, "half")) {
        passes++;
      }
    }
    assertTrue(
        "a 50% threshold passes sometimes, not always: " + passes, passes > 0 && passes < 400);
  }

  @Test
  public void randomPitchesStayInTheKnownRange() {
    for (int i = 0; i < 50; i++) {
      assertNotNull(app.getString(UIUtils.randomPitchResId(false)));
      assertNotNull(app.getString(UIUtils.randomPitchResId(true)));
    }
  }

  @Test
  public void screenLockStateComesFromTheKeyguard() {
    assertTrue(UIUtils.isScreenLocked(null));
    Context context = mock(Context.class);
    assertTrue("no keyguard manager means locked", UIUtils.isScreenLocked(context));
    android.app.KeyguardManager km = mock(android.app.KeyguardManager.class);
    when(context.getSystemService(Context.KEYGUARD_SERVICE)).thenReturn(km);
    when(km.isKeyguardLocked()).thenReturn(false);
    assertFalse(UIUtils.isScreenLocked(context));
    when(km.isKeyguardLocked()).thenReturn(true);
    assertTrue(UIUtils.isScreenLocked(context));
  }

  @Test
  public void clipboardLinksAreAutoPastedButOtherTextIsNot() {
    ClipboardManager clipboard = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
    ClearableEditTextView target = mock(ClearableEditTextView.class);
    clipboard.setPrimaryClip(ClipData.newPlainText("l", "  https://example.com/a.torrent \n"));
    UIUtils.autoPasteMagnetOrURL(app, target);
    verify(target).setText("https://example.com/a.torrent");
    clipboard.setPrimaryClip(
        ClipData.newPlainText("l", "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"));
    UIUtils.autoPasteMagnetOrURL(app, target);
    verify(target).setText("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567");
    ClearableEditTextView untouched = mock(ClearableEditTextView.class);
    clipboard.setPrimaryClip(ClipData.newPlainText("l", "just some words"));
    UIUtils.autoPasteMagnetOrURL(app, untouched);
    clipboard.setPrimaryClip(ClipData.newPlainText("l", "   "));
    UIUtils.autoPasteMagnetOrURL(app, untouched);
    verify(untouched, never()).setText(anyString());
  }

  @Test
  public void aCopiedLinkNeverReplacesWhatIsInTheField() {
    ClipboardManager clipboard = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
    clipboard.setPrimaryClip(ClipData.newPlainText("l", "https://example.com/a.torrent"));
    ClearableEditTextView typed = mock(ClearableEditTextView.class);
    when(typed.getText()).thenReturn("ubuntu 24.04");
    UIUtils.autoPasteMagnetOrURL(app, typed);
    verify(typed, never()).setText(anyString());
    when(typed.getText()).thenReturn(" ");
    UIUtils.autoPasteMagnetOrURL(app, typed);
    verify(typed).setText("https://example.com/a.torrent");
  }

  @Test
  public void appIconColorResolvesFromResources() {
    assertEquals(
        androidx.core.content.ContextCompat.getColor(app, R.color.app_icon_primary),
        UIUtils.getAppIconPrimaryColor(app));
  }

  @Test
  public void transfersAreShownThroughTheLiveActivityOrANewIntent() {
    ConfigurationManager cm = mock(ConfigurationManager.class);
    try (MockedStatic<ConfigurationManager> config = mockStatic(ConfigurationManager.class);
        MockedStatic<MainActivity> main = mockStatic(MainActivity.class)) {
      config.when(ConfigurationManager::instance).thenReturn(cm);
      // setting off
      when(cm.showTransfersOnDownloadStart()).thenReturn(false);
      UIUtils.showTransfersOnDownloadStart(app);
      UIUtils.showTransfersOnDownloadStart(null);
      assertNull(Shadows.shadowOf(app).peekNextStartedActivity());
      when(cm.showTransfersOnDownloadStart()).thenReturn(true);
      // no activity: launch intent
      main.when(MainActivity::instance).thenReturn(null);
      UIUtils.showTransfersOnDownloadStart(app);
      Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
      assertEquals(Constants.ACTION_SHOW_TRANSFERS, intent.getAction());
      // live activity
      MainActivity activity = mock(MainActivity.class);
      when(activity.isFinishing()).thenReturn(false);
      main.when(MainActivity::instance).thenReturn(activity);
      UIUtils.showTransfersOnDownloadStart(app);
      verify(activity).switchToTransfers();
      // finishing activity: back to the intent
      when(activity.isFinishing()).thenReturn(true);
      UIUtils.showTransfersOnDownloadStart(app);
      assertNotNull(Shadows.shadowOf(app).getNextStartedActivity());
    }
  }

  @Test
  public void keyboardHelpersWorkWithAndWithoutAFocusedView() {
    Activity activity = Robolectric.buildActivity(Activity.class).create().start().resume().get();
    View focus = new View(activity);
    activity.setContentView(focus);
    focus.setFocusable(true);
    focus.requestFocus();
    UIUtils.forceShowKeyboard(activity);
    UIUtils.forceShowKeyboard(app);
    UIUtils.showKeyboard(activity, focus);
    UIUtils.hideKeyboardFromActivity(activity);
    Context noImm = mock(Context.class);
    UIUtils.forceShowKeyboard(noImm);
    UIUtils.showKeyboard(noImm, focus);
    assertTrue(focus.hasFocus());
  }

  @Test
  public void goToMainActivityClearsTheTaskAndFinishes() {
    Activity activity = Robolectric.buildActivity(Activity.class).create().get();
    UIUtils.goToFrostWireMainActivity(activity);
    Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
    assertEquals(MainActivity.class.getName(), next.getComponent().getClassName());
    assertTrue((next.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0);
    assertTrue(activity.isFinishing());
  }

  @Test
  public void theScreenSizeInInchesComesFromTheDefaultDisplayBeforeAndroid11() {
    Activity activity = Robolectric.buildActivity(Activity.class).create().get();
    android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
    activity.getWindowManager().getDefaultDisplay().getMetrics(metrics);
    double expected =
        Math.sqrt(
            Math.pow(metrics.widthPixels / metrics.xdpi, 2)
                + Math.pow(metrics.heightPixels / metrics.ydpi, 2));
    assertTrue(expected > 0);
    assertEquals(expected, UIUtils.getScreenInches(activity), 1e-9);
  }

  @Test
  public void screenshotsOfEmptyViewsAreNull() {
    assertNull(UIUtils.takeScreenshot(null));
    assertNull(UIUtils.takeScreenshot(new View(app)));
  }

  @Test
  public void screenshotsOfMeasuredViewsAreWrittenAsJpeg() throws Exception {
    View view = new View(app);
    view.layout(0, 0, 10, 10);
    File shot = UIUtils.takeScreenshot(view);
    try {
      assertNotNull(shot);
      assertEquals("fwPlayerScreenshot.tmp.jpg", shot.getName());
      assertTrue(Files.size(shot.toPath()) > 0);
      // a stale file is replaced
      File again = UIUtils.takeScreenshot(view);
      assertEquals(shot, again);
    } finally {
      if (shot != null) {
        shot.delete();
      }
    }
  }

  @Test
  public void audioFilesOpenInTheInternalPlayerAndOthersInTheViewer() throws Exception {
    File song = File.createTempFile("uiutils", ".mp3");
    File doc = File.createTempFile("uiutils", ".txt");
    try (MockedStatic<MusicUtils> music = mockStatic(MusicUtils.class)) {
      assertTrue(UIUtils.openFile(app, song.getAbsolutePath(), "audio/mpeg", false));
      assertEquals(1, background.size());
      background.get(0).run();
      assertEquals(
          "the audio player is started from another background task", 2, background.size());
      assertNull(Shadows.shadowOf(app).peekNextStartedActivity());

      background.clear();
      UIUtils.openFile(app, doc.getAbsolutePath(), "text/plain", false);
      background.get(0).run();
      Intent view = Shadows.shadowOf(app).getNextStartedActivity();
      assertEquals(Intent.ACTION_VIEW, view.getAction());
      assertEquals("text/plain", view.getType());
      assertEquals(Uri.fromFile(doc), view.getData());
      assertTrue((view.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);

      // apk goes through the installer action
      background.clear();
      UIUtils.openFile(
          app, doc.getAbsolutePath(), Constants.MIME_TYPE_ANDROID_PACKAGE_ARCHIVE, false);
      background.get(0).run();
      assertEquals(
          Intent.ACTION_INSTALL_PACKAGE,
          Shadows.shadowOf(app).getNextStartedActivity().getAction());

      // video pauses the music player first
      background.clear();
      music.when(MusicUtils::isPlaying).thenReturn(true);
      UIUtils.openFile(app, doc, false);
      background.get(0).run();
      Shadows.shadowOf(app).getNextStartedActivity();
      background.clear();
      UIUtils.openFile(app, doc.getAbsolutePath(), "video/mp4", false);
      background.get(0).run();
      music.verify(MusicUtils::playPauseOrResume);
      assertNotNull(Shadows.shadowOf(app).getNextStartedActivity());
      background.clear();
      UIUtils.openFile(app, doc);
      assertEquals(1, background.size());
    } finally {
      song.delete();
      doc.delete();
    }
  }

  @Test
  public void aFileThatCannotBeOpenedShowsAnErrorOnTheUiThread() {
    Context context = mock(Context.class);
    org.mockito.Mockito.doThrow(new ActivityNotFoundException("none"))
        .when(context)
        .startActivity(any(Intent.class));
    UIUtils.openFile(context, "/nonexistent/dir/file.xyz", "application/x-unknown", false);
    background.get(0).run();
    assertEquals(1, ui.size());
  }

  @Test
  public void playingAnEphemeralPlaylistUsesTheRunningService() {
    CoreMediaPlayer player = mock(CoreMediaPlayer.class);
    Engine engine = mock(Engine.class);
    when(engine.getMediaPlayer()).thenReturn(player);
    Librarian librarian = mock(Librarian.class);
    EphemeralPlaylist playlist = mock(EphemeralPlaylist.class);
    FWFileDescriptor fd = new FWFileDescriptor();
    fd.filePath = "/x/a.mp3";
    when(librarian.createEphemeralPlaylist(app, fd)).thenReturn(playlist);
    try (MockedStatic<MusicUtils> music = mockStatic(MusicUtils.class);
        MockedStatic<Engine> engineStatic = mockStatic(Engine.class);
        MockedStatic<Librarian> librarianStatic = mockStatic(Librarian.class)) {
      engineStatic.when(Engine::instance).thenReturn(engine);
      librarianStatic.when(Librarian::instance).thenReturn(librarian);
      music.when(MusicUtils::isMusicPlaybackServiceRunning).thenReturn(true);
      UIUtils.playEphemeralPlaylist(app, fd);
      background.get(0).run();
      verify(player).play(playlist);

      // Librarian failing is swallowed
      when(librarian.createEphemeralPlaylist(app, fd)).thenThrow(new IllegalStateException("no"));
      background.get(0).run();
    }
  }

  @Test
  public void playingAnEphemeralPlaylistStartsTheServiceFirstWhenItIsNotRunning() {
    CoreMediaPlayer player = mock(CoreMediaPlayer.class);
    Engine engine = mock(Engine.class);
    when(engine.getMediaPlayer()).thenReturn(player);
    Librarian librarian = mock(Librarian.class);
    EphemeralPlaylist playlist = mock(EphemeralPlaylist.class);
    FWFileDescriptor fd = new FWFileDescriptor();
    fd.filePath = "/x/b.mp3";
    when(librarian.createEphemeralPlaylist(any(), any())).thenReturn(playlist);
    List<Runnable> afterConnect = new ArrayList<>();
    try (MockedStatic<MusicUtils> music = mockStatic(MusicUtils.class);
        MockedStatic<Engine> engineStatic = mockStatic(Engine.class);
        MockedStatic<Librarian> librarianStatic = mockStatic(Librarian.class)) {
      engineStatic.when(Engine::instance).thenReturn(engine);
      librarianStatic.when(Librarian::instance).thenReturn(librarian);
      music.when(MusicUtils::isMusicPlaybackServiceRunning).thenReturn(false);
      music
          .when(() -> MusicUtils.startMusicPlaybackService(any(), any(), any(Runnable.class)))
          .thenAnswer(
              call -> {
                afterConnect.add(call.getArgument(2));
                return null;
              });
      UIUtils.playEphemeralPlaylist(app, fd);
      background.get(0).run();
      assertEquals(1, afterConnect.size());
      verify(player, never()).play(any());
      afterConnect.get(0).run();
      verify(player).play(playlist);
    }
  }
}
