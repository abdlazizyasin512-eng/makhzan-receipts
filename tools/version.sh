#!/usr/bin/env bash
# يحوّل وسم الإصدار vX.Y.Z إلى versionName وversionCode (X*1000000 + Y*1000 + Z).
# الرقم يزيد مع كل إصدار أعلى، وهو شرط Android لتحديث التطبيق المثبت فوق نسخته.
set -euo pipefail
tag="${1:?usage: version.sh vX.Y.Z}"
if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then echo "وسم غير صالح: $tag (المطلوب vX.Y.Z)" >&2; exit 1; fi
x=$((10#${BASH_REMATCH[1]})); y=$((10#${BASH_REMATCH[2]})); z=$((10#${BASH_REMATCH[3]}))
if (( x > 2000 || y > 999 || z > 999 )); then echo "رقم خارج الحد: X≤2000, Y≤999, Z≤999" >&2; exit 1; fi
echo "name=$x.$y.$z"
echo "code=$((x * 1000000 + y * 1000 + z))"
