/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.MatrixCursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import com.frostwire.android.AndroidPaths;
import com.frostwire.android.util.SystemUtils;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;

/**
 * Saving finished downloads into the public Downloads folder through the MediaStore (Android 10+).
 * AndroidPaths reads the BitTorrent engine's context, which a unit test cannot create, so its
 * folder arithmetic is stubbed; the MediaStore protocol is what is under test.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class)
public class LibrarianMediaStoreTest {
  private static final File DESTINATION_DIR = new File("/storage/emulated/0/Download/FrostWire");

  private MockedStatic<SystemUtils> system;
  private MockedStatic<AndroidPaths> paths;
  private MockedStatic<MimeTypeMap> systemTypes;
  private Context context;
  private ContentResolver resolver;

  @Before
  public void setUp() {
    CountingRetriever.opened = 0;
    CountingRetriever.released = 0;
    context = mock(Context.class);
    resolver = mock(ContentResolver.class);
    when(context.getContentResolver()).thenReturn(resolver);
    system = mockStatic(SystemUtils.class);
    system.when(SystemUtils::getApplicationContext).thenReturn(context);
    MimeTypeMap types = mock(MimeTypeMap.class);
    systemTypes = mockStatic(MimeTypeMap.class);
    systemTypes.when(MimeTypeMap::getSingleton).thenReturn(types);
    paths = mockStatic(AndroidPaths.class);
    paths
        .when(() -> AndroidPaths.getRelativeFolderPathFromFileInDownloads(any(File.class)))
        .thenReturn("Download/FrostWire");
    paths
        .when(
            () ->
                AndroidPaths.getFileType(
                    any(String.class), org.mockito.ArgumentMatchers.anyBoolean()))
        .thenCallRealMethod();
    paths
        .when(() -> AndroidPaths.getDestinationFileFromInternalFileInAndroid10(any(File.class)))
        .thenAnswer(call -> new File(DESTINATION_DIR, ((File) call.getArgument(0)).getName()));
  }

  @After
  public void tearDown() {
    systemTypes.close();
    paths.close();
    system.close();
  }

  /** The rows given to insert(), copied at call time because Librarian reuses the object. */
  private final java.util.List<ContentValues> inserted = new java.util.ArrayList<>();

  private void insertReturns(Uri uri) {
    when(resolver.insert(any(Uri.class), any(ContentValues.class)))
        .thenAnswer(
            call -> {
              inserted.add(new ContentValues((ContentValues) call.getArgument(1)));
              return uri;
            });
  }

  private void mediaStoreEmpty() {
    when(resolver.query(any(Uri.class), any(), any(), any(), any())).thenReturn(null);
  }

  @Test
  public void savingFailsWithoutAnApplicationContext() {
    system.when(SystemUtils::getApplicationContext).thenReturn(null);
    AtomicReference<Throwable> error = new AtomicReference<>();
    assertFalse(
        Librarian.mediaStoreSaveToDownloads(
            new File("/a/b.mp3"), new File(DESTINATION_DIR, "b.mp3"), false, error));
    assertTrue(error.get() instanceof IOException);
    assertFalse(
        Librarian.mediaStoreSaveToDownloads(
            new File("/a/b.mp3"), new File(DESTINATION_DIR, "b.mp3"), false));
  }

  @Test
  public void savingRefusesToOverwriteAFileTheMediaStoreAlreadyHas() {
    MatrixCursor existing = new MatrixCursor(new String[] {"_id"});
    existing.addRow(new Object[] {1});
    when(resolver.query(any(Uri.class), any(), any(), any(), any())).thenReturn(existing);
    AtomicReference<Throwable> error = new AtomicReference<>();
    assertFalse(
        Librarian.mediaStoreSaveToDownloads(
            new File("/a/b.txt"), new File(DESTINATION_DIR, "b.txt"), true, error));
    assertTrue(error.get().getMessage().contains("already exists"));
    verify(resolver, never()).insert(any(Uri.class), any(ContentValues.class));
  }

  @Test
  public void aFileThatIsNotInTheMediaStoreIsReportedMissing() {
    mediaStoreEmpty();
    assertFalse(Librarian.mediaStoreFileExists(new File(DESTINATION_DIR, "n.txt")));
    when(resolver.query(any(Uri.class), any(), any(), any(), any()))
        .thenReturn(new MatrixCursor(new String[] {"_id"}));
    assertFalse(Librarian.mediaStoreFileExists(new File(DESTINATION_DIR, "n.txt")));
    MatrixCursor found = new MatrixCursor(new String[] {"_id"});
    found.addRow(new Object[] {3});
    when(resolver.query(any(Uri.class), any(), any(), any(), any())).thenReturn(found);
    assertTrue(Librarian.mediaStoreFileExists(new File(DESTINATION_DIR, "n.txt")));
  }

  @Test
  public void savingInsertsAPendingRowCopiesTheBytesAndPublishesIt() throws Exception {
    File src = File.createTempFile("librarian-src", ".txt");
    Files.write(src.toPath(), new byte[] {1, 2, 3});
    try {
      mediaStoreEmpty();
      Uri uri = Uri.parse("content://media/external/downloads/9");
      insertReturns(uri);
      FullDisk sink = new FullDisk(3);
      when(resolver.openOutputStream(uri)).thenReturn(sink);
      when(resolver.update(eq(uri), any(ContentValues.class), any(), any())).thenReturn(1);
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(src, new File(DESTINATION_DIR, src.getName()), true));
      assertEquals(3, sink.size());
      assertTrue(sink.closed);
      verify(resolver, never()).delete(any(Uri.class), any(), any());
      assertEquals(1, inserted.size());
      assertEquals(src.getName(), inserted.get(0).getAsString("_display_name"));
      assertEquals("Download/FrostWire", inserted.get(0).getAsString("relative_path"));
      assertEquals(Integer.valueOf(1), inserted.get(0).getAsInteger("is_pending"));
      ArgumentCaptor<ContentValues> published = ArgumentCaptor.forClass(ContentValues.class);
      verify(resolver).update(eq(uri), published.capture(), any(), any());
      assertEquals(Integer.valueOf(0), published.getValue().getAsInteger("is_pending"));
    } finally {
      src.delete();
    }
  }

  /** A file on a disk with room for a few bytes, which knows whether it was closed. */
  private static final class FullDisk extends ByteArrayOutputStream {
    private final int room;
    private boolean closed;

    FullDisk(int room) {
      this.room = room;
    }

    @Override
    public void write(byte[] bytes, int offset, int length) {
      int left = room - count;
      super.write(bytes, offset, Math.min(length, left));
      if (length > left) {
        throw new UncheckedIOException(new IOException("No space left on device"));
      }
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  /** Copies three bytes, which must fail: the row goes away once and the downloaded file stays. */
  private String failedCopy(OutputStream output) throws IOException {
    File src = File.createTempFile("librarian-src", ".txt");
    Files.write(src.toPath(), new byte[] {1, 2, 3});
    try {
      mediaStoreEmpty();
      Uri uri = Uri.parse("content://media/external/downloads/13");
      insertReturns(uri);
      when(resolver.openOutputStream(uri)).thenReturn(output);
      AtomicReference<Throwable> error = new AtomicReference<>();
      assertFalse(
          Librarian.mediaStoreSaveToDownloads(
              src, new File(DESTINATION_DIR, src.getName()), true, error));
      verify(resolver).delete(eq(uri), any(), any());
      assertEquals(3, src.length());
      return error.get().getMessage();
    } finally {
      src.delete();
    }
  }

  @Test
  public void aCopyThatFillsTheDiskLeavesNothingBehind() throws IOException {
    FullDisk disk = new FullDisk(2);
    assertTrue(failedCopy(disk).contains("No space left on device"));
    assertEquals(2, disk.size());
    assertTrue(disk.closed);
    verify(resolver, never()).update(any(Uri.class), any(ContentValues.class), any(), any());
  }

  @Test
  public void aFailedRemovalDoesNotHideWhyTheCopyFailed() throws IOException {
    when(resolver.delete(any(Uri.class), any(), any())).thenThrow(new SecurityException("mine"));
    assertTrue(failedCopy(new FullDisk(2)).contains("No space left on device"));
  }

  @Test
  public void aCopyWithoutAnOutputStreamSaysSo() throws IOException {
    assertTrue(failedCopy(null).contains("no output stream"));
  }

  @Test
  public void aCopyThatCannotBePublishedIsNotSaved() throws IOException {
    when(resolver.update(any(Uri.class), any(ContentValues.class), any(), any())).thenReturn(0);
    assertTrue(failedCopy(new FullDisk(3)).contains("Could not publish"));
  }

  @Test
  public void savingWithoutCopyingJustRegistersTheRowAsNotPending() throws Exception {
    File src = File.createTempFile("librarian-nocopy", ".txt");
    try {
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/10"));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              src, new File(DESTINATION_DIR, src.getName()), false));
      verify(resolver, never()).openOutputStream(any(Uri.class));
      assertEquals(Integer.valueOf(0), inserted.get(0).getAsInteger("is_pending"));
      assertEquals(src.getName(), inserted.get(0).getAsString("title"));
    } finally {
      src.delete();
    }
  }

  @Test
  public void everyWayTheInsertCanFailIsReportedThroughTheErrorReference() throws Exception {
    File src = File.createTempFile("librarian-fail", ".txt");
    File dir = Files.createTempDirectory("librarian-dir").toFile();
    try {
      mediaStoreEmpty();
      File destination = new File(DESTINATION_DIR, src.getName());
      AtomicReference<Throwable> error = new AtomicReference<>();
      assertFalse(Librarian.mediaStoreSaveToDownloads(dir, destination, true, error));
      assertTrue(error.get().getMessage().contains("directory"));

      when(resolver.insert(any(Uri.class), any(ContentValues.class))).thenReturn(null);
      assertFalse(Librarian.mediaStoreSaveToDownloads(src, destination, true, error));
      assertTrue(error.get().getMessage().contains("returned null"));

      when(resolver.insert(any(Uri.class), any(ContentValues.class)))
          .thenThrow(new IllegalStateException("insert boom"));
      assertFalse(Librarian.mediaStoreSaveToDownloads(src, destination, true, error));
      assertEquals("insert boom", error.get().getMessage());

      Uri uri = Uri.parse("content://media/external/downloads/11");
      when(resolver.insert(any(Uri.class), any(ContentValues.class))).thenReturn(uri);
      when(resolver.openOutputStream(uri)).thenReturn(null);
      assertFalse(Librarian.mediaStoreSaveToDownloads(src, destination, true, error));

      when(resolver.openOutputStream(uri)).thenThrow(new java.io.FileNotFoundException("disk"));
      assertFalse(Librarian.mediaStoreSaveToDownloads(src, destination, true, error));
      assertEquals("disk", error.get().getMessage());
      // Once without a stream, once for the one that could not be opened.
      verify(resolver, times(2)).delete(eq(uri), any(), any());
    } finally {
      src.delete();
      dir.delete();
    }
  }

  @Test
  public void audioAndVideoRowsCarryTheirNameAndMimeTypeWhateverTheMetadataSays() throws Exception {
    systemKnows("mp3", "audio/mpeg");
    systemKnows("mp4", "video/mp4");
    File song = File.createTempFile("librarian-song", ".mp3");
    File video = File.createTempFile("librarian-video", ".mp4");
    try {
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/12"));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              song, new File(DESTINATION_DIR, song.getName()), false));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              video, new File(DESTINATION_DIR, video.getName()), false));
      assertEquals(2, inserted.size());
      assertEquals(song.getName(), inserted.get(0).getAsString("_display_name"));
      assertEquals("audio/mpeg", inserted.get(0).getAsString("mime_type"));
      assertEquals(video.getName(), inserted.get(1).getAsString("_display_name"));
      assertEquals("video/mp4", inserted.get(1).getAsString("mime_type"));
    } finally {
      song.delete();
      video.delete();
    }
  }

  private void systemKnows(String extension, String mimeType) {
    when(MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)).thenReturn(mimeType);
  }

  /** Android 10 adds an extension of its own to a name whose type is not the one it knows. */
  @Test
  public void theTypeOfARowIsTheOneTheSystemGivesToItsExtension() throws Exception {
    systemKnows("opus", "audio/x-system");
    File song = File.createTempFile("librarian-song", ".OPUS");
    File book = File.createTempFile("librarian-book", ".m4b");
    try {
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/16"));
      for (File file : new File[] {song, book}) {
        assertTrue(
            Librarian.mediaStoreSaveToDownloads(
                file, new File(DESTINATION_DIR, file.getName()), false));
      }
      assertEquals("audio/x-system", inserted.get(0).getAsString("mime_type"));
      assertEquals("application/octet-stream", inserted.get(1).getAsString("mime_type"));
    } finally {
      song.delete();
      book.delete();
    }
  }

  /** Counts retrievers and explicit releases while using Robolectric's tag data. */
  @Implements(MediaMetadataRetriever.class)
  public static class CountingRetriever extends ShadowMediaMetadataRetriever {
    private static int opened;
    private static int released;

    /** Records each new retriever, including ones that cannot open their source. */
    public CountingRetriever() {
      opened++;
    }

    @Implementation
    protected void release() {
      released++;
    }

    private static void assertReleased() {
      assertEquals(1, opened);
      assertEquals(opened, released);
    }
  }

  /** Reading the audio tags releases the retriever and preserves the tags in the row. */
  @Test
  @Config(shadows = CountingRetriever.class)
  public void audioMetadataFromTheFileFillsTheRowOnAndroid11() throws Exception {
    File song = File.createTempFile("librarian-tagged", ".mp3");
    try {
      String path = song.getAbsolutePath();
      ShadowMediaMetadataRetriever.addMetadata(
          path, MediaMetadataRetriever.METADATA_KEY_TITLE, "Song title");
      ShadowMediaMetadataRetriever.addMetadata(
          path, MediaMetadataRetriever.METADATA_KEY_ARTIST, "The Artist");
      ShadowMediaMetadataRetriever.addMetadata(
          path, MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, "Album Artist");
      ShadowMediaMetadataRetriever.addMetadata(
          path, MediaMetadataRetriever.METADATA_KEY_ALBUM, "The Album");
      ShadowMediaMetadataRetriever.addMetadata(
          path, MediaMetadataRetriever.METADATA_KEY_DURATION, "215000");
      system.when(SystemUtils::hasAndroid11OrNewer).thenReturn(true);
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/13"));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              song, new File(DESTINATION_DIR, song.getName()), false));
      CountingRetriever.assertReleased();
      ContentValues row = inserted.get(0);
      assertEquals("Song title", row.getAsString("title"));
      assertEquals("The Artist", row.getAsString("artist"));
      assertEquals("Album Artist", row.getAsString("album_artist"));
      assertEquals("The Album", row.getAsString("album"));
      assertEquals(Long.valueOf(215000), row.getAsLong("duration"));
      assertEquals(song.getName(), row.getAsString("_display_name"));
    } finally {
      song.delete();
    }
  }

  @Test
  public void aTitleWithoutAnAudioTypeOrOnOlderAndroidSkipsTheAudioColumns() throws Exception {
    File video = File.createTempFile("librarian-titled", ".mp4");
    try {
      ShadowMediaMetadataRetriever.addMetadata(
          video.getAbsolutePath(), MediaMetadataRetriever.METADATA_KEY_TITLE, "Clip");
      system.when(SystemUtils::hasAndroid11OrNewer).thenReturn(true);
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/14"));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              video, new File(DESTINATION_DIR, video.getName()), false));
      assertEquals("Clip", inserted.get(0).getAsString("title"));
      assertFalse(inserted.get(0).containsKey("artist"));
    } finally {
      video.delete();
    }
  }

  /** An unreadable source still releases the retriever and uses the file name. */
  @Test
  @Config(shadows = CountingRetriever.class)
  public void aRetrieverThatCannotReadTheFileLeavesTheFileNameAsTheTitle() throws Exception {
    File song = File.createTempFile("librarian-unreadable", ".mp3");
    try {
      ShadowMediaMetadataRetriever.addException(
          org.robolectric.shadows.util.DataSource.toDataSource(song.getAbsolutePath()),
          new IllegalArgumentException("cannot read"));
      mediaStoreEmpty();
      insertReturns(Uri.parse("content://media/external/downloads/15"));
      assertTrue(
          Librarian.mediaStoreSaveToDownloads(
              song, new File(DESTINATION_DIR, song.getName()), false));
      CountingRetriever.assertReleased();
      String title = inserted.get(0).getAsString("title");
      assertNotNull(title);
      assertTrue(title.startsWith("librarian-unreadable"));
      assertFalse("the extension is not part of the title", title.contains("."));
      assertEquals(song.getName(), inserted.get(0).getAsString("_display_name"));
    } finally {
      song.delete();
    }
  }

  @Test
  public void deletingRemovesTheMatchingMediaStoreRow() {
    MatrixCursor found = new MatrixCursor(new String[] {"_id"});
    found.addRow(new Object[] {77L});
    when(resolver.query(any(Uri.class), any(), any(), any(), any())).thenReturn(found);
    when(resolver.delete(any(Uri.class), any(), any())).thenReturn(1);
    Librarian.mediaStoreDeleteFromDownloads(
        new File("/storage/emulated/0/Android/data/com.frostwire.android/files/x.txt"));
    ArgumentCaptor<Uri> deleted = ArgumentCaptor.forClass(Uri.class);
    verify(resolver).delete(deleted.capture(), any(), any());
    assertTrue(deleted.getValue().toString().endsWith("/77"));
  }

  @Test
  public void deletingAFileTheMediaStoreDoesNotKnowDoesNothing() {
    File internal = new File("/storage/emulated/0/Android/data/com.frostwire.android/files/y.txt");
    mediaStoreEmpty();
    Librarian.mediaStoreDeleteFromDownloads(internal);
    when(resolver.query(any(Uri.class), any(), any(), any(), any()))
        .thenReturn(new MatrixCursor(new String[] {"_id"}));
    Librarian.mediaStoreDeleteFromDownloads(internal);
    verify(resolver, never()).delete(any(Uri.class), any(), any());
  }
}
