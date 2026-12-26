// The Side Service's half of the Stryde bridge. Pure: the HTTP function is passed in, so
// `node --test` exercises it with a fake. Protocol: app/src/main/java/com/dailyactive/zepp/LocalBridge.kt

/** Stryde's loopback server. Fixed, so the watch never needs an address typed in. */
export const BRIDGE_URL = 'http://127.0.0.1:47630'

/** "ab-12 cd" → "AB12CD": the code is shown grouped, and people type it however they like. */
export function normalizeCode(code) {
  return String(code || '').toUpperCase().replace(/[^A-Z0-9]/g, '')
}

/** Settings App storage hands values back as JSON strings. */
export function readSetting(raw) {
  if (raw == null) return ''
  if (typeof raw !== 'string') return String(raw)
  try {
    const v = JSON.parse(raw)
    return typeof v === 'string' ? v : raw
  } catch (e) {
    return raw
  }
}

/** Some phones return the fetch body as a string, others as parsed JSON (fetch API docs). */
export function parseBody(body) {
  if (body == null) return null
  if (typeof body === 'string') {
    try {
      return JSON.parse(body)
    } catch (e) {
      return null
    }
  }
  return body
}

const isInt = (n) => typeof n === 'number' && isFinite(n)

/** Validates the /v1/summary payload; anything unusable becomes null, never a crash on the watch. */
export function parseSummary(body) {
  const s = parseBody(body)
  if (!s || typeof s !== 'object' || s.app !== 'Stryde' || !s.today) return null
  const days = Array.isArray(s.week && s.week.days) ? s.week.days.slice(0, 7).map(Boolean) : []
  while (days.length < 7) days.push(false)
  const types = (Array.isArray(s.types) ? s.types : [])
    .filter((t) => t && typeof t.id === 'string' && t.id && typeof t.name === 'string')
    .slice(0, 20)
    .map((t) => ({
      id: t.id,
      name: t.name.slice(0, 24),
      color: isInt(t.color) ? t.color & 0xffffff : 0xc4f24a,
      tracksDistance: t.tracksDistance !== false,
      countsAsActive: t.countsAsActive !== false,
    }))
  return {
    generatedAt: isInt(s.generatedAt) ? s.generatedAt : Date.now(),
    today: {
      minutes: isInt(s.today.minutes) ? Math.max(0, s.today.minutes) : 0,
      goalMinutes: isInt(s.today.goalMinutes) ? Math.max(0, s.today.goalMinutes) : 20,
    },
    streak: isInt(s.streak) ? Math.max(0, s.streak) : 0,
    week: { days, todayIndex: isInt(s.week && s.week.todayIndex) ? s.week.todayIndex : 0 },
    useMiles: !!s.useMiles,
    types,
  }
}

/** Only the fields Stryde reads, so the watch's queue format can grow without breaking it. */
export function toUpload(workouts) {
  return (Array.isArray(workouts) ? workouts : [])
    .filter((w) => w && typeof w.id === 'string' && isInt(w.startAt) && isInt(w.durationSec))
    .map((w) => ({
      id: w.id,
      typeId: w.typeId,
      startAt: w.startAt,
      endAt: w.endAt,
      durationSec: w.durationSec,
      distanceM: w.distanceM,
      avgHr: w.avgHr,
      maxHr: w.maxHr,
    }))
}

/**
 * One sync round: upload the queued workouts, then fetch the summary. The reply tells the watch
 * which workouts to drop from its queue. Errors are codes the watch turns into short messages:
 * not_paired, bad_code, unreachable, bad_response.
 */
export async function syncWithStryde({ fetch, code, workouts }) {
  const token = normalizeCode(code)
  if (!token) return { ok: false, error: 'not_paired', accepted: [] }
  const headers = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }
  let accepted = []
  try {
    const upload = toUpload(workouts)
    if (upload.length > 0) {
      const res = await fetch({ url: `${BRIDGE_URL}/v1/workouts`, method: 'POST', headers, body: JSON.stringify({ workouts: upload }) })
      if (res.status === 401) return { ok: false, error: 'bad_code', accepted: [] }
      if (res.status < 200 || res.status >= 300) return { ok: false, error: 'bad_response', accepted: [] }
      const body = parseBody(res.body)
      accepted = Array.isArray(body && body.accepted) ? body.accepted.filter((id) => typeof id === 'string') : []
    }
    const res = await fetch({ url: `${BRIDGE_URL}/v1/summary`, method: 'GET', headers })
    if (res.status === 401) return { ok: false, error: 'bad_code', accepted }
    const summary = res.status >= 200 && res.status < 300 ? parseSummary(res.body) : null
    if (!summary) return { ok: false, error: 'bad_response', accepted }
    return { ok: true, summary, accepted }
  } catch (e) {
    // Stryde isn't running, its bridge is off, or the phone blocks the request.
    return { ok: false, error: 'unreachable', accepted }
  }
}

/** Short watch-sized message for an error code. */
export function errorMessage(code) {
  switch (code) {
    case 'not_paired': return 'Pair in Zepp app settings'
    case 'bad_code': return 'Pairing code changed'
    case 'unreachable': return 'Open Stryde on your phone'
    case 'no_phone': return 'Phone not connected'
    default: return 'Sync failed, try again'
  }
}
