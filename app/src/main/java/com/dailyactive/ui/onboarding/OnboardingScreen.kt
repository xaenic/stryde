package com.dailyactive.ui.onboarding

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.GoalStep
import com.dailyactive.domain.OnboardingGoals
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.overshoot
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.Haptics
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the four pages collect; written to settings and activity types when the user finishes. */
class OnboardingDraft(name: String, picked: Set<String>, activeDayMinutes: Int, weeklyDays: Int, yearDays: Int) {
    var name by mutableStateOf(name)
    var picked by mutableStateOf(picked)
    var activeDayMinutes by mutableStateOf(activeDayMinutes)
    var weeklyDays by mutableStateOf(weeklyDays)
    var yearDays by mutableStateOf(yearDays)
}

private const val PAGES = 4

/** 0→1 over [start, start + length] of [t], eased. */
private fun seg(t: Float, start: Float, length: Float, easing: Easing = LinearEasing) =
    easing.transform(((t - start) / length).coerceIn(0f, 1f))

/**
 * Four pages over a parallax landscape: welcome, name, activities, goals. [introPlaying] holds the
 * welcome animation until the splash has handed off, so the mark moves on from where the splash left it.
 */
@Composable
fun OnboardingScreen(
    draft: OnboardingDraft,
    types: List<ActivityType>,
    goalYear: Int,
    introPlaying: Boolean,
    fromSplash: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val speed = LocalSpeed.current
    val pager = rememberPagerState { PAGES }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    // The welcome clock: 0→1 once the splash is gone.
    val welcome = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(introPlaying) {
        if (introPlaying) return@LaunchedEffect
        if (speed == 0f) welcome.snapTo(1f) else welcome.animateTo(1f, tween(speed.ms(1400), easing = LinearEasing))
    }

    fun go(page: Int) = scope.launch {
        if (speed == 0f) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = tween(speed.ms(520), easing = MoveEasing))
    }

    LaunchedEffect(pager.currentPage) {
        if (pager.currentPage != 1) {
            focus.clearFocus()
            keyboard?.hide()
        }
    }
    BackHandler(enabled = pager.currentPage > 0) { go(pager.currentPage - 1) }

    val last = pager.currentPage == PAGES - 1
    val canGoOn = pager.currentPage != 2 || draft.picked.isNotEmpty()

    Box(
        modifier.fillMaxSize()
            // Opaque from the first frame: the landscape rises into place, and nothing may show behind it.
            .background(DA.bg)
            // Swallow taps so nothing underneath reacts while onboarding is up.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // The landscape rises into place instead of fading in.
        OnboardingBackdrop(pager, Modifier.fillMaxSize().graphicsLayer {
            translationY = (1f - seg(welcome.value, 0f, 0.45f, EnterEasing)) * size.height * 0.6f
        })
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                if (!last) TextButton(
                    { haptics.tick(); go(PAGES - 1) },
                    modifier = Modifier.graphicsLayer {
                        val t = seg(welcome.value, 0.7f, 0.3f, EnterEasing)
                        scaleX = t
                        scaleY = t
                    },
                ) { Text(stringResource(R.string.action_skip), color = DA.text2) }
            }
            HorizontalPager(
                pager, Modifier.weight(1f).fillMaxWidth(),
                beyondViewportPageCount = 1,
                // One page per swipe, however hard the fling, and no swiping past activities until one is picked.
                flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = PagerSnapDistance.atMost(1)),
                userScrollEnabled = canGoOn,
            ) { page ->
                Column(
                    Modifier.fillMaxSize().graphicsLayer { pageMotion(pager, page) }.padding(horizontal = 28.dp),
                ) {
                    when (page) {
                        0 -> WelcomePage(goalYear, { welcome.value }, fromSplash)
                        1 -> NamePage(draft, active = pager.currentPage == 1) { go(2) }
                        2 -> ActivitiesPage(draft, types, haptics)
                        else -> GoalsPage(draft, goalYear, haptics)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)
                    .graphicsLayer {
                        // Rises from below the screen edge.
                        val t = seg(welcome.value, 0.65f, 0.35f, EnterEasing)
                        translationY = (1f - t) * (size.height + 24.dp.toPx())
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PageIndicator(pager)
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        { haptics.tick(); go(pager.currentPage - 1) },
                        enabled = pager.currentPage > 0,
                        modifier = Modifier.graphicsLayer {
                            val t = pager.position().coerceIn(0f, 1f)
                            scaleX = t
                            scaleY = t
                        },
                    ) { Text(stringResource(R.string.action_back), color = DA.text2) }
                    Spacer(Modifier.weight(1f))
                    Button(
                        {
                            if (last) {
                                haptics.confirm()
                                onFinish()
                            } else {
                                haptics.tick()
                                go(pager.currentPage + 1)
                            }
                        },
                        enabled = canGoOn,
                        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                        modifier = Modifier.height(54.dp),
                    ) {
                        val label = when (pager.currentPage) {
                            0 -> stringResource(R.string.onb_get_started)
                            PAGES - 1 -> stringResource(R.string.onb_start_moving)
                            else -> stringResource(R.string.action_next)
                        }
                        // Clipped, so the old label rolls out of the button instead of fading.
                        AnimatedContent(label, Modifier.clipToBounds(), transitionSpec = { labelSwap(speed) }, label = "next") {
                            Text(it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun labelSwap(speed: Float): ContentTransform =
    if (speed == 0f) EnterTransition.None togetherWith ExitTransition.None
    else slideInVertically(tween(speed.ms(260), easing = EnterEasing)) { it } togetherWith
        slideOutVertically(tween(speed.ms(220), easing = MoveEasing)) { -it }

/**
 * Page content runs a little ahead of the swipe (and shrinks slightly), so content and landscape move
 * at different speeds. It moves away from its neighbour, never over it, so nothing needs to fade.
 */
private fun GraphicsLayerScope.pageMotion(pager: PagerState, page: Int) {
    val offset = pager.position() - page
    val d = abs(offset).coerceIn(0f, 1f)
    translationX = -offset * size.width * 0.25f
    val s = 1f - d * 0.06f
    scaleX = s
    scaleY = s
}

// ---- 1: welcome -----------------------------------------------------------------------------------

private val MarkSize = 168.dp

@Composable
private fun ColumnScope.WelcomePage(goalYear: Int, clock: () -> Float, fromSplash: Boolean) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    var center by remember { mutableStateOf<Offset?>(null) }
    Spacer(Modifier.weight(0.6f))
    Canvas(
        Modifier.size(MarkSize).align(Alignment.CenterHorizontally)
            .onGloballyPositioned { center = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
            .graphicsLayer {
                val t = clock()
                val move = seg(t, 0f, 0.55f, MoveEasing)
                val c = center
                if (fromSplash && c != null) {
                    // Start exactly where the splash ends: screen centre, lifted 46 dp, at 288 dp × 1.12.
                    val splashCenter = Offset(window.width / 2f, window.height / 2f - with(density) { 46.dp.toPx() })
                    val startScale = 288f * 1.12f / MarkSize.value
                    val s = startScale + (1f - startScale) * move
                    scaleX = s
                    scaleY = s
                    translationX = (splashCenter.x - c.x) * (1f - move)
                    translationY = (splashCenter.y - c.y) * (1f - move)
                } else {
                    val s = overshoot(1.6f).transform(seg(t, 0f, 0.45f))
                    scaleX = s
                    scaleY = s
                }
            },
    ) {
        val t = clock()
        val unit = size.width / 108f
        scale(unit, unit, Offset.Zero) {
            drawMark(shine = seg(t, 0.35f, 0.55f, MoveEasing), glow = seg(t, 0.3f, 0.4f))
        }
    }
    Spacer(Modifier.height(36.dp))
    Text(
        stringResource(R.string.onb_welcome), style = Eyebrow, color = DA.volt,
        modifier = Modifier.align(Alignment.CenterHorizontally).rise(clock, 0.40f),
    )
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.onb_be_active_in, goalYear), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().rise(clock, 0.46f),
    )
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(R.string.onb_welcome_body),
        style = MaterialTheme.typography.bodyLarge, color = DA.text2, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().rise(clock, 0.54f),
    )
    Spacer(Modifier.weight(1f))
}

/** Rises into view from behind its own bottom edge over a slice of the welcome clock (a mask, not a fade). */
private fun Modifier.rise(clock: () -> Float, start: Float) = clipToBounds().graphicsLayer {
    val p = seg(clock(), start, 0.35f, EnterEasing)
    translationY = (1f - p) * size.height
}

// ---- 2: name ----------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.NamePage(draft: OnboardingDraft, active: Boolean, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } }
    Spacer(Modifier.weight(0.5f))
    PageTitle(stringResource(R.string.onb_step1), stringResource(R.string.onb_name_title), stringResource(R.string.onb_name_body))
    Spacer(Modifier.height(28.dp))
    OutlinedTextField(
        draft.name, { draft.name = it.take(40) },
        placeholder = { Text(stringResource(R.string.settings_your_name), color = DA.muted) },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = DA.volt, unfocusedBorderColor = DA.line, cursorColor = DA.volt,
            focusedContainerColor = DA.surface.copy(alpha = 0.8f), unfocusedContainerColor = DA.surface.copy(alpha = 0.8f),
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    Spacer(Modifier.height(12.dp))
    val hello = draft.name.trim().takeIf { it.isNotEmpty() }?.let { stringResource(R.string.onb_nice_to_meet_you, it) } ?: stringResource(R.string.onb_can_skip)
    Text(hello, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
    Spacer(Modifier.weight(1f))
}

@Composable
private fun PageTitle(eyebrow: String, title: String, body: String) {
    Text(eyebrow.uppercase(), style = Eyebrow, color = DA.volt)
    Spacer(Modifier.height(6.dp))
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
}

// ---- 3: activities ------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.ActivitiesPage(draft: OnboardingDraft, types: List<ActivityType>, haptics: Haptics) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(8.dp))
        PageTitle(stringResource(R.string.onb_step2), stringResource(R.string.onb_types_title), stringResource(R.string.onb_types_body))
        Spacer(Modifier.height(20.dp))
        types.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { type ->
                    val on = type.id in draft.picked
                    ActivityTile(type, on, Modifier.weight(1f)) {
                        draft.picked = if (on) draft.picked - type.id else draft.picked + type.id
                        haptics.toggle(!on)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
        }
        if (draft.picked.isEmpty()) Text(stringResource(R.string.onb_pick_one), style = MaterialTheme.typography.bodySmall, color = DA.sunrise)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ActivityTile(type: ActivityType, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val speed = LocalSpeed.current
    val tint = type.tint
    val bg by animateColorAsState(if (on) tint.copy(alpha = 0.16f) else DA.surface.copy(alpha = 0.85f), tween(speed.ms(260).coerceAtLeast(1)), label = "tile-bg")
    val border by animateColorAsState(if (on) tint else DA.line, tween(speed.ms(260).coerceAtLeast(1)), label = "tile-border")
    val check by animateFloatAsState(if (on) 1f else 0f, tween(speed.ms(320).coerceAtLeast(1), easing = if (on) overshoot(2f) else MoveEasing), label = "check")
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.pop(on).clip(shape).background(bg).border(if (on) 2.dp else 1.dp, border, shape)
            .clickable(onClickLabel = if (on) stringResource(R.string.log_remove_tag, type.name) else stringResource(R.string.onb_add_type, type.name), onClick = onToggle)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ActivityBadge(type, size = 48.dp)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(24.dp).graphicsLayer { scaleX = check; scaleY = check }
                    .clip(CircleShape).background(tint),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, tint = DA.bg, modifier = Modifier.size(16.dp)) }
        }
        Spacer(Modifier.height(12.dp))
        Text(type.name, style = MaterialTheme.typography.titleMedium, color = if (on) DA.text else DA.text2)
        Text(
            if (type.countsAsActive) stringResource(R.string.onb_counts_toward_streaks) else stringResource(R.string.onb_logged_not_counted),
            style = MaterialTheme.typography.labelSmall, color = DA.muted,
        )
    }
}

// ---- 4: goals -------------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.GoalsPage(draft: OnboardingDraft, goalYear: Int, haptics: Haptics) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(8.dp))
        PageTitle(stringResource(R.string.onb_step3), stringResource(R.string.onb_goals_title), stringResource(R.string.onb_goals_body))
        Spacer(Modifier.height(20.dp))
        GoalStepper(stringResource(R.string.onb_active_day_is), draft.activeDayMinutes, "min", OnboardingGoals.activeDayMinutes, DA.volt, haptics) { draft.activeDayMinutes = it }
        Spacer(Modifier.height(12.dp))
        GoalStepper(stringResource(R.string.settings_active_days_per_week), draft.weeklyDays, if (draft.weeklyDays == 1) "day" else "days", OnboardingGoals.weeklyDays, DA.sky, haptics) { draft.weeklyDays = it }
        Spacer(Modifier.height(12.dp))
        GoalStepper(stringResource(R.string.onb_active_days_in, goalYear), draft.yearDays, "days", OnboardingGoals.yearDays, DA.sunrise, haptics) { draft.yearDays = it }
        Spacer(Modifier.height(14.dp))
        Text(
            pluralStringResource(R.plurals.onb_weekly_minutes, draft.activeDayMinutes * draft.weeklyDays, draft.activeDayMinutes * draft.weeklyDays),
            style = MaterialTheme.typography.bodyMedium, color = DA.text2,
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun GoalStepper(label: String, value: Int, unit: String, step: GoalStep, accent: Color, haptics: Haptics, onChange: (Int) -> Unit) {
    val speed = LocalSpeed.current
    var direction by remember { mutableStateOf(1) }
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(DA.surface.copy(alpha = 0.9f)).border(1.dp, DA.line, shape).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = DA.text2)
            Row(verticalAlignment = Alignment.Bottom) {
                // The number rolls up or down with the direction of the tap.
                AnimatedContent(
                    value,
                    transitionSpec = {
                        if (speed == 0f) EnterTransition.None togetherWith ExitTransition.None
                        else slideInVertically(tween(speed.ms(260), easing = EnterEasing)) { it * direction } togetherWith
                            slideOutVertically(tween(speed.ms(220), easing = MoveEasing)) { -it * direction }
                    },
                    modifier = Modifier.clipToBounds(),
                    label = "goal",
                ) { Text("$it", style = MaterialTheme.typography.headlineMedium, color = accent) }
                Spacer(Modifier.width(6.dp))
                Text(unit, style = MaterialTheme.typography.labelLarge, color = DA.muted, modifier = Modifier.padding(bottom = 5.dp))
            }
        }
        RoundStep(Icons.Rounded.Remove, stringResource(R.string.action_less), step.canMinus(value)) {
            direction = -1
            haptics.tick()
            onChange(step.minus(value))
        }
        Spacer(Modifier.width(10.dp))
        RoundStep(Icons.Rounded.Add, stringResource(R.string.action_more), step.canPlus(value)) {
            direction = 1
            haptics.tick()
            onChange(step.plus(value))
        }
    }
}

@Composable
private fun RoundStep(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    var taps by remember { mutableStateOf(0) }
    Box(
        Modifier.size(46.dp).pop(taps).clip(CircleShape).background(if (enabled) DA.surface3 else DA.surface2)
            .clickable(enabled = enabled, onClickLabel = label) { taps++; onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (enabled) DA.text else DA.muted) }
}
