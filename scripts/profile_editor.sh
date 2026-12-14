#!/usr/bin/env bash
set -euo pipefail

package="${1:-io.github.fadhil_sabar.tulis.debug}"
output_dir="${2:-/tmp/tulis-editor-profile-$(date +%Y%m%d-%H%M%S)}"
adb_args=()

if [[ -n "${ADB_SERIAL:-}" ]]; then
	adb_args=(-s "$ADB_SERIAL")
fi

mkdir -p "$output_dir"
if ! adb "${adb_args[@]}" get-state >/dev/null 2>&1; then
	echo "Tidak ada device adb yang siap." >&2
	exit 1
fi

if ! adb "${adb_args[@]}" shell pidof "$package" >/dev/null 2>&1; then
	echo "Proses $package belum berjalan. Buka editor Tulis terlebih dahulu." >&2
	exit 1
fi

api_level="$(adb "${adb_args[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"
echo "Device API $api_level, package $package"
echo "Pastikan editor dan skenario sudah siap. Tekan Enter untuk mulai pengukuran."
read -r
adb "${adb_args[@]}" shell dumpsys gfxinfo "$package" reset >/dev/null
echo "Lakukan skenario sampai selesai, lalu tekan Enter di terminal ini."
read -r

frames_file="$output_dir/framestats.txt"
memory_file="$output_dir/meminfo.txt"
adb "${adb_args[@]}" shell dumpsys gfxinfo "$package" framestats > "$frames_file"
adb "${adb_args[@]}" shell dumpsys meminfo "$package" > "$memory_file"

python3 scripts/parse_gfxinfo.py "$frames_file"

echo "Hasil disimpan di $output_dir"
