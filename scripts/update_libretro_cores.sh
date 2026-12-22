#!/usr/bin/env bash
# Downloads the latest arm64-v8a Libretro cores for LinuxThor Cores and generates assets/thor_cores.json.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JNI_DIR="$ROOT_DIR/app/src/main/jniLibs/arm64-v8a"
MANIFEST="$ROOT_DIR/app/src/main/assets/thor_cores.json"
BASE_URL="https://buildbot.libretro.com/nightly/android/latest/arm64-v8a"

mkdir -p "$JNI_DIR" "$(dirname "$MANIFEST")"

# Format: platformLabel|displayName|soBaseName
CORES=(
  "GBA|mGBA|mgba_libretro_android.so"
  "SNES|Snes9x|snes9x_libretro_android.so"
  "NES|FCEUmm|fceumm_libretro_android.so"
  "GBC|Gambatte|gambatte_libretro_android.so"
  "MD|Genesis Plus GX|genesis_plus_gx_libretro_android.so"
  "N64|Mupen64Plus-Next|mupen64plus_next_gles3_libretro_android.so"
  "Arcade|MAME 2003-Plus|mame2003_plus_libretro_android.so"
  "Arcade|FinalBurn Neo|fbneo_libretro_android.so"
)

TODAY="$(date -u +%Y-%m-%d)"
JSON_ENTRIES=""

for entry in "${CORES[@]}"; do
  IFS="|" read -r platform display so_name <<< "$entry"
  zip_name="${so_name}.zip"
  url="${BASE_URL}/${zip_name}"
  tmp_zip="$(mktemp)"

  echo "Fetching ${display} (${platform})..."
  headers="$(curl -fsSL -D - -o "$tmp_zip" "$url" | tr -d '\r')"
  unzip -p "$tmp_zip" "$so_name" > "${JNI_DIR}/lib${so_name}"
  rm -f "$tmp_zip"

  last_mod="$(echo "$headers" | awk 'BEGIN{IGNORECASE=1} /^Last-Modified:/{sub(/^[^:]+:[ ]*/,""); print; exit}')"
  if [ -n "$last_mod" ]; then
    epoch_ms="$(python3 -c 'import email.utils, sys; print(int(email.utils.parsedate_to_datetime(sys.argv[1]).timestamp()*1000))' "$last_mod")"
    bundled_date="$(python3 -c 'import email.utils, sys; print(email.utils.parsedate_to_datetime(sys.argv[1]).strftime("%Y-%m-%d"))' "$last_mod")"
  else
    epoch_ms="$(python3 -c 'import time; print(int(time.time()*1000))')"
    bundled_date="$TODAY"
  fi

  [ -n "$JSON_ENTRIES" ] && JSON_ENTRIES="${JSON_ENTRIES},"
  JSON_ENTRIES="${JSON_ENTRIES}
    {
      \"coreSo\": \"lib${so_name}\",
      \"displayName\": \"${display}\",
      \"platformLabel\": \"${platform}\",
      \"buildbotZip\": \"${zip_name}\",
      \"bundledDate\": \"${bundled_date}\",
      \"bundledEpochMs\": ${epoch_ms}
    }"
done

cat > "$MANIFEST" <<EOF
{
  "updatedDate": "${TODAY}",
  "cores": [${JSON_ENTRIES}
  ]
}
EOF

echo "Updated ${#CORES[@]} cores and ${MANIFEST}."
