package io.github.leonhardweiler.diffusion.data

import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.timeFormatOf
import java.time.Duration
import java.time.LocalTime
import java.util.Locale

enum class OnDayBefore(val time: LocalTime?) {
    OFF(null),
    MORNING(LocalTime.of(9, 0)),
    NOON(LocalTime.of(12, 0)),
    EVENING(LocalTime.of(18, 0)),
    NIGHT(LocalTime.of(21, 0));

    override fun toString(): String = time?.let(timeFormatOf(MyApp.appModule.context, Locale.getDefault())::format)
        ?: MyApp.appModule.uiHelper.getString(R.string.off)
}

enum class Before(val duration: Duration?) {
    OFF(null),
    QUARTER(Duration.ofMinutes(15)),
    HALF(Duration.ofMinutes(30)),
    HOUR(Duration.ofHours(1)),
    HOURS(Duration.ofHours(2));

    override fun toString(): String {
        val resource = when (this) {
            OFF -> R.string.off
            QUARTER -> R.string.minutes_before_15
            HALF -> R.string.minutes_before_30
            HOUR -> R.string.hour_before
            HOURS -> R.string.hours_before_2
        }
        return MyApp.appModule.uiHelper.getString(resource)
    }
}
