import { store } from './store'
import { removeAccepted } from '../../shared/core'

/**
 * Sends the queue to the Side Service (app-side/index.js), which forwards it to Stryde and
 * returns the fresh summary. The watch always starts the exchange: the phone can't reach it first.
 */
export function syncNow(page, done) {
  const sent = store.queue()
  let request
  try {
    request = page.request({ method: 'stryde.sync', params: { workouts: sent } }, { timeout: 25000 })
  } catch (e) {
    finish({ ok: false, error: 'no_phone', accepted: [] })
    return
  }
  request.then(
    (res) => finish(res && typeof res === 'object' ? res : { ok: false, error: 'bad_response', accepted: [] }),
    () => finish({ ok: false, error: 'no_phone', accepted: [] }),
  )

  function finish(res) {
    if (Array.isArray(res.accepted) && res.accepted.length > 0) {
      // Re-read: a workout may have been queued while the request was in flight.
      store.setQueue(removeAccepted(store.queue(), res.accepted))
    }
    if (res.ok && res.summary) {
      store.setSummary(res.summary)
      store.setLastSyncAt(Date.now())
      store.setLastError(null)
    } else {
      store.setLastError(res.error || 'bad_response')
    }
    if (done) done(res)
  }
}
