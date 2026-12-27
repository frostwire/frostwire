/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

/**
 * Per-transfer speed history for the speed graphs of desktop and Android, kept in memory only.
 *
 * <p>{@link com.frostwire.transfers.speed.SpeedHistoryRegistry} holds one {@link
 * com.frostwire.transfers.speed.TransferSpeedHistory} per transfer: 30 second samples (average and
 * peak, down and up) for up to 7 days in ring buffers that grow with the traffic, and capped {@link
 * com.frostwire.transfers.speed.SpeedMarker event markers}. {@link
 * com.frostwire.transfers.speed.SpeedWindow} is a drawable copy of a time range. The drawing math
 * that is not tied to a UI toolkit lives here too: {@link com.frostwire.transfers.speed.NiceScale}
 * (round Y ticks in human units), {@link com.frostwire.transfers.speed.SpeedTimeAxis} (time ticks),
 * {@link com.frostwire.transfers.speed.SpeedViewport} (zoom and pan), {@link
 * com.frostwire.transfers.speed.SpeedUnits} (B/s to GB/s) and {@link
 * com.frostwire.transfers.speed.TransferStatusCategory} (the status badge groups).
 */
package com.frostwire.transfers.speed;
