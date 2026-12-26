import { test } from 'node:test'
import assert from 'node:assert/strict'
import { BRIDGE_URL, errorMessage, normalizeCode, parseBody, parseSummary, readSetting, syncWithStryde, toUpload } from '../shared/bridge.js'

const summaryBody = {
  v: 1,
  app: 'Stryde',
  generatedAt: 1800000000000,
  today: { minutes: 12, goalMinutes: 30 },
  streak: 4,
  week: { days: [true, true, false, true], todayIndex: 3 },
  useMiles: true,
  types: [
    { id: 'jogging', name: 'Jogging', color: 0xffc4f24a, tracksDistance: true, countsAsActive: true },
    { id: 'motorcycle', name: 'Motorcycle', color: 0xffff8a3d, tracksDistance: true, countsAsActive: false },
    { name: 'no id' },
  ],
}

const workout = { id: 'zabc', typeId: 'jogging', startAt: 1800000000000, endAt: 1800000900000, durationSec: 900, distanceM: 2500, avgHr: 140, maxHr: 170, typeName: 'Jogging' }

/** A fake of the Side Service fetch that records calls and answers from a table. */
function fakeFetch(routes) {
  const calls = []
  const fn = async (opts) => {
    calls.push(opts)
    const handler = routes[`${opts.method} ${opts.url.replace(BRIDGE_URL, '')}`]
    if (!handler) throw new Error('connection refused')
    return handler(opts)
  }
  fn.calls = calls
  return fn
}

test('pairing codes are normalized', () => {
  assert.equal(normalizeCode(' k7q2-mx4p '), 'K7Q2MX4P')
  assert.equal(normalizeCode(null), '')
})

test('settings values may arrive JSON encoded', () => {
  assert.equal(readSetting('"K7Q2"'), 'K7Q2')
  assert.equal(readSetting('K7Q2'), 'K7Q2')
  assert.equal(readSetting(undefined), '')
  assert.equal(readSetting(1234), '1234')
})

test('body may be a string or an object', () => {
  assert.deepEqual(parseBody('{"a":1}'), { a: 1 })
  assert.deepEqual(parseBody({ a: 1 }), { a: 1 })
  assert.equal(parseBody('<html>'), null)
})

test('summary is validated and padded', () => {
  const s = parseSummary(JSON.stringify(summaryBody))
  assert.equal(s.today.minutes, 12)
  assert.equal(s.today.goalMinutes, 30)
  assert.equal(s.streak, 4)
  assert.deepEqual(s.week.days, [true, true, false, true, false, false, false])
  assert.equal(s.week.todayIndex, 3)
  assert.equal(s.useMiles, true)
  assert.equal(s.types.length, 2)
  assert.equal(s.types[0].color, 0xc4f24a)
  assert.equal(s.types[1].countsAsActive, false)
  assert.equal(parseSummary({ app: 'Other', today: {} }), null)
  assert.equal(parseSummary(null), null)
})

test('upload keeps only the fields Stryde reads', () => {
  const up = toUpload([workout, { id: 3 }, null])
  assert.equal(up.length, 1)
  assert.equal(up[0].typeName, undefined)
  assert.equal(up[0].durationSec, 900)
})

test('sync without a code never calls Stryde', async () => {
  const fetch = fakeFetch({})
  const r = await syncWithStryde({ fetch, code: '', workouts: [workout] })
  assert.equal(r.error, 'not_paired')
  assert.equal(fetch.calls.length, 0)
})

test('sync uploads, then returns the summary and accepted ids', async () => {
  const fetch = fakeFetch({
    'POST /v1/workouts': (o) => {
      assert.equal(o.headers.Authorization, 'Bearer K7Q2MX4P')
      const body = JSON.parse(o.body)
      return { status: 200, body: JSON.stringify({ accepted: body.workouts.map((w) => w.id) }) }
    },
    'GET /v1/summary': () => ({ status: 200, body: summaryBody }),
  })
  const r = await syncWithStryde({ fetch, code: 'k7q2 mx4p', workouts: [workout] })
  assert.equal(r.ok, true)
  assert.deepEqual(r.accepted, ['zabc'])
  assert.equal(r.summary.streak, 4)
  assert.deepEqual(fetch.calls.map((c) => c.method), ['POST', 'GET'])
})

test('an empty queue only fetches the summary', async () => {
  const fetch = fakeFetch({ 'GET /v1/summary': () => ({ status: 200, body: summaryBody }) })
  const r = await syncWithStryde({ fetch, code: 'K7Q2MX4P', workouts: [] })
  assert.equal(r.ok, true)
  assert.equal(fetch.calls.length, 1)
})

test('a wrong code is reported as bad_code', async () => {
  const fetch = fakeFetch({ 'POST /v1/workouts': () => ({ status: 401, body: '{}' }) })
  const r = await syncWithStryde({ fetch, code: 'NOPE', workouts: [workout] })
  assert.equal(r.error, 'bad_code')
  assert.deepEqual(r.accepted, [])
})

test('Stryde not running is reported as unreachable', async () => {
  const r = await syncWithStryde({ fetch: fakeFetch({}), code: 'K7Q2MX4P', workouts: [workout] })
  assert.equal(r.ok, false)
  assert.equal(r.error, 'unreachable')
})

test('accepted ids survive a failing summary call', async () => {
  const fetch = fakeFetch({ 'POST /v1/workouts': () => ({ status: 200, body: { accepted: ['zabc', 5] } }) })
  const r = await syncWithStryde({ fetch, code: 'K7Q2MX4P', workouts: [workout] })
  assert.equal(r.ok, false)
  assert.deepEqual(r.accepted, ['zabc'])
})

test('every error has a message', () => {
  for (const code of ['not_paired', 'bad_code', 'unreachable', 'no_phone', 'bad_response', 'other']) {
    assert.ok(errorMessage(code).length > 0)
  }
})
