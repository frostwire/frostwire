/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments.preference;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.IceBridgePortPreferences;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.services.EngineForegroundService;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.AbstractPreferenceFragment;
import com.frostwire.android.gui.views.preference.ButtonActionPreference;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.search.LocalRelay;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.platform.Platforms;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.relay.DisplayKarma;
import com.frostwire.search.relay.IdentityKeys;
import com.frostwire.search.relay.IdentityLifecycle;
import com.frostwire.search.relay.KarmaConstants;
import com.frostwire.search.relay.PeerDirectory;
import com.frostwire.search.relay.RelayConstants;
import com.frostwire.search.relay.icebridge.IceBridgeHostCache;
import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Android UI for identity lifecycle. Business logic is {@link IdentityLifecycle} (shared with
 * desktop).
 */
public final class DistributedSearchPreferenceFragment extends AbstractPreferenceFragment {

  private static final Logger LOG = Logger.getLogger(DistributedSearchPreferenceFragment.class);

  private ActivityResultLauncher<String> exportLauncher;
  private ActivityResultLauncher<String[]> importLauncher;
  private volatile boolean busy;

  /** Bounded retries when libtorrent homeDir is not ready yet on cold start. */
  private int identityPathRetries;

  /** Live refresh of stack/identity/peer state while the screen is visible. */
  private static final long STATUS_REFRESH_MS = 1000L;

  private int statusRefreshTicks;

  private final android.os.Handler statusRefreshHandler =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private final Runnable statusRefresher =
      new Runnable() {
        @Override
        public void run() {
          try {
            if (isAdded()) {
              if (++statusRefreshTicks % 3 == 0) refreshAll();
              else refreshStackStatus();
            }
          } catch (Throwable ignored) {
          }
          statusRefreshHandler.postDelayed(this, STATUS_REFRESH_MS);
        }
      };

  /**
   * Creates the fragment with the {@code settings_distributed_search} preferences; required by the
   * FragmentManager. The screen shows the state of the distributed search stack and the local
   * identity (node id, fingerprint, public key, karma, difficulty), refreshed every second while
   * visible, and lets the user start the stack and export or import the identity.
   */
  public DistributedSearchPreferenceFragment() {
    super(R.xml.settings_distributed_search);
  }

  @Override
  public void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    exportLauncher =
        registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/octet-stream"),
            this::onExportUri);
    importLauncher =
        registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onImportUri);
  }

  @Override
  protected void initComponents() {
    setupDistributedToggle();
    setupCopyableFields();
    setupActionButtons();
    setupRefreshButton();
    setupIceBridgeActions();
    setupIceBridgePortAndRolePrefs();
    ensureHostCachePath();
    refreshAll();
  }

  @Override
  public void onResume() {
    super.onResume();
    ensureHostCachePath();
    refreshAll();
    statusRefreshHandler.removeCallbacks(statusRefresher);
    statusRefreshHandler.postDelayed(statusRefresher, STATUS_REFRESH_MS);
  }

  @Override
  public void onPause() {
    statusRefreshHandler.removeCallbacks(statusRefresher);
    super.onPause();
  }

  /**
   * Also the callback of relay stack restarts, which can finish after the screen is gone: then it
   * does nothing.
   */
  private void refreshAll() {
    if (!isAdded()) {
      return;
    }
    refreshIdentityInfo();
    refreshPeerList();
    refreshStackStatus();
    refreshIceBridgeHosts(false);
  }

  /** Point host cache at app-private libtorrent dir before reading. */
  private void ensureHostCachePath() {
    try {
      File home = btEngineHomeDir();
      if (home == null) {
        home = Platforms.get().systemPaths().libtorrent();
      }
      if (home != null) {
        IceBridgeHostCache.configure(new File(home, "icebridge_host_cache.txt"));
      }
    } catch (Throwable t) {
      LOG.warn("Could not configure IceBridgeHostCache path", t);
    }
  }

  private void setupDistributedToggle() {
    Preference toggle = findPreference(Constants.PREF_KEY_ICEBRIDGE_ENABLED);
    if (toggle != null) {
      updateIceBridgeToggleSummary(
          toggle, ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED));
      toggle.setOnPreferenceChangeListener(
          (pref, newValue) -> {
            updateIceBridgeToggleSummary(pref, Boolean.TRUE.equals(newValue));
            return true;
          });
    }
  }

  private void updateIceBridgeToggleSummary(Preference preference, boolean enabled) {
    preference.setSummary(
        enabled
            ? getString(R.string.icebridge_join_note)
            : getString(R.string.distributed_stack_not_running));
  }

  private void setupCopyableFields() {
    wireCopyOnClick("frostwire.prefs.distributed.identity.node_id", true);
    wireCopyOnClick("frostwire.prefs.distributed.identity.fingerprint", true);
    wireCopyOnClick("frostwire.prefs.distributed.identity.public_key", true);
    wireCopyOnClick("frostwire.prefs.distributed.identity.karma", false);
  }

  private void wireCopyOnClick(String key, boolean stripSpaces) {
    Preference pref = findPreference(key);
    if (pref == null) {
      return;
    }
    pref.setOnPreferenceClickListener(
        p -> {
          CharSequence summary = p.getSummary();
          if (summary == null) {
            return true;
          }
          String text = summary.toString();
          if (text.equals(getString(R.string.distributed_identity_not_initialized))
              || text.equals(getString(R.string.distributed_identity_not_available))
              || text.equals(getString(R.string.distributed_identity_loading))
              || text.equals(getString(R.string.distributed_identity_loading_details))) {
            return true;
          }
          // Drop UI helper line ("Tap to copy") and optional grouping spaces.
          int nl = text.indexOf('\n');
          if (nl >= 0) {
            text = text.substring(0, nl);
          }
          if (stripSpaces) {
            text = text.replace(" ", "");
          }
          copyToClipboard(text);
          return true;
        });
  }

  private void setupActionButtons() {
    ButtonActionPreference initBtn =
        findPreference("frostwire.prefs.distributed.identity.initialize");
    if (initBtn != null) {
      initBtn.setOnActionListener(v -> onInitializeOrCreateNew());
    }

    ButtonActionPreference showSeed =
        findPreference("frostwire.prefs.distributed.identity.show_seed");
    if (showSeed != null) {
      showSeed.setOnActionListener(v -> showSeedPhrase());
    }

    ButtonActionPreference restoreSeed =
        findPreference("frostwire.prefs.distributed.identity.restore_seed");
    if (restoreSeed != null) {
      restoreSeed.setOnActionListener(v -> restoreFromSeedPhrase());
    }

    ButtonActionPreference exportBtn =
        findPreference("frostwire.prefs.distributed.identity.export");
    if (exportBtn != null) {
      exportBtn.setOnActionListener(
          v -> {
            if (resolveIdentity() == null) {
              toast(R.string.distributed_identity_no_identity);
              return;
            }
            exportLauncher.launch("frostwire-identity.dat");
          });
    }

    ButtonActionPreference importBtn =
        findPreference("frostwire.prefs.distributed.identity.import_file");
    if (importBtn != null) {
      importBtn.setOnActionListener(
          v ->
              confirmThen(
                  R.string.distributed_identity_import_confirm,
                  () -> importLauncher.launch(new String[] {"*/*", "application/octet-stream"})));
    }

    ButtonActionPreference copyAll =
        findPreference("frostwire.prefs.distributed.identity.copy_all");
    if (copyAll != null) {
      copyAll.setOnActionListener(v -> copyIdentitySummary());
    }
  }

  private void setupRefreshButton() {
    ButtonActionPreference refreshBtn = findPreference("frostwire.prefs.distributed.peers.refresh");
    if (refreshBtn != null) {
      refreshBtn.setOnActionListener(
          v -> {
            refreshPeerList();
            refreshStackStatus();
          });
    }
  }

  private void setupIceBridgeActions() {
    ButtonActionPreference startBtn = findPreference("frostwire.prefs.distributed.icebridge.start");
    if (startBtn != null) {
      startBtn.setOnActionListener(
          v -> {
            toast(R.string.distributed_stack_starting);
            EngineForegroundService svc = EngineForegroundService.getInstance();
            if (svc == null) {
              toast(R.string.distributed_stack_no_service);
              return;
            }
            // Force restart so a half-dead stack recovers.
            svc.ensureRelayStack(
                true,
                () -> {
                  toast(
                      svc.isRelayStackRunning()
                          ? R.string.distributed_icebridge_start_ok
                          : R.string.distributed_identity_init_failed);
                  refreshAll();
                });
          });
    }

    ButtonActionPreference hostsRefresh =
        findPreference("frostwire.prefs.distributed.icebridge.hosts_refresh");
    if (hostsRefresh != null) {
      hostsRefresh.setOnActionListener(v -> refreshIceBridgeHosts(true));
    }
  }

  private IdentityKeys resolveIdentity() {
    return IdentityLifecycle.resolve(AndroidSearchEngines.distributed().identity(), identityFile());
  }

  /**
   * The BitTorrent engine's home directory, or null when it has none yet. Reading BTEngine loads
   * libtorrent's native library, which can fail (and always does in a unit test): then there is
   * none either.
   */
  private static File btEngineHomeDir() {
    try {
      return BTEngine.ctx != null ? BTEngine.ctx.homeDir : null;
    } catch (Throwable t) {
      return null;
    }
  }

  private static File identityFile() {
    File homeDir = btEngineHomeDir();
    if (homeDir == null) {
      try {
        homeDir = Platforms.get().systemPaths().libtorrent();
      } catch (Throwable ignored) {
        return null;
      }
    }
    if (homeDir == null) {
      return null;
    }
    return new File(homeDir, RelayConstants.IDENTITY_FILE);
  }

  private static boolean identityFilePresent() {
    File f = identityFile();
    return f != null && f.isFile() && f.length() > 0;
  }

  private void refreshIdentityInfo() {
    // Instant paint from wiring if already preloaded — no flash of empty state.
    IdentityKeys live = AndroidSearchEngines.distributed().identity();
    if (live != null) {
      applyIdentityToUi(live, null, -1);
    } else {
      // Never show "Not initialized" until disk has been checked.
      showIdentityLoadingState();
    }

    // HIGH_PRIORITY: do not queue behind MISC (LocalIndex / IceBridge startup).
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          IdentityKeys identity = resolveIdentity();
          if (identity != null && AndroidSearchEngines.distributed().identity() == null) {
            AndroidSearchEngines.distributed().identity(identity);
          }
          final boolean filePresent = identityFilePresent();
          final DisplayKarma karma =
              identity != null
                  ? AndroidSearchEngines.distributed().localKarma(identity.ed25519PubRaw())
                  : null;
          final Long participation =
              identity != null ? AndroidSearchEngines.distributed().localParticipation() : null;
          final int shared = identity != null ? readSharedCount() : -1;
          final IdentityKeys result = identity;
          SystemUtils.postToUIThread(
              () -> onIdentityLoaded(result, filePresent, karma, participation, shared));
        });
  }

  /**
   * The main-thread half of {@link #refreshIdentityInfo}: shows what the background load found.
   * Does nothing once the fragment is no longer added (the screen was closed or rotated while the
   * load ran), since every branch reads resources through the fragment's context.
   */
  @VisibleForTesting
  void onIdentityLoaded(
      IdentityKeys result,
      boolean filePresent,
      DisplayKarma karma,
      Long participation,
      int shared) {
    if (!isAdded()) {
      return;
    }
    if (result != null) {
      identityPathRetries = 0;
      applyIdentityToUi(result, karmaSummary(karma, participation), shared);
    } else if (filePresent) {
      // File exists but load failed — still not "missing identity".
      showIdentityLoadingState();
      LOG.warn("identity.dat present but resolve returned null");
    } else if (identityFile() == null && identityPathRetries < 20) {
      // Paths not ready yet — keep loading, schedule a retry.
      identityPathRetries++;
      showIdentityLoadingState();
      SystemUtils.postToUIThreadDelayed(this::refreshIdentityInfo, 300);
    } else {
      identityPathRetries = 0;
      applyIdentityToUi(null, null, -1);
    }
  }

  /**
   * Apply identity fields on the UI thread. Prefer calling this with the freshly generated/imported
   * keys so the screen updates even if a concurrent stack restart has not yet re-wired {@link
   * SearchEngine#DISTRIBUTED_WIRING}.
   *
   * @param karma the karma row's summary ({@link #karmaSummary}), or null to show a loading
   *     placeholder
   * @param shared torrent count, or {@code < 0} to show a loading placeholder
   */
  private void applyIdentityToUi(IdentityKeys identity, String karma, int shared) {
    if (!isAdded()) {
      return;
    }
    updateIdentityRows(identity, karma, shared);
    updateActionButtonLabels(identity != null);
  }

  private void showIdentityLoadingState() {
    if (!isAdded()) {
      return;
    }
    Preference nodeIdPref = findPreference("frostwire.prefs.distributed.identity.node_id");
    Preference fingerprintPref = findPreference("frostwire.prefs.distributed.identity.fingerprint");
    Preference pubkeyPref = findPreference("frostwire.prefs.distributed.identity.public_key");
    Preference karmaPref = findPreference("frostwire.prefs.distributed.identity.karma");
    Preference difficultyPref = findPreference("frostwire.prefs.distributed.identity.difficulty");
    Preference sharedPref = findPreference("frostwire.prefs.distributed.identity.shared_count");
    setSummary(nodeIdPref, R.string.distributed_identity_loading);
    setSummary(fingerprintPref, R.string.distributed_identity_loading);
    setSummary(pubkeyPref, R.string.distributed_identity_loading);
    setSummary(karmaPref, R.string.distributed_identity_loading_details);
    setSummary(difficultyPref, R.string.distributed_identity_loading_details);
    setSummary(sharedPref, R.string.distributed_identity_loading_details);
  }

  private void updateActionButtonLabels(boolean hasIdentity) {
    ButtonActionPreference initBtn =
        findPreference("frostwire.prefs.distributed.identity.initialize");
    if (initBtn != null) {
      initBtn.setTitle(
          hasIdentity
              ? R.string.distributed_identity_create_new
              : R.string.distributed_identity_initialize);
    }
  }

  /**
   * The karma row: the local identity's {@link DisplayKarma} (the karma it received, what every
   * karma indicator shows for a peer, frostwire/frostwire#1417), then its participation (the
   * endorsements it gave, frostwire/frostwire#1416) when known, or "not available" while the relay
   * stack is not running. Call on the main thread.
   */
  private String karmaSummary(DisplayKarma karma, Long participation) {
    if (karma == null) {
      return getString(R.string.distributed_identity_not_available);
    }
    String summary = karma.text();
    if (participation != null) {
      summary += "\n" + getString(R.string.distributed_identity_participation, participation);
    }
    return summary + "\n" + getString(R.string.distributed_identity_tap_to_copy);
  }

  private void updateIdentityRows(IdentityKeys identity, String karma, int shared) {
    Preference nodeIdPref = findPreference("frostwire.prefs.distributed.identity.node_id");
    Preference fingerprintPref = findPreference("frostwire.prefs.distributed.identity.fingerprint");
    Preference pubkeyPref = findPreference("frostwire.prefs.distributed.identity.public_key");
    Preference karmaPref = findPreference("frostwire.prefs.distributed.identity.karma");
    Preference difficultyPref = findPreference("frostwire.prefs.distributed.identity.difficulty");
    Preference sharedPref = findPreference("frostwire.prefs.distributed.identity.shared_count");

    if (identity == null) {
      setSummary(nodeIdPref, R.string.distributed_identity_not_initialized);
      setSummary(fingerprintPref, R.string.distributed_identity_not_initialized);
      setSummary(pubkeyPref, R.string.distributed_identity_not_initialized);
      setSummary(karmaPref, R.string.distributed_identity_not_available);
      setSummary(difficultyPref, R.string.distributed_identity_not_initialized);
      setSummary(sharedPref, R.string.distributed_identity_not_available);
      return;
    }

    String nodeIdHex = Hex.encode(identity.nodeId());
    String pubHex = Hex.encode(identity.ed25519PubRaw());
    String tap = getString(R.string.distributed_identity_tap_to_copy);
    if (nodeIdPref != null) {
      nodeIdPref.setSummary(IdentityLifecycle.formatGroupedHex(nodeIdHex) + "\n" + tap);
    }
    if (fingerprintPref != null) {
      fingerprintPref.setSummary(IdentityLifecycle.formatGroupedHex(pubHex) + "\n" + tap);
    }
    if (pubkeyPref != null) {
      pubkeyPref.setSummary(pubHex + "\n" + tap);
    }
    if (karmaPref != null) {
      if (karma == null) {
        karmaPref.setSummary(R.string.distributed_identity_loading_details);
      } else {
        karmaPref.setSummary(karma);
      }
    }
    if (difficultyPref != null) {
      int difficulty = IdentityLifecycle.difficultyBits(identity);
      if (IdentityLifecycle.meetsDifficultyRequirement(identity)) {
        difficultyPref.setSummary(
            getString(R.string.distributed_identity_difficulty_meets, difficulty));
      } else {
        difficultyPref.setSummary(
            getString(
                R.string.distributed_identity_difficulty_below,
                difficulty,
                KarmaConstants.IDENTITY_DIFFICULTY));
      }
    }
    if (sharedPref != null) {
      if (shared < 0) {
        sharedPref.setSummary(R.string.distributed_identity_loading_details);
      } else {
        sharedPref.setSummary(getString(R.string.distributed_identity_shared_torrents, shared));
      }
    }
  }

  private int readSharedCount() {
    try {
      var index = AndroidSearchEngines.local().localIndex();
      if (index != null) {
        return index.size();
      }
    } catch (Throwable ignored) {
    }
    return 0;
  }

  private void onInitializeOrCreateNew() {
    if (busy) {
      return;
    }
    boolean replacing = resolveIdentity() != null;
    confirmThen(
        replacing
            ? R.string.distributed_identity_confirm_create_new
            : R.string.distributed_identity_confirm_initialize,
        () -> generateAndSaveIdentity());
  }

  private void generateAndSaveIdentity() {
    if (busy) {
      return;
    }
    busy = true;
    // Progress text must set expectations: difficulty-20 PoW is ~1M Ed25519
    // attempts (tens of seconds on phones). Dialog is dismissed as soon as
    // keys are written — stack restart must not hold the spinner forever.
    AlertDialog progress =
        showProgress(
            R.string.distributed_identity_initialize, R.string.distributed_identity_initializing);

    // HIGH_PRIORITY: dedicated thread — never queue behind MISC (IceBridge
    // start/stop, peer discovery glue, etc.).
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          try {
            File file = identityFile();
            if (file == null) {
              throw new IllegalStateException("libtorrent homeDir not available");
            }
            LOG.info(
                "Identity generate: mining PoW difficulty="
                    + KarmaConstants.IDENTITY_DIFFICULTY
                    + " path="
                    + file.getAbsolutePath());
            long t0 = System.currentTimeMillis();
            IdentityKeys keys =
                IdentityLifecycle.generateAndInstall(file, KarmaConstants.IDENTITY_DIFFICULTY);
            AndroidSearchEngines.distributed().identity(keys);
            LOG.info(
                "Identity generate: installed in "
                    + (System.currentTimeMillis() - t0)
                    + " ms nodeId="
                    + Hex.encode(keys.nodeId()));
            final IdentityKeys installed = keys;
            final int shared = readSharedCount();

            // Success UI first — paint the known keys immediately so the
            // preference rows never stay stuck on "Not initialized".
            SystemUtils.postToUIThread(
                () -> {
                  dismiss(progress);
                  busy = false;
                  toast(R.string.distributed_identity_init_ok);
                  applyIdentityToUi(installed, null, shared);
                });
            // Reload IceBridge with the new identity file (best-effort),
            // then refresh karma / peers / stack status.
            restartRelayStack(this::refreshAll);
          } catch (Throwable t) {
            LOG.error("Failed to generate identity", t);
            SystemUtils.postToUIThread(
                () -> {
                  dismiss(progress);
                  busy = false;
                  toastFailure(R.string.distributed_identity_failed, t);
                  refreshAll();
                });
          }
        });
  }

  private void showSeedPhrase() {
    IdentityKeys identity = resolveIdentity();
    if (identity == null) {
      toast(R.string.distributed_identity_no_identity);
      return;
    }
    try {
      String mnemonic = IdentityLifecycle.seedPhrase(identity);
      new AlertDialog.Builder(requireContext())
          .setTitle(R.string.distributed_identity_seed_title)
          .setMessage(getString(R.string.distributed_identity_seed_warning) + "\n\n" + mnemonic)
          .setPositiveButton(android.R.string.ok, null)
          .setNeutralButton(
              R.string.distributed_identity_seed_copy, (d, w) -> copyToClipboard(mnemonic))
          .show();
    } catch (Throwable t) {
      LOG.error("Failed to show seed phrase", t);
      toast(getString(R.string.distributed_identity_failed, t.getMessage()));
    }
  }

  private void restoreFromSeedPhrase() {
    confirmThen(
        R.string.distributed_identity_restore_confirm,
        () -> {
          final EditText input = new EditText(requireContext());
          input.setInputType(
              InputType.TYPE_CLASS_TEXT
                  | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                  | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
          input.setMinLines(3);
          input.setHint(R.string.distributed_identity_restore_prompt);
          new AlertDialog.Builder(requireContext())
              .setTitle(R.string.distributed_identity_restore_seed)
              .setView(input)
              .setNegativeButton(android.R.string.cancel, null)
              .setPositiveButton(
                  android.R.string.ok,
                  (d, w) -> {
                    String raw = input.getText() != null ? input.getText().toString() : "";
                    applySeedPhrase(raw);
                  })
              .show();
        });
  }

  private void applySeedPhrase(String raw) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          try {
            File file = identityFile();
            if (file == null) {
              throw new IllegalStateException("libtorrent homeDir not available");
            }
            IdentityKeys keys = IdentityLifecycle.restoreFromSeedPhrase(raw, file);
            AndroidSearchEngines.distributed().identity(keys);
            final IdentityKeys installed = keys;
            SystemUtils.postToUIThread(
                () -> {
                  toast(R.string.distributed_identity_restore_ok);
                  applyIdentityToUi(installed, null, readSharedCount());
                  restartRelayStack(this::refreshAll);
                });
          } catch (Throwable t) {
            LOG.error("Failed to restore from seed", t);
            SystemUtils.postToUIThread(
                () -> toastFailure(R.string.distributed_identity_invalid_seed, t));
          }
        });
  }

  private void onExportUri(Uri uri) {
    if (uri == null) {
      return;
    }
    // Capture resolver on the UI thread; CreateDocument already left a 0-byte
    // placeholder — we must open with "wt" and write the full payload.
    final ContentResolver resolver = requireContext().getContentResolver();
    final String noIdentity = getString(R.string.distributed_identity_no_identity);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          try {
            IdentityKeys identity = resolveIdentity();
            if (identity == null) {
              throw new IllegalStateException(noIdentity);
            }
            byte[] bytes = IdentityLifecycle.exportBytes(identity);
            if (bytes.length < 64) {
              throw new IllegalStateException("encoded identity too small: " + bytes.length);
            }
            // "wt" truncates and opens for write — required so SAF Downloads
            // does not leave the empty CreateDocument stub.
            try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
              if (out == null) {
                throw new java.io.IOException("could not open export destination");
              }
              out.write(bytes);
              out.flush();
            }
            LOG.info("Identity export: wrote " + bytes.length + " bytes to " + uri);
            SystemUtils.postToUIThread(() -> toast(R.string.distributed_identity_export_ok));
          } catch (Throwable t) {
            LOG.error("Export failed", t);
            SystemUtils.postToUIThread(() -> toastFailure(R.string.distributed_identity_failed, t));
          }
        });
  }

  private void onImportUri(Uri uri) {
    if (uri == null) {
      return;
    }
    final ContentResolver resolver = requireContext().getContentResolver();
    final File cacheDir = requireContext().getCacheDir();
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          try {
            File temp = new File(cacheDir, "import-identity.dat");
            try (InputStream in = resolver.openInputStream(uri);
                OutputStream out = new FileOutputStream(temp)) {
              if (in == null) {
                throw new java.io.IOException("could not open import source");
              }
              long n = copyStream(in, out);
              if (n < 64) {
                throw new java.io.IOException("import file too small: " + n + " bytes");
              }
            }
            File dest = identityFile();
            if (dest == null) {
              throw new IllegalStateException("libtorrent homeDir not available");
            }
            IdentityKeys imported = IdentityLifecycle.importFromFile(temp, dest);
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            AndroidSearchEngines.distributed().identity(imported);
            final IdentityKeys keys = imported;
            SystemUtils.postToUIThread(
                () -> {
                  toast(R.string.distributed_identity_import_ok);
                  applyIdentityToUi(keys, null, readSharedCount());
                  restartRelayStack(this::refreshAll);
                });
          } catch (Throwable t) {
            LOG.error("Import failed", t);
            SystemUtils.postToUIThread(() -> toastFailure(R.string.distributed_identity_failed, t));
          }
        });
  }

  private void copyIdentitySummary() {
    IdentityKeys identity = resolveIdentity();
    if (identity == null) {
      toast(R.string.distributed_identity_no_identity);
      return;
    }
    String notAvailable = getString(R.string.distributed_identity_not_available);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          DisplayKarma karma =
              AndroidSearchEngines.distributed().localKarma(identity.ed25519PubRaw());
          int shared = readSharedCount();
          String summary =
              IdentityLifecycle.summaryText(
                  identity, karma != null ? karma.text() : notAvailable, shared);
          // copyToClipboard does nothing once the screen is gone.
          SystemUtils.postToUIThread(() -> copyToClipboard(summary));
        });
  }

  private void refreshPeerList() {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          PeerDirectory directory = AndroidSearchEngines.distributed().peerDirectory();
          final int peerCount = directory != null ? directory.size() : -1;
          final List<PeerDirectory.PeerInfo> verified =
              directory != null ? directory.topByTrustVerified(50) : null;
          final List<PeerDirectory.PeerInfo> all =
              directory != null ? directory.topByTrust(50) : null;
          SystemUtils.postToUIThread(
              () -> {
                if (!isAdded()) {
                  return;
                }
                Preference countPref = findPreference("frostwire.prefs.distributed.peers.count");
                if (countPref != null) {
                  if (peerCount < 0) {
                    countPref.setSummary(R.string.distributed_peers_not_available);
                  } else if (peerCount == 0) {
                    countPref.setSummary(R.string.distributed_peers_empty);
                  } else {
                    int v = verified != null ? verified.size() : 0;
                    countPref.setSummary(getString(R.string.distributed_peers_count, v, peerCount));
                  }
                }
                PreferenceCategory listCat =
                    findPreference("frostwire.prefs.distributed.peers.list");
                if (listCat == null) {
                  return;
                }
                listCat.removeAll();
                if (all == null || all.isEmpty()) {
                  Preference empty = new Preference(requireContext());
                  empty.setTitle(R.string.distributed_peers_empty);
                  empty.setSelectable(false);
                  listCat.addPreference(empty);
                  return;
                }
                for (PeerDirectory.PeerInfo p : all) {
                  Preference row = new Preference(requireContext());
                  String host =
                      p.hostname() != null && !p.hostname().isEmpty() ? p.hostname() : "(unknown)";
                  int utp = p.utpPort();
                  int rudp = p.rudpPort();
                  if (p.isVerified()) {
                    row.setTitle(getString(R.string.distributed_peers_row, host, utp, rudp));
                  } else {
                    row.setTitle(getString(R.string.distributed_peers_row_unverified, host, utp));
                  }
                  String pub = Hex.encode(p.peerPub());
                  row.setSummary(pub.substring(0, Math.min(16, pub.length())) + "…");
                  row.setSelectable(false);
                  listCat.addPreference(row);
                }
              });
        });
  }

  /** Saved port and role changes take effect on the next IceBridge start. */
  private void setupIceBridgePortAndRolePrefs() {
    EditTextPreference rudpPref = findPreference(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT);
    if (rudpPref != null) {
      bindPortPreference(
          rudpPref,
          Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT,
          R.string.distributed_icebridge_rudp_port_summary);
    }
    ListPreference rolePref = findPreference(Constants.PREF_KEY_ICEBRIDGE_ROLE);
    if (rolePref != null) {
      String role = safePrefString(Constants.PREF_KEY_ICEBRIDGE_ROLE, "BOTH");
      rolePref.setValue(role);
      rolePref.setSummary("%s");
      rolePref.setOnPreferenceChangeListener(
          (preference, newValue) -> {
            String v =
                newValue != null ? newValue.toString().trim().toUpperCase(Locale.US) : "BOTH";
            if (!"BOTH".equals(v) && !"FORWARDER".equals(v) && !"CLIENT".equals(v)) {
              return false;
            }
            ConfigurationManager.instance().setString(Constants.PREF_KEY_ICEBRIDGE_ROLE, v);
            toast(R.string.distributed_icebridge_ports_changed);
            return true;
          });
    }
  }

  private void bindPortPreference(EditTextPreference pref, String prefKey, int baseSummaryRes) {
    boolean rudp = Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT.equals(prefKey);
    String current = safePrefString(prefKey, rudp ? "0" : "6888");
    pref.setText(current);
    pref.setSummary(getString(baseSummaryRes) + "\n" + current);
    pref.setOnBindEditTextListener(
        editText -> {
          editText.setInputType(InputType.TYPE_CLASS_NUMBER);
          editText.setSelection(editText.getText() != null ? editText.getText().length() : 0);
        });
    pref.setOnPreferenceChangeListener(
        (preference, newValue) -> {
          int port = IceBridgePortPreferences.parsePort(newValue, rudp);
          if (port < 0) {
            UIUtils.showShortMessage(
                getView(), rudp ? baseSummaryRes : R.string.distributed_icebridge_port_invalid);
            return false;
          }
          String text = String.valueOf(port);
          ConfigurationManager.instance().setString(prefKey, text);
          preference.setSummary(getString(baseSummaryRes) + "\n" + text);
          toast(R.string.distributed_icebridge_ports_changed);
          return true;
        });
  }

  private static String safePrefString(String key, String def) {
    try {
      String v = ConfigurationManager.instance().getString(key);
      return (v == null || v.isEmpty()) ? def : v;
    } catch (Throwable t) {
      return def;
    }
  }

  private void refreshStackStatus() {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          EngineForegroundService svc = EngineForegroundService.getInstance();
          AndroidRelayStack stack = svc != null ? svc.getRelayStack() : null;
          boolean running = stack != null;
          boolean transport = AndroidSearchEngines.distributed().searchTransport() != null;
          int configuredRudp =
              IceBridgePortPreferences.configuredPort(
                  safePrefString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT, "0"), true, 0);
          int rudp = configuredRudp;
          int control = 0;
          String role = safePrefString(Constants.PREF_KEY_ICEBRIDGE_ROLE, "BOTH");
          LocalRelay server = stack != null ? stack.server() : null;
          if (server != null) {
            rudp = server.rudpPort();
            control = server.controlPort();
          }
          final String relayName = server != null ? " (" + server.implementation() + ")" : "";
          final boolean fRunning = running;
          final boolean fTransport = transport;
          final int fRudp = rudp;
          final int fControl = control;
          final int fConfiguredRudp = configuredRudp;
          final String fRole = role;
          final com.frostwire.android.search.RelayStartupTracker.Snapshot startup =
              svc != null ? svc.getRelayStartupStatus() : null;
          final boolean noService = svc == null;
          SystemUtils.postToUIThread(
              () -> {
                if (!isAdded()) {
                  return;
                }
                Preference statusPref = findPreference("frostwire.prefs.distributed.stack.status");
                if (statusPref != null) {
                  statusPref.setTitle(
                      getString(R.string.distributed_stack_status_title) + relayName);
                  if (noService) {
                    statusPref.setSummary(R.string.distributed_stack_no_service);
                  } else if (fRunning && fTransport) {
                    statusPref.setSummary(
                        getString(R.string.distributed_stack_running, fRudp, fControl, fRole));
                  } else {
                    statusPref.setSummary(startupSummary(startup));
                  }
                }
                EditTextPreference rudpPref =
                    findPreference(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT);
                if (rudpPref != null) {
                  String text = String.valueOf(fConfiguredRudp);
                  rudpPref.setText(text);
                  rudpPref.setSummary(
                      getString(R.string.distributed_icebridge_rudp_port_summary)
                          + "\n"
                          + text
                          + (fRunning && fRudp != fConfiguredRudp ? " → " + fRudp : ""));
                }
                ListPreference rolePref = findPreference(Constants.PREF_KEY_ICEBRIDGE_ROLE);
                if (rolePref != null) {
                  rolePref.setValue(fRole);
                }
              });
        });
  }

  private String startupSummary(com.frostwire.android.search.RelayStartupTracker.Snapshot status) {
    ConfigurationManager config = ConfigurationManager.instance();
    if (!config.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED))
      return getString(R.string.disabled);
    if (!AndroidRelayStack.isNetworkAllowed()) {
      com.frostwire.android.gui.NetworkManager network =
          com.frostwire.android.gui.NetworkManager.instance();
      if (config.getBoolean(Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY)
          && !network.isVpnConnected()
          && !network.isTunnelUp()) return getString(R.string.cannot_start_engine_without_vpn);
      if (config.getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY) && !network.isDataWIFIUp())
        return getString(R.string.wifi_network_unavailable);
      return getString(R.string.no_data_check_internet_connection);
    }
    return com.frostwire.android.search.RelayStartupSummary.render(requireContext(), status);
  }

  /**
   * @param ping if true, re-ping all cache entries (blocking network); otherwise just display cache
   */
  private void refreshIceBridgeHosts(boolean ping) {
    if (ping) {
      toast(R.string.distributed_icebridge_pinging);
    }
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          ensureHostCachePath();
          IceBridgeHostCache cache = IceBridgeHostCache.getInstance();
          if (ping) {
            try {
              // rUDP identity handshake with each cached server
              cache.refreshPings();
            } catch (Throwable t) {
              LOG.warn("IceBridge host refreshPings failed", t);
            }
            try {
              // Control /health + mesh TELEMETRY PING — remote logs:
              // "TELEMETRY PING" / "TELEMETRY send queued"
              EngineForegroundService svc = EngineForegroundService.getInstance();
              AndroidRelayStack stack = svc != null ? svc.getRelayStack() : null;
              if (stack != null && stack.client() != null) {
                cache.refreshMeshTelemetry(stack.client());
              } else {
                LOG.info("IceBridge mesh refresh skipped: relay stack not running");
              }
            } catch (Throwable t) {
              LOG.warn("IceBridge mesh refresh failed", t);
            }
          }
          long windowMs = 7L * 24 * 60 * 60 * 1000;
          final List<IceBridgeHostCache.Entry> pingable = cache.getPingable(windowMs);
          final List<IceBridgeHostCache.Entry> all = cache.getAll();
          SystemUtils.postToUIThread(
              () -> {
                if (!isAdded()) {
                  return;
                }
                PreferenceCategory listCat =
                    findPreference("frostwire.prefs.distributed.icebridge.hosts_list");
                if (listCat == null) {
                  return;
                }
                listCat.removeAll();
                List<IceBridgeHostCache.Entry> show =
                    (pingable != null && !pingable.isEmpty()) ? pingable : all;
                if (show == null || show.isEmpty()) {
                  Preference empty = new Preference(requireContext());
                  empty.setTitle(R.string.distributed_icebridge_hosts_empty);
                  empty.setSelectable(false);
                  listCat.addPreference(empty);
                  return;
                }
                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
                for (IceBridgeHostCache.Entry e : show) {
                  Preference row = new Preference(requireContext());
                  String role = (e.role != null && !e.role.isEmpty()) ? e.role : "?";
                  row.setTitle(e.host + ":" + e.port + " · " + role);
                  String when =
                      e.lastSuccessfulPingMs <= 0
                          ? getString(R.string.distributed_icebridge_host_never)
                          : fmt.format(new Date(e.lastSuccessfulPingMs));
                  row.setSummary(getString(R.string.distributed_icebridge_host_row, role, when));
                  row.setSelectable(false);
                  listCat.addPreference(row);
                }
              });
        });
  }

  private void restartRelayStack(Runnable after) {
    EngineForegroundService svc = EngineForegroundService.getInstance();
    if (svc == null) {
      if (after != null) {
        SystemUtils.postToUIThread(after);
      }
      return;
    }
    svc.ensureRelayStack(true, after);
  }

  private void confirmThen(int messageRes, Runnable onYes) {
    new AlertDialog.Builder(requireContext())
        .setMessage(messageRes)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok, (d, w) -> onYes.run())
        .show();
  }

  private void copyToClipboard(String text) {
    Context ctx = getContext();
    if (ctx == null || text == null) {
      return;
    }
    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    if (cm != null) {
      cm.setPrimaryClip(ClipData.newPlainText("frostwire-identity", text));
      toast(R.string.distributed_identity_copied);
    }
  }

  private void toast(int resId) {
    Context ctx = getContext();
    if (ctx != null) {
      Toast.makeText(ctx, resId, Toast.LENGTH_LONG).show();
    }
  }

  private void toast(String msg) {
    Context ctx = getContext();
    if (ctx != null) {
      Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }
  }

  /**
   * Toasts {@code formatRes} with the failure's message. Background identity actions post this to
   * the main thread, where the screen may already be gone: then it does nothing, since formatting
   * the message needs the fragment's context.
   */
  @VisibleForTesting
  void toastFailure(int formatRes, Throwable t) {
    if (!isAdded()) {
      return;
    }
    toast(getString(formatRes, t.getMessage()));
  }

  private static void setSummary(Preference pref, int resId) {
    if (pref != null) {
      pref.setSummary(resId);
    }
  }

  /**
   * @return total bytes copied
   */
  private static long copyStream(InputStream in, OutputStream out) throws java.io.IOException {
    byte[] buf = new byte[8192];
    long total = 0;
    int n;
    while ((n = in.read(buf)) >= 0) {
      out.write(buf, 0, n);
      total += n;
    }
    out.flush();
    return total;
  }

  private AlertDialog showProgress(int titleResId, int messageResId) {
    Context context = requireContext();
    ProgressBar bar = new ProgressBar(context);
    int pad = (int) (24 * context.getResources().getDisplayMetrics().density);
    bar.setPadding(pad, pad, pad, pad);
    AlertDialog dialog =
        new AlertDialog.Builder(context)
            .setTitle(titleResId)
            .setMessage(messageResId)
            .setView(bar)
            .setCancelable(false)
            .create();
    dialog.show();
    return dialog;
  }

  private static void dismiss(AlertDialog dialog) {
    try {
      if (dialog != null && dialog.isShowing()) {
        dialog.dismiss();
      }
    } catch (Throwable ignored) {
    }
  }
}
