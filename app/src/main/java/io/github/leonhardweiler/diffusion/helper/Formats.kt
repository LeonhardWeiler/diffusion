package io.github.leonhardweiler.diffusion.helper

import android.content.Context
import android.text.format.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

fun dateFormatOf(skeleton: String, locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

fun timeFormatOf(context: Context, locale: Locale): DateTimeFormatter =
    dateFormatOf(if (DateFormat.is24HourFormat(context)) "Hm" else "hm", locale)
