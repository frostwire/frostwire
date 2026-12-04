/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.Arrays;
import java.util.Base64;

/**
 * Immutable metadata for a single torrent that this FrostWire node is sharing or has seen, held in
 * the local {@code shared_torrents} table and republished to the DHT as an {@code
 * IndexAnnouncement}.
 */
public final class LocalSharedTorrent {
  /** Length in bytes of a BitTorrent v1 info hash (SHA-1). */
  public static final int INFO_HASH_V1_LENGTH = 20;

  /** Length in bytes of a BitTorrent v2 info hash (SHA-256). */
  public static final int INFO_HASH_V2_LENGTH = 32;

  /** Length in bytes of a raw Ed25519 public key. */
  public static final int ED25519_PUB_LENGTH = 32;

  private final byte[] infoHash;
  private final String name;
  private final long sizeBytes;
  private final int fileCount;
  private final String filesJson;
  private final String tags;
  private final byte[] publisherNodeId;
  private final byte[] publisherEd25519Pub;
  private final int publisherUtpPort;
  private final long addedAt;
  private final long lastSeenAt;
  private final Long lastPublishedAt;
  private final String matchedFile;

  private LocalSharedTorrent(Builder b) {
    this.infoHash = b.infoHash.clone();
    this.name = b.name;
    this.sizeBytes = b.sizeBytes;
    this.fileCount = b.fileCount;
    this.filesJson = b.filesJson == null ? "[]" : b.filesJson;
    this.tags = b.tags == null ? "" : b.tags;
    this.publisherNodeId = b.publisherNodeId.clone();
    this.publisherEd25519Pub = b.publisherEd25519Pub.clone();
    this.publisherUtpPort = b.publisherUtpPort;
    this.addedAt = b.addedAt;
    this.lastSeenAt = b.lastSeenAt;
    this.lastPublishedAt = b.lastPublishedAt;
    this.matchedFile = b.matchedFile;
  }

  /**
   * Returns the file path within the torrent that matched the search query, or {@code null} if the
   * match was on the torrent name only.
   */
  public String matchedFile() {
    return matchedFile;
  }

  /** Returns a copy of the info hash, 20 bytes (v1) or 32 bytes (v2). */
  public byte[] infoHash() {
    return infoHash.clone();
  }

  /** Returns the info hash as lower-case hex. */
  public String infoHashHex() {
    return com.frostwire.util.Hex.encode(infoHash);
  }

  /** Returns the torrent's display name; never empty. */
  public String name() {
    return name;
  }

  /** Returns the total size of the torrent's content in bytes. */
  public long sizeBytes() {
    return sizeBytes;
  }

  /** Returns the number of files in the torrent, at least 1. */
  public int fileCount() {
    return fileCount;
  }

  /**
   * Returns the torrent's files as a JSON array of {@code {"path":"...","size":N}} objects (size in
   * bytes); {@code "[]"} when none was set.
   */
  public String filesJson() {
    return filesJson;
  }

  /** Returns the free-form tags attached to the torrent, empty when none. */
  public String tags() {
    return tags;
  }

  /** Returns a copy of the 20-byte node ID of the peer that published this torrent. */
  public byte[] publisherNodeId() {
    return publisherNodeId.clone();
  }

  /**
   * Returns a copy of the raw 32-byte Ed25519 public key of the peer that published this torrent.
   */
  public byte[] publisherEd25519Pub() {
    return publisherEd25519Pub.clone();
  }

  /** Returns the publisher's Ed25519 public key as unpadded standard Base64. */
  public String publisherEd25519PubB64() {
    return Base64.getEncoder().withoutPadding().encodeToString(publisherEd25519Pub);
  }

  /**
   * Returns the uTP port of the publisher; 0 when unknown, as for torrents indexed from local
   * downloads.
   */
  public int publisherUtpPort() {
    return publisherUtpPort;
  }

  /** Returns the time the torrent entered the index, in Unix seconds. */
  public long addedAt() {
    return addedAt;
  }

  /**
   * Returns the time the torrent was last seen locally, in Unix seconds; never before {@link
   * #addedAt()}.
   */
  public long lastSeenAt() {
    return lastSeenAt;
  }

  /**
   * Returns the time the announcement was last published to the DHT, in Unix seconds, or null if it
   * never was.
   */
  public Long lastPublishedAt() {
    return lastPublishedAt;
  }

  /** Returns a builder pre-filled with every field of this torrent, to derive a modified copy. */
  public Builder toBuilder() {
    Builder b = new Builder();
    b.infoHash = this.infoHash;
    b.name = this.name;
    b.sizeBytes = this.sizeBytes;
    b.fileCount = this.fileCount;
    b.filesJson = this.filesJson;
    b.tags = this.tags;
    b.publisherNodeId = this.publisherNodeId;
    b.publisherEd25519Pub = this.publisherEd25519Pub;
    b.publisherUtpPort = this.publisherUtpPort;
    b.addedAt = this.addedAt;
    b.lastSeenAt = this.lastSeenAt;
    b.lastPublishedAt = this.lastPublishedAt;
    b.matchedFile = this.matchedFile;
    return b;
  }

  /**
   * Returns the first 8 hex characters of a node ID, for logs and compact display (the whole hex
   * when shorter).
   *
   * @param nodeId node ID bytes
   */
  public static String shortNodeId(byte[] nodeId) {
    String hex = com.frostwire.util.Hex.encode(nodeId);
    return hex.length() <= 8 ? hex : hex.substring(0, 8);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof LocalSharedTorrent)) return false;
    LocalSharedTorrent that = (LocalSharedTorrent) o;
    return Arrays.equals(infoHash, that.infoHash);
  }

  @Override
  public int hashCode() {
    return Arrays.hashCode(infoHash);
  }

  @Override
  public String toString() {
    return "LocalSharedTorrent{infoHash="
        + infoHashHex()
        + ", name='"
        + name
        + '\''
        + ", sizeBytes="
        + sizeBytes
        + ", fileCount="
        + fileCount
        + ", lastSeenAt="
        + lastSeenAt
        + ", lastPublishedAt="
        + lastPublishedAt
        + '}';
  }

  /** Mutable builder for {@link LocalSharedTorrent}; {@link #build()} validates the fields. */
  public static final class Builder {
    private byte[] infoHash;
    private String name;
    private long sizeBytes;
    private int fileCount;
    private String filesJson = "[]";
    private String tags = "";
    private byte[] publisherNodeId;
    private byte[] publisherEd25519Pub;
    private int publisherUtpPort;
    private long addedAt;
    private long lastSeenAt;
    private Long lastPublishedAt;
    private String matchedFile;

    /** Sets the info hash, 20 bytes (v1) or 32 bytes (v2); required. */
    public Builder infoHash(byte[] v) {
      this.infoHash = v;
      return this;
    }

    /** Sets the display name; required, non-empty. */
    public Builder name(String v) {
      this.name = v;
      return this;
    }

    /** Sets the total content size in bytes; must not be negative. */
    public Builder sizeBytes(long v) {
      this.sizeBytes = v;
      return this;
    }

    /** Sets the number of files; must be at least 1. */
    public Builder fileCount(int v) {
      this.fileCount = v;
      return this;
    }

    /**
     * Sets the JSON array of {@code {"path":"...","size":N}} objects; null keeps the default {@code
     * "[]"}.
     */
    public Builder filesJson(String v) {
      this.filesJson = v;
      return this;
    }

    /** Sets free-form tags; null means none. */
    public Builder tags(String v) {
      this.tags = v;
      return this;
    }

    /** Sets the publisher's 20-byte node ID; required. */
    public Builder publisherNodeId(byte[] v) {
      this.publisherNodeId = v;
      return this;
    }

    /** Sets the publisher's raw 32-byte Ed25519 public key; required. */
    public Builder publisherEd25519Pub(byte[] v) {
      this.publisherEd25519Pub = v;
      return this;
    }

    /** Sets the publisher's uTP port, 0 when unknown. */
    public Builder publisherUtpPort(int v) {
      this.publisherUtpPort = v;
      return this;
    }

    /** Sets the time the torrent entered the index, in Unix seconds; must be positive. */
    public Builder addedAt(long v) {
      this.addedAt = v;
      return this;
    }

    /**
     * Sets the time the torrent was last seen, in Unix seconds; must not be before {@code addedAt}.
     */
    public Builder lastSeenAt(long v) {
      this.lastSeenAt = v;
      return this;
    }

    /** Sets the last DHT publication time in Unix seconds; null means never published. */
    public Builder lastPublishedAt(Long v) {
      this.lastPublishedAt = v;
      return this;
    }

    /**
     * Sets the file path inside the torrent that matched a search, or null when the name matched.
     */
    public Builder matchedFile(String v) {
      this.matchedFile = v;
      return this;
    }

    /**
     * Validates the fields and creates the torrent.
     *
     * @throws IllegalArgumentException if a required field is missing or a value is out of range
     */
    public LocalSharedTorrent build() {
      if (infoHash == null
          || (infoHash.length != INFO_HASH_V1_LENGTH && infoHash.length != INFO_HASH_V2_LENGTH)) {
        throw new IllegalArgumentException("infoHash must be 20 (v1) or 32 (v2) bytes");
      }
      if (name == null || name.isEmpty()) {
        throw new IllegalArgumentException("name must be non-empty");
      }
      if (sizeBytes < 0) {
        throw new IllegalArgumentException("sizeBytes must be >= 0");
      }
      if (fileCount <= 0) {
        throw new IllegalArgumentException("fileCount must be > 0");
      }
      if (publisherNodeId == null || publisherNodeId.length != 20) {
        throw new IllegalArgumentException("publisherNodeId must be 20 bytes");
      }
      if (publisherEd25519Pub == null || publisherEd25519Pub.length != ED25519_PUB_LENGTH) {
        throw new IllegalArgumentException("publisherEd25519Pub must be 32 bytes");
      }
      if (addedAt <= 0) {
        throw new IllegalArgumentException("addedAt must be > 0");
      }
      if (lastSeenAt < addedAt) {
        throw new IllegalArgumentException("lastSeenAt must be >= addedAt");
      }
      return new LocalSharedTorrent(this);
    }
  }
}
