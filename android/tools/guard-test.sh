#!/bin/sh
# guard-test.sh: runs the Offline Model guard's own table of cases against the guard in this checkout.
#   sh android/tools/guard-test.sh
assets=$(dirname "$0")/../app/src/main/assets/modules/offline/libexec
exec sh "$assets/offline-guard-test" "$assets/offline-guard"
