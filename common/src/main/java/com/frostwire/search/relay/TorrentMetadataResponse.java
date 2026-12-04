/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.util.Hex;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Holder-signed answer to a {@link TorrentMetadataRequest}, carrying the full .torrent bytes
 * (including BEP 52 piece layers) in chunks sized to fit the ~1 KB mesh RELAY frame cap.
 *
 * <p>Every chunk is signed by the holder over a canonical domain that includes {@link
 * #payloadDigest()} — the SHA-256 of the <b>complete</b> payload (the full .torrent bytes, or the
 * error code) — plus this chunk's index and final flag. The requester verifies every chunk under
 * the holder's pub and, after reassembly, checks that the SHA-256 of the concatenated bytes equals
 * the signed digest: forwarders cannot substitute, reorder, or truncate chunks without failing
 * verification.
 *
 * <p>For positive content only, the per-request {@code nonce} and {@code timestamp} are outside the
 * signature domain. The nonce is request correlation only, and the .torrent bytes are immutable per
 * infohash — so a signed chunk may be served to any requester asking for the same torrent
 * (holder-side caching without re-signing) and replaying recorded chunks can only ever deliver the
 * identical bytes, whose actual infohash the consumer must independently verify. Cross-torrent
 * injection fails (infohash + payload digest are signed), as do reorder/truncation (index + final
 * flag are signed). Use {@link #withNonceTimestamp(byte[], long)} to restamp a cached signed chunk
 * for a new request without invalidating its signature.
 *
 * <p>Wire map: {@code {v, nonce, ih, pd, ci, fin, ts, data?, err?, sig}} — {@code data} (base64
 * .torrent chunk) and {@code err} (error code) are mutually exclusive.
 */
public final class TorrentMetadataResponse {
  /**
   * Wire version this class reads and writes; other versions are rejected so a response cannot be
   * downgraded to an older signature domain.
   */
  public static final int VERSION = 3;

  private static final byte[] DOMAIN = "FW-METADATA-3".getBytes(StandardCharsets.US_ASCII);

  /**
   * Chunk payload bytes sized so the base64 + JSON envelope + 65-byte {@code MeshEnvelope} header
   * stays under {@code RelayFrame.MAX_APP_PAYLOAD} (959 B) — larger frames are silently unroutable
   * over the mesh RELAY path.
   */
  public static final int CHUNK_DATA_BYTES = 448;

  /** Maximum .torrent size we will relay (anti-amplification). */
  public static final long MAX_TORRENT_BYTES = 256L * 1024;

  /**
   * Number of chunks a response may have: enough chunks of {@link #CHUNK_DATA_BYTES} to cover
   * {@link #MAX_TORRENT_BYTES}.
   */
  public static final int MAX_CHUNKS =
      (int) ((MAX_TORRENT_BYTES + CHUNK_DATA_BYTES - 1) / CHUNK_DATA_BYTES);

  /** Error code sent when the holder does not publicly share the torrent. */
  public static final String ERR_NOT_FOUND = "NOT_FOUND";

  /** Error code sent when the .torrent exceeds {@link #MAX_TORRENT_BYTES}. */
  public static final String ERR_TOO_LARGE = "TOO_LARGE";

  private final int version;
  private final byte[] nonce;
  private final byte[] infoHash;
  private final byte[] payloadDigest;
  private final int chunkIndex;
  private final boolean finalChunk;
  private final long timestamp;
  private final byte[] data;
  private final String error;
  private final byte[] signature;

  private TorrentMetadataResponse(
      int version,
      byte[] nonce,
      byte[] infoHash,
      byte[] payloadDigest,
      int chunkIndex,
      boolean finalChunk,
      long timestamp,
      byte[] data,
      String error,
      byte[] signature) {
    this.version = version;
    this.nonce = nonce.clone();
    this.infoHash = infoHash.clone();
    this.payloadDigest = payloadDigest.clone();
    this.chunkIndex = chunkIndex;
    this.finalChunk = finalChunk;
    this.timestamp = timestamp;
    this.data = data == null ? null : data.clone();
    this.error = error;
    this.signature = signature.clone();
  }

  /** Returns the wire version of this response. */
  public int version() {
    return version;
  }

  /**
   * Returns a copy of the nonce of the request this chunk answers; correlation only, outside the
   * signature of data chunks.
   */
  public byte[] nonce() {
    return nonce.clone();
  }

  /**
   * Returns a copy of the 20-byte v1 info hash of the torrent this chunk belongs to; part of the
   * signature.
   */
  public byte[] infoHash() {
    return infoHash.clone();
  }

  /** SHA-256 of the complete payload (full .torrent bytes, or error code). */
  public byte[] payloadDigest() {
    return payloadDigest.clone();
  }

  /** Returns the 0-based position of this chunk in the payload. */
  public int chunkIndex() {
    return chunkIndex;
  }

  /** Returns true when this is the last chunk of the payload. */
  public boolean isFinalChunk() {
    return finalChunk;
  }

  /**
   * Returns the time the chunk was created for the request, in Unix seconds; outside the signature
   * of data chunks.
   */
  public long timestamp() {
    return timestamp;
  }

  /** Chunk bytes, or null on error responses. */
  public byte[] data() {
    return data == null ? null : data.clone();
  }

  /** Error code, or null on data responses. */
  public String error() {
    return error;
  }

  /** Returns true when this response carries an error code instead of torrent data. */
  public boolean isError() {
    return error != null;
  }

  /** Returns a copy of the holder's 64-byte Ed25519 signature over {@link #canonicalBytes()}. */
  public byte[] signature() {
    return signature.clone();
  }

  /**
   * Domain-separated v3 content signature; errors additionally bind nonce and timestamp. Positive
   * templates alone can be reused across requests.
   */
  public byte[] canonicalBytes() {
    ByteBuffer buf =
        ByteBuffer.allocate(
            DOMAIN.length
                + 4
                + 4
                + infoHash.length
                + 32
                + 4
                + 2
                + (isError() ? 4 + nonce.length + 8 : 0));
    buf.put(DOMAIN);
    buf.putInt(version);
    buf.putInt(infoHash.length);
    buf.put(infoHash);
    buf.put(payloadDigest);
    buf.putInt(chunkIndex);
    buf.put((byte) (finalChunk ? 1 : 0));
    buf.put((byte) (isError() ? 1 : 0));
    if (isError()) {
      buf.putInt(nonce.length);
      buf.put(nonce);
      buf.putLong(timestamp);
    }
    return buf.array();
  }

  /**
   * Restamp a signed chunk for a new request: copies every field including the holder signature,
   * replacing only nonce and timestamp. Valid exactly because neither field is in the signature
   * domain — the copy verifies under the holder pub for the new request. Used to serve cached
   * signed templates without re-signing.
   */
  public TorrentMetadataResponse withNonceTimestamp(byte[] nonce, long timestamp) {
    if (isError()) {
      throw new IllegalStateException("error responses must be signed for each request");
    }
    return TorrentMetadataResponse.builder()
        .version(version)
        .nonce(nonce)
        .infoHash(infoHash)
        .payloadDigest(payloadDigest)
        .chunkIndex(chunkIndex)
        .finalChunk(finalChunk)
        .timestamp(timestamp)
        .data(data)
        .error(error)
        .signature(signature)
        .build();
  }

  /** Verify this chunk's holder signature under {@code holderPub} (32-byte raw Ed25519). */
  public boolean verifySignature(byte[] holderPub) {
    if (version != VERSION || holderPub == null || holderPub.length != 32) {
      return false;
    }
    try {
      byte[] prefix = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};
      byte[] encoded = new byte[prefix.length + holderPub.length];
      System.arraycopy(prefix, 0, encoded, 0, prefix.length);
      System.arraycopy(holderPub, 0, encoded, prefix.length, holderPub.length);
      PublicKey pub =
          IdentityKeys.softwareKeyFactory("Ed25519")
              .generatePublic(new X509EncodedKeySpec(encoded));
      Signature verifier = IdentityKeys.softwareSignature("Ed25519");
      verifier.initVerify(pub);
      verifier.update(canonicalBytes());
      return verifier.verify(signature);
    } catch (GeneralSecurityException e) {
      return false;
    }
  }

  /** Returns a new builder writing the current {@link #VERSION}. */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Split the full torrent bytes into unsigned chunks ({@code data} set, {@code finalChunk} on the
   * last one), each carrying the SHA-256 of the FULL payload in its signature domain. Callers sign
   * each chunk over its {@link #canonicalBytes()}.
   */
  public static List<TorrentMetadataResponse> buildChunks(
      byte[] nonce, byte[] infoHash, long timestamp, byte[] fullTorrentBytes) {
    if (fullTorrentBytes == null || fullTorrentBytes.length == 0) {
      throw new IllegalArgumentException("fullTorrentBytes is empty");
    }
    if (fullTorrentBytes.length > MAX_TORRENT_BYTES) {
      throw new IllegalArgumentException("torrent exceeds metadata byte budget");
    }
    byte[] digest = sha256(fullTorrentBytes);
    List<TorrentMetadataResponse> chunks = new ArrayList<>();
    int total = fullTorrentBytes.length;
    int chunkCount = (total + CHUNK_DATA_BYTES - 1) / CHUNK_DATA_BYTES;
    for (int i = 0; i < chunkCount; i++) {
      int from = i * CHUNK_DATA_BYTES;
      int to = Math.min(from + CHUNK_DATA_BYTES, total);
      byte[] chunkData = new byte[to - from];
      System.arraycopy(fullTorrentBytes, from, chunkData, 0, chunkData.length);
      chunks.add(
          TorrentMetadataResponse.builder()
              .nonce(nonce)
              .infoHash(infoHash)
              .payloadDigest(digest)
              .timestamp(timestamp)
              .chunkIndex(i)
              .finalChunk(i == chunkCount - 1)
              .data(chunkData)
              .signature(new byte[64])
              .build());
    }
    return chunks;
  }

  /**
   * Reassemble chunks (ascending {@code chunkIndex}, ending with the final one) into the full
   * payload. Returns null when chunks are missing, duplicated, out of order, or inconsistent
   * (nonce/infoHash/digest mismatch across the set).
   */
  public static byte[] assemble(List<TorrentMetadataResponse> chunks) {
    if (chunks == null || chunks.isEmpty() || chunks.size() > MAX_CHUNKS) {
      return null;
    }
    TorrentMetadataResponse last = chunks.get(chunks.size() - 1);
    if (!last.isFinalChunk() || last.isError()) {
      return null;
    }
    int expected = last.chunkIndex() + 1;
    if (chunks.size() != expected) {
      return null;
    }
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (int i = 0; i < chunks.size(); i++) {
      TorrentMetadataResponse c = chunks.get(i);
      if (c.isError()
          || c.chunkIndex() != i
          || c.version != VERSION
          || c.finalChunk != (i == chunks.size() - 1)
          || !Arrays.equals(c.nonce(), last.nonce())
          || !Arrays.equals(c.infoHash(), last.infoHash())
          || !Arrays.equals(c.payloadDigest(), last.payloadDigest())) {
        return null;
      }
      byte[] d = c.data();
      if (d == null || d.length > MAX_TORRENT_BYTES - out.size()) {
        return null;
      }
      out.write(d, 0, d.length);
    }
    byte[] full = out.toByteArray();
    if (!Arrays.equals(sha256(full), last.payloadDigest())) {
      return null;
    }
    return full;
  }

  /**
   * Build an unsigned single-frame error response ({@code err} set, {@code payloadDigest} = SHA-256
   * of the error code).
   */
  public static TorrentMetadataResponse buildError(
      byte[] nonce, byte[] infoHash, long timestamp, String errorCode) {
    return TorrentMetadataResponse.builder()
        .nonce(nonce)
        .infoHash(infoHash)
        .payloadDigest(sha256(errorCode.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
        .timestamp(timestamp)
        .chunkIndex(0)
        .finalChunk(true)
        .error(errorCode)
        .signature(new byte[64])
        .build();
  }

  /**
   * Returns the SHA-256 digest of the data.
   *
   * @throws IllegalStateException if SHA-256 is unavailable
   */
  public static byte[] sha256(byte[] data) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(data);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  /**
   * Returns the chunk as a map for the wire codec: {@code v}, {@code nonce}, {@code ih}, {@code
   * pd}, {@code ci}, {@code fin}, {@code ts}, either {@code data} or {@code err}, and {@code sig}.
   */
  public Map<String, Object> toBencodeableMap() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("v", version);
    m.put("nonce", Base64.getEncoder().withoutPadding().encodeToString(nonce));
    m.put("ih", Hex.encode(infoHash));
    m.put("pd", Base64.getEncoder().withoutPadding().encodeToString(payloadDigest));
    m.put("ci", chunkIndex);
    m.put("fin", finalChunk);
    m.put("ts", timestamp);
    if (error != null) {
      m.put("err", error);
    } else if (data != null) {
      m.put("data", Base64.getEncoder().withoutPadding().encodeToString(data));
    }
    m.put("sig", Base64.getEncoder().withoutPadding().encodeToString(signature));
    return m;
  }

  /**
   * Rebuilds a chunk from the map produced by {@link #toBencodeableMap()}, enforcing the size
   * bounds. The signature is not verified here; call {@link #verifySignature(byte[])}.
   *
   * @param m the decoded wire map, may be null
   * @return the chunk, or null when the map is null, a field is missing, oversized or malformed,
   *     the version is not {@link #VERSION}, or not exactly one of {@code data} and {@code err} is
   *     present
   */
  public static TorrentMetadataResponse fromBencodeableMap(Map<String, Object> m) {
    if (m == null) {
      return null;
    }
    try {
      Object vObj = m.get("v");
      Object nonceObj = m.get("nonce");
      Object ihObj = m.get("ih");
      Object pdObj = m.get("pd");
      Object ciObj = m.get("ci");
      Object finObj = m.get("fin");
      Object tsObj = m.get("ts");
      Object dataObj = m.get("data");
      Object errObj = m.get("err");
      Object sigObj = m.get("sig");
      if (vObj == null
          || nonceObj == null
          || ihObj == null
          || pdObj == null
          || ciObj == null
          || finObj == null
          || tsObj == null
          || sigObj == null) {
        return null;
      }
      if (((Number) vObj).doubleValue() != VERSION) {
        return null; // No downgrade to the unbound negative-response domain.
      }
      if (((Number) ciObj).longValue() < 0
          || ((Number) ciObj).longValue() >= MAX_CHUNKS
          || ((Number) ciObj).doubleValue() != ((Number) ciObj).longValue()) {
        return null;
      }
      if (((String) nonceObj).length() > 88
          || ((String) ihObj).length() != 40
          || ((String) pdObj).length() > 44
          || ((String) sigObj).length() > 88
          || dataObj != null && !(dataObj instanceof String)
          || errObj != null && !(errObj instanceof String)) {
        return null;
      }
      byte[] payloadDigest = Base64.getDecoder().decode((String) pdObj);
      if (payloadDigest.length != 32) {
        return null;
      }
      byte[] data = null;
      if (dataObj instanceof String) {
        if (((String) dataObj).length() > ((CHUNK_DATA_BYTES + 2) / 3) * 4) {
          return null;
        }
        data = Base64.getDecoder().decode((String) dataObj);
        if (data.length == 0 || data.length > CHUNK_DATA_BYTES) {
          return null;
        }
      }
      String error = errObj instanceof String ? (String) errObj : null;
      if ((data == null) == (error == null)) {
        return null; // exactly one of data/err required
      }
      boolean isFinal;
      if (finObj instanceof Boolean) {
        isFinal = (Boolean) finObj;
      } else if (finObj instanceof Number) {
        if (((Number) finObj).doubleValue() != 0 && ((Number) finObj).doubleValue() != 1) {
          return null;
        }
        isFinal = ((Number) finObj).intValue() != 0;
      } else {
        return null;
      }
      return TorrentMetadataResponse.builder()
          .version(((Number) vObj).intValue())
          .nonce(Base64.getDecoder().decode((String) nonceObj))
          .infoHash(Hex.decode((String) ihObj))
          .payloadDigest(payloadDigest)
          .chunkIndex(((Number) ciObj).intValue())
          .finalChunk(isFinal)
          .timestamp(((Number) tsObj).longValue())
          .data(data)
          .error(error)
          .signature(Base64.getDecoder().decode((String) sigObj))
          .build();
    } catch (Throwable t) {
      return null;
    }
  }

  @Override
  public String toString() {
    return "TorrentMetadataResponse{v="
        + version
        + ", ih="
        + Hex.encode(infoHash)
        + ", ci="
        + chunkIndex
        + ", fin="
        + finalChunk
        + (error != null ? ", err=" + error : "")
        + ", data="
        + (data == null ? 0 : data.length)
        + "B}";
  }

  /** Builder for {@link TorrentMetadataResponse}. */
  public static final class Builder {
    private int version = VERSION;
    private byte[] nonce;
    private byte[] infoHash;
    private byte[] payloadDigest;
    private int chunkIndex = 0;
    private boolean finalChunk = true;
    private long timestamp;
    private byte[] data;
    private String error;
    private byte[] signature;

    /** Sets the wire version; only {@link #VERSION} passes {@link #build()}. */
    public Builder version(int version) {
      this.version = version;
      return this;
    }

    /** Sets the nonce of the request being answered; required, 1 to 64 bytes. */
    public Builder nonce(byte[] nonce) {
      this.nonce = nonce;
      return this;
    }

    /** Sets the 20-byte v1 info hash of the torrent; required. */
    public Builder infoHash(byte[] infoHash) {
      this.infoHash = infoHash;
      return this;
    }

    /** Sets the 32-byte SHA-256 of the complete payload (or of the error code); required. */
    public Builder payloadDigest(byte[] payloadDigest) {
      this.payloadDigest = payloadDigest;
      return this;
    }

    /** Sets the 0-based chunk position; the default is 0. */
    public Builder chunkIndex(int chunkIndex) {
      this.chunkIndex = chunkIndex;
      return this;
    }

    /** Sets whether this is the last chunk; the default is true. */
    public Builder finalChunk(boolean finalChunk) {
      this.finalChunk = finalChunk;
      return this;
    }

    /** Sets the creation time in Unix seconds. */
    public Builder timestamp(long timestamp) {
      this.timestamp = timestamp;
      return this;
    }

    /**
     * Sets the chunk bytes, 1 to {@link #CHUNK_DATA_BYTES}; mutually exclusive with {@link #error}.
     */
    public Builder data(byte[] data) {
      this.data = data;
      return this;
    }

    /**
     * Sets an error code ({@link #ERR_NOT_FOUND} or {@link #ERR_TOO_LARGE}); mutually exclusive
     * with {@link #data}.
     */
    public Builder error(String error) {
      this.error = error;
      return this;
    }

    /** Sets the holder's 64-byte Ed25519 signature over the canonical bytes; required. */
    public Builder signature(byte[] signature) {
      this.signature = signature;
      return this;
    }

    /**
     * Validates the fields and creates the chunk.
     *
     * @throws IllegalStateException if the version or chunk index is unsupported, a required field
     *     is missing or the wrong size, not exactly one of data and error is set, or an error
     *     response is not a single final chunk whose digest is the SHA-256 of its code
     */
    public TorrentMetadataResponse build() {
      if (version != VERSION || chunkIndex < 0 || chunkIndex >= MAX_CHUNKS) {
        throw new IllegalStateException("unsupported version or chunk index");
      }
      if (nonce == null || nonce.length == 0 || nonce.length > 64) {
        throw new IllegalStateException("nonce is required");
      }
      if (infoHash == null || infoHash.length != 20) {
        throw new IllegalStateException("infoHash must be 20 bytes");
      }
      if (payloadDigest == null || payloadDigest.length != 32) {
        throw new IllegalStateException("payloadDigest must be 32 bytes");
      }
      if (signature == null || signature.length != 64) {
        throw new IllegalStateException("signature must be 64 bytes");
      }
      if ((data == null) == (error == null)) {
        throw new IllegalStateException("exactly one of data/error is required");
      }
      if (data != null && (data.length == 0 || data.length > CHUNK_DATA_BYTES)) {
        throw new IllegalStateException(
            "chunk data must be in (0, " + CHUNK_DATA_BYTES + "] bytes");
      }
      if (error != null
          && (chunkIndex != 0
              || !finalChunk
              || !(ERR_NOT_FOUND.equals(error) || ERR_TOO_LARGE.equals(error))
              || !Arrays.equals(payloadDigest, sha256(error.getBytes(StandardCharsets.UTF_8))))) {
        throw new IllegalStateException("invalid error response");
      }
      return new TorrentMetadataResponse(
          version,
          nonce,
          infoHash,
          payloadDigest,
          chunkIndex,
          finalChunk,
          timestamp,
          data,
          error,
          signature);
    }
  }
}
