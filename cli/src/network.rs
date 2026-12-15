// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The peer networks one transfer may use: mixed, I2P only or clearnet only, as desktop's
//! `TorrentNetworkMode` (frostwire/frostwire#1304).
//!
//! libtorrent enforces the choice: an I2P only transfer has no clearnet peers, trackers, DHT,
//! web seeds or local discovery, and a clearnet only one has no I2P peers. fw also fails
//! closed: an I2P only transfer stays paused while I2P is off, so it never runs in the clear.
//!
//! ```
//! use frostwire::network::NetworkMode;
//! assert_eq!(NetworkMode::parse("i2p").unwrap(), NetworkMode::I2pOnly);
//! assert_eq!(NetworkMode::parse(" Clearnet-Only ").unwrap(), NetworkMode::ClearnetOnly);
//! assert!(NetworkMode::parse("tor").is_err());
//! assert_eq!(NetworkMode::default(), NetworkMode::Mixed);
//! ```

use crate::error::{FwError, Result};
use rlibtorrent::PeerNetworks;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// The networks a transfer may use.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Hash, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum NetworkMode {
    /// Clearnet and I2P peers, as FrostWire always has (libtorrent's automatic policy, so the
    /// `i2p.allow_mixed` setting still applies to a torrent with `.i2p` trackers).
    #[default]
    Mixed,
    /// I2P peers and trackers only; paused while I2P is off.
    I2pOnly,
    /// Clearnet peers only; I2P peers are refused.
    ClearnetOnly,
}

impl NetworkMode {
    /// Every mode, in the order people pick them.
    pub const ALL: [NetworkMode; 3] = [
        NetworkMode::Mixed,
        NetworkMode::I2pOnly,
        NetworkMode::ClearnetOnly,
    ];

    /// The stable name (`mixed`, `i2p_only`, `clearnet_only`), as in JSON.
    ///
    /// ```
    /// assert_eq!(frostwire::network::NetworkMode::I2pOnly.name(), "i2p_only");
    /// ```
    #[must_use]
    pub fn name(self) -> &'static str {
        match self {
            NetworkMode::Mixed => "mixed",
            NetworkMode::I2pOnly => "i2p_only",
            NetworkMode::ClearnetOnly => "clearnet_only",
        }
    }

    /// Reads what a person typed: `mixed`, `i2p` or `clearnet`, with or without `only`
    /// (`i2p-only`, `i2p_only`), any case.
    ///
    /// # Errors
    /// [`crate::error::ErrorCode::InvalidInput`] for anything else.
    pub fn parse(text: &str) -> Result<Self> {
        let t = text.trim().to_ascii_lowercase().replace('-', "_");
        match t.as_str() {
            "mixed" | "both" => Ok(NetworkMode::Mixed),
            "i2p" | "i2p_only" => Ok(NetworkMode::I2pOnly),
            "clearnet" | "clearnet_only" => Ok(NetworkMode::ClearnetOnly),
            _ => Err(FwError::invalid(format!("`{text}` is not a network"))
                .with_hint("use mixed, i2p or clearnet")),
        }
    }

    /// libtorrent's choice for this mode.
    ///
    /// ```
    /// use frostwire::network::NetworkMode;
    /// use rlibtorrent::PeerNetworks;
    /// assert_eq!(NetworkMode::Mixed.peer_networks(), PeerNetworks::Auto);
    /// assert_eq!(NetworkMode::I2pOnly.peer_networks(), PeerNetworks::I2pOnly);
    /// ```
    #[must_use]
    pub fn peer_networks(self) -> PeerNetworks {
        match self {
            NetworkMode::Mixed => PeerNetworks::Auto,
            NetworkMode::I2pOnly => PeerNetworks::I2pOnly,
            NetworkMode::ClearnetOnly => PeerNetworks::ClearnetOnly,
        }
    }

    /// The mode of a torrent libtorrent runs with `networks`.
    ///
    /// ```
    /// use frostwire::network::NetworkMode;
    /// use rlibtorrent::PeerNetworks;
    /// for m in NetworkMode::ALL {
    ///     assert_eq!(NetworkMode::of(m.peer_networks()), m);
    /// }
    /// assert_eq!(NetworkMode::of(PeerNetworks::Mixed), NetworkMode::Mixed);
    /// ```
    #[must_use]
    pub fn of(networks: PeerNetworks) -> Self {
        match networks {
            PeerNetworks::I2pOnly => NetworkMode::I2pOnly,
            PeerNetworks::ClearnetOnly => NetworkMode::ClearnetOnly,
            PeerNetworks::Auto | PeerNetworks::Mixed => NetworkMode::Mixed,
        }
    }
}
