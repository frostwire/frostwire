/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.frostwire.util.FileKinds;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which kind each file name extension is, for the search tabs and the library. */
class MediaTypeTest {

  private static void assertKind(MediaType kind, String... extensions) {
    for (String extension : extensions) {
      assertSame(kind, MediaType.getMediaTypeForExtension(extension), extension);
    }
  }

  @Test
  void everyKindKnowsItsExtensions() {
    assertKind(MediaType.getAudioMediaType(), "mp3", "flac", "opus", "oga", "m4b", "amr");
    assertKind(MediaType.getVideoMediaType(), "mp4", "webm", "m4v", "srt");
    assertKind(MediaType.getImageMediaType(), "jpg", "webp", "heic", "avif", "svg");
    assertKind(MediaType.getDocumentMediaType(), "pdf", "xlsx", "pptx", "odt", "ods", "odp");
    assertKind(MediaType.getProgramMediaType(), "exe", "zip", "7z", "dmg", "deb");
    assertKind(MediaType.getTorrentMediaType(), "torrent");
    assertNull(MediaType.getMediaTypeForExtension("zzzzqq"));
  }

  @Test
  void anExtensionOfTwoKindsHasOneWinner() {
    // "rm" is audio and video, "eps" a picture and a document
    assertKind(MediaType.getVideoMediaType(), "rm", "ram", "mp2");
    assertKind(MediaType.getImageMediaType(), "eps");
  }

  @Test
  void aWebmIsNotAPicture() {
    assertFalse(MediaType.getImageMediaType().matches("a.webm"));
  }

  @Test
  void theListsAreThoseOfBothApps() {
    assertEquals(Set.copyOf(FileKinds.AUDIO), MediaType.getAudioMediaType().getExtensions());
    assertEquals(Set.copyOf(FileKinds.VIDEO), MediaType.getVideoMediaType().getExtensions());
    assertEquals(Set.copyOf(FileKinds.PICTURES), MediaType.getImageMediaType().getExtensions());
    assertEquals(Set.copyOf(FileKinds.DOCUMENTS), MediaType.getDocumentMediaType().getExtensions());
  }
}
