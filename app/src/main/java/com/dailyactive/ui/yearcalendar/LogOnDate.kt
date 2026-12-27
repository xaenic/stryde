package com.dailyactive.ui.yearcalendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import com.dailyactive.domain.logStartForDate
import com.dailyactive.ui.log.LogSessionScreen
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The normal log form, dated [epochDay] (opened from a calendar day). A future day falls back to now. */
@Composable
fun LogOnDateScreen(nav: Nav, epochDay: Long) {
    val startAt = rememberSaveable(epochDay) {
        logStartForDate(LocalDate.ofEpochDay(epochDay), LocalDateTime.now(), ZoneId.systemDefault()) ?: System.currentTimeMillis()
    }
    LogSessionScreen(nav, Routes.LogSession(), prefill = Routes.LogPrefill(startAt = startAt))
}
