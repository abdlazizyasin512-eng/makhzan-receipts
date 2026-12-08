#!/usr/bin/env bash
# ينشئ مفتاح التوقيع مرة واحدة. احتفظ بنسختين خارج GitHub: فقدانه يمنع تحديث التطبيق المثبت.
set -euo pipefail
out="${1:-makhzan-release.jks}"
alias_name="${2:-makhzan}"
[[ -e "$out" ]] && { echo "الملف موجود: $out" >&2; exit 1; }
keytool -genkeypair -v -keystore "$out" -alias "$alias_name" -keyalg RSA -keysize 4096 -validity 36500
echo; echo "بصمة الشهادة (SHA-256)، ضعها في متغير المستودع EXPECTED_CERT_SHA256:"
keytool -list -v -keystore "$out" -alias "$alias_name" | grep 'SHA256:'
echo; echo "قيمة السر KEYSTORE_BASE64:"; base64 -w0 "$out"; echo
