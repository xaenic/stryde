package com.dailyactive.ui.achievements

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.goals.gameState
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Home's entry to the badge grid: the latest unlock and how many are earned. */
@Composable
fun AchievementsEntryCard(nav: Nav, modifier: Modifier = Modifier) {
    val game = gameState()
    val latest = game.latestUnlock
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Achievements) }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (latest != null) {
                Medallion(badgeIcon(latest.achievement.icon), MedalStyles.forTier(latest.achievement.tier), size = 58.dp, modifier = Modifier.pop(latest.achievement.id))
            } else {
                Medallion(Icons.Rounded.EmojiEvents, MedalStyles.locked, size = 58.dp, locked = true)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ach_eyebrow), style = Eyebrow)
                Text(pluralStringResource(R.plurals.ach_of_badges, game.achievements.size, game.unlockedCount, game.achievements.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.pop(game.unlockedCount))
                val line = latest?.let {
                    val date = Instant.ofEpochMilli(it.unlockedAt!!).atZone(ZoneId.systemDefault()).toLocalDate()
                    stringResource(R.string.ach_latest, it.achievement.title, date.format(com.dailyactive.ui.i18n.localDate("d MMM")))
                } ?: stringResource(R.string.ach_card_empty)
                Text(line, style = MaterialTheme.typography.bodySmall, color = DA.muted, maxLines = 1)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}
