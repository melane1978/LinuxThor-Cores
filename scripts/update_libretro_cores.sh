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
tmp_zip=""
trap 'rm -f "${tmp_zip}"' EXIT

for entry in "${CORES[@]}"; do
  IFS="|" read -r platform display so_name <<< "$entry"
  zip_name="${so_name}.zip"
  url="${BASE_URL}/${zip_name}"
  tmp_zip="$(mktemp)"
  out_so="${JNI_DIR}/lib${so_name}"

  echo "Fetching ${display} (${platform})..."
  headers="$(curl --proto '=https' --tlsv1.2 -fsSL -D - -o "$tmp_zip" "$url" | tr -d '\r')"
  unzip -p "$tmp_zip" "$so_name" > "$out_so"
  rm -f "$tmp_zip"
  tmp_zip=""

  # Verify the extracted file is a valid 64-bit ARM (aarch64) ELF shared library
  python3 - "$out_so" <<'PY'
import struct, sys
path = sys.argv[1]
with open(path, "rb") as f:
    hdr = f.read(20)
if len(hdr) < 20 or hdr[:4] != b"\x7fELF" or hdr[4] != 2 or hdr[5] != 1:
    sys.exit(f"ERROR: {path} is not a 64-bit little-endian ELF binary")
e_type, e_machine = struct.unpack("<HH", hdr[16:20])
if e_type != 3 or e_machine != 183:
    sys.exit(f"ERROR: {path} unexpected ELF type={e_type} machine={e_machine} (expected ET_DYN/EM_AARCH64)")
PY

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
