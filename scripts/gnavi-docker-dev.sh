#!/usr/bin/env bash
# Shared helpers: hot Gradle container (volume mount source).
# shellcheck disable=SC2034

GNAVI_DEV_IMAGE="${GNAVI_DEV_IMAGE:-javis-auto-dev}"
GNAVI_DEV_CONTAINER="${GNAVI_DEV_CONTAINER:-javis-auto-gradle}"
GNAVI_GRADLE_VOL="${GNAVI_GRADLE_VOL:-javis-auto-gradle-cache}"

# Git Bash/MSYS: không đổi /app → C:/Program Files/Git/app
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'

gnavi_host_path() {
  # Docker Desktop trên Windows cần path kiểu E:/...
  if command -v cygpath >/dev/null 2>&1; then
    cygpath -m "$(pwd)"
    return
  fi
  local w
  w=$(pwd -W 2>/dev/null || true)
  if [[ -n "${w}" ]]; then
    echo "${w}" | sed 's|\\|/|g'
    return
  fi
  pwd
}

gnavi_ensure_dev_image() {
  if docker image inspect "$GNAVI_DEV_IMAGE" >/dev/null 2>&1; then
    return 0
  fi
  echo "==> Building hot image $GNAVI_DEV_IMAGE (một lần)..."
  docker build -f Dockerfile.dev -t "$GNAVI_DEV_IMAGE" .
}

gnavi_ensure_container() {
  gnavi_ensure_dev_image
  local host
  host=$(gnavi_host_path)

  if docker ps -q -f "name=^/${GNAVI_DEV_CONTAINER}$" 2>/dev/null | grep -q .; then
    return 0
  fi
  if docker ps -aq -f "name=^/${GNAVI_DEV_CONTAINER}$" 2>/dev/null | grep -q .; then
    echo "==> Starting $GNAVI_DEV_CONTAINER..."
    docker start "$GNAVI_DEV_CONTAINER" >/dev/null
    return 0
  fi

  echo "==> Creating hot container $GNAVI_DEV_CONTAINER (mount $host)..."
  # //app: tránh Git Bash convert /app → C:/Program Files/Git/app
  docker run -d \
    --name "$GNAVI_DEV_CONTAINER" \
    -v "${host}:/app" \
    -v "${GNAVI_GRADLE_VOL}:/root/.gradle" \
    -w "//app" \
    "$GNAVI_DEV_IMAGE" \
    sleep infinity >/dev/null

  echo "==> Warming Gradle (lần đầu có thể 1–3 phút)..."
  docker exec "$GNAVI_DEV_CONTAINER" bash -lc \
    'cd /app && sed -i "s/\r$//" gradlew 2>/dev/null; chmod +x gradlew; ./gradlew --version'
}

gnavi_copy_apk() {
  local src
  src=$(docker exec "$GNAVI_DEV_CONTAINER" bash -lc 'ls -1t /app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1 || true')
  if [[ -z "${src}" ]]; then
    echo "Không thấy APK trong build/outputs/apk/debug/"
    return 1
  fi
  docker cp "$GNAVI_DEV_CONTAINER:$src" ./app-debug.apk
  ls -lh ./app-debug.apk
}

gnavi_gradle() {
  # Project gradle.properties có thể tắt daemon — ép bật cho container nóng
  docker exec \
    -e "GRADLE_OPTS=-Dorg.gradle.daemon=true" \
    -e "KEYSTORE_PASSWORD=${KEYSTORE_PASSWORD:-}" \
    -e "KEY_ALIAS=${KEY_ALIAS:-key0}" \
    -e "KEY_PASSWORD=${KEY_PASSWORD:-${KEYSTORE_PASSWORD:-}}" \
    -w "//app" \
    "$GNAVI_DEV_CONTAINER" \
    bash -lc 'cd /app && sed -i "s/\r$//" gradlew 2>/dev/null; chmod +x gradlew; ./gradlew '"$*"
}
