package net.yukh.twinbox.data

/**
 * Версии приложения: ГГ.ММ.ДД.N — дата сборки без лидирующих нулей + номер
 * сборки за этот день. versionCode = (ГГ*10000 + ММ*100 + ДД) * 100000 + N,
 * монотонен по датам и укладывается в размерность для ближайших десятков лет.
 */
object Version {
    fun code(yy: Int, mm: Int, dd: Int, n: Int): Long = (yy * 10_000L + mm * 100L + dd) * 100_000L + n

    /** v26.10.26.755 / 26.10.26.755 → versionCode; мусор/пусто → 0 */
    fun codeOfTag(tag: String): Long {
        val clean = tag.trim().removePrefix("app-").removePrefix("v")
        val head = clean.substringBefore('-').substringBefore(' ')
        val nums = head.split('.').take(4).mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        if (nums.size < 3) return 0
        return code(nums[0], nums[1], nums[2], nums.getOrElse(3) { 0 })
    }

    fun nameOfTag(tag: String): String = tag.trim().removePrefix("app-").removePrefix("v")
}
