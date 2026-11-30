#!/usr/bin/env bash
# Kiểm tra bản RELEASE (R8 + shrinkResources) trước khi đẩy lên GitHub — CI chạy assembleRelease nên lỗi R8 chỉ lộ ra ở đó.
# Dùng cùng container Gradle nóng như build-debug-fast.sh, KHÔNG cài lên máy. Ký bằng khoá debug (không có keystore).
# Chạy tay một lần trước khi merge vào main/develop: bash ./build-release-check.sh

set -euo pipefail
cd "$(dirname "$0")"
# shellcheck source=scripts/gnavi-docker-dev.sh
source ./scripts/gnavi-docker-dev.sh

gnavi_ensure_container

echo "==> assembleRelease (R8 + shrinkResources)..."
START=$(date +%s)
gnavi_gradle "assembleRelease -x lint --parallel -PautoVersionCode=101 -PautoVersionName=1.1.5"
END=$(date +%s)

SRC=$(docker exec "$GNAVI_DEV_CONTAINER" bash -lc 'ls -1t /app/build/outputs/apk/release/*.apk 2>/dev/null | head -1 || true')
if [[ -z "${SRC}" ]]; then
  echo "!! Không thấy APK trong build/outputs/apk/release/"
  exit 1
fi
docker cp "$GNAVI_DEV_CONTAINER:$SRC" ./app-release-check.apk
ls -lh ./app-release-check.apk
echo "==> Release OK sau $((END - START))s → $(pwd)/app-release-check.apk (đã ký debug, chỉ để kiểm tra)"
