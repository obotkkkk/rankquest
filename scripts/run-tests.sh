#!/usr/bin/env bash
# ============================================================
# RankQuest — script test tổng hợp (unit + integration-logic)
# Môi trường: Java 21, Fabric 1.21.11 (đã cấu hình trong repo)
#
# Dùng:
#   ./scripts/run-tests.sh                 # toàn bộ test các module
#   ./scripts/run-tests.sh gachapet        # 1 module
#
# LƯU Ý TRUNG THỰC (đọc trước khi tin "PASS"):
# - Đây là UNIT + LOGIC test (không dựng Minecraft server thật).
# - Test GUI/packet/animation THỰC phải chạy server dev:
#     ./gradlew :rankquest-core:runServer
#   rồi thao tác thủ công theo checklist trong TEST.md.
# ============================================================
set -euo pipefail
cd "$(dirname "$0")/.."

MODULES="${1:-}"
mkdir -p test-reports

if [ -n "$MODULES" ]; then
  TASKS=""
  for m in $MODULES; do
    TASKS="$TASKS :rankquest-$m:test"
  done
  echo "== Chạy test cho:$TASKS"
  ./gradlew $TASKS --no-daemon -Dorg.gradle.workers.max=2 --console=plain 2>&1 | tee "test-reports/run-$MODULES.txt"
else
  echo "== Chạy toàn bộ test..."
  ./gradlew test --no-daemon -Dorg.gradle.workers.max=2 --console=plain 2>&1 | tee test-reports/full-test.txt
fi

echo
echo "== Kết quả test (theo module) =="
fail=0
for xml in modules/*/build/test-results/test/*.xml core/build/test-results/test/*.xml; do
  [ -f "$xml" ] || continue
  name=$(basename "$xml" .xml)
  tests=$(grep -o 'tests="[0-9]*"' "$xml" | head -1 | cut -d'"' -f2)
  fails=$(grep -o 'failures="[0-9]*"' "$xml" | head -1 | cut -d'"' -f2)
  errs=$(grep -o 'errors="[0-9]*"' "$xml" | head -1 | cut -d'"' -f2)
  [ "${fails:-0}" != "0" ] || [ "${errs:-0}" != "0" ] && fail=1
  echo "$name: tests=$tests failures=$fails errors=$errs"
done
[ "$fail" = "0" ] && echo "==> TẤT CẢ PASS" || echo "==> CÓ TEST FAIL - xem chi tiết trong test-reports/"
