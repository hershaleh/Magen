#!/usr/bin/env bash
# Repeats an instrumentation run (one class, or the whole suite) to measure stability. Used by the manual
# "emulator-stress" job; it records every run and never retries a failure to hide it.
set -u
APP_APK="${1:?app apk}"; TEST_APK="${2:?androidTest apk}"; OUT="${3:?out}"; RUNS="${4:?runs}"; CLASS="${5:-}"
RUNNER="app.magen.lock.test/androidx.test.runner.AndroidJUnitRunner"
mkdir -p "$OUT"
adb install -r -g "$APP_APK" && adb install -r -g "$TEST_APK" || { echo "install failed"; exit 1; }
pass=0; fail=0
for i in $(seq 1 "$RUNS"); do
  args=(-w -e clearPackageData true)
  [ -n "$CLASS" ] && args+=(-e class "$CLASS")
  adb shell am instrument "${args[@]}" "$RUNNER" > "$OUT/run-$i.txt" 2>&1 || true
  if grep -qE '^OK \([1-9][0-9]* tests?\)' "$OUT/run-$i.txt" && ! grep -qE 'FAILURES!!!|Process crashed|INSTRUMENTATION_FAILED' "$OUT/run-$i.txt"; then
    pass=$((pass+1)); echo "run $i: PASS $(grep -E '^OK' "$OUT/run-$i.txt")"
  else
    fail=$((fail+1)); echo "run $i: FAIL"; grep -E '^[0-9]+\) |Tests run|AssertionError' "$OUT/run-$i.txt" | head -12
  fi
done
echo "stress summary: class=${CLASS:-<all>} runs=$RUNS passed=$pass failed=$fail"
echo "$pass $fail" > "$OUT/summary.txt"
[ "$fail" -eq 0 ]
