/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.transfers.TransferState;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The filter of the Transfers tab changes what the table shows, not which transfers there are. */
class HiddenTransfersTest {

  private final List<String> paused = new CopyOnWriteArrayList<>();
  private volatile String hiddenPrefix = "hidden";
  private BTDownloadRowFilteredModel model;

  @Test
  void turningSeedingOffAlsoPausesTheHiddenFinishedTransfers() throws Exception {
    fill(
        transfer("shown", true, TransferState.SEEDING),
        transfer("hidden", true, TransferState.SEEDING),
        transfer("hidden unfinished", false, TransferState.DOWNLOADING));

    BTDownloadMediator.stopCompleted(model);

    assertEquals(List.of("shown", "hidden"), paused);
  }

  @Test
  void theCountsIncludeHiddenTransfers() throws Exception {
    fill(
        transfer("shown", false, TransferState.DOWNLOADING),
        transfer("hidden 1", false, TransferState.DOWNLOADING),
        transfer("hidden 2", true, TransferState.SEEDING),
        transfer("hidden 3", true, TransferState.PAUSED));

    model.getActiveDownloads(); // counts in the background
    BackgroundQueuedExecutorService.submit(() -> null).get(60, TimeUnit.SECONDS);

    assertEquals(2, model.getActiveDownloads());
    assertEquals(1, model.getActiveUploads());
  }

  @Test
  void aReaderSeesEveryTransferOnceWhileTheFilterChanges() throws Exception {
    BTDownload[] transfers = new BTDownload[60];
    for (int i = 0; i < transfers.length; i++) {
      transfers[i] = transfer((i % 2) + " " + i, true, TransferState.SEEDING);
    }
    hiddenPrefix = "none";
    fill(transfers);
    AtomicBoolean done = new AtomicBoolean();
    AtomicReference<String> wrong = new AtomicReference<>();
    CountDownLatch reading = new CountDownLatch(1);
    Thread reader =
        new Thread(
            () -> {
              while (!done.get() && wrong.get() == null) {
                try {
                  List<BTDownload> seen = model.snapshotAllDownloads();
                  reading.countDown();
                  int different = new HashSet<>(seen).size();
                  if (seen.size() != transfers.length || different != transfers.length) {
                    wrong.set(seen.size() + " transfers, " + different + " different");
                  }
                } catch (RuntimeException e) {
                  wrong.set(e.toString());
                }
              }
            });
    reader.start();
    try {
      assertTrue(reading.await(60, TimeUnit.SECONDS));
      for (int i = 0; i < 2_000 && wrong.get() == null; i++) {
        hiddenPrefix = String.valueOf(i % 2);
        SwingUtilities.invokeAndWait(model::filtersChanged);
        assertEquals(transfers.length / 2, model.getRowCount());
        assertEquals(-1, model.getRow(transfers[i % 2]), "the other half is hidden now");
      }
    } finally {
      done.set(true);
      reader.join();
    }
    assertNull(wrong.get());
  }

  private void fill(BTDownload... transfers) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          model =
              new BTDownloadRowFilteredModel(
                  line -> !line.getInitializeObject().getDisplayName().startsWith(hiddenPrefix));
          for (BTDownload transfer : transfers) {
            model.add(transfer);
          }
        });
  }

  private BTDownload transfer(String name, boolean completed, TransferState state) {
    return (BTDownload)
        Proxy.newProxyInstance(
            BTDownload.class.getClassLoader(),
            new Class<?>[] {BTDownload.class},
            (proxy, method, args) ->
                switch (method.getName()) {
                  case "getDisplayName", "getHash", "toString" -> name;
                  case "isCompleted" -> completed;
                  case "getState" -> state;
                  case "pause" -> {
                    paused.add(name);
                    yield null;
                  }
                  case "equals" -> proxy == args[0];
                  case "hashCode" -> System.identityHashCode(proxy);
                  default -> zeroOf(method.getReturnType());
                });
  }

  private static Object zeroOf(Class<?> type) {
    if (type == boolean.class) return false;
    if (type == int.class) return 0;
    if (type == long.class) return 0L;
    if (type == double.class) return 0d;
    if (type == float.class) return 0f;
    return null;
  }
}
