import { BasePage } from '@zeppos/zml/base-page'
import { push } from '@zos/router'
import {
  WEEK_LETTERS, displayedMinutes, enqueue, goalFraction, ringArc, streakLabel, syncLabel, weekDots, WorkoutTracker,
} from '../../shared/core'
import { errorMessage } from '../../shared/bridge'
import { store } from '../lib/store'
import { syncNow } from '../lib/sync'
import { C, arc, background, button, clear, dot, image, label, screen } from '../lib/ui'

/** A workout left behind by a crash: finish it at its last save, so dead time isn't counted. */
function recoverCrashedWorkout() {
  const snap = store.active()
  if (!snap) return
  const tracker = WorkoutTracker.restore(snap)
  const workout = tracker && tracker.finish(snap.savedAt || snap.startAt)
  if (workout) store.setQueue(enqueue(store.queue(), workout))
  store.setActive(null)
  store.bump()
}

Page(
  BasePage({
    state: { widgets: [], rev: -1, syncing: false, timer: null, status: null },

    build() {
      recoverCrashedWorkout()
      this.render()
      this.sync()
      // Pages lower in the stack may stay alive while a workout runs on top. Polling a counter
      // in storage is cheap and refreshes this page whichever way Zepp OS handles the stack.
      this.state.timer = setInterval(() => {
        if (store.rev() !== this.state.rev) {
          this.render()
          this.sync()
        }
      }, 2000)
    },

    onDestroy() {
      if (this.state.timer) clearInterval(this.state.timer)
      this.state.timer = null
      this.state.destroyed = true
    },

    sync() {
      if (this.state.syncing) return
      this.state.syncing = true
      this.render()
      syncNow(this, () => {
        this.state.syncing = false
        if (!this.state.destroyed) this.render()
      })
    },

    render() {
      clear(this.state.widgets)
      const add = (w) => {
        this.state.widgets.push(w)
        return w
      }
      this.state.rev = store.rev()
      const sc = screen()
      const { w, h, s } = sc
      const now = Date.now()
      const summary = store.summary()
      const queue = store.queue()
      const goal = summary ? summary.today.goalMinutes : 20
      const minutes = displayedMinutes(summary, queue, now)
      const fraction = goalFraction(minutes, goal)

      add(background(sc))
      add(label({ x: 0, y: Math.round(h * 0.035), w, h: Math.round(30 * s), text: 'STRYDE', size: 20 * s, color: C.volt }))

      // Goal ring: a dim full track, then the volt progress on top from twelve o'clock.
      const cx = w / 2
      const cy = h * 0.31
      const r = Math.min(w, h) * 0.24
      const line = 14 * s
      add(arc(cx, cy, r, line, -90, 270, C.surface3))
      const sweep = ringArc(fraction)
      if (sweep) add(arc(cx, cy, r, line, sweep.start, sweep.end, C.volt))
      add(label({ x: cx - r, y: cy - 42 * s, w: r * 2, h: 64 * s, text: String(minutes), size: 58 * s, color: C.text }))
      add(label({
        x: cx - r, y: cy + 18 * s, w: r * 2, h: 28 * s, size: 19 * s,
        text: fraction >= 1 ? 'goal reached' : `of ${goal} min`, color: fraction >= 1 ? C.volt : C.muted,
      }))

      // Streak with a flame. Sunrise is the warm accent; a zero streak stays muted.
      const streak = summary ? summary.streak : 0
      const streakY = h * 0.585
      const flame = Math.round(28 * s)
      const text = streakLabel(streak)
      const textW = Math.round(text.length * 11.5 * s)
      const rowX = Math.round((w - flame - 8 * s - textW) / 2)
      add(image(rowX, streakY, streak > 0 ? 'flame.png' : 'flame_dim.png'))
      add(label({ x: rowX + flame + 8 * s, y: streakY, w: textW, h: flame, text, size: 22 * s, color: streak > 0 ? C.sunrise : C.muted, align: 'left' }))

      // Week dots, Monday first.
      const days = summary ? summary.week.days : [false, false, false, false, false, false, false]
      const todayIndex = summary ? summary.week.todayIndex : (new Date(now).getDay() + 6) % 7
      const dots = weekDots(days, todayIndex)
      const spanW = w * 0.62
      const dotY = h * 0.69
      const dr = 9 * s
      dots.forEach((state, i) => {
        const dx = (w - spanW) / 2 + (spanW / 6) * i
        if (state === 'today' || state === 'todayDone') add(dot(dx, dotY, dr + 3 * s, C.sunrise))
        add(dot(dx, dotY, dr, state === 'done' || state === 'todayDone' ? C.volt : state === 'today' ? C.bg : C.surface3))
        add(label({ x: dx - 12 * s, y: dotY + 12 * s, w: 24 * s, h: 22 * s, text: WEEK_LETTERS[i], size: 15 * s, color: i === todayIndex ? C.text : C.muted }))
      })

      add(button({
        x: w * 0.19, y: h * 0.8, w: w * 0.62, h: 58 * s, size: 24 * s,
        text: 'Start workout', color: C.volt, pressColor: 0x9cc23a, textColor: C.voltInk,
        onClick: () => push({ url: 'page/types/index.page' }),
      }))

      const error = store.lastError()
      const status = this.state.syncing ? 'Syncing…' : error ? errorMessage(error) : syncLabel(store.lastSyncAt(), now, queue.length)
      add(button({
        x: w * 0.22, y: h * 0.92, w: w * 0.56, h: 30 * s, size: 16 * s,
        text: status, color: C.bg, pressColor: C.surface2, textColor: error && !this.state.syncing ? C.sunrise : C.muted,
        onClick: () => this.sync(),
      }))
    },
  }),
)
