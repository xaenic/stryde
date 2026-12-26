import { LocalStorage } from '@zos/storage'

// Everything the watch keeps between launches. Values are stored as JSON strings, so a value
// written by an older version that no longer parses falls back instead of crashing the page.
let storage = null
function backend() {
  if (!storage) storage = new LocalStorage()
  return storage
}

function read(key, fallback) {
  try {
    const raw = backend().getItem(key)
    if (raw === undefined || raw === null || raw === '') return fallback
    const value = typeof raw === 'string' ? JSON.parse(raw) : raw
    return value === null || value === undefined ? fallback : value
  } catch (e) {
    return fallback
  }
}

function write(key, value) {
  try {
    if (value === null || value === undefined) backend().removeItem(key)
    else backend().setItem(key, JSON.stringify(value))
  } catch (e) {
    // Storage full or unavailable: the page keeps working, it just can't persist this value.
  }
}

export const store = {
  /** Stryde's last /v1/summary (shared/bridge.js parseSummary), or null before the first sync. */
  summary: () => read('summary', null),
  setSummary: (s) => write('summary', s),
  /** Finished workouts not yet confirmed by Stryde. */
  queue: () => {
    const q = read('queue', [])
    return Array.isArray(q) ? q : []
  },
  setQueue: (q) => write('queue', q),
  lastSyncAt: () => read('lastSyncAt', 0),
  setLastSyncAt: (t) => write('lastSyncAt', t),
  lastError: () => read('lastError', null),
  setLastError: (e) => write('lastError', e),
  /** The workout in progress, saved every few seconds so a crash doesn't lose it. */
  active: () => read('active', null),
  setActive: (snap) => write('active', snap),
  /** Bumped whenever the queue changes, so a home page that stayed alive knows to refresh. */
  rev: () => read('rev', 0),
  bump: () => write('rev', read('rev', 0) + 1),
}
