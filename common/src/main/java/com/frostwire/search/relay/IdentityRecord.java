/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.jlibtorrent.Entry;
import com.frostwire.search.relay.icebridge.IceBridgeConstants;
import com.frostwire.util.Bencode;
import com.frostwire.util.Hex;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

/**
 * Signed identity exchanged by FrostWire peers after DHT rendezvous and optionally published as a
 * BEP 46 mutable item by known public key + salt.
 *
 * <p>The canonical signature payload is the bencoded dictionary returned by {@link
 * #canonicalBytes()} (pure Java, see {@link Bencode}), which is the full record without {@code
 * sig}.
 *
 * <p>Wire schema versions:
 *
 * <ul>
 *   <li>v1 — node_id, keys, utp_port, first/last_seen
 *   <li>v2 — + rudp_port, role
 *   <li>v3 — + caps
 *   <li>v4 — + ib_ver (IceBridge software version string)
 * </ul>
 */
public final class IdentityRecord {
  /**
   * Current write version (includes IceBridge software version). Readers accept v1–v4 so
   * already-running peers still verify.
   */
  public static final int VERSION = 4;

  /** Length of the node ID in bytes (20, a SHA-1 sized DHT-style ID). */
  public static final int NODE_ID_LENGTH = 20;

  /** Length in bytes of a raw Ed25519 public key. */
  public static final int ED25519_PUB_LENGTH = 32;

  /** Length in bytes of a raw X25519 public key. */
  public static final int X25519_PUB_LENGTH = 32;

  /** Length in bytes of an Ed25519 signature. */
  public static final int SIGNATURE_LENGTH = 64;

  /**
   * Salt under which the record is published as a BEP 46 mutable DHT item, next to the publisher's
   * Ed25519 key.
   */
  public static final String BEP46_SALT = "frostwire-identity-v1";

  private static final byte[] ED25519_X509_PREFIX =
      new byte[] {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};

  private final byte[] nodeId;
  private final byte[] ed25519Pub;
  private final byte[] x25519Pub;
  private final int utpPort;
  private final int rudpPort;
  private final String role;
  private final long capabilities;

  /** IceBridge software version (empty when unknown / pre-v4 peer). */
  private final String icebridgeVersion;

  /** Wire schema version used for canonical signature domain. */
  private final int wireVersion;

  private final long firstSeen;
  private final long lastSeen;
  private final byte[] signature;

  private IdentityRecord(
      byte[] nodeId,
      byte[] ed25519Pub,
      byte[] x25519Pub,
      int utpPort,
      int rudpPort,
      String role,
      long capabilities,
      String icebridgeVersion,
      int wireVersion,
      long firstSeen,
      long lastSeen,
      byte[] signature) {
    validate(nodeId, ed25519Pub, x25519Pub, signature, firstSeen, lastSeen);
    this.nodeId = nodeId.clone();
    this.ed25519Pub = ed25519Pub.clone();
    this.x25519Pub = x25519Pub.clone();
    this.utpPort = utpPort;
    this.rudpPort = rudpPort;
    this.role = role != null ? role : "BOTH";
    this.capabilities = capabilities;
    this.icebridgeVersion = icebridgeVersion != null ? icebridgeVersion : "";
    this.wireVersion = wireVersion;
    this.firstSeen = firstSeen;
    this.lastSeen = lastSeen;
    this.signature = signature.clone();
  }

  /** Returns a copy of the 20-byte node ID. */
  public byte[] nodeId() {
    return nodeId.clone();
  }

  /**
   * Returns a copy of the raw 32-byte Ed25519 public key that signs this record and identifies the
   * peer.
   */
  public byte[] ed25519Pub() {
    return ed25519Pub.clone();
  }

  /** Returns a copy of the raw 32-byte X25519 public key used for key agreement. */
  public byte[] x25519Pub() {
    return x25519Pub.clone();
  }

  /** Returns the uTP port the peer listens on, as announced. */
  public int utpPort() {
    return utpPort;
  }

  /** Returns the rUDP port the peer listens on; 0 for v1 records and when unknown. */
  public int rudpPort() {
    return rudpPort;
  }

  /**
   * Returns the announced mesh role: {@code CLIENT}, {@code FORWARDER} or {@code BOTH} (the default
   * for v1 records).
   */
  public String role() {
    return role;
  }

  /**
   * Returns the announced {@link NodeCapabilities} bitmask (derived from the role for records older
   * than v3).
   */
  public long capabilities() {
    return capabilities;
  }

  /**
   * IceBridge software version advertised by this peer (e.g. {@code 1.1.0}). Empty string when the
   * peer is pre-v4 or did not announce one.
   */
  public String icebridgeVersion() {
    return icebridgeVersion;
  }

  /** Returns the wire schema version this record was signed with, 1 to {@link #VERSION}. */
  public int version() {
    return wireVersion;
  }

  /**
   * Returns the Unix time in seconds at which this identity was first created; kept across
   * re-signing.
   */
  public long firstSeen() {
    return firstSeen;
  }

  /** Returns the Unix time in seconds of the most recent signing of this record. */
  public long lastSeen() {
    return lastSeen;
  }

  /** Returns a copy of the 64-byte Ed25519 signature over {@link #canonicalBytes()}. */
  public byte[] signature() {
    return signature.clone();
  }

  /**
   * Returns the full record, signature included, as a libtorrent entry ready to be published as a
   * BEP 46 mutable item.
   */
  public Entry toEntry() {
    Map<String, Object> map = canonicalMap();
    map.put("sig", b64(signature));
    return toLibtorrentEntry(map);
  }

  /**
   * The full record, signature included, as canonical bencode (what {@link #fromBencode} reads).
   */
  public byte[] toBencode() {
    Map<String, Object> map = canonicalMap();
    map.put("sig", b64(signature));
    return Bencode.encode(map);
  }

  /**
   * Returns the record without its signature as a libtorrent entry; its bencoding is the signed
   * payload.
   */
  public Entry toCanonicalEntry() {
    return toLibtorrentEntry(canonicalMap());
  }

  /**
   * The libtorrent entry whose {@code bencode()} equals {@code Bencode.encode(map)}: integers
   * through {@code Entry(long)} (libtorrent's bdecode reads {@link Long#MIN_VALUE} as 0), strings
   * through their UTF-8 bytes.
   */
  private static Entry toLibtorrentEntry(Map<String, Object> map) {
    Map<String, Object> entries = new TreeMap<>();
    for (Map.Entry<String, Object> e : map.entrySet()) {
      Object value = e.getValue();
      entries.put(
          e.getKey(),
          value instanceof Long ? new Entry((Long) value) : Entry.bdecode(Bencode.encode(value)));
    }
    return Entry.fromMap(entries);
  }

  /**
   * Returns the bytes the signature covers: the bencoded dictionary of every field of the record's
   * wire version except {@code sig}, with keys in byte order.
   */
  public byte[] canonicalBytes() {
    return Bencode.encode(canonicalMap());
  }

  /**
   * Verifies the Ed25519 signature against {@link #ed25519Pub()} over {@link #canonicalBytes()}.
   * Returns false on any failure instead of throwing.
   */
  public boolean verifySignature() {
    try {
      Signature verifier = IdentityKeys.softwareSignature("Ed25519");
      verifier.initVerify(rawEd25519ToPublicKey(ed25519Pub));
      verifier.update(canonicalBytes());
      return verifier.verify(signature);
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Returns a freshly signed copy with a new {@code last_seen}, written at the current {@link
   * #VERSION}; all other fields are kept.
   *
   * @param ts new last-seen Unix time in seconds; must not be before {@link #firstSeen()}
   * @param privateKey Ed25519 private key matching {@link #ed25519Pub()}
   * @throws IllegalArgumentException if {@code ts} precedes {@code firstSeen}
   * @throws IllegalStateException if signing fails
   */
  public IdentityRecord withUpdatedLastSeen(long ts, PrivateKey privateKey) {
    if (ts < firstSeen) {
      throw new IllegalArgumentException("last_seen must be >= first_seen");
    }
    return signed(
        nodeId,
        ed25519Pub,
        x25519Pub,
        utpPort,
        rudpPort,
        role,
        capabilities,
        icebridgeVersion,
        VERSION,
        firstSeen,
        ts,
        privateKey);
  }

  /**
   * Creates a record for a new identity with role {@code BOTH}, no rUDP port and the capabilities
   * implied by that role.
   *
   * @param nodeId 20-byte node ID
   * @param ed25519 identity key pair; the public half is embedded and the private half signs
   * @param x25519 raw 32-byte X25519 public key
   * @param utpPort uTP port to advertise
   */
  public static IdentityRecord createSigned(
      byte[] nodeId, KeyPair ed25519, byte[] x25519, int utpPort) {
    return createSigned(nodeId, ed25519, x25519, utpPort, 0, "BOTH");
  }

  /**
   * Creates a record for a new identity with capabilities derived from the role.
   *
   * @param nodeId 20-byte node ID
   * @param ed25519 identity key pair; the public half is embedded and the private half signs
   * @param x25519 raw 32-byte X25519 public key
   * @param utpPort uTP port to advertise
   * @param rudpPort rUDP port to advertise, 0 if none
   * @param role {@code CLIENT}, {@code FORWARDER} or {@code BOTH}
   */
  public static IdentityRecord createSigned(
      byte[] nodeId, KeyPair ed25519, byte[] x25519, int utpPort, int rudpPort, String role) {
    return createSigned(
        nodeId, ed25519, x25519, utpPort, rudpPort, role, NodeCapabilities.fromRole(role));
  }

  /**
   * Creates a record for a new identity with an explicit capability bitmask. {@code first_seen} and
   * {@code last_seen} are set to the current time and the IceBridge software version is embedded.
   *
   * @param nodeId 20-byte node ID
   * @param ed25519 identity key pair; the public half is embedded and the private half signs
   * @param x25519 raw 32-byte X25519 public key
   * @param utpPort uTP port to advertise
   * @param rudpPort rUDP port to advertise, 0 if none
   * @param role {@code CLIENT}, {@code FORWARDER} or {@code BOTH}
   * @param capabilities {@link NodeCapabilities} bitmask to advertise
   */
  public static IdentityRecord createSigned(
      byte[] nodeId,
      KeyPair ed25519,
      byte[] x25519,
      int utpPort,
      int rudpPort,
      String role,
      long capabilities) {
    long now = Instant.now().getEpochSecond();
    byte[] rawEd25519 = extractRawEd25519(ed25519.getPublic());
    return signed(
        nodeId,
        rawEd25519,
        x25519,
        utpPort,
        rudpPort,
        role,
        capabilities,
        IceBridgeConstants.SOFTWARE_VERSION,
        VERSION,
        now,
        now,
        ed25519.getPrivate());
  }

  /**
   * Parses and verifies a record libtorrent has decoded (a BEP 46 item). Adapter over {@link
   * #fromBencode(byte[])} through the entry's bytes.
   *
   * @throws IllegalArgumentException as {@link #fromBencode(byte[])} does
   */
  public static IdentityRecord fromEntry(Entry entry) {
    return fromBencode(entry.bencode());
  }

  /**
   * Parses a bencoded identity record (wire versions 1 to {@link #VERSION}) and verifies its
   * signature.
   *
   * @param bencoded the record's bytes (untrusted)
   * @return the verified record, never null
   * @throws IllegalArgumentException if the bytes are not canonical bencode of a dictionary, a
   *     required field is missing or has the wrong type, the version is unsupported, a field is
   *     malformed, or the signature does not verify
   */
  public static IdentityRecord fromBencode(byte[] bencoded) {
    return fromDictionary(Bencode.decodeDictionary(bencoded));
  }

  /**
   * As {@link #fromBencode(byte[])}, for a record already decoded to {@link Bencode}'s neutral
   * form.
   *
   * @throws IllegalArgumentException as {@link #fromBencode(byte[])} does
   */
  static IdentityRecord fromDictionary(Map<String, Object> map) {
    // Range-checked before narrowing: (int) of 2^32+4 read as 4 and still verified (#1401).
    long wireVersion = requiredLong(map, "v");
    if (wireVersion < 1 || wireVersion > VERSION) {
      throw new IllegalArgumentException("Unsupported identity version: " + wireVersion);
    }
    int version = (int) wireVersion;
    // v1: no rudp/role/caps/ib_ver. v2: +rudp+role. v3: +caps. v4: +ib_ver.
    String role = version >= 2 ? optionalString(map, "role", "BOTH") : "BOTH";
    int rudpPort = version >= 2 ? port(optionalLong(map, "rudp_port", 0), "rudp_port") : 0;
    long caps;
    if (version >= 3) {
      caps = optionalLong(map, "caps", NodeCapabilities.fromRole(role));
    } else if (version == 2) {
      caps = NodeCapabilities.fromRole(role);
    } else {
      caps = NodeCapabilities.DEFAULT_BOTH;
    }
    String ibVer = version >= 4 ? optionalString(map, "ib_ver", "") : "";
    IdentityRecord record =
        new IdentityRecord(
            Hex.decode(requiredString(map, "node_id")),
            b64decode(requiredString(map, "ed25519_pub")),
            b64decode(requiredString(map, "x25519_pub")),
            port(requiredLong(map, "utp_port"), "utp_port"),
            rudpPort,
            role,
            caps,
            ibVer,
            version,
            requiredLong(map, "first_seen"),
            requiredLong(map, "last_seen"),
            b64decode(requiredString(map, "sig")));
    if (!record.verifySignature()) {
      throw new IllegalArgumentException("Invalid identity signature");
    }
    return record;
  }

  /**
   * Narrows a signed wire integer without truncating it. Only values outside the int range are
   * rejected: records with any int port (e.g. -1) were accepted before, and still verify.
   */
  private static int port(long value, String key) {
    if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
      throw new IllegalArgumentException(key + " out of range: " + value);
    }
    return (int) value;
  }

  private static long requiredLong(Map<String, Object> map, String key) {
    Long value = Bencode.asLong(map.get(key));
    if (value == null) {
      throw new IllegalArgumentException("missing integer field " + key);
    }
    return value;
  }

  private static long optionalLong(Map<String, Object> map, String key, long fallback) {
    return map.containsKey(key) ? requiredLong(map, key) : fallback;
  }

  private static String requiredString(Map<String, Object> map, String key) {
    String value = Bencode.asString(map.get(key));
    if (value == null) {
      throw new IllegalArgumentException("missing string field " + key);
    }
    return value;
  }

  private static String optionalString(Map<String, Object> map, String key, String fallback) {
    return map.containsKey(key) ? requiredString(map, key) : fallback;
  }

  /**
   * Returns the raw 32-byte Ed25519 public key of a Java {@link PublicKey}, stripping the 12-byte
   * X.509 SubjectPublicKeyInfo prefix when present.
   *
   * @throws IllegalArgumentException if the encoding is neither raw nor the standard X.509 form
   */
  public static byte[] extractRawEd25519(PublicKey ed25519) {
    byte[] encoded = ed25519.getEncoded();
    if (encoded.length == ED25519_PUB_LENGTH) {
      return encoded;
    }
    if (encoded.length == ED25519_X509_PREFIX.length + ED25519_PUB_LENGTH) {
      for (int i = 0; i < ED25519_X509_PREFIX.length; i++) {
        if (encoded[i] != ED25519_X509_PREFIX[i]) {
          throw new IllegalArgumentException("Unexpected Ed25519 key prefix");
        }
      }
      return Arrays.copyOfRange(encoded, ED25519_X509_PREFIX.length, encoded.length);
    }
    throw new IllegalArgumentException(
        "Unexpected Ed25519 key encoding: " + encoded.length + " bytes");
  }

  private static IdentityRecord signed(
      byte[] nodeId,
      byte[] ed25519Pub,
      byte[] x25519Pub,
      int utpPort,
      int rudpPort,
      String role,
      long capabilities,
      String icebridgeVersion,
      int wireVersion,
      long firstSeen,
      long lastSeen,
      PrivateKey privateKey) {
    validate(nodeId, ed25519Pub, x25519Pub, new byte[SIGNATURE_LENGTH], firstSeen, lastSeen);
    try {
      IdentityRecord unsigned =
          new IdentityRecord(
              nodeId,
              ed25519Pub,
              x25519Pub,
              utpPort,
              rudpPort,
              role,
              capabilities,
              icebridgeVersion,
              wireVersion,
              firstSeen,
              lastSeen,
              new byte[SIGNATURE_LENGTH]);
      Signature signer = IdentityKeys.softwareSignature("Ed25519");
      signer.initSign(privateKey);
      signer.update(unsigned.canonicalBytes());
      return new IdentityRecord(
          nodeId,
          ed25519Pub,
          x25519Pub,
          utpPort,
          rudpPort,
          role,
          capabilities,
          icebridgeVersion,
          wireVersion,
          firstSeen,
          lastSeen,
          signer.sign());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Unable to sign identity record", e);
    }
  }

  private static PublicKey rawEd25519ToPublicKey(byte[] raw) throws Exception {
    byte[] encoded = new byte[ED25519_X509_PREFIX.length + raw.length];
    System.arraycopy(ED25519_X509_PREFIX, 0, encoded, 0, ED25519_X509_PREFIX.length);
    System.arraycopy(raw, 0, encoded, ED25519_X509_PREFIX.length, raw.length);
    return IdentityKeys.softwareKeyFactory("Ed25519")
        .generatePublic(new X509EncodedKeySpec(encoded));
  }

  private Map<String, Object> canonicalMap() {
    // Signature domain must match the wire version that was signed.
    // v1: no rudp/role/caps/ib_ver. v2: +rudp+role. v3: +caps. v4: +ib_ver.
    // Bencode sorts the keys by their bytes, as libtorrent's entry did.
    Map<String, Object> map = new TreeMap<>();
    map.put("ed25519_pub", b64(ed25519Pub));
    map.put("first_seen", firstSeen);
    if (wireVersion >= 4) {
      map.put("ib_ver", icebridgeVersion != null ? icebridgeVersion : "");
    }
    map.put("last_seen", lastSeen);
    map.put("node_id", Hex.encode(nodeId));
    if (wireVersion >= 2) {
      map.put("rudp_port", (long) rudpPort);
      map.put("role", role);
    }
    if (wireVersion >= 3) {
      map.put("caps", capabilities);
    }
    map.put("utp_port", (long) utpPort);
    map.put("v", (long) wireVersion);
    map.put("x25519_pub", b64(x25519Pub));
    return map;
  }

  private static void validate(
      byte[] nodeId,
      byte[] ed25519Pub,
      byte[] x25519Pub,
      byte[] signature,
      long firstSeen,
      long lastSeen) {
    if (nodeId == null || nodeId.length != NODE_ID_LENGTH) {
      throw new IllegalArgumentException("nodeId must be 20 bytes");
    }
    if (ed25519Pub == null || ed25519Pub.length != ED25519_PUB_LENGTH) {
      throw new IllegalArgumentException("ed25519 pub must be 32 bytes");
    }
    if (x25519Pub == null || x25519Pub.length != X25519_PUB_LENGTH) {
      throw new IllegalArgumentException("x25519 pub must be 32 bytes");
    }
    if (signature == null || signature.length != SIGNATURE_LENGTH) {
      throw new IllegalArgumentException("signature must be 64 bytes");
    }
    if (firstSeen <= 0) {
      throw new IllegalArgumentException("first_seen must be > 0");
    }
    if (lastSeen < firstSeen) {
      throw new IllegalArgumentException("last_seen must be >= first_seen");
    }
  }

  private static String b64(byte[] bytes) {
    return Base64.getEncoder().withoutPadding().encodeToString(bytes);
  }

  private static byte[] b64decode(String value) {
    return Base64.getDecoder().decode(value);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof IdentityRecord)) return false;
    IdentityRecord that = (IdentityRecord) o;
    return utpPort == that.utpPort
        && rudpPort == that.rudpPort
        && capabilities == that.capabilities
        && firstSeen == that.firstSeen
        && lastSeen == that.lastSeen
        && role.equals(that.role)
        && icebridgeVersion.equals(that.icebridgeVersion)
        && wireVersion == that.wireVersion
        && Arrays.equals(nodeId, that.nodeId)
        && Arrays.equals(ed25519Pub, that.ed25519Pub)
        && Arrays.equals(x25519Pub, that.x25519Pub)
        && Arrays.equals(signature, that.signature);
  }

  @Override
  public int hashCode() {
    int result = Arrays.hashCode(nodeId);
    result = 31 * result + Arrays.hashCode(ed25519Pub);
    result = 31 * result + Arrays.hashCode(x25519Pub);
    result = 31 * result + utpPort;
    result = 31 * result + rudpPort;
    result = 31 * result + (int) (capabilities ^ (capabilities >>> 32));
    result = 31 * result + role.hashCode();
    result = 31 * result + icebridgeVersion.hashCode();
    result = 31 * result + wireVersion;
    result = 31 * result + (int) (firstSeen ^ (firstSeen >>> 32));
    result = 31 * result + (int) (lastSeen ^ (lastSeen >>> 32));
    result = 31 * result + Arrays.hashCode(signature);
    return result;
  }
}
