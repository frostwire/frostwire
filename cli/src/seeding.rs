// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! When a complete transfer stops seeding: by share ratio, by time seeding, or at once.
//!
//! The global settings (`seed_ratio_limit`, `seed_time_limit`, `seeding`) give the default;
//! each transfer may override each of them (`fw download --seed-ratio`, `fw limit`). This
//! module is the pure part: [`Policy`] resolves what applies to a transfer, [`verdict`] says
//! whether it has to stop, and [`Meter`] counts what was uploaded and for how long it seeded,
//! with a clock the caller gives (so tests need not wait).
//!
//! Upload while still downloading is normal BitTorrent and is never stopped by these limits,
//! though it counts towards the ratio.
//!
//! ```
//! use frostwire::seeding::{Policy, Ratio, StopReason, verdict};
//! use std::time::Duration;
//! let policy = Policy { no_seed: false, ratio: Ratio::from_milli(2000), time_secs: 3600 };
//! // 2 bytes sent for each byte wanted: the ratio is reached first.
//! assert_eq!(verdict(policy, 100, 200, Duration::from_secs(10)), Some(StopReason::Ratio));
//! assert_eq!(verdict(policy, 100, 50, Duration::from_secs(3600)), Some(StopReason::Time));
//! assert_eq!(verdict(policy, 100, 50, Duration::from_secs(10)), None);
//! // Nothing wanted: there is nothing to have shared, so nothing stops.
//! assert_eq!(verdict(policy, 0, 200, Duration::from_secs(9999)), None);
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::time::{Duration, Instant};

/// The largest ratio that can be set.
pub const MAX_RATIO_MILLI: u64 = 1_000_000_000;

/// The most time one look of [`Meter::observe`] counts, so a computer that slept does not
/// count the night as seeding.
pub const MAX_TICK: Duration = Duration::from_secs(10);

/// A share ratio limit (bytes uploaded over bytes wanted), kept in thousandths so that it
/// compares exactly. Zero means no limit. In JSON it is a number such as `1.5`.
///
/// ```
/// use frostwire::seeding::Ratio;
/// assert_eq!(Ratio::from_milli(1500).value(), Some(1.5));
/// assert_eq!(Ratio::UNLIMITED.value(), None);
/// assert_eq!(serde_json::to_string(&Ratio::from_milli(1500)).unwrap(), "1.5");
/// ```
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(into = "f64", try_from = "f64")]
#[schemars(with = "f64")]
pub struct Ratio(u64);

impl Ratio {
    /// No limit.
    pub const UNLIMITED: Ratio = Ratio(0);

    /// A limit of `milli` thousandths (1000 is a ratio of one), at most [`MAX_RATIO_MILLI`].
    ///
    /// ```
    /// assert_eq!(frostwire::seeding::Ratio::from_milli(250).milli(), 250);
    /// ```
    #[must_use]
    pub fn from_milli(milli: u64) -> Self {
        Ratio(milli.min(MAX_RATIO_MILLI))
    }

    /// The limit in thousandths, 0 for none.
    ///
    /// ```
    /// assert_eq!(frostwire::seeding::Ratio::UNLIMITED.milli(), 0);
    /// ```
    #[must_use]
    pub fn milli(self) -> u64 {
        self.0
    }

    /// The limit as a number, `None` without a limit.
    ///
    /// ```
    /// assert_eq!(frostwire::seeding::Ratio::from_milli(2000).value(), Some(2.0));
    /// ```
    #[must_use]
    pub fn value(self) -> Option<f64> {
        #[expect(clippy::cast_precision_loss, reason = "at most MAX_RATIO_MILLI")]
        (self.0 > 0).then_some(self.0 as f64 / 1000.0)
    }

    /// Whether `uploaded` bytes of `wanted` reach the limit (never without one, or when
    /// nothing is wanted).
    ///
    /// ```
    /// use frostwire::seeding::Ratio;
    /// assert!(Ratio::from_milli(1000).reached(10, 10));
    /// assert!(!Ratio::from_milli(1000).reached(10, 9));
    /// assert!(!Ratio::from_milli(1000).reached(0, 9));
    /// assert!(!Ratio::from_milli(2000).reached(u64::MAX, u64::MAX));
    /// ```
    #[must_use]
    pub fn reached(self, wanted: u64, uploaded: u64) -> bool {
        self.0 > 0
            && wanted > 0
            && u128::from(uploaded) * 1000 >= u128::from(wanted) * u128::from(self.0)
    }
}

impl From<Ratio> for f64 {
    fn from(r: Ratio) -> f64 {
        r.value().unwrap_or(0.0)
    }
}

impl TryFrom<f64> for Ratio {
    type Error = String;

    fn try_from(v: f64) -> Result<Self, String> {
        if !v.is_finite() || v < 0.0 {
            return Err(format!("{v} is not a ratio"));
        }
        #[expect(
            clippy::cast_possible_truncation,
            clippy::cast_sign_loss,
            clippy::cast_precision_loss,
            reason = "finite, not negative and bounded first"
        )]
        let milli = (v * 1000.0).round().min(MAX_RATIO_MILLI as f64) as u64;
        if milli == 0 && v > 0.0 {
            return Err(format!("the ratio {v} is below 0.001"));
        }
        Ok(Ratio(milli))
    }
}

/// Why `fw` stopped a transfer from seeding.
///
/// ```
/// use frostwire::seeding::StopReason;
/// assert_eq!(serde_json::to_string(&StopReason::NoSeed).unwrap(), "\"no_seed\"");
/// assert_eq!(StopReason::Time.label(), "seed time limit reached");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum StopReason {
    /// The share ratio limit was reached.
    Ratio,
    /// It seeded for as long as the limit allows.
    Time,
    /// It is not to be seeded (`--no-seed`, or `seeding` off).
    NoSeed,
    /// Upload threshold reached.
    Bytes,
    /// Enough other seeds are available.
    Swarm,
    /// The preservation period ended.
    Deadline,
}

impl StopReason {
    /// The words shown to people.
    ///
    /// ```
    /// assert_eq!(frostwire::seeding::StopReason::NoSeed.label(), "not seeding");
    /// ```
    #[must_use]
    pub fn label(self) -> &'static str {
        match self {
            StopReason::Ratio => "seed ratio reached",
            StopReason::Time => "seed time limit reached",
            StopReason::NoSeed => "not seeding",
            StopReason::Bytes => "upload budget reached",
            StopReason::Swarm => "enough other seeds",
            StopReason::Deadline => "preservation period ended",
        }
    }
}

/// A change to one of a transfer's limits: back to the global setting, or a value of its own.
///
/// ```
/// use frostwire::seeding::Choice;
/// assert_ne!(Choice::Set(0_u64), Choice::Default);
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Choice<T> {
    /// Follow the global setting.
    Default,
    /// This transfer's own value (which may be "no limit").
    Set(T),
}

/// The seeding choices of one transfer that differ from the global settings.
///
/// ```
/// use frostwire::seeding::{Choice, Overrides, Ratio, SeedOptions};
/// let mut own = Overrides::default();
/// let changed = own.apply(&SeedOptions { ratio: Some(Choice::Set(Ratio::from_milli(2000))), ..SeedOptions::default() });
/// assert!(changed);
/// assert_eq!(own.seed_ratio, Some(Ratio::from_milli(2000)));
/// ```
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Overrides {
    /// Upload threshold in bytes, including uploads during download. Zero disables it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bytes: Option<u64>,
    /// Whether to automatically list this public seed on IceBridge.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub publish: Option<bool>,
    /// Desired number of other seeds. Zero disables swarm-aware seeding.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub min_seeds: Option<u32>,
    /// End of preservation, in Unix seconds.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub deadline: Option<u64>,

    /// Its own ratio limit ([`Ratio::UNLIMITED`] for none).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub seed_ratio: Option<Ratio>,
    /// Its own time limit, seconds (0 for none).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub seed_time: Option<u64>,
    /// Never seed (`true`), or seed even when the global setting says not to (`false`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub no_seed: Option<bool>,
}

/// What a command asks to change in a transfer's [`Overrides`]; the empty value changes
/// nothing.
///
/// ```
/// assert!(frostwire::seeding::SeedOptions::default().is_empty());
/// ```
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct SeedOptions {
    /// Refuse duplicate adds without changing the existing transfer.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub new_only: bool,
    /// Upload threshold in bytes, including uploads during download. Zero disables it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bytes: Option<u64>,
    /// Whether to automatically list this public seed on IceBridge.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub publish: Option<bool>,
    /// Desired number of other seeds. Zero disables swarm-aware seeding.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub min_seeds: Option<u32>,
    /// End of preservation, in Unix seconds.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub deadline: Option<u64>,

    /// `--seed-ratio`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ratio: Option<Choice<Ratio>>,
    /// `--seed-time`, seconds.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub time: Option<Choice<u64>>,
    /// `--no-seed` (`true`) or `--seed` (`false`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub no_seed: Option<bool>,
    /// `--seed-defaults`: forget every choice of its own first.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub defaults: bool,
}

impl SeedOptions {
    /// Whether nothing is asked.
    ///
    /// ```
    /// use frostwire::seeding::SeedOptions;
    /// assert!(!SeedOptions { no_seed: Some(true), ..SeedOptions::default() }.is_empty());
    /// ```
    #[must_use]
    pub fn is_empty(&self) -> bool {
        *self == SeedOptions::default()
    }
}

impl Overrides {
    /// Applies `change`; `--no-seed` forgets own limits, and a limit of its own means the
    /// transfer is seeded again. Returns whether the limits were touched.
    ///
    /// ```
    /// use frostwire::seeding::{Choice, Overrides, SeedOptions};
    /// let mut own = Overrides { no_seed: Some(true), ..Overrides::default() };
    /// own.apply(&SeedOptions { time: Some(Choice::Set(60)), ..SeedOptions::default() });
    /// assert_eq!((own.no_seed, own.seed_time), (None, Some(60)));
    /// ```
    pub fn apply(&mut self, change: &SeedOptions) -> bool {
        let listing = self.publish;
        if change.defaults {
            *self = Overrides::default();
        }
        if change.no_seed == Some(true) {
            *self = Overrides {
                no_seed: Some(true),
                ..Overrides::default()
            };
        } else if change.no_seed == Some(false) {
            self.no_seed = Some(false);
        }
        self.publish = change.publish.or(listing);
        self.bytes = change.bytes.or(self.bytes);
        self.min_seeds = change.min_seeds.or(self.min_seeds);
        self.deadline = change.deadline.or(self.deadline);
        if let Some(ratio) = change.ratio {
            self.seed_ratio = match ratio {
                Choice::Default => None,
                Choice::Set(r) => Some(r),
            };
        }
        if let Some(time) = change.time {
            self.seed_time = match time {
                Choice::Default => None,
                Choice::Set(t) => Some(t),
            };
        }
        if change.bytes.is_some()
            || matches!(change.ratio, Some(Choice::Set(_)))
            || matches!(change.time, Some(Choice::Set(_)))
        {
            self.no_seed = self.no_seed.filter(|n| !n);
        }
        !SeedOptions {
            publish: None,
            ..*change
        }
        .is_empty()
    }
}

/// What applies to one transfer.
///
/// ```
/// use frostwire::seeding::{Overrides, Policy, Ratio};
/// use frostwire::settings::Settings;
/// let mut global = Settings::default();
/// global.set("seed_ratio_limit", "2").unwrap();
/// global.set("seed_time_limit", "1h").unwrap();
/// let own = Overrides { seed_ratio: Some(Ratio::UNLIMITED), ..Overrides::default() };
/// let p = Policy::resolve(&global, own, false, false);
/// assert_eq!((p.ratio, p.time_secs), (Ratio::UNLIMITED, 3600));
/// // What a person publishes is not stopped by the global settings.
/// assert_eq!(Policy::resolve(&global, Overrides::default(), true, false), Policy::default());
/// ```
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Policy {
    /// Stop as soon as it is complete.
    pub no_seed: bool,
    /// The ratio limit.
    pub ratio: Ratio,
    /// The time limit in seconds, 0 for none.
    pub time_secs: u64,
}

impl Policy {
    /// The policy of a transfer. A choice of its own replaces the global one, key by key, and
    /// a limit of its own also seeds it when the global setting says not to. A published
    /// transfer (`fw create-torrent --seed`) ignores the global settings; a waived one (resumed
    /// by hand after reaching a limit) has none.
    #[must_use]
    pub fn resolve(
        global: &crate::settings::Settings,
        own: Overrides,
        published: bool,
        waived: bool,
    ) -> Policy {
        if waived {
            return Policy::default();
        }
        let has_own = own.seed_ratio.is_some() || own.seed_time.is_some() || own.bytes.is_some();
        let global_no_seed = !published && !global.seeding && !has_own;
        let no_seed = own.no_seed.unwrap_or(global_no_seed);
        if no_seed {
            return Policy {
                no_seed: true,
                ..Policy::default()
            };
        }
        let (ratio, time) = if published {
            (Ratio::UNLIMITED, 0)
        } else {
            (global.seed_ratio_limit, global.seed_time_limit)
        };
        Policy {
            no_seed: false,
            ratio: own.seed_ratio.unwrap_or(ratio),
            time_secs: own.seed_time.unwrap_or(time),
        }
    }
}

/// Whether a complete transfer with `wanted` bytes must stop, and why. The first limit
/// reached wins; when both are, the ratio is named. Nothing stops while nothing is wanted.
#[must_use]
pub fn verdict(policy: Policy, wanted: u64, uploaded: u64, seeded: Duration) -> Option<StopReason> {
    if wanted == 0 {
        None
    } else if policy.no_seed {
        Some(StopReason::NoSeed)
    } else if policy.ratio.reached(wanted, uploaded) {
        Some(StopReason::Ratio)
    } else if policy.time_secs > 0 && seeded.as_secs() >= policy.time_secs {
        Some(StopReason::Time)
    } else {
        None
    }
}

/// Applies byte, time and preservation limits before extending a ratio for a rare swarm.
/// Unknown tracker counts never extend a ratio. Preservation with no known seeds remains
/// active within its byte and wall-clock limits.
///
/// ```
/// use frostwire::seeding::{Overrides,StopReason,stopping_reason};
/// let own = Overrides { min_seeds:Some(2), ..Overrides::default() };
/// assert_eq!(stopping_reason(Some(StopReason::Ratio),0,0,false,own,Some(1),0),None);
/// ```
#[must_use]
pub fn stopping_reason(
    reason: Option<StopReason>,
    time_limit: u64,
    seeded: u64,
    over_bytes: bool,
    own: Overrides,
    other_seeds: Option<u32>,
    now: u64,
) -> Option<StopReason> {
    if reason == Some(StopReason::NoSeed) {
        return reason;
    }
    if own.deadline.is_some_and(|end| now >= end) {
        return Some(StopReason::Deadline);
    }
    if over_bytes {
        return Some(StopReason::Bytes);
    }
    if let (Some(min), Some(other)) = (own.min_seeds.filter(|n| *n > 0), other_seeds) {
        if own.deadline.is_some() && other >= min {
            return Some(StopReason::Swarm);
        }
        if other < min
            && reason == Some(StopReason::Ratio)
            && (time_limit == 0 || seeded < time_limit)
        {
            return None;
        }
    }
    reason
}

/// Counts, for one transfer, the bytes uploaded and the time spent seeding, across restarts:
/// it starts from the numbers saved with the transfer and from libtorrent's own counters,
/// whichever are larger.
///
/// ```
/// use frostwire::seeding::Meter;
/// use std::time::{Duration, Instant};
/// let t = Instant::now();
/// let mut m = Meter::new(1000, Duration::from_secs(60), 0, Duration::ZERO);
/// m.observe(0, t, true);
/// m.observe(500, t + Duration::from_secs(5), true);
/// assert_eq!((m.uploaded(), m.seeded()), (1500, Duration::from_secs(65)));
/// ```
#[derive(Debug, Clone)]
pub struct Meter {
    uploaded: u64,
    last_total: u64,
    seeded: Duration,
    seeding_since: Option<Instant>,
}

impl Meter {
    /// A meter from what was saved and what libtorrent reports now.
    #[must_use]
    pub fn new(
        saved_uploaded: u64,
        saved_seeded: Duration,
        total_upload: u64,
        total_seeded: Duration,
    ) -> Self {
        Meter {
            uploaded: saved_uploaded.max(total_upload),
            last_total: total_upload,
            seeded: saved_seeded.max(total_seeded),
            seeding_since: None,
        }
    }

    /// Looks at the transfer at `now`: `total_upload` is libtorrent's all time upload and
    /// `seeding` whether it is seeding right now. Time counts between two looks that both
    /// found it seeding, at most [`MAX_TICK`] each.
    pub fn observe(&mut self, total_upload: u64, now: Instant, seeding: bool) {
        self.uploaded = self
            .uploaded
            .saturating_add(total_upload.saturating_sub(self.last_total));
        self.last_total = total_upload;
        if let (true, Some(since)) = (seeding, self.seeding_since) {
            self.seeded = self
                .seeded
                .saturating_add(now.saturating_duration_since(since).min(MAX_TICK));
        }
        self.seeding_since = seeding.then_some(now);
    }

    /// Bytes uploaded, ever.
    #[must_use]
    pub fn uploaded(&self) -> u64 {
        self.uploaded
    }

    /// Time spent seeding, ever.
    #[must_use]
    pub fn seeded(&self) -> Duration {
        self.seeded
    }
}

/// How a transfer is sharing, as every transfer command reports it.
///
/// ```
/// let s = frostwire::seeding::Sharing::default();
/// assert!(s.ratio.is_none() && !s.no_seed);
/// ```
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize, JsonSchema)]
#[serde(default)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent facts in the transfer JSON contract"
)]
pub struct Sharing {
    /// Configured automatic listing preference. Actual visibility depends on eligibility and the node.
    pub automatic_listing: bool,
    /// The session is paused for an upload budget.
    pub budget_blocked: bool,
    /// At least one seeding limit has been explicitly set for this transfer.
    pub custom_limits: bool,
    /// Upload threshold, including uploads during download.
    pub byte_limit: Option<u64>,
    /// Per-transfer automatic listing choice. Null inherits the node setting.
    pub publish: Option<bool>,
    /// Desired number of other seeds, when set.
    pub min_seeds: Option<u32>,
    /// Preservation end time, in Unix seconds.
    pub deadline: Option<u64>,
    /// Bytes uploaded, ever (also while downloading).
    pub uploaded_bytes: u64,
    /// `uploaded_bytes` over the wanted bytes, `null` while those are unknown or zero.
    pub ratio: Option<f64>,
    /// Seconds spent seeding, ever: not while paused or while the engine was off.
    pub seeding_seconds: u64,
    /// The ratio that stops it, `null` for none.
    pub ratio_limit: Option<f64>,
    /// The seeding time that stops it, seconds, `null` for none.
    pub time_limit_seconds: Option<u64>,
    /// Whether it stops as soon as it is complete.
    pub no_seed: bool,
    /// Whether the person published it (`fw create-torrent --seed`): the global limits leave
    /// it alone.
    pub published: bool,
}
