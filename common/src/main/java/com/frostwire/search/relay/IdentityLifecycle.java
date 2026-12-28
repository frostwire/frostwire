/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.crypto.Bip39Mnemonic;
import com.frostwire.util.Hex;
import com.frostwire.util.Logger;
import com.frostwire.util.WholeFiles;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Shared identity lifecycle operations used by desktop and Android UI.
 *
 * <p>Pure logic — no Swing/Android. Callers own path resolution ({@link
 * RelayConstants#identityFile} on desktop, libtorrent home on Android) and any process/stack
 * restart after install.
 */
public final class IdentityLifecycle {

  private static final Logger LOG = Logger.getLogger(IdentityLifecycle.class);

  /** BIP39 word count for a 32-byte Ed25519 seed. */
  public static final int SEED_PHRASE_WORDS = 24;

  private IdentityLifecycle() {}

  /**
   * Prefer live wired identity; otherwise load from {@code identityFile} if present and non-empty.
   */
  public static IdentityKeys resolve(IdentityKeys live, File identityFile) {
    if (live != null) {
      return live;
    }
    if (identityFile == null || !identityFile.exists() || identityFile.length() == 0) {
      return null;
    }
    try {
      return IdentityKeys.load(identityFile);
    } catch (Throwable t) {
      LOG.warn("Failed to load identity from " + identityFile.getAbsolutePath(), t);
      return null;
    }
  }

  /** Format raw bytes as grouped hex (4-char groups) for display. */
  public static String formatGroupedHex(byte[] raw) {
    if (raw == null || raw.length == 0) {
      return "";
    }
    return formatGroupedHex(Hex.encode(raw));
  }

  /**
   * Formats a hex string in space-separated groups of 4 characters for display (the last group may
   * be shorter).
   *
   * @param hex hex text; null or empty yields an empty string
   */
  public static String formatGroupedHex(String hex) {
    if (hex == null || hex.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(hex.length() + hex.length() / 4);
    for (int i = 0; i < hex.length(); i += 4) {
      if (i > 0) {
        sb.append(' ');
      }
      int end = Math.min(i + 4, hex.length());
      sb.append(hex, i, end);
    }
    return sb.toString();
  }

  /**
   * Generate a new PoW identity and install it at {@code identityFile}, backing up any existing
   * file to {@code identity.dat.bak}.
   *
   * @return the newly generated keys
   */
  public static IdentityKeys generateAndInstall(File identityFile, int difficulty)
      throws IOException, GeneralSecurityException {
    if (difficulty < 0) {
      throw new IllegalArgumentException("difficulty must be >= 0");
    }
    IdentityKeys keys = IdentityKeys.generate(difficulty);
    install(keys, identityFile, true);
    return keys;
  }

  /** 24-word BIP39 mnemonic for the identity's Ed25519 seed. */
  public static String seedPhrase(IdentityKeys identity) {
    Objects.requireNonNull(identity, "identity");
    return Bip39Mnemonic.entropyToMnemonic(identity.ed25519Seed());
  }

  /**
   * Parse, validate (exactly 24 words), restore keys from mnemonic, and install.
   *
   * @return installed keys
   */
  public static IdentityKeys restoreFromSeedPhrase(String rawMnemonic, File identityFile)
      throws IOException, GeneralSecurityException {
    byte[] seed = seedFromPhrase(rawMnemonic);
    IdentityKeys keys = IdentityKeys.fromSeed(seed);
    install(keys, identityFile, true);
    return keys;
  }

  /**
   * Normalize and validate a user-entered seed phrase; return 32-byte entropy.
   *
   * @throws IllegalArgumentException if phrase is invalid or not 24 words
   */
  public static byte[] seedFromPhrase(String rawMnemonic) {
    String mnemonic = Bip39Mnemonic.normalize(rawMnemonic);
    if (mnemonic == null || mnemonic.isEmpty()) {
      throw new IllegalArgumentException("seed phrase is empty");
    }
    int words = Bip39Mnemonic.wordCount(mnemonic);
    if (words != SEED_PHRASE_WORDS) {
      throw new IllegalArgumentException(
          "Seed phrase must contain exactly " + SEED_PHRASE_WORDS + " words; found " + words + ".");
    }
    Bip39Mnemonic.validate(mnemonic);
    return Bip39Mnemonic.mnemonicToEntropy(mnemonic);
  }

  /** Load identity from {@code sourceFile} and install at {@code identityFile}. */
  public static IdentityKeys importFromFile(File sourceFile, File identityFile)
      throws IOException, GeneralSecurityException {
    if (sourceFile == null || !sourceFile.isFile()) {
      throw new IllegalArgumentException("sourceFile missing");
    }
    IdentityKeys keys = IdentityKeys.load(sourceFile);
    install(keys, identityFile, true);
    return keys;
  }

  /**
   * Binary identity payload (same format as {@link IdentityKeys#save}). Never empty for a valid
   * identity — callers can assert length before export.
   */
  public static byte[] exportBytes(IdentityKeys identity) {
    Objects.requireNonNull(identity, "identity");
    byte[] bytes = IdentityKeys.encode(identity);
    if (bytes.length == 0) {
      throw new IllegalStateException("encoded identity is empty");
    }
    return bytes;
  }

  /**
   * Write identity bytes to {@code destFile} (creates parent dirs). They hold the private keys, so
   * only the owner can read the file where the file system has such permissions.
   */
  public static void exportToFile(IdentityKeys identity, File destFile) throws IOException {
    Objects.requireNonNull(destFile, "destFile");
    File parent = destFile.getParentFile();
    if (parent != null && !parent.exists() && !parent.mkdirs()) {
      throw new IOException("Could not create directory: " + parent);
    }
    byte[] bytes = exportBytes(identity);
    // A new file, never one that is there: that one may be a link or belong to someone else.
    // createTempFile lets only the owner read it.
    Path dest = destFile.getAbsoluteFile().toPath();
    Path tmp = Files.createTempFile(dest.getParent(), "identity", ".tmp");
    try {
      Files.write(tmp, bytes);
      WholeFiles.replace(tmp, dest);
    } finally {
      Files.deleteIfExists(tmp);
    }
    if (!destFile.isFile() || destFile.length() != bytes.length) {
      throw new IOException(
          "export write incomplete: "
              + destFile
              + " expected="
              + bytes.length
              + " actual="
              + (destFile.isFile() ? destFile.length() : -1));
    }
  }

  /** Install keys at {@code identityFile}, optionally backing up the previous file. */
  public static void install(IdentityKeys keys, File identityFile, boolean backupExisting)
      throws IOException {
    Objects.requireNonNull(keys, "keys");
    if (identityFile == null) {
      throw new IllegalArgumentException("identityFile is null");
    }
    File parent = identityFile.getParentFile();
    if (parent != null && !parent.exists() && !parent.mkdirs()) {
      throw new IOException("Could not create identity directory: " + parent);
    }
    if (backupExisting && identityFile.exists() && identityFile.length() > 0 && parent != null) {
      File bak = new File(parent, RelayConstants.IDENTITY_FILE + ".bak");
      copyFile(identityFile, bak);
      LOG.info("Backed up identity to " + bak.getAbsolutePath());
    }
    IdentityKeys.save(keys, identityFile);
    LOG.info(
        "Identity installed at "
            + identityFile.getAbsolutePath()
            + " nodeId="
            + Hex.encode(keys.nodeId()));
  }

  /** Difficulty display helper: leading zero bits of node ID. */
  public static int difficultyBits(IdentityKeys identity) {
    Objects.requireNonNull(identity, "identity");
    return IdentityKeys.countLeadingZeroBits(identity.nodeId());
  }

  /**
   * Returns true when the identity's node ID has at least {@link
   * KarmaConstants#IDENTITY_DIFFICULTY} leading zero bits, the proof-of-work threshold a peer must
   * meet to be accepted.
   */
  public static boolean meetsDifficultyRequirement(IdentityKeys identity) {
    return difficultyBits(identity) >= KarmaConstants.IDENTITY_DIFFICULTY;
  }

  /**
   * The Ed25519 keys this node has signed as, current identity first, for checks that must never
   * endorse ourselves: the current identity's and, when readable, the one it replaced, which {@link
   * #install} keeps in {@code identity.dat.bak}. Only the latest replaced identity is kept on disk,
   * so older ones can't be listed.
   */
  public static List<byte[]> ownEd25519Keys(IdentityKeys current, File identityFile) {
    Objects.requireNonNull(current, "current");
    List<byte[]> keys = new ArrayList<>(2);
    byte[] currentKey = current.ed25519PubRaw();
    keys.add(currentKey);
    File parent = identityFile == null ? null : identityFile.getParentFile();
    File backup = parent == null ? null : new File(parent, RelayConstants.IDENTITY_FILE + ".bak");
    if (backup != null && backup.isFile()) {
      try {
        byte[] previous = IdentityKeys.load(backup).ed25519PubRaw();
        if (!java.util.Arrays.equals(previous, currentKey)) {
          keys.add(previous);
        }
      } catch (Throwable t) {
        LOG.warn("Could not read the previous identity at " + backup + ": " + t.getMessage());
      }
    }
    return keys;
  }

  /**
   * Multi-line identity summary for clipboard export. {@code karma} is the text the identity screen
   * shows ({@link DisplayKarma#text()}).
   */
  public static String summaryText(IdentityKeys identity, String karma, int sharedTorrents) {
    Objects.requireNonNull(identity, "identity");
    return "Node ID: "
        + Hex.encode(identity.nodeId())
        + "\nFingerprint: "
        + Hex.encode(identity.ed25519PubRaw())
        + "\nPublic Key: "
        + Hex.encode(identity.ed25519PubRaw())
        + "\nKarma: "
        + karma
        + "\nDifficulty: "
        + difficultyBits(identity)
        + " bits"
        + "\nShared torrents: "
        + sharedTorrents;
  }

  private static void copyFile(File from, File to) throws IOException {
    try (InputStream in = new FileInputStream(from);
        OutputStream out = new FileOutputStream(to)) {
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) >= 0) {
        out.write(buf, 0, n);
      }
      out.flush();
    }
  }
}
