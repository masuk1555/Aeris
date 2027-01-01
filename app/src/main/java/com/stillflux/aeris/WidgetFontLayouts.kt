package com.stillflux.aeris

// Text sizes mirror the original widget XML layouts. Keep both in sync.
internal data class WidgetLabelSpec(val sp: Int, val bold: Boolean)

internal object WidgetFontLayouts {
    fun layoutId(original: Int): Int = when (original) {
        R.layout.aeris_widget_compact -> R.layout.aeris_widget_compact_font
        R.layout.aeris_widget_compact_tall -> R.layout.aeris_widget_compact_tall_font
        R.layout.aeris_widget_daily_7 -> R.layout.aeris_widget_daily_7_font
        R.layout.aeris_widget_daily_7_compact -> R.layout.aeris_widget_daily_7_compact_font
        R.layout.aeris_widget_daily_7_short -> R.layout.aeris_widget_daily_7_short_font
        R.layout.aeris_widget_full_roomy -> R.layout.aeris_widget_full_roomy_font
        R.layout.aeris_widget_full_tall -> R.layout.aeris_widget_full_tall_font
        R.layout.aeris_widget_wide -> R.layout.aeris_widget_wide_font
        R.layout.aeris_widget_wide_roomy -> R.layout.aeris_widget_wide_roomy_font
        R.layout.aeris_widget_wide_tall -> R.layout.aeris_widget_wide_tall_font
        else -> error("Unknown widget layout $original")
    }

    fun spec(original: Int, id: Int): WidgetLabelSpec = when (original) {
        R.layout.aeris_widget_compact -> when (id) {
            R.id.aw_range -> WidgetLabelSpec(13, false)
            R.id.aw_status -> WidgetLabelSpec(10, false)
            R.id.aw_city -> WidgetLabelSpec(16, true)
            R.id.aw_temp -> WidgetLabelSpec(38, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_compact_tall -> when (id) {
            R.id.aw_description -> WidgetLabelSpec(15, false)
            R.id.aw_range -> WidgetLabelSpec(14, false)
            R.id.aw_status -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(19, true)
            R.id.aw_temp -> WidgetLabelSpec(56, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_daily_7 -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(20, true)
            R.id.aw_daily_title, R.id.aw_daily_low1, R.id.aw_daily_low2, R.id.aw_daily_low3, R.id.aw_daily_low4, R.id.aw_daily_low5, R.id.aw_daily_low6, R.id.aw_daily_low7 -> WidgetLabelSpec(15, false)
            R.id.aw_daily_rain_label, R.id.aw_daily_low_label, R.id.aw_daily_high_label -> WidgetLabelSpec(11, false)
            R.id.aw_daily_day1 -> WidgetLabelSpec(14, true)
            R.id.aw_daily_rain1, R.id.aw_daily_rain2, R.id.aw_daily_rain3, R.id.aw_daily_rain4, R.id.aw_daily_rain5, R.id.aw_daily_rain6, R.id.aw_daily_rain7 -> WidgetLabelSpec(13, false)
            R.id.aw_daily_high1, R.id.aw_daily_high2, R.id.aw_daily_high3, R.id.aw_daily_high4, R.id.aw_daily_high5, R.id.aw_daily_high6, R.id.aw_daily_high7 -> WidgetLabelSpec(15, true)
            R.id.aw_daily_day2, R.id.aw_daily_day3, R.id.aw_daily_day4, R.id.aw_daily_day5, R.id.aw_daily_day6, R.id.aw_daily_day7 -> WidgetLabelSpec(14, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_daily_7_compact -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(20, true)
            R.id.aw_daily_title, R.id.aw_daily_low1, R.id.aw_daily_low2, R.id.aw_daily_low3, R.id.aw_daily_low4, R.id.aw_daily_low5, R.id.aw_daily_low6, R.id.aw_daily_low7 -> WidgetLabelSpec(15, false)
            R.id.aw_daily_rain_label, R.id.aw_daily_low_label, R.id.aw_daily_high_label -> WidgetLabelSpec(11, false)
            R.id.aw_daily_day1 -> WidgetLabelSpec(14, true)
            R.id.aw_daily_rain1, R.id.aw_daily_rain2, R.id.aw_daily_rain3, R.id.aw_daily_rain4, R.id.aw_daily_rain5, R.id.aw_daily_rain6, R.id.aw_daily_rain7 -> WidgetLabelSpec(13, false)
            R.id.aw_daily_high1, R.id.aw_daily_high2, R.id.aw_daily_high3, R.id.aw_daily_high4, R.id.aw_daily_high5, R.id.aw_daily_high6, R.id.aw_daily_high7 -> WidgetLabelSpec(15, true)
            R.id.aw_daily_day2, R.id.aw_daily_day3, R.id.aw_daily_day4, R.id.aw_daily_day5, R.id.aw_daily_day6, R.id.aw_daily_day7 -> WidgetLabelSpec(14, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_daily_7_short -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(11, false)
            R.id.aw_city -> WidgetLabelSpec(16, true)
            R.id.aw_daily_title, R.id.aw_daily_low1, R.id.aw_daily_day2, R.id.aw_daily_low2, R.id.aw_daily_day3, R.id.aw_daily_low3, R.id.aw_daily_day4, R.id.aw_daily_low4, R.id.aw_daily_day5, R.id.aw_daily_low5, R.id.aw_daily_day6, R.id.aw_daily_low6, R.id.aw_daily_day7, R.id.aw_daily_low7 -> WidgetLabelSpec(12, false)
            R.id.aw_daily_day1 -> WidgetLabelSpec(12, true)
            R.id.aw_daily_high1, R.id.aw_daily_high2, R.id.aw_daily_high3, R.id.aw_daily_high4, R.id.aw_daily_high5, R.id.aw_daily_high6, R.id.aw_daily_high7 -> WidgetLabelSpec(14, true)
            R.id.aw_daily_rain1, R.id.aw_daily_rain2, R.id.aw_daily_rain3, R.id.aw_daily_rain4, R.id.aw_daily_rain5, R.id.aw_daily_rain6, R.id.aw_daily_rain7 -> WidgetLabelSpec(10, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_full_roomy -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(19, true)
            R.id.aw_temp -> WidgetLabelSpec(50, false)
            R.id.aw_description -> WidgetLabelSpec(15, true)
            R.id.aw_range, R.id.aw_time1, R.id.aw_time2, R.id.aw_time3, R.id.aw_time4, R.id.aw_time5 -> WidgetLabelSpec(14, false)
            R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3, R.id.aw_hour4, R.id.aw_hour5 -> WidgetLabelSpec(16, true)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_full_tall -> when (id) {
            R.id.aw_status, R.id.aw_time1, R.id.aw_time2, R.id.aw_time3, R.id.aw_time4, R.id.aw_time5 -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(19, true)
            R.id.aw_temp -> WidgetLabelSpec(44, false)
            R.id.aw_description, R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3, R.id.aw_hour4, R.id.aw_hour5 -> WidgetLabelSpec(14, true)
            R.id.aw_range -> WidgetLabelSpec(14, false)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_wide -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(10, false)
            R.id.aw_city -> WidgetLabelSpec(16, true)
            R.id.aw_range -> WidgetLabelSpec(13, false)
            R.id.aw_temp -> WidgetLabelSpec(34, false)
            R.id.aw_time1, R.id.aw_time2, R.id.aw_time3 -> WidgetLabelSpec(11, false)
            R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3 -> WidgetLabelSpec(14, true)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_wide_roomy -> when (id) {
            R.id.aw_status -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(19, true)
            R.id.aw_temp -> WidgetLabelSpec(50, false)
            R.id.aw_description -> WidgetLabelSpec(15, true)
            R.id.aw_range, R.id.aw_time1, R.id.aw_time2, R.id.aw_time3, R.id.aw_time4 -> WidgetLabelSpec(14, false)
            R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3, R.id.aw_hour4 -> WidgetLabelSpec(16, true)
            else -> error("Unknown widget text view $id")
        }
        R.layout.aeris_widget_wide_tall -> when (id) {
            R.id.aw_status, R.id.aw_time1, R.id.aw_time2, R.id.aw_time3, R.id.aw_time4 -> WidgetLabelSpec(12, false)
            R.id.aw_city -> WidgetLabelSpec(19, true)
            R.id.aw_temp -> WidgetLabelSpec(44, false)
            R.id.aw_description, R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3, R.id.aw_hour4 -> WidgetLabelSpec(14, true)
            R.id.aw_range -> WidgetLabelSpec(14, false)
            else -> error("Unknown widget text view $id")
        }
        else -> error("Unknown widget layout $original")
    }
}
