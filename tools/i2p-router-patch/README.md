# Local Shutdown Patch for I2P `2.14.1` (`net.i2p:router:2.14.1`)

Temporary build-time source patch applied by
`tools/build-scripts/relocate-i2p-bouncycastle.gradle` when assembling
`i2p-router-relocated.jar` for FrostWire Desktop and Android.

## Why these five files are modified

Stopping FrostWire's embedded I2P router during startup (GitHub #1730) can crash
the Android process with an uncaught `IllegalStateException` in
`BasePRNGStandalone.nextBytes` (`"Random is shut down - do you have a static ref?"`)
from `Elg2KeyFactory.precalc`:

1. `Elg2KeyFactory`, `X25519KeyFactory`, and `MLKEMKeyFactory` all set
   `_isRunning = false` and call `interrupt()` in `shutdown()` without joining
   the worker thread, then unconditionally overwrite `_isRunning = true` on entry
   to `run2()`. If `shutdown()` runs before `run2()` starts, `run2()` erases the
   stop signal and `run()` rethrows `IllegalStateException` uncaught once
   `FortunaRandomSource.shutdown()` runs.
2. `Router.shutdown2()` calls `_context.sessionKeyManager().shutdown()` on line
   1669 before `eciesEngine().shutdown()` on line 1670. When no garlic/tunnel
   traffic has initialized `SessionKeyManager` yet (typical during stop-during-startup),
   `RouterContext.initializeSessionKeyManager()` lazily constructs `RatchetSKM`,
   which calls `ECIESAEADEngine.startup()` and spawns `Elg2KeyFactory` (`"EDH Precalc"`,
   priority `NORM_PRIORITY - 1`) from the `NORM_PRIORITY + 2` shutdown thread
   microseconds before `eciesEngine().shutdown()` and `FortunaRandomSource.shutdown()`.
3. `ECIESAEADEngine` has no terminal shutdown flag, so `startup()` or
   `getHybridKeyFactory(MLKEM768_X25519)` called after `shutdown()` can still
   start worker threads.

## Modified upstream files (pinned to I2P `2.14.1`, commit `a1c317c73c`)

All five files are **Public Domain** under I2P's `LICENSE.txt` (`Router (router.jar)`):

- `net/i2p/router/crypto/ratchet/Elg2KeyFactory.java` — monotonic `_isShutdown`
  flag, immediate exit in `run2()`, `IllegalStateException` suppression when
  `_isShutdown`, bounded `join(2000)` in `shutdown()`.
- `net/i2p/router/crypto/ratchet/ECIESAEADEngine.java` — monotonic `_isShutdown`
  guard in `startup()`, `shutdown()`, and `getHybridKeyFactory(MLKEM768_X25519)`.
- `net/i2p/router/RouterContext.java` — `initializeSessionKeyManager()` returns
  a no-op `SessionKeyManager` when `_router.isFinalShutdownInProgress()` so
  `Router.shutdown2()` never constructs `RatchetSKM` or starts `Elg2KeyFactory`
  during teardown.
- `net/i2p/router/transport/crypto/X25519KeyFactory.java` — same monotonic
  `_isShutdown` + bounded `join(2000)` fix as `Elg2KeyFactory`.
- `net/i2p/router/crypto/pqc/MLKEMKeyFactory.java` — same monotonic `_isShutdown`
  + bounded `join(2000)` fix as `Elg2KeyFactory`.

## Retirement

Reported upstream as https://github.com/i2p/i2p.i2p/issues/345.

`tools/build-scripts/relocate-i2p-bouncycastle.gradle` fails the build whenever
`net.i2p:router` is not `2.14.1`. When upgrading I2P, check whether the new
upstream release fixes these five classes; if so, delete this directory and
remove the patch compilation/overlay from `relocate-i2p-bouncycastle.gradle`.
