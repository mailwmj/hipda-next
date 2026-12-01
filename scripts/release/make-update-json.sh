#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 4 ]; then
  echo "Usage: $0 <apk> <tag> <notes-file> <repo>" >&2
  exit 1
fi

apk="$1"
tag="$2"
notes_file="$3"
repo="$4"

if [ ! -f "$apk" ]; then
  echo "Error: APK not found: $apk" >&2
  exit 1
fi
if [ -z "$tag" ] || [ -z "$repo" ]; then
  echo "Error: tag and repo must be non-empty" >&2
  exit 1
fi
if [ ! -f "$notes_file" ]; then
  echo "Error: notes file not found: $notes_file" >&2
  exit 1
fi

resolve_aapt2() {
  if [ -n "${AAPT2:-}" ] && [ -x "$AAPT2" ]; then
    printf '%s\n' "$AAPT2"
    return 0
  fi
  local sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ -n "$sdk_dir" ] && [ -d "$sdk_dir/build-tools" ]; then
    local latest_bt
    latest_bt=$(ls -1d "$sdk_dir"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)
    if [ -n "$latest_bt" ] && [ -x "$latest_bt/aapt2" ]; then
      printf '%s\n' "$latest_bt/aapt2"
      return 0
    fi
  fi
  if command -v aapt2 >/dev/null 2>&1; then
    command -v aapt2
    return 0
  fi
  echo "Error: aapt2 not found (set ANDROID_HOME or AAPT2)" >&2
  return 1
}

aapt2_bin=$(resolve_aapt2)
badging=$("$aapt2_bin" dump badging "$apk")

version_code=$(sed -n "s/^package:.*versionCode='\([0-9][0-9]*\)'.*/\1/p" <<< "$badging" | head -n 1)
version_name=$(sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p" <<< "$badging" | head -n 1)
min_sdk=$(sed -nE "s/^(minSdkVersion|sdkVersion):'([0-9]+)'.*/\2/p" <<< "$badging" | head -n 1)

if [ -z "$version_code" ] || [ -z "$version_name" ] || [ -z "$min_sdk" ]; then
  echo "Error: failed to parse versionCode/versionName/minSdk from $apk" >&2
  exit 1
fi

apk_name=$(basename "$apk")
apk_url="https://github.com/${repo}/releases/download/${tag}/${apk_name}"
sha256=$(sha256sum "$apk" | awk '{print tolower($1)}')
size=$(stat -c %s "$apk")
notes=$(awk '
  { sub(/\r$/, "") }
  /^[[:space:]]*$/ {
    if (started) pending = pending $0 "\n"
    next
  }
  {
    if (started) printf "%s", pending
    pending = ""
    started = 1
    print
  }
' "$notes_file")

jq -n \
  --argjson versionCode "$version_code" \
  --arg versionName "$version_name" \
  --arg apkUrl "$apk_url" \
  --arg sha256 "$sha256" \
  --argjson size "$size" \
  --argjson minSdk "$min_sdk" \
  --arg notes "$notes" \
  '{
    versionCode: $versionCode,
    versionName: $versionName,
    apkUrl: $apkUrl,
    sha256: $sha256,
    size: $size,
    minSdk: $minSdk,
    notes: $notes
  }'
