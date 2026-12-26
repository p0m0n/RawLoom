#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TARGET_DIR="$SCRIPT_DIR/../app/src/main/cpp/third_party/LibRaw"

if [[ -f "$TARGET_DIR/libraw/libraw.h" ]]; then
  echo "LibRaw уже установлен в $TARGET_DIR"
  exit 0
fi

echo "Клонирую LibRaw 0.21.3 в $TARGET_DIR ..."
mkdir -p "$(dirname "$TARGET_DIR")"
git clone --depth 1 --branch 0.21.3 https://github.com/LibRaw/LibRaw.git "$TARGET_DIR"
echo "Готово! Выполните Build -> Refresh Linked C++ Projects в Android Studio."
