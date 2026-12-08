#!/usr/bin/env bash
# يمنع إصداراً أقدم من آخر وسم موجود: هاتف ثُبّت عليه الأحدث لن يقبل الأقدم.
set -euo pipefail
tag="${1:?usage: check-latest-tag.sh vX.Y.Z}"
latest=$(git tag -l 'v[0-9]*.[0-9]*.[0-9]*' | sort -V | tail -1)
if [[ "$latest" != "$tag" ]]; then echo "الوسم $tag ليس الأحدث (الأحدث: $latest)" >&2; exit 1; fi
