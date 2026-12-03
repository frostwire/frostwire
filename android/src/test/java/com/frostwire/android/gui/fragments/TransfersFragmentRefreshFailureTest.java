/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import androidx.recyclerview.widget.RecyclerView;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.util.TransferUpdateExecutor;
import com.frostwire.transfers.Transfer;
import com.frostwire.transfers.TransferState;
import com.google.android.material.tabs.TabLayout;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The transfers list refreshes in the background and paints on the UI thread. A refresh that fails
 * on either side is logged and the list keeps what it showed, and the selected tab follows the
 * selected status even when the timer asks from a thread that is not the UI thread.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TransfersFragmentRefreshFailureTest {
  private MockedStatic<TransferManager> transferManagers;
  private MockedStatic<NetworkManager> networkManagers;
  private MockedStatic<ConfigurationManager> configurations;
  private TransferManager transferManager;
  private final List<Transfer> transfers = new ArrayList<>();

  @Before
  public void setUp() {
    transferManager = mock(TransferManager.class);
    transferManagers = mockStatic(TransferManager.class);
    networkManagers = mockStatic(NetworkManager.class);
    configurations = mockStatic(ConfigurationManager.class);
    transferManagers.when(TransferManager::instance).thenReturn(transferManager);
    networkManagers.when(NetworkManager::instance).thenReturn(mock(NetworkManager.class));
    configurations
        .when(ConfigurationManager::instance)
        .thenReturn(mock(ConfigurationManager.class));
    when(transferManager.getTransfers()).thenReturn(transfers);
    TestFragment.updateFails = false;
    TestFragment.updateCalls = 0;
    TestFragment.executorRunsTasks = true;
  }

  @After
  public void tearDown() {
    configurations.close();
    networkManagers.close();
    transferManagers.close();
  }

  private static Transfer transfer(String name, TransferState state, long created) {
    Transfer t = mock(Transfer.class);
    when(t.getDisplayName()).thenReturn(name);
    when(t.getState()).thenReturn(state);
    when(t.getCreated()).thenReturn(new Date(created));
    return t;
  }

  private static int count(TransfersFragment fragment) {
    RecyclerView list = fragment.requireView().findViewById(R.id.fragment_transfers_list);
    return list.getAdapter() == null ? -1 : list.getAdapter().getItemCount();
  }

  private TestFragment launchWithTwoTransfers() throws Exception {
    transfers.add(transfer("downloading", TransferState.DOWNLOADING, 2));
    transfers.add(transfer("seeding", TransferState.SEEDING, 1));
    TestFragment fragment = new TestFragment();
    FragmentTestHost.launch(fragment);
    shadowOf(Looper.getMainLooper()).idle();
    FragmentTestHost.settleUntil(() -> count(fragment) == 2);
    return fragment;
  }

  @Test
  public void aRefreshThatCannotReadTheTransfersKeepsTheList() throws Exception {
    TestFragment fragment = launchWithTwoTransfers();

    when(transferManager.getTransfers()).thenThrow(new IllegalStateException("engine is gone"));
    fragment.onTime(true);
    shadowOf(Looper.getMainLooper()).idle();

    assertEquals(2, count(fragment));
    assertEquals(0, TestFragment.updateCalls);
  }

  @Test
  public void aListUpdateThatFailsOnTheUiThreadDoesNotEscapeTheTimer() throws Exception {
    TestFragment fragment = launchWithTwoTransfers();
    TestFragment.updateFails = true;

    fragment.onTime(true);
    shadowOf(Looper.getMainLooper()).idle();

    assertTrue("the update was attempted", TestFragment.updateCalls > 0);
    assertEquals(2, count(fragment));
  }

  @Test
  public void theTimerAsksFromAnotherThreadAndTheSelectedTabIsSelectedOnTheUiThread()
      throws Exception {
    TestFragment fragment = launchWithTwoTransfers();
    TabLayout tabs = fragment.requireView().findViewById(R.id.fragment_transfers_layout_tab_layout);
    // the status moves without its tab following, as when a refresh finds them apart
    java.lang.reflect.Field status = TransfersFragment.class.getDeclaredField("selectedStatus");
    status.setAccessible(true);
    status.set(fragment, TransfersFragment.TransferStatus.SEEDING);
    assertEquals(0, tabs.getSelectedTabPosition());
    // the refresh itself has nowhere to run: only the tab selection is under test
    TestFragment.executorRunsTasks = false;

    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread timer =
        new Thread(
            () -> {
              try {
                fragment.onTime(true);
              } catch (Throwable t) {
                failure.set(t);
              }
            });
    timer.start();
    timer.join(10_000);
    shadowOf(Looper.getMainLooper()).idle();

    assertEquals(null, failure.get());
    assertEquals(2, tabs.getSelectedTabPosition());
  }

  public static class TestFragment extends TransfersFragment {
    static volatile boolean updateFails;
    static volatile int updateCalls;
    static volatile boolean executorRunsTasks = true;

    @Override
    boolean isBittorrentEngineStarted() {
      return false;
    }

    @Override
    public void updateTransferList(TransfersHolder transfersHolder, boolean forceUpdate) {
      updateCalls++;
      if (updateFails) {
        throw new IllegalStateException("cannot paint");
      }
      super.updateTransferList(transfersHolder, forceUpdate);
    }

    @Override
    TransferUpdateExecutor createTransferUpdateExecutor() {
      return new TransferUpdateExecutor() {
        @Override
        public void initialize() {}

        @Override
        public boolean execute(Runnable task) {
          if (executorRunsTasks) {
            task.run();
          }
          return true;
        }

        @Override
        public boolean isAvailable() {
          return true;
        }

        @Override
        public void shutdown() {}
      };
    }
  }
}
