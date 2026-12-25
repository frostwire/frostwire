/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

/**
 * I2P peer discovery for the Java apps. {@link com.frostwire.i2p.dht.I2pDht} owns the node, timer
 * and compact contact file. Built-in SAM lends its streaming session. External routers require I2CP
 * on the configured host and use a separate transient destination.
 *
 * <p>Cold start needs a reachable destination hash and query port for a ping. I2PSnark learns these
 * from connected peers (PORT or the i2p_dht extension) and saves contacts between runs. Its
 * documented torrent nodes entries contain hashes alone. Neither they nor a SAM endpoint give us
 * the missing port.
 *
 * <p>Lookups may begin before metadata arrives. Stop on private metadata, policy changes or I2P
 * disablement. Only built-in SAM announces public torrents with known metadata.
 */
package com.frostwire.i2p.dht;
