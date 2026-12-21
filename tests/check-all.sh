#!/usr/bin/env bash
# Run from any directory. Pass --offline to use an already populated Gradle cache.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$(cd .. && pwd)/android/sdk}"
./gradlew "$@" testDebugUnitTest lintDebug
./gradlew "$@" -p tests/probe assembleDebug lintDebug
apk=tests/probe/app/build/outputs/apk/debug/app-debug.apk
python3 - "$apk" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    for name in apk.namelist():
        if name.endswith('.dex'):
            code = apk.read(name)
            if b'com/google/android/gms' in code or b'com.google.android.gms' in code:
                raise SystemExit('GeoProbe contains Google Play services references')
print('GeoProbe DEX check passed')
PY
