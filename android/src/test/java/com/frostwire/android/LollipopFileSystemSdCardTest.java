/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import androidx.documentfile.provider.DocumentFile;
import com.frostwire.android.core.Constants;
import com.frostwire.platform.AppSettings;
import com.frostwire.platform.FileFilter;
import com.frostwire.platform.Platforms;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.stubbing.Answer;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Files on an external SD card are reached through the Storage Access Framework. The document
 * provider is replaced by an in-memory tree of mocked {@link DocumentFile}s, whose contents live in
 * real temporary files so that the content resolver can open them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = LollipopFileSystemSdCardTest.TestApp.class)
public class LollipopFileSystemSdCardTest {

  /** An application whose storage services, resolver and external dirs the tests control. */
  public static final class TestApp extends Application {
    static StorageManager storage;
    static ContentResolver resolver;
    static File[] externalFilesDirs = new File[0];

    @Override
    public Object getSystemService(String name) {
      if (Context.STORAGE_SERVICE.equals(name) && storage != null) {
        return storage;
      }
      return super.getSystemService(name);
    }

    @Override
    public ContentResolver getContentResolver() {
      return resolver != null ? resolver : super.getContentResolver();
    }

    @Override
    public File[] getExternalFilesDirs(String type) {
      return externalFilesDirs;
    }
  }

  private static final String SD = "/storage/extsdcard";
  private static final String UUID = "ABCD-1234";
  private static final AtomicInteger TOP = new AtomicInteger();

  /** A node of the fake document tree. */
  private final class Node {
    final DocumentFile doc = mock(DocumentFile.class);
    final Map<String, Node> kids = new HashMap<>();
    boolean allowCreate = true;
    boolean exists = true;

    Node(boolean directory, Uri uri) {
      when(doc.isDirectory()).thenReturn(directory);
      when(doc.isFile()).thenReturn(!directory);
      when(doc.exists()).thenAnswer(i -> exists);
      when(doc.getUri()).thenReturn(uri);
      when(doc.findFile(anyString()))
          .thenAnswer(
              i -> {
                Node n = kids.get(i.<String>getArgument(0));
                return n == null ? null : n.doc;
              });
      when(doc.createDirectory(anyString()))
          .thenAnswer(
              i -> {
                if (!allowCreate) {
                  return null;
                }
                return dir(i.getArgument(0)).doc;
              });
      when(doc.createFile(anyString(), anyString()))
          .thenAnswer(
              i -> {
                if (!allowCreate) {
                  return null;
                }
                return file(i.getArgument(1), new byte[0]).doc;
              });
    }

    Node dir(String name) {
      Node n = new Node(true, Uri.parse("content://tree/" + name));
      kids.put(name, n);
      return n;
    }

    Node file(String name, byte[] content) {
      try {
        File backing = temp.newFile();
        Files.write(backing.toPath(), content);
        Node n = new Node(false, Uri.fromFile(backing));
        when(n.doc.length()).thenReturn((long) content.length);
        when(n.doc.lastModified()).thenReturn(1234L);
        when(n.doc.canRead()).thenReturn(true);
        when(n.doc.canWrite()).thenReturn(true);
        kids.put(name, n);
        return n;
      } catch (IOException e) {
        throw new AssertionError(e);
      }
    }
  }

  @Rule public TemporaryFolder temp = new TemporaryFolder();

  private final List<FileOutputStream> openStreams = new ArrayList<>();
  private ParcelFileDescriptor lastDescriptor;
  private MockedStatic<ParcelFileDescriptor> descriptors;
  private MockedStatic<DocumentFile> documents;
  private MockedStatic<Platforms> platforms;
  private AppSettings settings;
  private Node root;
  private String top;
  private Node topNode;
  private LollipopFileSystem fs;

  @Before
  public void setUp() throws Exception {
    root = new Node(true, Uri.parse("content://tree/root"));
    top = "t" + TOP.incrementAndGet();
    topNode = root.dir(top);
    documents = mockStatic(DocumentFile.class, CALLS_REAL_METHODS);
    documents.when(() -> DocumentFile.fromTreeUri(any(), any())).thenAnswer(treeOf(() -> root));
    settings = mock(AppSettings.class);
    platforms = mockStatic(Platforms.class);
    platforms.when(Platforms::appSettings).thenReturn(settings);

    StorageVolume primary = volume("primary-uuid", "/storage/emulated/0", true);
    StorageVolume card = volume(UUID, SD, false);
    volumes(null, primary, card);

    TestApp.resolver = mock(ContentResolver.class);
    when(TestApp.resolver.openInputStream(any()))
        .thenAnswer(i -> new FileInputStream(i.<Uri>getArgument(0).getPath()));
    when(TestApp.resolver.openFileDescriptor(any(), anyString()))
        .thenAnswer(
            i -> {
              // a real descriptor is not reachable under Robolectric, so wrap a stream's one
              FileOutputStream out = new FileOutputStream(i.<Uri>getArgument(0).getPath());
              openStreams.add(out);
              ParcelFileDescriptor pfd = mock(ParcelFileDescriptor.class);
              when(pfd.getFileDescriptor()).thenReturn(out.getFD());
              when(pfd.detachFd()).thenReturn(7);
              lastDescriptor = pfd;
              return pfd;
            });
    descriptors = mockStatic(ParcelFileDescriptor.class, CALLS_REAL_METHODS);
    descriptors.when(() -> ParcelFileDescriptor.adoptFd(7)).thenAnswer(i -> lastDescriptor);
    TestApp.externalFilesDirs = new File[0];
    fs = new LollipopFileSystem(realApp());
  }

  private static Application realApp() {
    return androidx.test.core.app.ApplicationProvider.getApplicationContext();
  }

  /** Like the real thing, a tree can't be opened from no URI. */
  private Answer<DocumentFile> treeOf(Supplier<Node> node) {
    return i -> {
      if (i.getArgument(1) == null) {
        throw new NullPointerException("treeUri");
      }
      return node.get().doc;
    };
  }

  private static StorageVolume volume(String uuid, String path, boolean primary) {
    // getPath is a hidden API, so the volume answers by method name
    return mock(
        StorageVolume.class,
        invocation -> {
          switch (invocation.getMethod().getName()) {
            case "getUuid":
              return uuid;
            case "getPath":
              return path;
            case "isPrimary":
              return primary;
            default:
              return null;
          }
        });
  }

  /** getVolumeList is hidden too: the manager answers it by name with these volumes, or throws. */
  private static void volumes(RuntimeException failure, StorageVolume... volumes) {
    TestApp.storage =
        mock(
            StorageManager.class,
            invocation -> {
              if (!"getVolumeList".equals(invocation.getMethod().getName())) {
                return null;
              }
              if (failure != null) {
                throw failure;
              }
              return volumes;
            });
  }

  @After
  public void tearDown() throws IOException {
    for (FileOutputStream out : openStreams) {
      out.close();
    }
    descriptors.close();
    platforms.close();
    documents.close();
    TestApp.storage = null;
    TestApp.resolver = null;
    TestApp.externalFilesDirs = new File[0];
  }

  private File onCard(String relative) {
    return new File(SD + "/" + top + "/" + relative);
  }

  // ---- reading

  @Test
  public void aDocumentOnTheCardAnswersEveryQueryFromTheTree() {
    Node a = topNode.file("a.mp3", new byte[] {1, 2, 3});
    File f = onCard("a.mp3");

    assertSame(a.doc, fs.getDocument(f));
    assertTrue(fs.exists(f));
    assertTrue(fs.isFile(f));
    assertFalse(fs.isDirectory(f));
    assertTrue(fs.canRead(f));
    assertTrue(fs.canWrite(f));
    assertEquals(3, fs.length(f));
    assertEquals(1234, fs.lastModified(f));
  }

  @Test
  public void aFolderOnTheCardIsADirectory() {
    topNode.dir("Music");

    assertTrue(fs.isDirectory(onCard("Music")));
    assertFalse(fs.isFile(onCard("Music")));
  }

  @Test
  public void aDocumentThatIsNotInTheTreeIsMissing() {
    topNode.dir("Music");
    File f = onCard("Music/gone.mp3");

    assertNull(fs.getDocument(f));
    assertFalse(fs.exists(f));
    assertFalse(fs.canRead(f));
    assertFalse(fs.canWrite(f));
    assertEquals(0, fs.length(f));
    assertEquals(0, fs.lastModified(f));
  }

  @Test
  public void aLookedUpDocumentIsCached() {
    topNode.file("c.mp3", new byte[] {1});
    File f = onCard("c.mp3");
    DocumentFile first = fs.getDocument(f);

    topNode.kids.clear();

    assertSame(first, fs.getDocument(f));
  }

  @Test
  public void theConfiguredStorageFolderOnTheCardBecomesTheBase() {
    Node frostwire = new Node(true, Uri.parse("content://tree/frostwire"));
    frostwire.file("b.mp3", new byte[] {9});
    documents
        .when(() -> DocumentFile.fromTreeUri(any(), any()))
        .thenAnswer(treeOf(() -> frostwire));
    when(settings.string(Constants.PREF_KEY_STORAGE_PATH)).thenReturn(SD + "/FrostWire");

    assertSame(frostwire.kids.get("b.mp3").doc, fs.getDocument(new File(SD + "/FrostWire/b.mp3")));
  }

  @Test
  public void aStorageFolderOutsideTheCardIsIgnored() {
    when(settings.string(Constants.PREF_KEY_STORAGE_PATH)).thenReturn("/somewhere/else");
    topNode.file("d.mp3", new byte[] {1});

    assertNotNull(fs.getDocument(onCard("d.mp3")));
  }

  // ---- listing

  private static Uri child(String parent, String name) {
    return Uri.parse(
        "content://com.android.externalstorage.documents/tree/"
            + UUID
            + "%3A"
            + parent
            + "/document/"
            + UUID
            + "%3A"
            + parent
            + "%2F"
            + name);
  }

  private static FileFilter suffix(String suffix) {
    return new FileFilter() {
      @Override
      public boolean accept(File file) {
        return file.getName().endsWith(suffix);
      }

      @Override
      public void file(File file) {}
    };
  }

  private DocumentFile docWithUri(Uri uri) {
    DocumentFile d = mock(DocumentFile.class);
    when(d.getUri()).thenReturn(uri);
    return d;
  }

  @Test
  public void listingACardFolderMapsTheDocumentsBackToFiles() {
    Node dir = topNode.dir("Music");
    DocumentFile[] children = {
      docWithUri(child("Music", "a.mp3")), docWithUri(child("Music", "b.txt"))
    };
    when(dir.doc.listFiles()).thenReturn(children);

    File[] mp3 = fs.listFiles(onCard("Music"), suffix(".mp3"));

    assertArrayEquals(new File[] {new File(SD + "/Music/a.mp3")}, mp3);
  }

  @Test
  public void listingACardFolderWithoutAFilterIsEmpty() {
    Node dir = topNode.dir("Music");
    DocumentFile[] children = {docWithUri(child("Music", "a.mp3"))};
    when(dir.doc.listFiles()).thenReturn(children);

    assertEquals(0, fs.listFiles(onCard("Music"), null).length);
  }

  @Test
  public void listingAMissingCardFolderIsNull() {
    assertNull(fs.listFiles(onCard("missing"), null));
  }

  @Test
  public void walkingACardFolderVisitsItsFiles() {
    Node dir = topNode.dir("Walk");
    DocumentFile[] children = {docWithUri(child("Walk", "w.mp3"))};
    when(dir.doc.listFiles()).thenReturn(children);
    final String[] visited = new String[1];

    fs.walk(
        onCard("Walk"),
        new FileFilter() {
          @Override
          public boolean accept(File file) {
            return true;
          }

          @Override
          public void file(File file) {
            visited[0] = file.getName();
          }
        });

    assertEquals("w.mp3", visited[0]);
  }

  // ---- creating folders

  @Test
  public void mkdirsCreatesTheMissingFoldersOfTheCard() {
    assertTrue(fs.mkdirs(onCard("new/deeper")));

    assertNotNull(topNode.kids.get("new"));
    assertNotNull(topNode.kids.get("new").kids.get("deeper"));
  }

  @Test
  public void mkdirsOfAFolderTheCardAlreadyHasCreatesNothing() {
    topNode.dir("have");
    File have = onCard("have");
    assertTrue(fs.isDirectory(have));

    assertFalse(fs.mkdirs(have));
    verify(topNode.doc, never()).createDirectory("have");
  }

  @Test
  public void mkdirsFailsWhenTheCardRefusesToCreateAFolder() {
    topNode.allowCreate = false;

    assertFalse(fs.mkdirs(onCard("refused")));
  }

  @Test
  public void mkdirsCreatesTheFrostWireFolderWhenTheCardLacksIt() {
    // the storage path points at a FrostWire folder that does not exist yet on the card
    when(settings.string(Constants.PREF_KEY_STORAGE_PATH)).thenReturn(SD + "/FrostWire");
    Node missing = new Node(true, Uri.parse("content://tree/frostwire"));
    missing.exists = false;
    documents
        .when(() -> DocumentFile.fromTreeUri(any(), any()))
        .thenAnswer(
            i ->
                i.<Uri>getArgument(1).toString().endsWith("%3AFrostWire") ? missing.doc : root.doc);

    assertTrue(fs.mkdirs(new File(SD + "/FrostWire/Torrent Data")));

    assertNotNull(root.kids.get("FrostWire"));
    assertNotNull(root.kids.get("FrostWire").kids.get("Torrent Data"));
  }

  @Test
  public void mkdirsFailsWhenTheFrostWireFolderCannotBeCreated() {
    when(settings.string(Constants.PREF_KEY_STORAGE_PATH)).thenReturn(SD + "/FrostWire");
    Node missing = new Node(true, Uri.parse("content://tree/frostwire"));
    missing.exists = false;
    root.allowCreate = false;
    documents
        .when(() -> DocumentFile.fromTreeUri(any(), any()))
        .thenAnswer(
            i ->
                i.<Uri>getArgument(1).toString().endsWith("%3AFrostWire") ? missing.doc : root.doc);

    assertFalse(fs.mkdirs(new File(SD + "/FrostWire/Torrent Data")));
  }

  // ---- copying and writing

  @Test
  public void copyingFromTheCardToARealFileStreamsTheDocument() throws IOException {
    topNode.file("song.mp3", "music".getBytes(StandardCharsets.UTF_8));
    File dest = new File(temp.getRoot(), "song-copy.mp3");

    assertTrue(fs.copy(onCard("song.mp3"), dest));

    assertEquals("music", new String(Files.readAllBytes(dest.toPath()), StandardCharsets.UTF_8));
  }

  @Test
  public void copyingFromAMissingCardFileFailsAndSaysWhy() {
    assertFalse(fs.copy(onCard("nothing.mp3"), new File(temp.getRoot(), "x.mp3")));

    assertNotNull(fs.lastCopyError());
  }

  @Test
  public void copyingToACardFolderTheCardRefusesFails() throws IOException {
    File source = temp.newFile("source.mp3");
    Files.write(source.toPath(), new byte[] {1});
    topNode.dir("ro").allowCreate = false;

    assertFalse(fs.copy(source, onCard("ro/dest.mp3")));

    assertNotNull(fs.lastCopyError());
  }

  @Test
  public void aFailingStreamIsReportedAsTheCopyError() throws Exception {
    topNode.file("bad.mp3", new byte[] {1});
    doReturn(null).when(TestApp.resolver).openInputStream(any());

    assertFalse(fs.copy(onCard("bad.mp3"), new File(temp.getRoot(), "bad-copy.mp3")));

    assertNotNull(fs.lastCopyError());
  }

  @Test
  public void writingToTheCardCreatesTheFileAndStoresTheBytes() throws IOException {
    Node dir = topNode.dir("out");

    assertTrue(fs.write(onCard("out/data.bin"), new byte[] {4, 5, 6}));

    Node created = dir.kids.get("data.bin");
    assertNotNull(created);
    assertArrayEquals(
        new byte[] {4, 5, 6},
        Files.readAllBytes(new File(created.doc.getUri().getPath()).toPath()));
  }

  @Test
  public void writingOverAFolderOfTheSameNameFails() {
    topNode.dir("clash").dir("data.bin");

    assertFalse(fs.write(onCard("clash/data.bin"), new byte[] {1}));
  }

  @Test
  public void writingFailsWhenTheCardRefusesToCreateTheFile() {
    topNode.dir("ro2").allowCreate = false;

    assertFalse(fs.write(onCard("ro2/data.bin"), new byte[] {1}));
  }

  @Test
  public void writingFailsWhenTheDocumentCannotBeOpened() throws Exception {
    topNode.dir("nofd");
    doReturn(null).when(TestApp.resolver).openFileDescriptor(any(), anyString());

    assertFalse(fs.write(onCard("nofd/data.bin"), new byte[] {1}));
  }

  @Test
  public void aWrittenFileIsFoundAgainThroughTheCache() {
    topNode.dir("cached");
    File f = onCard("cached/data.bin");
    assertTrue(fs.write(f, new byte[] {1}));

    assertTrue(fs.write(f, new byte[] {2}));
  }

  // ---- file descriptors

  @Test
  public void aCardFileCanBeOpenedAsAFileDescriptor() {
    topNode.file("fd.bin", new byte[] {1});

    assertTrue(fs.openFD(onCard("fd.bin"), "rw") > 0);
  }

  @Test
  public void anUnopenableCardFileHasNoDescriptor() throws Exception {
    topNode.file("nofd.bin", new byte[] {1});
    doReturn(null).when(TestApp.resolver).openFileDescriptor(any(), anyString());

    assertEquals(-1, fs.openFD(onCard("nofd.bin"), "r"));
  }

  @Test
  public void aFailingResolverGivesNoDescriptor() throws Exception {
    topNode.file("boom.bin", new byte[] {1});
    doThrow(new SecurityException("revoked"))
        .when(TestApp.resolver)
        .openFileDescriptor(any(), anyString());

    assertEquals(-1, fs.openFD(onCard("boom.bin"), "r"));
  }

  @Test
  public void aCardFileTheCardWillNotCreateHasNoDescriptor() {
    topNode.dir("ro3").allowCreate = false;

    assertEquals(-1, fs.openFD(onCard("ro3/new.bin"), "w"));
  }

  // ---- volumes and tree URIs

  private static final String TREE =
      "content://com.android.externalstorage.documents/tree/" + UUID + "%3AMusic%2FRock";

  @Test
  public void treeUrisOfTheCardResolveToItsMountPoint() {
    assertEquals(SD + "/Music/Rock", fs.getTreePath(Uri.parse(TREE)));
  }

  @Test
  public void treeUrisOfThePrimaryVolumeResolveToItsMountPoint() {
    Uri tree = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADownload");

    assertEquals("/storage/emulated/0/Download", fs.getTreePath(tree));
  }

  @Test
  public void aTreeUriWithoutAPathIsTheVolumeRoot() {
    Uri tree = Uri.parse("content://com.android.externalstorage.documents/tree/" + UUID);

    assertEquals(SD, fs.getTreePath(tree));
  }

  @Test
  public void aMountPointWithATrailingSlashIsTrimmed() {
    volumes(null, volume(UUID, SD + "/", false));

    assertEquals(SD + "/Music/Rock", fs.getTreePath(Uri.parse(TREE)));
  }

  @Test
  public void aDocumentUriResolvesToTheDocumentPath() {
    assertEquals(SD + "/Music/a.mp3", fs.getDocumentPath(child("Music", "a.mp3")));
  }

  @Test
  public void anUnknownVolumeResolvesToTheRoot() {
    Uri tree = Uri.parse("content://com.android.externalstorage.documents/tree/ZZZZ-0000%3AX");

    assertEquals("/", fs.getTreePath(tree));
  }

  @Test
  public void aBrokenVolumeListMeansNoDocumentsAndNoPaths() {
    volumes(new IllegalStateException("no volumes"));
    Uri tree = Uri.parse(TREE);

    assertEquals("/", fs.getTreePath(tree));
    assertNull(fs.getDocument(onCard("a.mp3")));
    assertFalse(fs.mkdirs(onCard("n")));
  }

  // ---- external files dirs

  @Test
  public void aSecondaryExternalFilesDirMakesItsRootACardPath() throws IOException {
    File card = temp.newFolder("realcard");
    File secondary = new File(card, "Android/data/com.frostwire.android/files/external");
    File elsewhere = temp.newFolder("elsewhere");
    TestApp.externalFilesDirs = new File[] {null, secondary, elsewhere};

    assertEquals(card.getCanonicalPath(), fs.getExtSdCardFolder(new File(card, "Music/a.mp3")));
  }
}
