package com.localdiary.android

import com.localdiary.android.data.AnnualDate
import java.time.LocalDate
import java.time.MonthDay
import kotlin.math.abs

// Month lengths for lunar years 1901..2100, from System.Globalization.ChineseLunisolarCalendar.
// Bit i is 1 for a 30-day month at chronological index i. Bits 13+ hold GetLeapMonth()
// (one-based including the intercalary month, or 0). Use the same new years as the holidays.
private val lunarMonths = intArrayOf(
    0x00752, 0x00ea5, 0x0d64a, 0x0064b, 0x00a9b, 0x0b556, 0x0056a, 0x00b59, 0x07752, 0x00752,
    0x0fb25, 0x00b25, 0x00a4b, 0x0d4ab, 0x002ad, 0x0056b, 0x06b69, 0x00da9, 0x11d92, 0x00e92,
    0x00d25, 0x0da4d, 0x00a56, 0x002b6, 0x0b5b5, 0x006d4, 0x00ea9, 0x07e92, 0x00e92, 0x0ed26,
    0x0052b, 0x00a57, 0x0d2b6, 0x00b5a, 0x006d4, 0x08ec9, 0x00749, 0x11693, 0x00a93, 0x0052b,
    0x0ea5b, 0x00aad, 0x0056a, 0x0bb55, 0x00ba4, 0x00b49, 0x07a93, 0x00a95, 0x1152d, 0x00536,
    0x00aad, 0x0d5aa, 0x005b2, 0x00da5, 0x09d4a, 0x00d4a, 0x12a95, 0x00a97, 0x00556, 0x0eab5,
    0x00ad5, 0x006d2, 0x0aea5, 0x00ea5, 0x0064a, 0x08c97, 0x00a9b, 0x1155a, 0x0056a, 0x00b69,
    0x0d752, 0x00b52, 0x00b25, 0x0b64b, 0x00a4b, 0x134ab, 0x002ad, 0x0056d, 0x0eb69, 0x00da9,
    0x00d92, 0x0bd25, 0x00d25, 0x17a4d, 0x00a56, 0x002b6, 0x0e5b5, 0x006d5, 0x00ea9, 0x0de92,
    0x00e92, 0x00d26, 0x08a56, 0x00a57, 0x134d6, 0x0035a, 0x006d5, 0x0d6c9, 0x00749, 0x00693,
    0x0b52b, 0x0052b, 0x00a5b, 0x0755a, 0x0056a, 0x11b55, 0x00ba4, 0x00b49, 0x0da93, 0x00a95,
    0x0052d, 0x0aaad, 0x00ab5, 0x155aa, 0x005d2, 0x00da5, 0x0fd4a, 0x00d4a, 0x00c95, 0x0b52e,
    0x00556, 0x00ab5, 0x075b2, 0x006d2, 0x0eea5, 0x00725, 0x0064b, 0x0cc97, 0x00cab, 0x0055a,
    0x08ad6, 0x00b69, 0x19752, 0x00b52, 0x00b25, 0x0fa4b, 0x00a4b, 0x004ab, 0x0c55b, 0x005ad,
    0x00b6a, 0x07b52, 0x00d92, 0x11d25, 0x00d25, 0x00a55, 0x0d4ad, 0x004b6, 0x005b5, 0x08daa,
    0x00ec9, 0x13e92, 0x00e92, 0x00d26, 0x0ea56, 0x00a57, 0x004d6, 0x0a6d5, 0x00755, 0x00749,
    0x08e93, 0x00693, 0x1152b, 0x0052b, 0x00a5b, 0x0d55a, 0x0056a, 0x00b65, 0x0b74a, 0x00b4a,
    0x13a95, 0x00a95, 0x0052d, 0x0eaad, 0x00ab5, 0x005aa, 0x0aba5, 0x00da5, 0x00d4a, 0x09c95,
    0x00c96, 0x1194e, 0x00556, 0x00ab5, 0x0d5b2, 0x006d2, 0x00ea5, 0x0ae4a, 0x0068b, 0x12c97,
    0x004ab, 0x0055b, 0x0ead6, 0x00b6a, 0x00752, 0x0b725, 0x00b45, 0x00a8b, 0x0749b, 0x004ab,
)

private val monthNames = listOf("正月","二月","三月","四月","五月","六月","七月","八月","九月","十月","冬月","腊月")
internal fun lunarMonthText(month: Int) = monthNames[month-1]
internal fun lunarDayText(day: Int): String = when (day) {
    10 -> "初十"
    20 -> "二十"
    30 -> "三十"
    else -> listOf("初","十","廿")[day/10] + "〇一二三四五六七八九"[day%10]
}

// Preserve existing MMDD values. Negative MMDD identifies a lunar birthday in the person row.
internal data class AnnualDay(val month: Int, val day: Int, val lunar: Boolean) {
    init {
        if (lunar) require(month in 1..12 && day in 1..30) else MonthDay.of(month,day)
    }
    val key get() = (month*100 + day) * if (lunar) -1 else 1
    val label get() = if (lunar) "农历 " + lunarMonthText(month) + lunarDayText(day) else "${month}月${day}日"
    fun annual() = AnnualDate(birthdayId,"我的生日",month,day,lunar=lunar)

    fun nextLabel(today: LocalDate): String? = nextAfter(today.minusDays(1))?.let {
        if (it == today) "就是今天" else "下次 · ${it.year}年${it.monthValue}月${it.dayOfMonth}日"
    }

    fun inYear(year: Int): LocalDate? {
        if (!lunar) return MonthDay.of(month,day).takeIf { it.isValidYear(year) }?.atYear(year)
        val bits = lunarMonths.getOrNull(year-1901) ?: return null
        val leap = bits ushr 13
        // Celebrate once in the regular month. A short month ends on the 29th.
        val index = month - 1 + if (leap in 1..month) 1 else 0
        val start = 29*index + Integer.bitCount(bits and ((1 shl index)-1))
        val length = 29 + ((bits ushr index) and 1)
        return lunarNewYear(year).plusDays((start + minOf(day,length) - 1).toLong())
    }

    fun matches(date: LocalDate): Boolean = inYear(date.year) == date ||
        (lunar && date.monthValue <= 2 && inYear(date.year-1) == date)

    fun occurrences(first: LocalDate, last: LocalDate): List<LocalDate> {
        val startYear = if (lunar) first.year-1 else first.year
        return (startYear..last.year).mapNotNull { year -> inYear(year)?.takeIf { it in first..last } }
    }

    fun nextAfter(date: LocalDate): LocalDate? {
        // Start in the preceding lunar year for birthdays in winter. Gregorian leap
        // birthdays can be eight years apart around a non-leap century.
        val first = if (lunar) maxOf(1901,date.year-1) else date.year
        val last = if (lunar) minOf(2100,date.year+1) else minOf(LocalDate.MAX.year,date.year+8)
        return (first..last).firstNotNullOfOrNull { year -> inYear(year)?.takeIf { it > date } }
    }

    companion object {
        fun fromKey(key: Int) = AnnualDay(abs(key/100),abs(key%100),key<0)
    }
}

internal fun AnnualDate.asAnnualDay() = AnnualDay(month,day,lunar)
internal fun birthdayText(key:Int) = AnnualDay.fromKey(key).label
internal fun LocalDate.isBirthday(key:Int?) = key != null &&
    (if (key>0) birthdayKey == key else AnnualDay.fromKey(key).matches(this))
