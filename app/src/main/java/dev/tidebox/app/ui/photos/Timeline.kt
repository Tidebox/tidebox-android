package dev.tidebox.app.ui.photos

import dev.tidebox.app.data.api.FileItem
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One row of the photo timeline grid. */
sealed interface TimelineRow {
    val key: String
}

data class MonthRow(override val key: String, val label: String) : TimelineRow

/** A day: [ids] are its photos, so the whole day can be selected at once. */
data class DayRow(override val key: String, val label: String, val place: String?, val ids: List<String>) : TimelineRow

data class MediaRow(val item: FileItem) : TimelineRow {
    override val key: String get() = item.id
}

class Timeline(
    val rows: List<TimelineRow>,
    /** The month (and year) of each row, for the fast-scroll bubble. */
    val monthOfRow: List<String>,
    /** Media ids in display order (drag selection). */
    val mediaIds: List<String>,
) {
    val mediaIdSet: Set<String> = mediaIds.toHashSet()

    companion object {
        val Empty = Timeline(emptyList(), emptyList(), emptyList())
    }
}

/** Labels that depend on the language; filled from string resources. */
data class TimelineLabels(val today: String, val yesterday: String, val undated: String)

private fun String.capitalized(locale: Locale) = replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

/** Capture day of a photo in the phone's time zone (taken_at, else modified_at). */
fun FileItem.captureDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
    val iso = takenAt ?: modifiedAt ?: return null
    return runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDate() }.getOrNull()
}

/**
 * Groups media (newest first, as the server sends them) into months and days:
 * "Oggi", "Ieri", "lunedì 8 dicembre", "domenica 20 luglio 2025".
 */
fun buildTimeline(items: List<FileItem>, labels: TimelineLabels, locale: Locale = Locale.getDefault()): Timeline {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val monthFmt = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val dayThisYear = DateTimeFormatter.ofPattern("EEEE d MMMM", locale)
    // Same full weekday as this year's days, plus the year.
    val dayOtherYear = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale)
    val rows = ArrayList<TimelineRow>(items.size + items.size / 4 + 8)
    val months = ArrayList<String>(rows.size)
    val ids = ArrayList<String>(items.size)

    var lastMonth: YearMonth? = null
    var lastDay: LocalDate? = null
    var undatedStarted = false
    var dayStart = -1
    var dayIds = ArrayList<String>()
    var monthLabel = ""
    // Lazy grid keys must be unique, even for a list that is not strictly sorted.
    val seen = HashSet<String>()
    fun unique(key: String) = if (seen.add(key)) key else "$key-${rows.size}".also { seen.add(it) }

    fun closeDay() {
        if (dayStart >= 0) {
            val row = rows[dayStart] as DayRow
            rows[dayStart] = row.copy(ids = dayIds)
        }
    }

    for (item in items) {
        val date = item.captureDate(zone)
        if (date == null) {
            if (!undatedStarted) {
                closeDay()
                undatedStarted = true
                monthLabel = labels.undated
                rows += MonthRow(unique("m-undated"), labels.undated)
                months += monthLabel
                dayStart = rows.size
                dayIds = ArrayList()
                rows += DayRow(unique("d-undated"), labels.undated, null, emptyList())
                months += monthLabel
            }
        } else {
            val ym = YearMonth.from(date)
            if (ym != lastMonth) {
                lastMonth = ym
                monthLabel = ym.format(monthFmt).capitalized(locale)
                rows += MonthRow(unique("m-$ym"), monthLabel)
                months += monthLabel
            }
            if (date != lastDay) {
                closeDay()
                lastDay = date
                val label = when {
                    date == today -> labels.today
                    date == today.minusDays(1) -> labels.yesterday
                    date.year == today.year -> date.format(dayThisYear).capitalized(locale)
                    else -> date.format(dayOtherYear).capitalized(locale)
                }
                dayStart = rows.size
                dayIds = ArrayList()
                val place = item.place?.city ?: item.place?.country
                rows += DayRow(unique("d-$date"), label, place, emptyList())
                months += monthLabel
            } else if (dayStart >= 0) {
                // Name the day after the first photo that has a place.
                val row = rows[dayStart] as DayRow
                if (row.place == null) {
                    val place = item.place?.city ?: item.place?.country
                    if (place != null) rows[dayStart] = row.copy(place = place)
                }
            }
        }
        rows += MediaRow(item)
        months += monthLabel
        ids += item.id
        dayIds += item.id
    }
    closeDay()
    return Timeline(rows, months, ids)
}
