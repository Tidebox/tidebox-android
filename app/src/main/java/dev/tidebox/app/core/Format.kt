package dev.tidebox.app.core

import android.content.Context
import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import android.text.format.DateUtils
import android.text.format.Formatter
import dev.tidebox.app.R
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

object Format {
    fun size(context: Context, bytes: Long?): String =
        if (bytes == null) "" else Formatter.formatFileSize(context, bytes)

    /** Parses the API's ISO 8601 times to epoch milliseconds. */
    fun parseMillis(iso: String?): Long? = iso?.let {
        runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
    }

    /** "5 min ago" style for recent times, else a medium date; "Just now" below a minute. */
    fun relative(context: Context, iso: String?): String = parseMillis(iso)?.let { relativeMillis(it, context) } ?: ""

    /** Like [relative] for callers without a Context: below a minute it says the platform's "Now". */
    fun relative(iso: String?): String = parseMillis(iso)?.let { relativeMillis(it, null) } ?: ""

    /**
     * "5 min ago" style for [ms], never "0 minutes ago": below a minute it is
     * "Just now" (the platform's "Now" when there is no [context]).
     */
    fun relativeMillis(ms: Long, context: Context?): String {
        val now = System.currentTimeMillis()
        if (abs(now - ms) < DateUtils.MINUTE_IN_MILLIS) {
            return context?.getString(R.string.time_just_now)
                ?: RelativeDateTimeFormatter.getInstance(
                    ULocale.getDefault(),
                    null,
                    RelativeDateTimeFormatter.Style.LONG,
                    DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE,
                ).format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        }
        return DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }

    fun dateTime(iso: String?): String {
        val t = iso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() } ?: return ""
        return t.atZoneSameInstant(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    }

    fun dateTimeMillis(ms: Long): String =
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
}
