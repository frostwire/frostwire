/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

/**
 * I2P peer discovery for the Java apps. This package has no engine registration or background
 * thread of its own. All operations except the I2CP listener callbacks belong on a single
 * background worker. Destination resolution may block.
 *
 * <p>While I2P is enabled, use {@link com.frostwire.i2p.dht.I2cpDatagrams#open} with explicit I2CP
 * settings or borrow a connected session with {@link com.frostwire.i2p.dht.I2cpDatagrams#attach}.
 * Reserve a query port and its successor. Create one node per transport, load its {@link
 * com.frostwire.i2p.dht.ContactStore} from the router directory and call {@link
 * com.frostwire.i2p.dht.DhtNode#tick} regularly even while idle to answer other nodes. Save
 * contacts periodically and on shutdown. Close and discard the transport and node on disconnect,
 * I2P disablement or a router change.
 *
 * <p>Cold start needs a reachable destination hash and query port for a ping. I2PSnark learns these
 * from connected peers (PORT or the i2p_dht extension) and saves contacts between runs. Its
 * documented torrent nodes entries contain hashes alone. Neither they nor a SAM endpoint give us
 * the missing port.
 *
 * <p>Only submit lookups when metadata establishes a public torrent and its network policy allows
 * I2P. A magnet alone cannot establish that the torrent is public. The permission callback must
 * recheck both conditions and I2P availability during the search. No outbound announces.
 */
package com.frostwire.i2p.dht;
