package net.yukh.twinbox.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

// EXIF uses colons in the date, while device and cloud picks use ISO dates.
// Treat missing time as unknown in the caption and as start of day for ordering.
internal data class PhotoStamp(val date: LocalDate, val time: LocalTime?) {
    fun millis() = date.atTime(time ?: LocalTime.MIDNIGHT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun display(locale: Locale): String {
        val pattern = when (locale.language) {
            "ru" -> "d MMMM uuuu"
            "zh" -> "uuuu年M月d日"
            else -> "MMMM d, uuuu"
        }
        val label = date.format(DateTimeFormatter.ofPattern(pattern, locale))
        val clock = time?.format(DateTimeFormatter.ofPattern("HH:mm:ss", locale)) ?: return label
        return if (locale.language == "zh") "$label $clock" else "$label, $clock"
    }
}

internal fun photoStamp(raw: String?): PhotoStamp? {
    val value = raw?.trim() ?: return null
    val date = try {
        LocalDate.parse(value.take(10).replace(':', '-'))
    } catch (_: DateTimeParseException) {
        return null
    }
    if (date.year <= 0) return null
    val time = value.drop(10).trim().removePrefix("T").takeIf { it.isNotBlank() }?.let {
        try { LocalTime.parse(it) } catch (_: DateTimeParseException) { null }
    }
    return PhotoStamp(date, time)
}
