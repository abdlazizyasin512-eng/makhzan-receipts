package makhzan.core

/** نتيجة فحص التحديث، محسوبة من رد GitHub Releases (latest). */
sealed interface UpdateResult {
    data object UpToDate : UpdateResult
    data class Available(val tag: String, val versionCode: Long, val apkUrl: String?, val pageUrl: String) : UpdateResult
    data class Unreadable(val reason: String) : UpdateResult
}

object Updates {
    /** نفس صيغة tools/version.sh: vX.Y.Z → X*1,000,000 + Y*1,000 + Z */
    fun versionCode(tag: String): Long? {
        val m = Regex("""^v?(\d{1,3})\.(\d{1,3})\.(\d{1,3})""").find(tag.trim()) ?: return null
        val (x, y, z) = m.destructured
        return x.toLong() * 1_000_000 + y.toLong() * 1_000 + z.toLong()
    }

    private fun field(json: String, name: String): String? =
        Regex("\"" + name + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(json)?.groupValues?.get(1)?.replace("\\/", "/")

    /** repo بصيغة owner/name. لا يُنفَّذ أي كود من الرد: نقرأ ثلاثة نصوص فقط. */
    fun evaluate(releaseJson: String, currentCode: Long, repo: String): UpdateResult {
        val tag = field(releaseJson, "tag_name") ?: return UpdateResult.Unreadable("لا يوجد وسم إصدار")
        val code = versionCode(tag) ?: return UpdateResult.Unreadable("وسم غير مفهوم: $tag")
        if (code <= currentCode) return UpdateResult.UpToDate
        val apk = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"").find(releaseJson)?.groupValues?.get(1)?.replace("\\/", "/")
            ?.takeIf { it.startsWith("https://github.com/$repo/") }
        return UpdateResult.Available(tag, code, apk, "https://github.com/$repo/releases/tag/$tag")
    }

    fun validRepo(repo: String) = Regex("""[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}""").matches(repo)
    fun apiUrl(repo: String) = "https://api.github.com/repos/$repo/releases/latest"
}
