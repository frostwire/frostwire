/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable rUDP packet exchanged between IceBridge servents.
 *
 * <p>The on-wire header is:
 *
 * <pre>
 *   magic(2), version(1), type(1),
 *   connectionId(8), sequence(4), ackThrough(4), payloadLen(2),
 *   payload(n)
 * </pre>
 *
 * <p>Fragmented data retains ordinary sequence/ACK semantics. Its signed payload starts with group
 * id, fragment index and total count (three big-endian ints).
 */
public final class RudpPacket {

  /** First two bytes of every rUDP datagram: {@code 0x4677}, ASCII {@code Fw}. */
  public static final short MAGIC = (short) 0x4677; // "Fw"

  /** Incompatible with unauthenticated v1; no downgrade is supported. */
  public static final int VERSION =
      com.frostwire.search.relay.icebridge.IceBridgeConstants.PROTOCOL_VERSION;

  /** Size in bytes of the fixed header, 22 (see the class description). */
  public static final int HEADER_SIZE = 2 + 1 + 1 + 8 + 4 + 4 + 2; // 22

  /**
   * Maximum payload size that fits in a single UDP datagram without IP fragmentation. 1472 = 1500
   * (MTU) − 20 (IP header) − 8 (UDP header). We use 1024 to leave comfortable headroom and stay
   * well under typical path MTU after tunneling overhead.
   */
  public static final int MAX_FRAGMENT_PAYLOAD = 1024;

  /**
   * Largest payload accepted from the wire: {@link #MAX_FRAGMENT_PAYLOAD} plus 128 bytes of
   * headroom for the 64 byte signature and the 12 byte fragment header that authenticated packets
   * carry.
   */
  public static final int MAX_WIRE_PAYLOAD = MAX_FRAGMENT_PAYLOAD + 128;

  /**
   * Packet types, identified on the wire by the one-byte {@link #code()}. Handshake packets (HELLO,
   * HELLO_ACK) are unsigned; every later type is signed by {@code RudpAuth}.
   */
  public enum Type {
    /**
     * Opens a handshake: initiator key, intended responder (zero for identity discovery), a
     * challenge and a timestamp. Sent with sequence 0, unsigned.
     */
    HELLO(0x01),
    /**
     * Responder's reply to HELLO, binding both identities, the HELLO digest and its own challenge.
     * Unsigned, sequence 0.
     */
    HELLO_ACK(0x02),
    /** Reliable application payload that fits in one packet. */
    DATA(0x03),
    /**
     * Cumulative acknowledgement of received sequences, carried in {@code ackThrough}; sequence 0
     * and no payload.
     */
    DATA_ACK(0x04),
    /**
     * NAT introduction hint. Defined in the wire format but ignored on receipt: introductions are
     * disabled in protocol version 2.
     */
    HOLE_PUNCH(0x05),
    /** Reply to {@link #HOLE_PUNCH}; ignored on receipt like it. */
    HOLE_PUNCH_RESPONSE(0x06),
    /**
     * Reliable multi-hop mesh delivery; the payload is a {@link RelayFrame} that the receiver
     * delivers or forwards.
     */
    RELAY(0x07),
    /**
     * Final hop of a relayed frame: payload is the 32 byte originating key followed by the
     * application bytes, handed to the listener with the sender as authenticated hop.
     */
    RELAY_RESPONSE(0x08),
    /**
     * A non-final fragment of a payload larger than {@link #MAX_FRAGMENT_PAYLOAD}; its payload
     * starts with group id, fragment index and fragment count (three big-endian ints).
     */
    DATA_FRAG(0x09),
    /** The last fragment of a fragmented payload, same layout as {@link #DATA_FRAG}. */
    DATA_END(0x0A),
    /** Initiator's proof that it saw the HELLO_ACK; signed, empty payload, sequence 0. */
    HELLO_FINISH(0x0B),
    /**
     * Responder's confirmation of HELLO_FINISH; once received the initiator treats the session as
     * authenticated. Signed, empty payload, sequence 0.
     */
    HELLO_READY(0x0C),
    /**
     * Sent to a new source address of an authenticated session to confirm the peer really moved
     * there (NAT rebinding); carries a 32 byte nonce.
     */
    PATH_CHALLENGE(0x0D),
    /**
     * Echoes the 32 byte nonce of a {@link #PATH_CHALLENGE}; on a match the session address is
     * rebound.
     */
    PATH_RESPONSE(0x0E);

    private final int code;

    Type(int code) {
      this.code = code;
    }

    /** Returns the byte value written to the wire. */
    public int code() {
      return code;
    }

    /**
     * Looks up a type by its wire byte.
     *
     * @param code the type byte
     * @return the matching type, or null when the code is unknown
     */
    public static Type fromCode(int code) {
      for (Type t : values()) {
        if (t.code == code) {
          return t;
        }
      }
      return null;
    }
  }

  private final Type type;
  private final long connectionId;
  private final int sequence;
  private final int ackThrough;
  private final byte[] payload;

  /**
   * Creates a packet.
   *
   * @param type packet type, must not be null
   * @param connectionId id the receiver uses to find its session
   * @param sequence sender sequence number, 0 for handshake and acknowledgement packets
   * @param ackThrough highest sequence received in order from the peer
   * @param payload bytes after the header, copied; null means empty
   */
  public RudpPacket(Type type, long connectionId, int sequence, int ackThrough, byte[] payload) {
    this.type = Objects.requireNonNull(type, "type");
    this.connectionId = connectionId;
    this.sequence = sequence;
    this.ackThrough = ackThrough;
    this.payload = payload == null ? new byte[0] : payload.clone();
  }

  /** Returns the packet type. */
  public Type type() {
    return type;
  }

  /** Returns the 64 bit id of the association this packet belongs to. */
  public long connectionId() {
    return connectionId;
  }

  /**
   * Returns the sender's sequence number; 0 for packets that are not sequenced or retransmitted.
   */
  public int sequence() {
    return sequence;
  }

  /** Returns the highest sequence number the sender has received in order from the recipient. */
  public int ackThrough() {
    return ackThrough;
  }

  /** Returns a copy of the payload, empty when there is none. */
  public byte[] payload() {
    return payload.clone();
  }

  /** Returns the encoded size in bytes: {@link #HEADER_SIZE} plus the payload length. */
  public int size() {
    return HEADER_SIZE + payload.length;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof RudpPacket)) return false;
    RudpPacket that = (RudpPacket) o;
    return connectionId == that.connectionId
        && sequence == that.sequence
        && ackThrough == that.ackThrough
        && type == that.type
        && Arrays.equals(payload, that.payload);
  }

  @Override
  public int hashCode() {
    int result = Objects.hash(type, connectionId, sequence, ackThrough);
    result = 31 * result + Arrays.hashCode(payload);
    return result;
  }
}
