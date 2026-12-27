#!/usr/bin/env bash
# Separate launches are intentional. Each group has its own mod registration switch.
set -euo pipefail
unset KUAYUE_INTERLOCKING_TESTS KUAYUE_CDS_TESTS
logs=distribution/build/rail-game-tests
mkdir -p "$logs"
folder=rail-field-${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-$$}
trap 'for tsv in distribution/build/"$folder"/qinghe-*.tsv; do if [[ -f $tsv ]]; then cp "$tsv" "$logs/"; fi; done' EXIT
run_group() {
    local switch=$1 log=$logs/$1.log
    shift
    env "$switch=1" python3 .github/ci/gradle_retry.py -- bash ./gradlew -PkuayueCircuitGameTests "-PkuayueGameTestFolder=$folder" :distribution:runGameTestServer "$@" 2>&1 | tee "$log"
    grep -Eq 'All [1-9][0-9]* required tests passed' "$log" || {
        echo "No passing required GameTest suite for $switch" >&2
        return 1
    }
}
run_group KUAYUE_INTERLOCKING_TESTS "$@"
grep -F 'QINGHE CBI 17 REVERSE motor and telemetry proved' "$logs/KUAYUE_INTERLOCKING_TESTS.log"
grep -F 'QINGHE CBI 17 NORMAL motor and telemetry proved' "$logs/KUAYUE_INTERLOCKING_TESTS.log"
grep -F 'QINGHE CBI X -> S3' "$logs/KUAYUE_INTERLOCKING_TESTS.log"
grep -F 'QINGHE second yellow loss, route lock and repair passed' "$logs/KUAYUE_INTERLOCKING_TESTS.log"
run_group KUAYUE_CDS_TESTS "$@"
grep -F 'DEVICE_ITEMS PASS' "$logs/KUAYUE_CDS_TESTS.log"
grep -F 'REVIEW3133 seats=1 LKJ query pages=7' "$logs/KUAYUE_CDS_TESTS.log"
