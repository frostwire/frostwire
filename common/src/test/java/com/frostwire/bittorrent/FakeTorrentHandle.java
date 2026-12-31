/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.add_torrent_params;
import com.frostwire.jlibtorrent.swig.announce_entry_vector;
import com.frostwire.jlibtorrent.swig.bitfield;
import com.frostwire.jlibtorrent.swig.file_progress_flags_t;
import com.frostwire.jlibtorrent.swig.int64_vector;
import com.frostwire.jlibtorrent.swig.int_vector;
import com.frostwire.jlibtorrent.swig.resume_data_flags_t;
import com.frostwire.jlibtorrent.swig.sha1_hash;
import com.frostwire.jlibtorrent.swig.status_flags_t;
import com.frostwire.jlibtorrent.swig.string_vector;
import com.frostwire.jlibtorrent.swig.torrent_flags_t;
import com.frostwire.jlibtorrent.swig.torrent_handle;
import com.frostwire.jlibtorrent.swig.torrent_info;
import com.frostwire.jlibtorrent.swig.torrent_status;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A libtorrent torrent handle with no native torrent behind it: what BTDownload and BTDownloadItem
 * read comes from its fields, and what they ask of it is recorded. Only the calls they make are
 * answered; any other would reach native code with a null handle, so tests never make them.
 */
final class FakeTorrentHandle extends torrent_handle {
  volatile boolean valid = true;
  volatile FakeStatus status = new FakeStatus();
  volatile RuntimeException statusFailure;

  /** When set, a status read holds the status of the moment it began until this is released. */
  volatile CountDownLatch statusGate;

  /** How many status reads have begun. */
  final AtomicInteger statusReads = new AtomicInteger();

  final TorrentInfo metadata;
  String hash = "0123456789abcdef0123456789abcdef01234567";
  RuntimeException hashFailure;
  int[] priorities;
  RuntimeException priorityFailure;
  long[] progress;
  RuntimeException progressFailure;

  /** How often the progress of all files was asked for. */
  final AtomicInteger progressReads = new AtomicInteger();

  final AtomicInteger resumeDataRequests = new AtomicInteger();
  final List<String> calls = new ArrayList<>();
  Runnable onControl = () -> {};

  FakeTorrentHandle(TorrentInfo metadata) {
    super(0, false);
    this.metadata = metadata;
    int files = metadata != null ? metadata.numFiles() : 0;
    priorities = new int[files];
    java.util.Arrays.fill(priorities, Priority.NORMAL.swig());
    progress = new long[files];
  }

  @Override
  public boolean is_valid() {
    return valid;
  }

  /** No native torrent: the engine routes this handle's alerts by handle comparison. */
  @Override
  public long id() {
    return 0;
  }

  @Override
  public boolean op_eq(torrent_handle other) {
    return this == other;
  }

  @Override
  public torrent_status status(status_flags_t flags) {
    FakeStatus read = status;
    CountDownLatch gate = statusGate;
    statusReads.incrementAndGet();
    if (gate != null) {
      try {
        gate.await(LocalEngine.TIMEOUT_SECONDS, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    if (statusFailure != null) {
      throw statusFailure;
    }
    return read;
  }

  @Override
  public torrent_info torrent_file_ptr() {
    return metadata != null ? metadata.swig() : null;
  }

  /**
   * What TorrentHandle.torrentFileWithHashes() reads with libtorrent 2.1: the metadata as params.
   */
  @Override
  public com.frostwire.jlibtorrent.swig.add_torrent_params torrent_file_with_hashes_atp(
      com.frostwire.jlibtorrent.swig.error_code ec) {
    return metadata != null
        ? metadata.swigParams()
        : com.frostwire.jlibtorrent.AddTorrentParams.createInstance().swig();
  }

  @Override
  public sha1_hash info_hash() {
    if (hashFailure != null) {
      throw hashFailure;
    }
    return new Sha1Hash(hash).swig();
  }

  @Override
  public int_vector get_file_priorities2() {
    int_vector v = new int_vector();
    for (int p : priorities) {
      v.add(p);
    }
    return v;
  }

  @Override
  public int file_priority2(int index) {
    if (priorityFailure != null) {
      throw priorityFailure;
    }
    return priorities[index];
  }

  @Override
  public void file_priority2(int index, int priority) {
    priorities[index] = priority;
  }

  @Override
  public void file_progress(int64_vector v, file_progress_flags_t flags) {
    progressReads.incrementAndGet();
    if (progressFailure != null) {
      throw progressFailure;
    }
    for (long p : progress) {
      v.add(p);
    }
  }

  @Override
  public void save_resume_data() {
    resumeDataRequests.incrementAndGet();
  }

  @Override
  public void save_resume_data(resume_data_flags_t flags) {
    resumeDataRequests.incrementAndGet();
  }

  @Override
  public boolean need_save_resume_data() {
    return false;
  }

  @Override
  public void pause() {
    record("pause");
  }

  @Override
  public void resume() {
    record("resume");
  }

  @Override
  public void set_flags(torrent_flags_t flags) {
    record("set " + flags.to_int());
  }

  @Override
  public void unset_flags(torrent_flags_t flags) {
    record("unset " + flags.to_int());
  }

  @Override
  public void force_recheck() {
    record("recheck");
  }

  /** The web seeds, and how many of the next additions libtorrent forgets. */
  final List<String> webSeeds = new CopyOnWriteArrayList<>();

  volatile int refusedWebSeeds;
  volatile Runnable onRefusedWebSeed = () -> {};

  @Override
  public add_torrent_params get_resume_data() {
    add_torrent_params saved = AddTorrentParams.createInstance().swig();
    string_vector urls = new string_vector();
    urls.addAll(webSeeds);
    saved.set_url_seeds(urls);
    return saved;
  }

  @Override
  public void add_url_seed(String url) {
    if (refusedWebSeeds > 0) {
      refusedWebSeeds--;
      onRefusedWebSeed.run();
    } else {
      webSeeds.add(url);
    }
  }

  @Override
  public void remove_url_seed(String url) {
    webSeeds.remove(url);
  }

  @Override
  public torrent_flags_t flags() {
    return new torrent_flags_t();
  }

  @Override
  public announce_entry_vector trackers() {
    return new announce_entry_vector();
  }

  private synchronized void record(String call) {
    calls.add(call);
    onControl.run();
  }

  synchronized List<String> calls() {
    return new ArrayList<>(calls);
  }

  /** A torrent status whose durations and pieces come from fields, too. */
  static final class FakeStatus extends torrent_status {
    long activeSeconds;
    long seedingSeconds;
    int pieces;
    int havePieces;

    FakeStatus() {
      setSave_path(System.getProperty("java.io.tmpdir"));
      setName("fake");
      setState(state_t.downloading);
      setFlags(new torrent_flags_t());
    }

    @Override
    public long get_active_duration() {
      return activeSeconds;
    }

    @Override
    public long get_seeding_duration() {
      return seedingSeconds;
    }

    @Override
    public bitfield get_pieces() {
      bitfield bits = new bitfield(pieces, false);
      for (int i = 0; i < havePieces; i++) {
        bits.set_bit(i);
      }
      return bits;
    }
  }
}
