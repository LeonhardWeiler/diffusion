package io.github.leonhardweiler.diffusion.helper

import android.content.Context
import android.text.format.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/** English like all texts, with the order and the first day of the week of the region. */
fun appLocale(): Locale = Locale.Builder().setLanguage("en").setRegion(Locale.getDefault().country).build()

fun dateFormatOf(skeleton: String): DateTimeFormatter {
    val locale = appLocale()

    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}

fun timeFormatOf(context: Context): DateTimeFormatter =
    dateFormatOf(if (DateFormat.is24HourFormat(context)) "Hm" else "hm")
