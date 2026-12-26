package com.dailyactive.ui.review

import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.YearReview
import com.dailyactive.domain.yearReview
import com.dailyactive.ui.theme.EnterEasing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything one story needs, computed once. */
data class ReviewData(val review: YearReview, val types: Map<String, ActivityType>, val settings: AppSettings)

/**
 * Snapshots history once when the story opens: if the slides were recomputed while playing (a
 * badge unlocking, a sync landing), slides could appear or vanish under the user's finger.
 */
class ReviewViewModel(graph: AppGraph, year: Int) : ViewModel() {
    private val _state = MutableStateFlow<ReviewData?>(null)
    val state: StateFlow<ReviewData?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val sessions = graph.sessions.all.first()
            val types = graph.types.all.first().associateBy { it.id }
            val settings = graph.settings.settings.first()
            val unlocks = graph.db.achievements().getAll().associate { it.id to it.unlockedAt }
            _state.value = withContext(Dispatchers.Default) {
                val review = yearReview(
                    year, sessions.map { it.session }, types, settings.activeDayMinutes,
                    photosBySession = sessions.associate { s -> s.session.id to s.photos.sortedBy { it.sortOrder }.map { it.path } },
                    badgeUnlocks = unlocks,
                )
                ReviewData(review, types, settings)
            }
        }
    }
}

/**
 * The clock a slide is drawn from: milliseconds since it appeared. Every slide is a pure function
 * of it, so holding to pause freezes the animation too, and a share renders the finished frame.
 */
@Immutable
class SlideTime(val ms: Long, private val speed: Float, private val frozen: Boolean = false) {
    private val still get() = speed == 0f || frozen

    /** 0→1 for a beat that starts [startMs] after the slide and lasts [durationMs]; 1 when motion is off. */
    fun at(startMs: Int, durationMs: Int, easing: Easing = EnterEasing): Float {
        if (still) return 1f
        val t = (ms - startMs * speed) / (durationMs * speed).coerceAtLeast(1f)
        return easing.transform(t.coerceIn(0f, 1f))
    }

    /** Seconds for ambient loops (flicker, orbit). Stands still at 0 when motion is off. */
    val ambient: Float get() = if (still) 0f else ms / 1000f / speed

    val motion: Boolean get() = !still
}
