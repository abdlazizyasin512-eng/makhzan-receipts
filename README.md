# سجل الاستلام والنواقص
تطبيق Android (عربي، RTL، يعمل دون إنترنت) لتوثيق استلام البضاعة والنواقص وإخراج تقارير للمطابقة مع فواتير الموردين. لا يحسب أرصدة مخزنية.

- `docs/ARCHITECTURE.md` المعمارية والقواعد
- `docs/RELEASING.md` التوقيع والإصدار والتحديث
- `core/` قواعد العمل · `data/` قاعدة البيانات والاستيراد · `app/` تطبيق Android
- `tests/` اختبارات المخطط · `.github/workflows/` الاختبار والإصدار

الاختبار في CI: `./gradlew :core:test :data:test` وpytest للمخطط.
محلياً بلا إنترنت: `./run_tests.sh` (JDK 21 وlibsqlite3 وPython/pytest، و`GRADLE_LIB` يشير إلى مجلد lib في تثبيت Gradle).
