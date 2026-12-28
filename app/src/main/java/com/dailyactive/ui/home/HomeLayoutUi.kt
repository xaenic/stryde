package com.dailyactive.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.HomeLayoutStore
import com.dailyactive.domain.HomeCard
import com.dailyactive.domain.HomeGroup
import com.dailyactive.domain.HomeLayout
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import androidx.compose.animation.core.tween
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

/** The saved Today layout, plus a way to change it. Starts at the default until DataStore answers. */
class HomeLayoutState internal constructor(val layout: HomeLayout, val update: (HomeLayout) -> Unit, val reset: () -> Unit)

@Composable
fun rememberHomeLayout(): HomeLayoutState {
    val context = LocalContext.current
    val store = remember(context) { HomeLayoutStore(context) }
    val layout by store.layout.collectAsStateWithLifecycle(HomeLayout.Default)
    val scope = rememberCoroutineScope()
    return HomeLayoutState(layout, { next -> scope.launch { store.save(next) } }, { scope.launch { store.reset() } })
}

@get:StringRes
val HomeGroup.label: Int get() = when (this) {
    HomeGroup.Shortcuts -> R.string.home_group_shortcuts
    HomeGroup.Today -> R.string.home_group_today
    HomeGroup.Goals -> R.string.home_group_goals
    HomeGroup.More -> R.string.home_group_more
}

@get:StringRes
val HomeCard.label: Int get() = when (this) {
    HomeCard.Intervals -> R.string.home_card_intervals
    HomeCard.Stretch -> R.string.home_card_stretch
    HomeCard.Quick -> R.string.home_card_quick
    HomeCard.Templates -> R.string.home_card_templates
    HomeCard.Timeline -> R.string.home_card_today
    HomeCard.Steps -> R.string.home_card_steps
    HomeCard.Readiness -> R.string.home_card_readiness
    HomeCard.Water -> R.string.home_card_water
    HomeCard.Sleep -> R.string.home_card_sleep
    HomeCard.Plan -> R.string.home_card_plan
    HomeCard.YearReview -> R.string.home_card_year_review
    HomeCard.Year -> R.string.home_card_year
    HomeCard.Level -> R.string.home_card_level
    HomeCard.Challenges -> R.string.home_card_challenges
    HomeCard.Achievements -> R.string.home_card_achievements
    HomeCard.OnThisDay -> R.string.home_card_on_this_day
    HomeCard.Weight -> R.string.home_card_weight
    HomeCard.Garage -> R.string.home_card_garage
    HomeCard.Tip -> R.string.home_card_tip
}

/** Eyebrow over a group of Today cards, with room above it so groups read as sections. */
@Composable
fun HomeGroupHeader(group: HomeGroup, modifier: Modifier = Modifier) {
    SectionHeader(stringResource(group.label), modifier = modifier.padding(top = 12.dp).slideUp("group-${group.name}"))
}

/** The low-key way into the sheet, at the bottom of Today. */
@Composable
fun CustomizeHomeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)
            .pressClickable(onClickLabel = stringResource(R.string.home_layout_customize), onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tune, null, tint = DA.text2, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.home_layout_customize), style = MaterialTheme.typography.labelLarge, color = DA.text2)
    }
}

/** Settings entry for the same sheet. */
@Composable
fun HomeLayoutSettingsEntry(modifier: Modifier = Modifier) {
    val state = rememberHomeLayout()
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    DACard(modifier.fillMaxWidth(), onClick = { open = true }) {
        SectionHeader(stringResource(R.string.settings_home_layout))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_home_layout_body), style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Rounded.Tune, stringResource(R.string.home_layout_customize), tint = DA.volt)
        }
    }
    if (open) CustomizeHomeSheet(state) { open = false }
}

/**
 * Bottom sheet that lists every optional card by group: a switch to show or hide it and arrows to
 * move it within its group. Changes save as they're made.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeHomeSheet(state: HomeLayoutState, onDismiss: () -> Unit) {
    val haptics = rememberHaptics()
    val speed = LocalSpeed.current
    val layout = state.layout
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DA.surface) {
        LazyColumn(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 24.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item("title") {
                Column(Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                    // Done sits by the title, so it's reachable without scrolling the whole list.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.home_layout_customize), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Button(
                            { haptics.confirm(); onDismiss() },
                            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.home_layout_done)) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.home_layout_customize_body), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                }
            }
            HomeGroup.entries.forEach { group ->
                item("h-${group.name}") {
                    Text(stringResource(group.label).uppercase(), style = Eyebrow, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                }
                items(layout.inGroup(group), key = { it.id }) { card ->
                    CardRow(
                        card, layout,
                        onMove = { by -> haptics.tick(); state.update(layout.move(card, by)) },
                        onToggle = { on -> haptics.toggle(on); state.update(layout.toggle(card, on)) },
                        // Rows slide to their new place; no fades.
                        modifier = Modifier.animateItem(
                            fadeInSpec = null, fadeOutSpec = null,
                            placementSpec = if (speed == 0f) null else tween(speed.ms(260), easing = MoveEasing),
                        ),
                    )
                }
            }
            item("note") {
                Text(
                    stringResource(R.string.home_layout_always_shown),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                    modifier = Modifier.padding(top = 16.dp, end = 8.dp),
                )
            }
            item("actions") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.Center) {
                    TextButton({ haptics.press(); state.reset() }, Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.home_layout_reset), color = DA.text2)
                    }
                }
            }
        }
    }
}

@Composable
private fun CardRow(card: HomeCard, layout: HomeLayout, onMove: (Int) -> Unit, onToggle: (Boolean) -> Unit, modifier: Modifier) {
    val name = stringResource(card.label)
    val shown = layout.isShown(card)
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name, style = MaterialTheme.typography.titleSmall,
            color = if (shown) DA.text else DA.muted,
            modifier = Modifier.weight(1f).padding(end = 8.dp).pop(shown),
        )
        val arrows = IconButtonDefaults.iconButtonColors(contentColor = DA.text2, disabledContentColor = DA.line)
        IconButton({ onMove(-1) }, enabled = layout.canMove(card, -1), colors = arrows) {
            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.home_layout_move_up, name))
        }
        IconButton({ onMove(1) }, enabled = layout.canMove(card, 1), colors = arrows) {
            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.home_layout_move_down, name))
        }
        Spacer(Modifier.width(4.dp))
        Switch(
            shown, onToggle,
            modifier = Modifier.pop(shown),
            colors = com.dailyactive.ui.theme.daSwitchColors(),
        )
    }
}
