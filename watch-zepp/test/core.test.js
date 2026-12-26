import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  MAX_QUEUE, WorkoutTracker, displayedMinutes, enqueue, formatClock, formatDistance, goalFraction, haversine,
  removeAccepted, ringArc, streakLabel, syncLabel, weekDots, workoutId,
} from '../shared/core.js'

const jog = { id: 'jogging', name: 'Jogging', tracksDistance: true }
const T0 = Date.UTC(2027, 0, 4, 7, 0, 0)

test('formatClock', () => {
  assert.equal(formatClock(0), '0:00')
  assert.equal(formatClock(75), '1:15')
  assert.equal(formatClock(3725), '1:02:05')
  assert.equal(formatClock(-5), '0:00')
})

test('formatDistance respects units', () => {
  assert.equal(formatDistance(3420, false), '3.42 km')
  assert.equal(formatDistance(12500, false), '12.5 km')
  assert.equal(formatDistance(1609.344, true), '1.00 mi')
  assert.equal(formatDistance(null, false), '0.00 km')
})

test('goal ring starts at twelve o clock and caps at a full turn', () => {
  assert.equal(goalFraction(10, 20), 0.5)
  assert.equal(goalFraction(50, 20), 1)
  assert.equal(goalFraction(5, 0), 1)
  assert.equal(ringArc(0), null)
  assert.deepEqual(ringArc(0.5), { start: -90, end: 90 })
  assert.deepEqual(ringArc(2), { start: -90, end: 270 })
})

test('streak label', () => {
  assert.equal(streakLabel(1), '1 day streak')
  assert.equal(streakLabel(0), '0 day streak')
  assert.equal(streakLabel(12), '12 day streak')
})

test('week dots mark past, today and future', () => {
  const dots = weekDots([true, false, true, false, false, false, false], 2)
  assert.deepEqual(dots, ['done', 'missed', 'todayDone', 'future', 'future', 'future', 'future'])
  assert.equal(weekDots([], 0)[0], 'today')
})

test('haversine is about 111 km per degree of latitude', () => {
  const d = haversine(0, 10, 1, 10)
  assert.ok(Math.abs(d - 111195) < 50, `got ${d}`)
})

test('tracker excludes pauses from active time', () => {
  const t = new WorkoutTracker(jog, T0)
  t.pause(T0 + 60_000)
  t.resume(T0 + 120_000)
  assert.equal(t.elapsedSec(T0 + 180_000), 120)
  const w = t.finish(T0 + 180_000)
  assert.equal(w.durationSec, 120)
  assert.equal(w.startAt, T0)
  assert.equal(w.endAt, T0 + 180_000)
  assert.equal(w.typeId, 'jogging')
})

test('tracker drops workouts under a minute', () => {
  const t = new WorkoutTracker(jog, T0)
  assert.equal(t.finish(T0 + 59_000), null)
})

test('distance ignores jitter, glitches and bad fixes', () => {
  const t = new WorkoutTracker(jog, T0)
  const step = 0.0001 // about 11 m of latitude
  t.addPosition(45, 7, T0)
  t.addPosition(45 + step, 7, T0 + 5_000) // 11 m: counted
  t.addPosition(45 + step + 0.00001, 7, T0 + 10_000) // ~1 m: jitter
  t.addPosition(46, 7, T0 + 11_000) // 111 km in a second: glitch
  t.addPosition(0, 0, T0 + 12_000) // null island
  t.addPosition(NaN, 7, T0 + 13_000)
  assert.ok(Math.abs(t.distanceM - 11.1) < 0.5, `got ${t.distanceM}`)
})

test('no straight line across a pause', () => {
  const t = new WorkoutTracker(jog, T0)
  t.addPosition(45, 7, T0)
  t.pause(T0 + 1_000)
  t.addPosition(45.01, 7, T0 + 2_000) // ignored while paused
  t.resume(T0 + 600_000)
  t.addPosition(45.01, 7, T0 + 601_000) // new anchor, not 1.1 km from the old one
  assert.equal(t.distanceM, 0)
})

test('types without distance never record it', () => {
  const t = new WorkoutTracker({ id: 'gym', name: 'Gym', tracksDistance: false }, T0)
  t.addPosition(45, 7, T0)
  t.addPosition(45.001, 7, T0 + 60_000)
  assert.equal(t.finish(T0 + 120_000).distanceM, null)
})

test('heart rate average and max ignore pauses and nonsense', () => {
  const t = new WorkoutTracker(jog, T0)
  t.addHeartRate(120)
  t.addHeartRate(140)
  t.addHeartRate(0)
  t.addHeartRate(300)
  t.pause(T0 + 1000)
  t.addHeartRate(200)
  assert.equal(t.avgHr, 130)
  assert.equal(t.hrMax, 140)
  assert.equal(t.lastHr, 200)
})

test('snapshot round trip keeps the workout', () => {
  const t = new WorkoutTracker(jog, T0)
  t.addHeartRate(150)
  t.pause(T0 + 90_000)
  const back = WorkoutTracker.restore(JSON.parse(JSON.stringify(t.snapshot())))
  assert.equal(back.elapsedSec(T0 + 500_000), 90)
  assert.equal(back.avgHr, 150)
  assert.equal(WorkoutTracker.restore(null), null)
  assert.equal(WorkoutTracker.restore({ startAt: 'x' }), null)
})

test('workout ids are unique per start and stable in shape', () => {
  const a = workoutId(T0, () => 0.1)
  const b = workoutId(T0, () => 0.2)
  assert.notEqual(a, b)
  assert.match(a, /^z[0-9a-z]+$/)
})

test('queue ignores repeats, caps its length and drops accepted workouts', () => {
  let q = []
  for (let i = 0; i < MAX_QUEUE + 5; i++) q = enqueue(q, { id: 'w' + i })
  assert.equal(q.length, MAX_QUEUE)
  assert.equal(q[0].id, 'w5')
  q = enqueue(q, { id: 'w10', again: true })
  assert.equal(q.length, MAX_QUEUE)
  assert.equal(q.filter((w) => w.id === 'w10').length, 1)
  assert.deepEqual(removeAccepted([{ id: 'a' }, { id: 'b' }], ['a']), [{ id: 'b' }])
  assert.deepEqual(removeAccepted(null, ['a']), [])
  assert.deepEqual(enqueue('garbage', { id: 'x' }), [{ id: 'x' }])
})

test('sync label', () => {
  const now = new Date(2027, 0, 6, 15, 0).getTime()
  assert.equal(syncLabel(0, now, 0), 'Not synced yet')
  assert.equal(syncLabel(0, now, 2), '2 waiting for phone')
  assert.equal(syncLabel(new Date(2027, 0, 6, 14, 5).getTime(), now, 0), 'Synced 14:05')
  assert.equal(syncLabel(new Date(2027, 0, 4, 9, 12).getTime(), now, 1), 'Synced Mon 09:12 · 1 to sync')
})

test('displayed minutes add today s queued workouts to the last summary', () => {
  const now = new Date(2027, 0, 6, 18, 0).getTime()
  const summary = {
    generatedAt: new Date(2027, 0, 6, 8, 0).getTime(),
    today: { minutes: 15, goalMinutes: 20 },
    types: [{ id: 'jogging' }, { id: 'motorcycle', countsAsActive: false }],
  }
  const queue = [
    { startAt: new Date(2027, 0, 6, 17, 0).getTime(), durationSec: 600, typeId: 'jogging' },
    { startAt: new Date(2027, 0, 6, 12, 0).getTime(), durationSec: 3600, typeId: 'motorcycle' },
    { startAt: new Date(2027, 0, 5, 17, 0).getTime(), durationSec: 600, typeId: 'jogging' },
  ]
  assert.equal(displayedMinutes(summary, queue, now), 25)
  // The next day, yesterday's summary no longer counts.
  assert.equal(displayedMinutes(summary, [], new Date(2027, 0, 7, 9, 0).getTime()), 0)
  assert.equal(displayedMinutes(null, null, now), 0)
})
