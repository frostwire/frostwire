/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.search;

import com.frostwire.licenses.License;
import java.util.List;
import java.util.Optional;

/**
 * Simplified, flat search result class using composition instead of inheritance. All result types
 * (torrent, streaming, crawlable, etc.) are represented through optional metadata fields.
 *
 * <p>Results indicate via isPreliminary() whether they require a second step (format selection,
 * file selection, etc.) before the actual download can begin.
 *
 * @author gubatron
 */
public class CompositeFileSearchResult implements FileSearchResult {
  private final String displayName;
  private final String filename;
  private final long size;
  private final String detailsUrl;
  private final String source;
  private final long creationTime;
  private final License license;
  private final String thumbnailUrl;
  private final boolean preliminary;

  // Optional metadata composed into the result — stored as nullable
  // fields with Optional created at the accessor boundary to avoid
  // allocating 5 Optional wrappers per build() call (PERF10/PERF12).
  private final Integer viewCount;
  private final TorrentMetadata torrent;
  private final byte[] distributedSourcePeerPub;
  private final String httpDownloadUrl;
  private final StreamingCapability streaming;
  private final CrawlableCapability crawlable;

  /** Backward-compatible constructor for callers without distributed source attribution. */
  public CompositeFileSearchResult(
      String displayName,
      String filename,
      long size,
      String detailsUrl,
      String source,
      long creationTime,
      License license,
      String thumbnailUrl,
      boolean preliminary,
      Optional<Integer> viewCount,
      Optional<TorrentMetadata> torrent,
      Optional<String> httpDownloadUrl,
      Optional<StreamingCapability> streaming,
      Optional<CrawlableCapability> crawlable) {
    this(
        displayName,
        filename,
        size,
        detailsUrl,
        source,
        creationTime,
        license,
        thumbnailUrl,
        preliminary,
        viewCount,
        torrent,
        httpDownloadUrl,
        streaming,
        crawlable,
        Optional.empty());
  }

  /**
   * Creates a result with every field, including the optional capabilities. Null Optionals are
   * treated as empty. The result is immutable except for the crawled children (see {@link
   * #setCrawlableChildren(List)}).
   *
   * @param displayName title shown in the results table
   * @param filename file name, see {@link #getFilename()}
   * @param size size in bytes, {@code -1} when unknown
   * @param detailsUrl page with more information about the result
   * @param source name of the search engine or site that produced it
   * @param creationTime publication time in milliseconds since the epoch, {@code -1} if unknown
   * @param license license of the content, null is reported as unknown
   * @param thumbnailUrl thumbnail image URL, may be null
   * @param preliminary true if a second step is needed before downloading, see {@link
   *     #isPreliminary()}
   * @param viewCount view count, if the source has one
   * @param torrent torrent data, present for torrent results
   * @param httpDownloadUrl direct download URL, present for HTTP downloads
   * @param streaming streaming data, present for streamable results
   * @param crawlable crawl state, present for results that can be crawled
   * @param distributedSourcePeerPub 32-byte Ed25519 public key of the peer that supplied this row
   *     in distributed search
   * @throws IllegalArgumentException if {@code distributedSourcePeerPub} is present and not 32
   *     bytes long
   */
  public CompositeFileSearchResult(
      String displayName,
      String filename,
      long size,
      String detailsUrl,
      String source,
      long creationTime,
      License license,
      String thumbnailUrl,
      boolean preliminary,
      Optional<Integer> viewCount,
      Optional<TorrentMetadata> torrent,
      Optional<String> httpDownloadUrl,
      Optional<StreamingCapability> streaming,
      Optional<CrawlableCapability> crawlable,
      Optional<byte[]> distributedSourcePeerPub) {
    this.displayName = displayName;
    this.filename = filename;
    this.size = size;
    this.detailsUrl = detailsUrl;
    this.source = source;
    this.creationTime = creationTime;
    this.license = license;
    this.thumbnailUrl = thumbnailUrl;
    this.preliminary = preliminary;
    this.viewCount = viewCount != null ? viewCount.orElse(null) : null;
    this.torrent = torrent != null ? torrent.orElse(null) : null;
    byte[] sourcePeerPub =
        distributedSourcePeerPub != null ? distributedSourcePeerPub.orElse(null) : null;
    if (sourcePeerPub != null && sourcePeerPub.length != 32) {
      throw new IllegalArgumentException("distributedSourcePeerPub must be 32 bytes");
    }
    this.distributedSourcePeerPub = sourcePeerPub == null ? null : sourcePeerPub.clone();
    this.httpDownloadUrl = httpDownloadUrl != null ? httpDownloadUrl.orElse(null) : null;
    this.streaming = streaming != null ? streaming.orElse(null) : null;
    this.crawlable = crawlable != null ? crawlable.orElse(null) : null;
  }

  // SearchResult interface implementation
  @Override
  public String getDisplayName() {
    return displayName;
  }

  @Override
  public String getDetailsUrl() {
    return detailsUrl;
  }

  @Override
  public long getCreationTime() {
    return creationTime;
  }

  @Override
  public String getSource() {
    return source;
  }

  @Override
  public License getLicense() {
    return license != null ? license : com.frostwire.licenses.Licenses.UNKNOWN;
  }

  @Override
  public String getThumbnailUrl() {
    return thumbnailUrl;
  }

  @Override
  public boolean isPreliminary() {
    // Whether this result requires a secondary search/step is decided by the search
    // performer/pattern
    // that created it, not inferred from capabilities
    return preliminary;
  }

  // File-specific accessors
  /** Returns the file name, which may be null if the builder never set one. */
  public String getFilename() {
    return filename;
  }

  /** Returns the size in bytes, {@code -1} ({@link #UNKNOWN_SIZE}) when not known. */
  public long getSize() {
    return size;
  }

  // Torrent-specific accessors (null-safe via Optional)
  /** Returns the .torrent or magnet URL, or empty when this is not a torrent result. */
  public Optional<String> getTorrentUrl() {
    return torrent != null ? Optional.ofNullable(torrent.getUrl()) : Optional.empty();
  }

  /** Returns the torrent info hash, or empty when this is not a torrent result. */
  public Optional<String> getTorrentHash() {
    return torrent != null ? Optional.ofNullable(torrent.getHash()) : Optional.empty();
  }

  /**
   * Returns the number of seeds reported by the source, or empty when this is not a torrent result.
   */
  public Optional<Integer> getSeeds() {
    return torrent != null ? Optional.ofNullable(torrent.getSeeds()) : Optional.empty();
  }

  /** Returns the page the torrent was found on, or empty when this is not a torrent result. */
  public Optional<String> getReferrerUrl() {
    return torrent != null ? Optional.ofNullable(torrent.getReferrerUrl()) : Optional.empty();
  }

  /** Returns true if this result carries torrent metadata. */
  public boolean isTorrent() {
    return torrent != null;
  }

  /** Returns the direct download URL, or empty if the result is not an HTTP download. */
  public Optional<String> getHttpDownloadUrl() {
    return httpDownloadUrl != null ? Optional.of(httpDownloadUrl) : Optional.empty();
  }

  /** Returns true if the result has a direct HTTP download URL. */
  public boolean isHttpDownloadable() {
    return httpDownloadUrl != null;
  }

  // Streaming-specific accessors
  /** Returns the URL the media can be streamed from, or empty if the result is not streamable. */
  public Optional<String> getStreamUrl() {
    return streaming != null ? Optional.ofNullable(streaming.getUrl()) : Optional.empty();
  }

  /** Returns true if the result has a streaming capability. */
  public boolean isStreamable() {
    return streaming != null;
  }

  // Crawlable-specific accessors
  /**
   * Returns the results found by crawling, or empty when the result is not crawlable. The list
   * inside the Optional is null (and {@code Optional.of} throws {@code NullPointerException}) if
   * the result is crawlable but has not been crawled yet, so check {@link #isCrawlComplete()}
   * first.
   */
  public Optional<List<FileSearchResult>> getCrawledChildren() {
    return crawlable != null ? Optional.of(crawlable.children) : Optional.empty();
  }

  /** Returns true if the result can be crawled and has not been crawled yet. */
  public boolean isCrawlable() {
    return crawlable != null && !crawlable.isComplete;
  }

  /** Returns true if the result is crawlable and its crawl has finished. */
  public boolean isCrawlComplete() {
    return crawlable != null && crawlable.isComplete;
  }

  /**
   * Stores the results found by crawling and marks the crawl as complete. Does nothing when the
   * result has no crawlable capability. Not synchronized.
   *
   * @param children the crawled results
   */
  public void setCrawlableChildren(List<FileSearchResult> children) {
    if (crawlable != null) {
      crawlable.children = children;
      crawlable.isComplete = true;
    }
  }

  /** Returns the view count reported by the source, or empty when it has none. */
  public Optional<Integer> getViewCount() {
    return viewCount != null ? Optional.of(viewCount) : Optional.empty();
  }

  /** Verified identity that supplied this row in distributed search, when applicable. */
  public Optional<byte[]> getDistributedSourcePeerPub() {
    return distributedSourcePeerPub == null
        ? Optional.empty()
        : Optional.of(distributedSourcePeerPub.clone());
  }

  // Builder pattern for easier construction
  /**
   * Returns a new {@link Builder} with no fields set, size and creation time at {@code -1} and not
   * preliminary.
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Fluent builder for {@link CompositeFileSearchResult}. Not thread-safe; every setter returns
   * this builder.
   */
  public static class Builder {
    private String displayName;
    private String filename;
    private long size = -1;
    private String detailsUrl;
    private String source;
    private long creationTime = -1;
    private License license;
    private String thumbnailUrl;
    private boolean preliminary = false; // Default: not preliminary
    private Integer viewCount; // Optional view count
    private TorrentMetadata torrent;
    private String httpDownloadUrl;
    private byte[] distributedSourcePeerPub;
    private StreamingCapability streaming;
    private CrawlableCapability crawlable;

    /**
     * Sets the title shown in the results table.
     *
     * @param displayName the title
     */
    public Builder displayName(String displayName) {
      this.displayName = displayName;
      return this;
    }

    /**
     * Sets the file name.
     *
     * @param filename the file name, with extension when known
     */
    public Builder filename(String filename) {
      this.filename = filename;
      return this;
    }

    /**
     * Sets the file size.
     *
     * @param size size in bytes, {@code -1} when unknown (the default)
     */
    public Builder size(long size) {
      this.size = size;
      return this;
    }

    /**
     * Sets the URL of the page that describes the result.
     *
     * @param detailsUrl the page URL
     */
    public Builder detailsUrl(String detailsUrl) {
      this.detailsUrl = detailsUrl;
      return this;
    }

    /**
     * Sets the name of the engine or site that produced the result.
     *
     * @param source the source name
     */
    public Builder source(String source) {
      this.source = source;
      return this;
    }

    /**
     * Sets the publication time.
     *
     * @param creationTime milliseconds since the epoch, {@code -1} when unknown (the default)
     */
    public Builder creationTime(long creationTime) {
      this.creationTime = creationTime;
      return this;
    }

    /**
     * Sets the content license; when never set the result reports the unknown license.
     *
     * @param license the license
     */
    public Builder license(License license) {
      this.license = license;
      return this;
    }

    /**
     * Sets the thumbnail image URL.
     *
     * @param thumbnailUrl the URL, may be null
     */
    public Builder thumbnailUrl(String thumbnailUrl) {
      this.thumbnailUrl = thumbnailUrl;
      return this;
    }

    /**
     * Marks whether the result needs a second step before it can be downloaded.
     *
     * @param preliminary true for preliminary results; false by default
     */
    public Builder preliminary(boolean preliminary) {
      this.preliminary = preliminary;
      return this;
    }

    /**
     * Adds the torrent capability.
     *
     * @param torrent the torrent metadata
     */
    public Builder torrent(TorrentMetadata torrent) {
      this.torrent = torrent;
      return this;
    }

    /**
     * Adds the torrent capability from its parts.
     *
     * @param url the .torrent or magnet URL
     * @param hash the info hash
     * @param seeds number of seeds reported by the source
     * @param referrerUrl page the torrent was found on
     */
    public Builder torrent(String url, String hash, int seeds, String referrerUrl) {
      this.torrent = new TorrentMetadata(url, hash, seeds, referrerUrl);
      return this;
    }

    /**
     * Records which peer supplied this row in distributed search. The array is copied.
     *
     * @param peerPub the 32-byte Ed25519 public key; {@link #build()} fails if the length differs,
     *     null clears it
     */
    public Builder distributedSourcePeerPub(byte[] peerPub) {
      this.distributedSourcePeerPub = peerPub == null ? null : peerPub.clone();
      return this;
    }

    /**
     * Adds the direct HTTP download capability.
     *
     * @param url the download URL
     */
    public Builder download(String url) {
      this.httpDownloadUrl = url;
      return this;
    }

    /**
     * Adds the streaming capability.
     *
     * @param streaming the streaming metadata
     */
    public Builder streaming(StreamingCapability streaming) {
      this.streaming = streaming;
      return this;
    }

    /**
     * Adds the streaming capability from a URL.
     *
     * @param url the URL the media can be streamed from
     */
    public Builder streaming(String url) {
      this.streaming = new StreamingCapability(url);
      return this;
    }

    /**
     * Adds the crawlable capability.
     *
     * @param crawlable the crawl state
     */
    public Builder crawlable(CrawlableCapability crawlable) {
      this.crawlable = crawlable;
      return this;
    }

    /** Adds the crawlable capability in its initial state: not crawled yet, no children. */
    public Builder crawlable() {
      this.crawlable = new CrawlableCapability();
      return this;
    }

    /**
     * Sets the view count.
     *
     * @param viewCount number of views reported by the source
     */
    public Builder viewCount(int viewCount) {
      this.viewCount = viewCount;
      return this;
    }

    /**
     * Creates the result from the values set so far.
     *
     * @return a new result
     * @throws IllegalArgumentException if a distributed source key was set and is not 32 bytes long
     */
    public CompositeFileSearchResult build() {
      return new CompositeFileSearchResult(
          displayName,
          filename,
          size,
          detailsUrl,
          source,
          creationTime,
          license,
          thumbnailUrl,
          preliminary,
          viewCount != null ? Optional.of(viewCount) : Optional.empty(),
          torrent != null ? Optional.of(torrent) : Optional.empty(),
          httpDownloadUrl != null ? Optional.of(httpDownloadUrl) : Optional.empty(),
          streaming != null ? Optional.of(streaming) : Optional.empty(),
          crawlable != null ? Optional.of(crawlable) : Optional.empty(),
          distributedSourcePeerPub != null
              ? Optional.of(distributedSourcePeerPub)
              : Optional.empty());
    }
  }

  @Override
  public String toString() {
    return getDetailsUrl();
  }
}
