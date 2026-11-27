#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
tmpdir="$(mktemp -d)"
trap 'rm -rf "$tmpdir"' EXIT
curl --proto '=https' --tlsv1.2 -fsSL \
  https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts \
  -o "$tmpdir/hosts"
curl --proto '=https' --tlsv1.2 -fsSL \
  https://raw.githubusercontent.com/StevenBlack/hosts/master/license.txt \
  -o "$tmpdir/license"
awk '/^0[.]0[.]0[.]0 / {for (i=2;i<=NF;i++) if ($i !~ /^#/ && $i != "localhost" && $i != "0.0.0.0") print tolower($i)}' "$tmpdir/hosts" \
  | sort -u > "$root/app/src/main/res/raw/adblock_hosts.txt"
cp "$tmpdir/license" "$root/app/src/main/res/raw/adblock_license.txt"
count="$(wc -l < "$root/app/src/main/res/raw/adblock_hosts.txt")"
if (( count < 5000 )); then
  echo "Expected at least 5,000 domains, found $count" >&2
  exit 1
fi
printf 'Bundled %s unique hostnames. Source: StevenBlack/hosts (MIT).\n' "$count"
