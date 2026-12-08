package makhzan.core

import kotlin.random.Random

/** رمز الجهاز يدخل في أرقام السندات لمنع التصادم بين الهواتف. بلا 0 O 1 I لسهولة القراءة. */
object DeviceCode {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    fun generate(random: Random = Random.Default): String = buildString { repeat(4) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
}
