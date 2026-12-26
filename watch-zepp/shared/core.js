// Pure logic for the Stryde watch app: no @zos imports, so `node --test` can run it.

/** The Stryde DA palette (app/src/main/java/com/dailyactive/ui/theme/Theme.kt) as 0xRRGGBB. */
export const PALETTE = {
  bg: 0x0a0d0c,
  surface: 0x141a17,
  surface2: 0x1b231f,
  surface3: 0x26302b,
  text: 0xf4f6ec,
  text2: 0xb8c0b6,
  muted: 0x7d877f,
  volt: 0xc4f24a,
  voltInk: 0x14200a,
  sunrise: 0xff8a3d,
  ember: 0xff5a36,
  sky: 0x4ac8f2,
  bad: 0xff6b6b,
}

export const WEEK_LETTERS = ['M', 'T', 'W', 'T', 'F', 'S', 'S']

/** Shown before the first sync, so a fresh install can still record a workout. */
export const DEFAULT_TYPES = [
  { id: 'walking', name: 'Walking', color: 0x4ac8f2, tracksDistance: true },
  { id: 'jogging', name: 'Jogging', color: 0xc4f24a, tracksDistance: true },
  { id: 'hiking', name: 'Hiking', color: 0x7bd88f, tracksDistance: true },
  { id: 'cycling', name: 'Cycling', color: 0xffd23f, tracksDistance: true },
  { id: 'gym', name: 'Gym', color: 0xb18cff, tracksDistance: false },
]

/** Workouts kept on the watch while the phone is away. Older ones are dropped past this. */
export const MAX_QUEUE = 50

const pad2 = (n) => (n < 10 ? '0' : '') + n

/** 75 → "1:15", 3725 → "1:02:05". */
export function formatClock(totalSec) {
  const s = Math.max(0, Math.floor(totalSec || 0))
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  return h > 0 ? `${h}:${pad2(m)}:${pad2(sec)}` : `${m}:${pad2(sec)}`
}

/** Meters → "3.42 km" or "2.13 mi". Below 10 units shows two decimals, then one. */
export function formatDistance(meters, useMiles) {
  const value = (meters || 0) / (useMiles ? 1609.344 : 1000)
  const digits = value < 10 ? 2 : 1
  return `${value.toFixed(digits)} ${useMiles ? 'mi' : 'km'}`
}

/** Fraction of today's goal, clamped to 0..1. A goal of 0 counts as done. */
export function goalFraction(minutes, goalMinutes) {
  if (!(goalMinutes > 0)) return 1
  return Math.min(1, Math.max(0, (minutes || 0) / goalMinutes))
}

/**
 * ARC widget angles for the goal ring. Zepp's ARC puts 0° at three o'clock, so the ring starts at
 * -90° (twelve o'clock). An empty ring returns null: an ARC with equal angles may draw a dot.
 */
export function ringArc(fraction) {
  const f = Math.min(1, Math.max(0, fraction || 0))
  if (f <= 0) return null
  return { start: -90, end: -90 + Math.round(f * 360) }
}

export function streakLabel(days) {
  const n = Math.max(0, days | 0)
  return n === 1 ? '1 day streak' : `${n} day streak`
}

/** Monday-first week dots: 'done', 'today' (not yet active), 'todayDone', 'missed' or 'future'. */
export function weekDots(days, todayIndex) {
  const out = []
  for (let i = 0; i < 7; i++) {
    const active = !!(days && days[i])
    if (i === todayIndex) out.push(active ? 'todayDone' : 'today')
    else if (i > todayIndex) out.push('future')
    else out.push(active ? 'done' : 'missed')
  }
  return out
}

/** Great-circle distance in meters between two WGS-84 points. */
export function haversine(lat1, lon1, lat2, lon2) {
  const R = 6371008.8
  const rad = Math.PI / 180
  const dLat = (lat2 - lat1) * rad
  const dLon = (lon2 - lon1) * rad
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLon / 2) ** 2
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)))
}

const validCoord = (lat, lon) =>
  typeof lat === 'number' && typeof lon === 'number' && isFinite(lat) && isFinite(lon) &&
  Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && !(lat === 0 && lon === 0)

/**
 * Accumulates one workout: active time (pauses excluded), GPS distance and heart rate.
 * Every method takes the time in epoch ms, so tests drive it without a clock.
 */
export class WorkoutTracker {
  constructor(type, nowMs) {
    this.typeId = type.id
    this.typeName = type.name
    this.tracksDistance = type.tracksDistance !== false
    this.startAt = nowMs
    this.activeMs = 0
    this.runningSince = nowMs
    this.distanceM = 0
    this.last = null
    this.hrSum = 0
    this.hrCount = 0
    this.hrMax = 0
    this.lastHr = 0
    this.gpsFixes = 0
  }

  get paused() {
    return this.runningSince === null
  }

  elapsedSec(nowMs) {
    const running = this.runningSince === null ? 0 : Math.max(0, nowMs - this.runningSince)
    return Math.floor((this.activeMs + running) / 1000)
  }

  pause(nowMs) {
    if (this.runningSince === null) return
    this.activeMs += Math.max(0, nowMs - this.runningSince)
    this.runningSince = null
    // The next fix after resuming starts a new segment: no straight line across the pause.
    this.last = null
  }

  resume(nowMs) {
    if (this.runningSince !== null) return
    this.runningSince = nowMs
  }

  /**
   * Adds a GPS fix. Steps under 3 m are jitter while standing still; steps faster than 70 m/s
   * (250 km/h) are glitches. Neither counts, and a glitch doesn't move the anchor.
   */
  addPosition(lat, lon, nowMs) {
    if (this.paused || !this.tracksDistance || !validCoord(lat, lon)) return
    this.gpsFixes++
    if (!this.last) {
      this.last = { lat, lon, t: nowMs }
      return
    }
    const step = haversine(this.last.lat, this.last.lon, lat, lon)
    const dt = Math.max(1, nowMs - this.last.t) / 1000
    if (step / dt > 70) return
    if (step < 3) return
    this.distanceM += step
    this.last = { lat, lon, t: nowMs }
  }

  addHeartRate(bpm) {
    if (!(bpm >= 30 && bpm <= 240)) return
    this.lastHr = bpm
    if (this.paused) return
    this.hrSum += bpm
    this.hrCount++
    if (bpm > this.hrMax) this.hrMax = bpm
  }

  get avgHr() {
    return this.hrCount > 0 ? Math.round(this.hrSum / this.hrCount) : null
  }

  /** The record queued for Stryde, or null when it's too short to keep (under a minute). */
  finish(nowMs) {
    this.pause(nowMs)
    const durationSec = Math.floor(this.activeMs / 1000)
    if (durationSec < 60) return null
    return {
      id: workoutId(this.startAt),
      typeId: this.typeId,
      typeName: this.typeName,
      startAt: this.startAt,
      endAt: nowMs,
      durationSec,
      distanceM: this.tracksDistance && this.distanceM > 0 ? Math.round(this.distanceM) : null,
      avgHr: this.avgHr,
      maxHr: this.hrMax > 0 ? this.hrMax : null,
    }
  }

  /** Plain object for localStorage, so a crash or a swipe-away mid-workout loses nothing. */
  snapshot() {
    return {
      typeId: this.typeId, typeName: this.typeName, tracksDistance: this.tracksDistance,
      startAt: this.startAt, activeMs: this.activeMs, runningSince: this.runningSince,
      distanceM: this.distanceM, hrSum: this.hrSum, hrCount: this.hrCount, hrMax: this.hrMax,
    }
  }

  static restore(snap) {
    if (!snap || typeof snap.startAt !== 'number' || !snap.typeId) return null
    const t = new WorkoutTracker({ id: snap.typeId, name: snap.typeName, tracksDistance: snap.tracksDistance }, snap.startAt)
    t.activeMs = snap.activeMs || 0
    t.runningSince = typeof snap.runningSince === 'number' ? snap.runningSince : null
    t.distanceM = snap.distanceM || 0
    t.hrSum = snap.hrSum || 0
    t.hrCount = snap.hrCount || 0
    t.hrMax = snap.hrMax || 0
    return t
  }
}

/** Stable per workout: Stryde uses it to ignore a workout it has already saved. */
export function workoutId(startAt, rand = Math.random) {
  return `z${startAt.toString(36)}${Math.floor(rand() * 1679616).toString(36).padStart(4, '0')}`
}

/** Appends to the sync queue, ignoring repeats, keeping the newest [MAX_QUEUE]. */
export function enqueue(queue, workout) {
  const list = Array.isArray(queue) ? queue.filter((w) => w && w.id !== workout.id) : []
  list.push(workout)
  return list.slice(-MAX_QUEUE)
}

/** Drops the workouts Stryde confirmed. */
export function removeAccepted(queue, acceptedIds) {
  const done = new Set(Array.isArray(acceptedIds) ? acceptedIds : [])
  return (Array.isArray(queue) ? queue : []).filter((w) => w && !done.has(w.id))
}

/** "Synced 14:05", "Synced Mon 09:12", or "Not synced yet". */
export function syncLabel(lastSyncAt, nowMs, pending) {
  const waiting = pending > 0 ? ` · ${pending} to sync` : ''
  if (!lastSyncAt) return pending > 0 ? `${pending} waiting for phone` : 'Not synced yet'
  const d = new Date(lastSyncAt)
  const time = `${pad2(d.getHours())}:${pad2(d.getMinutes())}`
  const sameDay = new Date(nowMs).toDateString() === d.toDateString()
  const day = sameDay ? '' : ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'][d.getDay()] + ' '
  return `Synced ${day}${time}${waiting}`
}

/**
 * Today's minutes as the watch shows them: Stryde's figure if the last sync was today, plus
 * counted workouts from today still waiting in the queue (Stryde hasn't seen those yet).
 */
export function displayedMinutes(summary, queue, nowMs) {
  const today = new Date(nowMs).toDateString()
  const syncedToday = !!(summary && summary.generatedAt && new Date(summary.generatedAt).toDateString() === today)
  const base = syncedToday && summary.today ? summary.today.minutes || 0 : 0
  const uncounted = new Set(((summary && summary.types) || []).filter((t) => t.countsAsActive === false).map((t) => t.id))
  const extra = (Array.isArray(queue) ? queue : [])
    .filter((w) => w && new Date(w.startAt).toDateString() === today && !uncounted.has(w.typeId))
    .reduce((sum, w) => sum + Math.floor(w.durationSec / 60), 0)
  return base + extra
}
