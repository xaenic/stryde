package com.dailyactive.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.dailyactive.wear.R
import com.dailyactive.wear.data.WatchHome

@Composable
fun HomeScreen(home: WatchHome, ambient: Boolean, onStart: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!ambient) BezelRing(home.fraction, Modifier.fillMaxSize())
        Column(
            Modifier.padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val description = stringResource(R.string.streak_description, home.streak)
            Row(
                Modifier.scaleUp("home-streak").pop(home.streak).semantics { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_flame),
                    contentDescription = null,
                    tint = when {
                        ambient -> DA.ivory
                        home.streak > 0 && !home.atRisk -> DA.sunrise
                        home.streak > 0 -> DA.ember
                        else -> DA.muted
                    },
                    modifier = Modifier.size(28.dp),
                )
                Text(home.streak.toString(), style = WearText.hero, color = DA.text)
            }
            Text(
                stringResource(if (home.streak == 1) R.string.day_streak_one else R.string.day_streak),
                style = WearText.eyebrow,
                color = DA.text2,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.today_minutes, home.todayMinutes, home.goalMinutes),
                style = WearText.title,
                color = if (home.reached && !ambient) DA.volt else DA.text,
                modifier = Modifier.pop(home.reached),
            )
            Spacer(Modifier.height(6.dp))
            WeekDots(home.week, home.todayIndex, ambient = ambient)
            when {
                !home.synced -> Hint(stringResource(R.string.not_synced))
                home.stale -> Hint(stringResource(R.string.stale))
            }
            if (!ambient) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onStart,
                    modifier = Modifier.scaleUp("home-start").height(40.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    label = { Text(stringResource(R.string.start), style = WearText.title) },
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = WearText.body, color = DA.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
}
