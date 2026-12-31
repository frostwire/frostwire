/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import android.app.Application;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.search.relay.ShareVisibilityPolicy;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.transfers.TransferState;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.quality.Strictness;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AndroidShareVisibilityTest {
  @Test
  public void catalogRequiresSeedingWhileOrdinarySharingSurvivesCatalogOptOut() {
    AtomicBoolean participating = new AtomicBoolean(true);
    AtomicBoolean consent = new AtomicBoolean(true);
    AtomicBoolean live = new AtomicBoolean(true);
    AtomicReference<TransferState> transfer = new AtomicReference<>(TransferState.SEEDING);
    Function<String, AtomicReference<TransferState>> lookup = hash -> live.get() ? transfer : null;
    ShareVisibilityPolicy catalog =
        AndroidShareVisibility.catalogPolicy(
            participating::get, consent::get, lookup, AtomicReference::get);
    AndroidShareVisibility ordinary =
        new AndroidShareVisibility(participating::get, hash -> lookup.apply(hash) != null);

    assertTrue(catalog.isVisible("abcd"));
    assertTrue(ordinary.isVisible("abcd"));
    transfer.set(TransferState.DOWNLOADING);
    assertFalse("an active download is not browsable", catalog.isVisible("abcd"));
    assertTrue("downloads remain eligible for ordinary sharing", ordinary.isVisible("abcd"));
    transfer.set(TransferState.SEEDING);
    consent.set(false);
    assertFalse(catalog.isVisible("abcd"));
    assertTrue("catalog opt-out does not disable SEARCH/METADATA", ordinary.isVisible("abcd"));
    consent.set(true);
    assertTrue("consent is live, not captured at construction", catalog.isVisible("abcd"));
    live.set(false);
    assertFalse("a removed transfer is not browsable", catalog.isVisible("abcd"));
    assertFalse(ordinary.isVisible("abcd"));
    live.set(true);
    participating.set(false);
    assertFalse(catalog.isVisible("abcd"));
    assertFalse(ordinary.isVisible("abcd"));
  }

  @Test
  public void catalogOptOutDoesNotPerformLiveOrNativeStateLookup() {
    AtomicBoolean participating = new AtomicBoolean(true);
    AtomicBoolean consent = new AtomicBoolean(false);
    AtomicInteger lookups = new AtomicInteger();
    AtomicInteger stateReads = new AtomicInteger();
    ShareVisibilityPolicy catalog =
        AndroidShareVisibility.catalogPolicy(
            participating::get,
            consent::get,
            hash -> {
              lookups.incrementAndGet();
              return new Object();
            },
            transfer -> {
              stateReads.incrementAndGet();
              return TransferState.SEEDING;
            });

    assertFalse(catalog.isVisible("abcd"));
    assertEquals(0, lookups.get());
    assertEquals(0, stateReads.get());
    consent.set(true);
    participating.set(false);
    assertFalse(catalog.isVisible("abcd"));
    assertEquals(0, lookups.get());
    assertEquals(0, stateReads.get());
    participating.set(true);
    assertTrue(catalog.isVisible("ABCD"));
    assertEquals(1, lookups.get());
    assertEquals(1, stateReads.get());
  }

  @Test
  public void catalogConsentAndParticipationRevokedDuringLookupFailClosed() {
    for (boolean revokeConsent : new boolean[] {true, false}) {
      AtomicBoolean participating = new AtomicBoolean(true);
      AtomicBoolean consent = new AtomicBoolean(true);
      ShareVisibilityPolicy catalog =
          AndroidShareVisibility.catalogPolicy(
              participating::get,
              consent::get,
              hash -> {
                (revokeConsent ? consent : participating).set(false);
                return new Object();
              },
              transfer -> TransferState.SEEDING);
      assertFalse("permission must be rechecked after live lookup", catalog.isVisible("abcd"));
    }
  }

  @Test
  public void catalogConsentRevokedDuringStateReadFailsClosed() {
    AtomicBoolean consent = new AtomicBoolean(true);
    AtomicInteger reads = new AtomicInteger();
    ShareVisibilityPolicy catalog =
        AndroidShareVisibility.catalogPolicy(
            () -> true,
            consent::get,
            hash -> new Object(),
            transfer -> {
              reads.incrementAndGet();
              consent.set(false);
              return TransferState.SEEDING;
            });
    assertFalse(catalog.isVisible("abcd"));
    assertEquals(1, reads.get());
    assertFalse(catalog.isVisible("abcd"));
    assertEquals("subsequent opt-out must not read state", 1, reads.get());
  }

  @Test
  public void catalogMissingTransferOrUnavailableStateFailsClosed() {
    AtomicInteger reads = new AtomicInteger();
    ShareVisibilityPolicy missing =
        AndroidShareVisibility.catalogPolicy(
            () -> true,
            () -> true,
            hash -> null,
            transfer -> {
              reads.incrementAndGet();
              return TransferState.SEEDING;
            });
    assertFalse(missing.isVisible("abcd"));
    assertEquals(0, reads.get());
    ShareVisibilityPolicy unavailable =
        AndroidShareVisibility.catalogPolicy(
            () -> true,
            () -> true,
            hash -> new Object(),
            transfer -> {
              throw new IllegalStateException("native handle removed");
            });
    assertFalse(unavailable.isVisible("abcd"));
    ShareVisibilityPolicy unknown =
        AndroidShareVisibility.catalogPolicy(
            () -> true, () -> true, hash -> new Object(), transfer -> null);
    assertFalse(unknown.isVisible("abcd"));
  }

  @Test
  public void hybridTorrentCanBeLookedUpByItsIndexedV1Hash() {
    String v1 = "512e9d91e069d560df9225017543f17e29973cd0";
    UIBittorrentDownload ui = mock(UIBittorrentDownload.class);
    assertSame(
        ui,
        AndroidShareVisibility.resolve(
            v1, key -> null, List.of(ui), candidate -> v1.toUpperCase()));
    assertNull(
        AndroidShareVisibility.resolve(
            "0000000000000000000000000000000000000000", key -> null, List.of(ui), candidate -> v1));
  }

  @Test
  public void distinctWrappersOfTheSameNativeTorrentAreTheSameTransfer() {
    // BTEngine callbacks and ensureUiDownload() each build their own BTDownload wrapper for one
    // torrent. A freshly seeded YouTube/HTTP file was never indexed because the callback wrapper
    // was not the UI row's object; only the native torrent identity matters.
    String[] callback = {"native-torrent-1"};
    String[] uiRow = {new String("native-torrent-1")};
    String[] readded = {"native-torrent-2"};
    java.util.function.Function<String[], String> handleOf = w -> w[0];
    java.util.function.BiPredicate<String, String> sameNative = String::equals;

    assertTrue(AndroidShareVisibility.sameTorrent(callback, uiRow, handleOf, sameNative));
    assertTrue(AndroidShareVisibility.sameTorrent(uiRow, uiRow, handleOf, sameNative));
    assertFalse(
        "a removed and re-added torrent is a different native object",
        AndroidShareVisibility.sameTorrent(callback, readded, handleOf, sameNative));
    assertFalse(AndroidShareVisibility.sameTorrent(callback, null, handleOf, sameNative));
    assertFalse(
        "missing native handle fails closed",
        AndroidShareVisibility.sameTorrent(callback, new String[] {null}, handleOf, sameNative));
    assertFalse(
        "a removed native handle fails closed",
        AndroidShareVisibility.sameTorrent(
            callback,
            uiRow,
            handleOf,
            (a, b) -> {
              throw new IllegalStateException("handle removed");
            }));
  }

  // Visibility matrix without native handles: eligibility is decided by the
  // live-transfer predicate and participation flag, never by parsing metadata.
  @Test
  public void onlyLiveActivePublicTransfersAreEligible() {
    UIBittorrentDownload ui =
        mock(UIBittorrentDownload.class, withSettings().stubOnly().strictness(Strictness.LENIENT));
    when(ui.getDl()).thenReturn(null);
    when(ui.isSharingPaused()).thenReturn(false);
    when(ui.isRemovedFromSharing()).thenReturn(false);
    // Null download fails closed without touching native handles.
    assertFalse(AndroidShareVisibility.isLiveTransfer("abcd", null, hash -> ui));
    assertFalse(AndroidShareVisibility.isLiveTransfer("abcd", null, hash -> null));
    BittorrentDownload metadataOnly = mock(BittorrentDownload.class);
    assertFalse(AndroidShareVisibility.isLiveTransfer("abcd", null, hash -> metadataOnly));
  }

  @Test
  public void optOutAndWithdrawalAffectEverySubsequentCheckWithoutRestart() {
    AtomicBoolean participating = new AtomicBoolean(true);
    AtomicBoolean shared = new AtomicBoolean(true);
    AndroidShareVisibility policy =
        new AndroidShareVisibility(participating::get, hash -> shared.get());
    assertTrue(policy.isVisible("abcd"));
    shared.set(false);
    assertFalse(policy.isVisible("abcd"));
    shared.set(true);
    participating.set(false);
    assertFalse(policy.isVisible("abcd"));
  }

  @Test
  public void revocationDuringNativeLookupFailsClosed() {
    AtomicBoolean participating = new AtomicBoolean(true);
    AndroidShareVisibility policy =
        new AndroidShareVisibility(
            participating::get,
            hash -> {
              participating.set(false);
              return true;
            });
    assertFalse(policy.isVisible("abcd"));
  }

  @Test
  public void missingAndUnavailableMetadataFailClosed() {
    AndroidShareVisibility policy =
        new AndroidShareVisibility(
            () -> true,
            hash -> {
              throw new IllegalStateException("Native handle removed");
            });
    assertFalse(policy.isVisible("abcd"));
    assertFalse(policy.isVisible(null));
  }

  @Test
  public void replacementDuringMetadataLookupRevokesOldTransfer() {
    // A lookup that resolves to a different UI object on recheck revokes the old transfer,
    // even without dereferencing native handles.
    UIBittorrentDownload first =
        mock(UIBittorrentDownload.class, withSettings().stubOnly().strictness(Strictness.LENIENT));
    UIBittorrentDownload second =
        mock(UIBittorrentDownload.class, withSettings().stubOnly().strictness(Strictness.LENIENT));
    when(first.getDl()).thenReturn(null);
    when(second.getDl()).thenReturn(null);
    java.util.concurrent.atomic.AtomicInteger lookups =
        new java.util.concurrent.atomic.AtomicInteger();
    assertFalse(
        AndroidShareVisibility.isLiveTransfer(
            "abcd", null, hash -> lookups.getAndIncrement() == 0 ? first : second));
    assertFalse(AndroidShareVisibility.isLiveTransfer("abcd", null, hash -> first));
  }

  /** A UI row whose torrent is valid, public and running, with every handle mocked. */
  private static final class LiveRow {
    final UIBittorrentDownload ui =
        mock(UIBittorrentDownload.class, withSettings().stubOnly().strictness(Strictness.LENIENT));
    final com.frostwire.bittorrent.BTDownload download =
        mock(
            com.frostwire.bittorrent.BTDownload.class,
            withSettings().stubOnly().strictness(Strictness.LENIENT));
    final com.frostwire.jlibtorrent.TorrentHandle handle =
        mock(
            com.frostwire.jlibtorrent.TorrentHandle.class,
            withSettings().stubOnly().strictness(Strictness.LENIENT));
    final com.frostwire.jlibtorrent.TorrentInfo info =
        mock(
            com.frostwire.jlibtorrent.TorrentInfo.class,
            withSettings().stubOnly().strictness(Strictness.LENIENT));

    LiveRow() {
      when(ui.getDl()).thenReturn(download);
      when(download.getTorrentHandle()).thenReturn(handle);
      when(handle.isValid()).thenReturn(true);
      when(handle.torrentFile()).thenReturn(info);
      when(info.isValid()).thenReturn(true);
    }

    boolean live() {
      return AndroidShareVisibility.isLiveTransfer("abcd", null, hash -> ui);
    }
  }

  @Test
  public void catalogRechecksHybridSeedWithoutAnotherSnapshot() {
    LiveRow row = new LiveRow();
    when(row.download.getState()).thenReturn(TransferState.SEEDING);
    when(row.download.getV1InfoHash()).thenReturn("ABCD");
    when(row.ui.getInfoHash()).thenReturn("native");
    TransferManager manager = mock(TransferManager.class);
    when(manager.getTransfers()).thenReturn(List.of(row.ui));
    when(manager.getBittorrentDownload("native")).thenReturn(row.ui).thenReturn(null);
    try (var singleton = org.mockito.Mockito.mockStatic(TransferManager.class)) {
      singleton.when(TransferManager::instance).thenReturn(manager);
      var scan =
          AndroidShareVisibility.catalogPolicy(() -> true, () -> true).publiclySharedHashes();
      assertEquals(java.util.Set.of("abcd"), scan.hashes());
      assertTrue(scan.recheck().isVisible("abcd"));
      assertFalse(scan.recheck().isVisible("abcd"));
      org.mockito.Mockito.verify(manager).getTransfers();
    }
  }

  @Test
  public void aRunningPublicTorrentIsLive() {
    assertTrue(new LiveRow().live());
  }

  @Test
  public void everyWayOfStoppingSharingMakesTheTorrentInvisible() {
    LiveRow removed = new LiveRow();
    when(removed.ui.isRemovedFromSharing()).thenReturn(true);
    assertFalse("removed from sharing", removed.live());

    LiveRow sharingPaused = new LiveRow();
    when(sharingPaused.ui.isSharingPaused()).thenReturn(true);
    assertFalse("sharing paused", sharingPaused.live());

    LiveRow wasPaused = new LiveRow();
    when(wasPaused.download.wasPaused()).thenReturn(true);
    assertFalse("was paused", wasPaused.live());

    LiveRow paused = new LiveRow();
    when(paused.download.isPaused()).thenReturn(true);
    assertFalse("paused", paused.live());
  }

  @Test
  public void missingInvalidOrPrivateTorrentsAreNeverShared() {
    LiveRow noHandle = new LiveRow();
    when(noHandle.download.getTorrentHandle()).thenReturn(null);
    assertFalse(noHandle.live());

    LiveRow invalidHandle = new LiveRow();
    when(invalidHandle.handle.isValid()).thenReturn(false);
    assertFalse(invalidHandle.live());

    LiveRow noInfo = new LiveRow();
    when(noInfo.handle.torrentFile()).thenReturn(null);
    assertFalse(noInfo.live());

    LiveRow invalidInfo = new LiveRow();
    when(invalidInfo.info.isValid()).thenReturn(false);
    assertFalse(invalidInfo.live());

    LiveRow privateTorrent = new LiveRow();
    when(privateTorrent.info.isPrivate()).thenReturn(true);
    assertFalse("private torrents are never advertised", privateTorrent.live());
  }

  @Test
  public void anExpectedDownloadMustBeTheSameNativeTorrent() {
    LiveRow row = new LiveRow();
    com.frostwire.bittorrent.BTDownload sameWrapper = row.download;
    assertTrue(AndroidShareVisibility.isLiveTransfer("abcd", sameWrapper, hash -> row.ui));
    com.frostwire.bittorrent.BTDownload other =
        mock(
            com.frostwire.bittorrent.BTDownload.class,
            withSettings().stubOnly().strictness(Strictness.LENIENT));
    assertFalse(
        "a wrapper without a native handle cannot be proven to be the same torrent",
        AndroidShareVisibility.isLiveTransfer("abcd", other, hash -> row.ui));
  }

  @Test
  public void aReplacedRowDuringTheRecheckRevokesTheTransfer() {
    LiveRow first = new LiveRow();
    LiveRow second = new LiveRow();
    AtomicInteger lookups = new AtomicInteger();
    assertFalse(
        AndroidShareVisibility.isLiveTransfer(
            "abcd", null, hash -> lookups.getAndIncrement() == 0 ? first.ui : second.ui));
  }

  @Test
  public void hybridTorrentsAreResolvedByTheirV1HashFromTheTransferList() {
    LiveRow row = new LiveRow();
    String v1 = "512e9d91e069d560df9225017543f17e29973cd0";
    com.frostwire.jlibtorrent.Sha1Hash hash = mock(com.frostwire.jlibtorrent.Sha1Hash.class);
    when(hash.toHex()).thenReturn(v1);
    when(row.info.infoHashV1()).thenReturn(hash);
    assertTrue(
        AndroidShareVisibility.isLiveTransfer(
            v1.toUpperCase(), null, key -> null, () -> List.of(row.ui)));
    assertFalse(
        "an unrelated hash is not found",
        AndroidShareVisibility.isLiveTransfer(
            "0000000000000000000000000000000000000000", null, key -> null, () -> List.of(row.ui)));
    when(row.info.infoHashV1()).thenReturn(null);
    assertFalse(
        "no v1 hash cannot match",
        AndroidShareVisibility.isLiveTransfer(v1, null, key -> null, () -> List.of(row.ui)));
  }

  @Test
  public void v1HashLookupFailsClosedWhenTheNativeTorrentIsGone() {
    java.util.function.Supplier<List<UIBittorrentDownload>> none = () -> List.of();
    assertFalse(AndroidShareVisibility.isLiveTransfer("abcd", null, key -> null, none));
    for (int variant = 0; variant < 5; variant++) {
      LiveRow row = new LiveRow();
      switch (variant) {
        case 0:
          when(row.ui.getDl()).thenReturn(null);
          break;
        case 1:
          when(row.download.getTorrentHandle()).thenReturn(null);
          break;
        case 2:
          when(row.handle.isValid()).thenReturn(false);
          break;
        case 3:
          when(row.handle.torrentFile()).thenReturn(null);
          break;
        default:
          when(row.handle.torrentFile()).thenThrow(new IllegalStateException("handle removed"));
          break;
      }
      assertFalse(
          "variant " + variant,
          AndroidShareVisibility.isLiveTransfer("abcd", null, key -> null, () -> List.of(row.ui)));
    }
  }

  @Test
  public void defaultPolicyAsksTheTransferManagerAndFailsClosedWithoutOne() {
    AndroidShareVisibility policy = new AndroidShareVisibility(() -> true);
    // No TransferManager exists in a plain unit test: the lookup throws and the policy denies.
    assertFalse(policy.isVisible("abcd"));
    assertFalse(AndroidShareVisibility.catalogPolicy(() -> true, () -> true).isVisible("abcd"));
  }
}
