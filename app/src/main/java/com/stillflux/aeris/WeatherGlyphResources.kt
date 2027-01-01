package com.stillflux.aeris

/** One vector glyph library shared by the dashboard, forecast rows and widgets. */
internal fun weatherGlyphResource(condition: Condition?, dark: Boolean): Int =
    when (condition) {
        Condition.SUN -> R.drawable.aw_sun
        Condition.MOSTLY_CLEAR, Condition.PARTLY ->
            if (dark) R.drawable.aw_partly_dark else R.drawable.aw_partly
        Condition.MOON -> if (dark) R.drawable.aw_moon_dark else R.drawable.aw_moon
        Condition.PARTLY_NIGHT ->
            if (dark) R.drawable.aw_partly_night_dark else R.drawable.aw_partly_night
        Condition.CLOUD -> if (dark) R.drawable.aw_cloud_dark else R.drawable.aw_cloud
        Condition.FOG -> if (dark) R.drawable.aw_fog_dark else R.drawable.aw_fog
        Condition.DRIZZLE -> if (dark) R.drawable.aw_drizzle_dark else R.drawable.aw_drizzle
        Condition.RAIN -> if (dark) R.drawable.aw_rain_dark else R.drawable.aw_rain
        Condition.FREEZING_RAIN ->
            if (dark) R.drawable.aw_freezing_rain_dark else R.drawable.aw_freezing_rain
        Condition.SNOW -> if (dark) R.drawable.aw_snow_dark else R.drawable.aw_snow
        Condition.THUNDER -> if (dark) R.drawable.aw_storm_dark else R.drawable.aw_storm
        Condition.UNKNOWN, null ->
            if (dark) R.drawable.aw_unavailable_dark else R.drawable.aw_unavailable
    }
