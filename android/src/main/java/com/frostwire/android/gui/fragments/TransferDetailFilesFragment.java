/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.gui.fragments;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import com.frostwire.android.R;
import com.frostwire.android.core.MediaType;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractTransferDetailFragment;
import com.frostwire.android.gui.views.OpenTransferFileClickListener;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.TransferItemState;
import com.frostwire.transfers.TransferItem;
import com.frostwire.util.Logger;
import java.io.File;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.apache.commons.io.FilenameUtils;

/**
 * "Files" tab of the transfer details screen: lists the files of the torrent with their sizes in a
 * RecyclerView. The files and their progress are read on the HIGH_PRIORITY handler thread, because
 * libtorrent can take a while to answer, and very long lists are paged.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class TransferDetailFilesFragment extends AbstractTransferDetailFragment {
  private static final Logger LOG = Logger.getLogger(TransferDetailFilesFragment.class);
  private static final int PAGE_SIZE = 500; // Load 500 files at a time to prevent ANR
  private static final int LARGE_FILE_LIST_THRESHOLD = 1000; // Trigger pagination for 1000+ files

  private TextView fileNumberTextView;
  private TextView totalSizeTextView;
  private RecyclerView recyclerView;
  private TransferDetailFilesRecyclerViewAdapter adapter;
  // The transfer's list that is shown, and its files in the order of the rows.
  private List<TransferItem> shownItems;
  private List<TransferItem> shownOrder;
  // The transfer whose files are being read, if any.
  private UIBittorrentDownload reading;

  /**
   * Creates the fragment with the {@code fragment_transfer_detail_files} layout; required by the
   * FragmentManager.
   */
  public TransferDetailFilesFragment() {
    super(R.layout.fragment_transfer_detail_files);
  }

  @Override
  protected void initComponents(View v, Bundle savedInstanceState) {
    super.initComponents(v, savedInstanceState);
    fileNumberTextView.setText("");
    totalSizeTextView.setText("");
  }

  @Override
  public void onResume() {
    super.onResume();
    if (uiBittorrentDownload == null) {
      return;
    }
    updateComponents();
  }

  @Override
  protected int getTabTitleStringId() {
    return R.string.files;
  }

  @Override
  public void ensureComponentsReferenced(View rootView) {
    fileNumberTextView = findView(rootView, R.id.fragment_transfer_detail_files_file_number);
    totalSizeTextView = findView(rootView, R.id.fragment_transfer_detail_files_size_all);
    recyclerView = findView(rootView, R.id.fragment_transfer_detail_files_recycler_view);
    if (recyclerView != null) {
      recyclerView.setLayoutManager(new LinearLayoutManager(getActivity()));
      if (recyclerView.getItemAnimator() instanceof SimpleItemAnimator) {
        ((SimpleItemAnimator) recyclerView.getItemAnimator()).setSupportsChangeAnimations(false);
      }
    }
  }

  /**
   * Reads the files' progress in the background, with one question to libtorrent for all of them,
   * and shows it. The rows are sorted by progress when the tab opens or the files change, and keep
   * their places after that, so none moves away from a finger about to tap it.
   */
  @Override
  protected void updateComponents() {
    final UIBittorrentDownload download = uiBittorrentDownload;
    if (download == null || download == reading) {
      return;
    }
    reading = download;
    final List<TransferItem> lastItems = shownItems;
    final List<TransferItem> lastOrder = shownOrder;
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          List<TransferItem> items = null;
          List<TransferItemState> states = null;
          try {
            items = download.getItems();
            List<TransferItem> order = items == lastItems ? lastOrder : sameOrder(items, lastOrder);
            if (order != null) {
              states = TransferItemState.of(order);
            } else if (items != null) {
              states = TransferItemState.of(items);
              states.sort((a, b) -> Integer.compare(b.progress(), a.progress()));
            }
          } catch (Throwable e) {
            LOG.error("Could not read the files of the transfer", e);
          }
          final List<TransferItem> readItems = items;
          final List<TransferItemState> readStates = states;
          SystemUtils.postToUIThread(() -> showFiles(download, readItems, readStates));
        });
  }

  /**
   * The files in the order of the rows, or null when they are not the same files. The transfer
   * makes a new list now and then, also when only its state changed.
   */
  private static List<TransferItem> sameOrder(List<TransferItem> items, List<TransferItem> rows) {
    if (items == null || rows == null || items.size() != rows.size()) {
      return null;
    }
    Map<File, TransferItem> byFile = new HashMap<>();
    for (TransferItem item : items) {
      byFile.put(item.getFile(), item);
    }
    List<TransferItem> ordered = new ArrayList<>(rows.size());
    for (TransferItem row : rows) {
      TransferItem item = byFile.remove(row.getFile());
      if (item == null) {
        return null;
      }
      ordered.add(item);
    }
    return ordered;
  }

  private void showFiles(
      UIBittorrentDownload download, List<TransferItem> items, List<TransferItemState> states) {
    if (reading == download) {
      reading = null;
    }
    // The same transfer can come in another wrapper, see ensureTorrentHandle.
    if (uiBittorrentDownload == null
        || !Objects.equals(download.getInfoHash(), uiBittorrentDownload.getInfoHash())
        || states == null
        || !isAdded()
        || recyclerView == null) {
      return;
    }
    if (adapter == null) {
      adapter =
          new TransferDetailFilesRecyclerViewAdapter(
              items.size() >= LARGE_FILE_LIST_THRESHOLD ? PAGE_SIZE : Integer.MAX_VALUE);
    }
    if (recyclerView.getAdapter() != adapter) {
      recyclerView.setAdapter(adapter);
    }
    if (items != shownItems) {
      shownItems = items;
      shownOrder = states.stream().map(TransferItemState::item).collect(Collectors.toList());
    }
    fileNumberTextView.setText(getString(R.string.n_files, items.size()));
    totalSizeTextView.setText(UIUtils.getBytesInHuman(download.getSize()));
    adapter.showFiles(states);
  }

  @Override
  protected void onTransferChanged() {
    shownItems = null;
    shownOrder = null;
    adapter = null;
    if (recyclerView != null) {
      recyclerView.setAdapter(null);
    }
    updateComponents();
  }

  private static final class TransferDetailFilesTransferItemViewHolder
      extends RecyclerView.ViewHolder {

    private ImageView fileTypeImageView;
    private TextView fileNameTextView;
    private ProgressBar fileProgressBar;
    private TextView fileProgressTextView;
    private TextView fileSizeTextView;
    private ImageButton playButtonImageView;

    TransferDetailFilesTransferItemViewHolder(RelativeLayout itemView) {
      super(itemView);
    }

    void updateTransferItem(TransferItemState state) {
      if (playButtonImageView == null) {
        initComponents();
      }
      // A tap on the row opens the file (or says why it can't), see initComponents. It gets the
      // live file, to look at how far it is by then.
      itemView.setTag(state.item());
      File file = state.getFile();
      if (fileNameTextView != null) {
        fileNameTextView.setText(state.getName());
      }
      if (fileTypeImageView != null && file != null) {
        fileTypeImageView.setImageResource(
            MediaType.getFileTypeIconId(FilenameUtils.getExtension(file.getAbsolutePath())));
      }
      if (fileProgressBar != null) {
        fileProgressBar.setProgress(state.progress());
      }
      if (fileProgressTextView != null) {
        fileProgressTextView.setText(MessageFormat.format("{0}%", state.progress()));
      }
      if (fileSizeTextView != null) {
        fileSizeTextView.setText(
            UIUtils.getBytesInHuman(state.downloaded())
                + "/"
                + UIUtils.getBytesInHuman(state.getSize()));
      }
      if (playButtonImageView != null) {
        boolean playable = state.complete() && file != null;
        playButtonImageView.setTag(playable ? file : null);
        playButtonImageView.setVisibility(playable ? View.VISIBLE : View.GONE);
      }
    }

    private void initComponents() {
      fileTypeImageView = itemView.findViewById(R.id.fragment_transfer_detail_files_file_type_icon);
      fileNameTextView = itemView.findViewById(R.id.fragment_transfer_detail_files_file_name);
      fileProgressBar = itemView.findViewById(R.id.fragment_transfer_detail_files_file_progressbar);
      fileProgressTextView =
          itemView.findViewById(R.id.fragment_transfer_detail_files_file_percentage);
      fileSizeTextView =
          itemView.findViewById(R.id.fragment_transfer_detail_files_file_download_size);
      playButtonImageView =
          itemView.findViewById(R.id.fragment_transfer_detail_files_file_play_icon);
      OpenTransferFileClickListener open = new OpenTransferFileClickListener(itemView.getContext());
      if (playButtonImageView != null) {
        playButtonImageView.setOnClickListener(open);
      }
      // Opening the file is the only thing to do with it, so the whole row does it.
      itemView.setOnClickListener(open);
    }
  }

  private static final class TransferDetailFilesRecyclerViewAdapter
      extends ListAdapter<TransferItemState, TransferDetailFilesTransferItemViewHolder> {

    private final List<TransferItemState> combinedItems;
    private final int pageSize;
    private int currentPage = 0;
    private List<TransferItemState> allItems;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingLoadMoreRunnable;

    TransferDetailFilesRecyclerViewAdapter(int pageSize) {
      super(new TransferItemDiffCallback());
      this.pageSize = pageSize;
      this.combinedItems = new ArrayList<>();
    }

    private void loadNextPage() {
      if (allItems == null || allItems.isEmpty()) {
        return;
      }
      int startIndex = currentPage * pageSize;
      int endIndex = Math.min(startIndex + pageSize, allItems.size());
      if (startIndex < allItems.size()) {
        combinedItems.addAll(allItems.subList(startIndex, endIndex));
        currentPage++;
      }
    }

    boolean hasMorePages() {
      return allItems != null && (currentPage * pageSize) < allItems.size();
    }

    void loadMorePages() {
      if (hasMorePages()) {
        loadNextPage();
        submitList(new ArrayList<>(combinedItems));
      }
    }

    @Override
    public TransferDetailFilesTransferItemViewHolder onCreateViewHolder(ViewGroup parent, int i) {
      TransferDetailFilesTransferItemViewHolder holder =
          new TransferDetailFilesTransferItemViewHolder(
              (RelativeLayout)
                  LayoutInflater.from(parent.getContext())
                      .inflate(
                          R.layout.fragment_transfer_detail_files_recyclerview_item,
                          parent,
                          false));
      holder.initComponents();
      return holder;
    }

    @Override
    public void onBindViewHolder(
        @NonNull TransferDetailFilesTransferItemViewHolder viewHolder, int i) {
      TransferItemState transferItem = getItem(i);
      if (transferItem == null) {
        return;
      }
      if (hasMorePages() && (i >= combinedItems.size() - 100)) {
        if (pendingLoadMoreRunnable == null) {
          pendingLoadMoreRunnable =
              () -> {
                // Cleared first: while it is set no further page is asked for, and it used to be
                // set when loadMorePages ran, so page 2 was never loaded.
                pendingLoadMoreRunnable = null;
                loadMorePages();
              };
          mainHandler.post(pendingLoadMoreRunnable);
        }
      }
      viewHolder.updateTransferItem(transferItem);
    }

    void showFiles(List<TransferItemState> files) {
      // A refresh keeps as many pages as the user already scrolled through.
      final int pagesShown = Math.max(1, currentPage);
      allItems = files;
      currentPage = 0;
      combinedItems.clear();
      for (int page = 0; page < pagesShown; page++) {
        loadNextPage();
      }
      submitList(new ArrayList<>(combinedItems));
    }
  }

  private static final class TransferItemDiffCallback
      extends DiffUtil.ItemCallback<TransferItemState> {
    @Override
    public boolean areItemsTheSame(TransferItemState oldItem, TransferItemState newItem) {
      return oldItem.getFile() != null
          && newItem.getFile() != null
          && oldItem.getFile().getAbsolutePath().equals(newItem.getFile().getAbsolutePath());
    }

    @Override
    public boolean areContentsTheSame(TransferItemState oldItem, TransferItemState newItem) {
      return oldItem.downloaded() == newItem.downloaded()
          && oldItem.progress() == newItem.progress()
          && oldItem.complete() == newItem.complete();
    }
  }
}
