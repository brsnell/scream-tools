#!/usr/bin/env bash
# Checks that every copy of the shared robot model (between the BEGIN/END SHARED ROBOT MODEL
# markers) is identical, so frc-visualize-code and frc-code-review read projects the same way.
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
extract() { tr -d '\r' < "$1" | sed -n '/BEGIN SHARED ROBOT MODEL/,/END SHARED ROBOT MODEL/p'; }

first=""
count=0
fail=0
while IFS= read -r f; do
  count=$((count + 1))
  rel="${f#"$repo"/}"
  if [ -z "$(extract "$f")" ]; then echo "FAIL: $rel has no shared model block"; fail=1; continue; fi
  if [ -z "$first" ]; then first="$f"; continue; fi
  if ! diff <(extract "$first") <(extract "$f") > /dev/null; then
    echo "FAIL: the shared robot model in $rel differs from ${first#"$repo"/}"
    diff <(extract "$first") <(extract "$f") | head -n 20
    fail=1
  fi
done < <(grep -rl --include='*.java' 'BEGIN SHARED ROBOT MODEL' "$repo/plugins" | sort)

[ "$count" -ge 2 ] || { echo "FAIL: expected at least two copies of the shared model, found $count"; exit 1; }
echo "shared model: $count copies identical"
[ "$fail" -eq 0 ]
