#!/bin/sh
# Runs the documentation coverage gate (tools/doc-coverage/DocCoverage.java) for FrostWire's Java modules.
#
#   tools/doc-coverage/run.sh                  check common, desktop and android
#   tools/doc-coverage/run.sh desktop          check one module
#   tools/doc-coverage/run.sh --update         rewrite the baselines (they can only shrink)
#   tools/doc-coverage/run.sh --list common    print every undocumented public/protected declaration
#
# Needs a JDK (11+) on the PATH or in $JAVA_HOME. Only JDK 23 and newer read /// comments, which desktop has,
# and find comments that document nothing. Each module's baseline is <module>/doc-coverage-baseline.txt.
cd "$(dirname "$0")/../.." || exit 2
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then JAVA="$JAVA_HOME/bin/java"; else JAVA=java; fi

mode=""
modules=""
for a in "$@"; do
  case "$a" in
    --update|--list) mode="$a" ;;
    common|desktop|android) modules="$modules $a" ;;
    *) echo "usage: $0 [--update|--list] [common|desktop|android]..." >&2; exit 2 ;;
  esac
done
[ -n "$modules" ] || modules="common desktop android"

status=0
for m in $modules; do
  case "$m" in
    common)  args="common/src/main/java" ;;
    # net/miginfocom (MigLayout) and com/apple (Apple look and feel) are vendored third-party code
    desktop) args="--exclude desktop/src/main/java/net/miginfocom --exclude desktop/src/main/java/com/apple desktop/src/main/java" ;;
    android) args="android/src/main/java android/apollo/src" ;;
  esac
  echo "== $m"
  # shellcheck disable=SC2086
  "$JAVA" tools/doc-coverage/DocCoverage.java --baseline "$m/doc-coverage-baseline.txt" $mode $args || status=1
done
exit $status
