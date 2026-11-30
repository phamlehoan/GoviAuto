#!/usr/bin/env bash
# Build debug NHANH — container Gradle nóng + mount source (kiểu nodemon).
# Lần đầu: kéo image + warm Gradle (chậm). Lần sau: thường vài giây–vài chục giây.

set -euo pipefail
cd "$(dirname "$0")"
# shellcheck source=scripts/gnavi-docker-dev.sh
source ./scripts/gnavi-docker-dev.sh

gnavi_ensure_container

# Khóa API Firebase (báo cáo lỗi): dùng chung google-services.json của Pro nếu Remote chưa có (cả hai file đều gitignored)
if [[ ! -f app/google-services.json && -f ../jarvis-ai/app/google-services.json ]]; then
  cp ../jarvis-ai/app/google-services.json app/google-services.json
  echo "==> Đã chép google-services.json từ jarvis-ai (khóa API Firebase)"
fi

echo "==> Hot assembleDebug..."
START=$(date +%s)
gnavi_gradle "assembleDebug -x lint --build-cache --parallel"
gnavi_copy_apk
END=$(date +%s)
echo "==> Done in $((END - START))s → $(pwd)/app-debug.apk"
echo "    Cài lên mọi thiết bị đang cắm..."
# Cài lên TẤT CẢ thiết bị đang kết nối (trạng thái "device"); báo từng máy, máy lỗi không chặn máy khác
SERIALS=$(env -u ANDROID_SERIAL adb devices | tr -d '' | awk 'NR>1 && $2=="device" {print $1}')
if [ -z "$SERIALS" ]; then
  echo "!! Không có thiết bị nào đang kết nối — bỏ qua bước cài"
  exit 1
fi
FAILED=0
for S in $SERIALS; do
  MODEL=$(env -u ANDROID_SERIAL adb -s "$S" shell getprop ro.product.model 2>/dev/null | tr -d '')
  echo "==> Cài lên $S ($MODEL)..."
  # Dừng app đang chạy trước khi cài đè: Android 4.4 (HU) crash "Unable to get package info" nếu thay gói lúc app còn chạy
  for P in com.phamlehoan.goviauto; do env -u ANDROID_SERIAL adb -s "$S" shell am force-stop "$P" >/dev/null 2>&1; done
  # -i com.android.vending: ghi nguồn cài là cửa hàng ứng dụng để Android Auto chịu liệt kê app
  if env -u ANDROID_SERIAL adb -s "$S" install -r -i com.android.vending app-debug.apk 2>&1 | tail -1 | grep -q Success; then
    echo "    OK  $S"
  else
    echo "    LỖI $S"
    FAILED=1
  fi
done
exit $FAILED
