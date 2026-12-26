import { BasePage } from '@zeppos/zml/base-page'
import { back } from '@zos/router'
import { HeartRate, Geolocation, Vibrator } from '@zos/sensor'
import { setPageBrightTime, resetPageBrightTime, pauseDropWristScreenOff, resetDropWristScreenOff, setWakeUpRelaunch } from '@zos/display'
import { showToast } from '@zos/interaction'
import { DEFAULT_TYPES, WorkoutTracker, enqueue, formatClock, formatDistance } from '../../shared/core'
import { store } from '../lib/store'
import { C, background, button, image, label, screen, setMore, setText } from '../lib/ui'

const SAVE_EVERY_MS = 10000
const CONFIRM_MS = 3000

function parseType(params) {
  try {
    const t = typeof params === 'string' && params ? JSON.parse(params) : params
    if (t && t.id) return t
  } catch (e) {
    // Fall through to the default.
  }
  return DEFAULT_TYPES[0]
}

function buzz() {
  try {
    new Vibrator().start()
  } catch (e) {
    // No motor, or not allowed: feedback is a nicety.
  }
}

/** Every call is guarded: a missing sensor or a denied permission must not stop the timer. */
function attempt(fn) {
  try {
    return fn()
  } catch (e) {
    return undefined
  }
}

Page(
  BasePage({
    state: {},

    build(params) {
      const type = parseType(params)
      const now = Date.now()
      const st = this.state
      st.tracker = new WorkoutTracker(type, now)
      st.useMiles = !!(store.summary() && store.summary().useMiles)
      st.lastSave = 0
      st.confirmUntil = 0
      st.saved = false
      store.setActive({ ...st.tracker.snapshot(), savedAt: now })

      this.keepAwake()
      this.drawUi(type)
      this.startSensors()
      buzz()
      st.ticker = setInterval(() => this.tick(), 1000)
      this.tick()
    },

    keepAwake() {
      attempt(() => setPageBrightTime({ brightTime: 600000 }))
      attempt(() => pauseDropWristScreenOff({ duration: 0 }))
      // If the screen does go off, waking the watch returns to this workout.
      attempt(() => setWakeUpRelaunch({ relaunch: true }))
      this.state.awakeAt = Date.now()
    },

    drawUi(type) {
      const sc = screen()
      const { w, h, s } = sc
      const st = this.state
      background(sc)
      label({ x: w * 0.15, y: h * 0.05, w: w * 0.7, h: 30 * s, text: type.name.toUpperCase(), size: 20 * s, color: type.color === undefined ? C.volt : type.color })
      st.gpsText = label({ x: w * 0.15, y: h * 0.115, w: w * 0.7, h: 26 * s, text: type.tracksDistance === false ? '' : 'GPS searching…', size: 16 * s, color: C.sky })
      st.clock = label({ x: 0, y: h * 0.18, w, h: 100 * s, text: '0:00', size: 84 * s, color: C.text })

      const statY = h * 0.45
      const half = type.tracksDistance === false ? w : w / 2
      const heartX = (half - 150 * s) / 2
      image(heartX, statY + 6 * s, 'heart.png')
      st.hr = label({ x: heartX + 34 * s, y: statY, w: 116 * s, h: 40 * s, text: '--', size: 32 * s, color: C.text, align: 'left' })
      label({ x: heartX + 34 * s, y: statY + 38 * s, w: 116 * s, h: 24 * s, text: 'bpm', size: 16 * s, color: C.muted, align: 'left' })
      if (type.tracksDistance !== false) {
        st.dist = label({ x: w / 2, y: statY, w: w / 2 - 20 * s, h: 40 * s, text: formatDistance(0, st.useMiles), size: 30 * s, color: C.text })
        label({ x: w / 2, y: statY + 38 * s, w: w / 2 - 20 * s, h: 24 * s, text: 'distance', size: 16 * s, color: C.muted })
      }

      const by = h * 0.7
      const bw = w * 0.36
      const bh = 64 * s
      st.pauseBtn = button({
        x: w * 0.11, y: by, w: bw, h: bh, size: 22 * s, text: 'Pause',
        color: C.surface3, pressColor: C.surface2, textColor: C.text, onClick: () => this.togglePause(),
      })
      st.stopBtn = button({
        x: w * 0.53, y: by, w: bw, h: bh, size: 22 * s, text: 'Stop',
        color: C.sunrise, pressColor: C.ember, textColor: C.voltInk, onClick: () => this.stop(),
      })
      st.hint = label({ x: w * 0.1, y: by + bh + 10 * s, w: w * 0.8, h: 26 * s, text: '', size: 16 * s, color: C.muted })
    },

    startSensors() {
      const st = this.state
      const hr = attempt(() => new HeartRate())
      if (hr) {
        st.heartRate = hr
        st.onHr = () => {
          const bpm = attempt(() => hr.getCurrent())
          st.tracker.addHeartRate(bpm)
          if (bpm > 0) setText(st.hr, String(bpm))
        }
        attempt(() => hr.onCurrentChange(st.onHr))
        const last = attempt(() => hr.getLast())
        if (last > 0) setText(st.hr, String(last))
      }

      if (!st.tracker.tracksDistance) return
      const geo = attempt(() => new Geolocation())
      if (!geo) {
        setText(st.gpsText, 'No GPS on this watch')
        return
      }
      // getEnabled is API 4.0: on older watches assume location is allowed.
      if (typeof geo.getEnabled === 'function' && attempt(() => geo.getEnabled()) === false) {
        setText(st.gpsText, 'Location is off')
        setMore(st.gpsText, { color: C.muted })
      }
      st.geo = geo
      st.onGeo = () => {
        if (attempt(() => geo.getStatus()) !== 'A') return
        const lat = Number(attempt(() => geo.getLatitude({ format: 'DD' })))
        const lon = Number(attempt(() => geo.getLongitude({ format: 'DD' })))
        st.tracker.addPosition(lat, lon, Date.now())
        if (!st.gpsReady && st.tracker.gpsFixes > 0) {
          st.gpsReady = true
          setText(st.gpsText, 'GPS ready')
          setMore(st.gpsText, { color: C.volt })
        }
      }
      attempt(() => geo.onChange(st.onGeo))
      attempt(() => geo.start())
    },

    stopSensors() {
      const st = this.state
      if (st.heartRate && st.onHr) attempt(() => st.heartRate.offCurrentChange(st.onHr))
      if (st.geo) {
        if (st.onGeo) attempt(() => st.geo.offChange(st.onGeo))
        attempt(() => st.geo.stop())
      }
      st.heartRate = null
      st.geo = null
    },

    tick() {
      const st = this.state
      if (st.saved) return
      const now = Date.now()
      setText(st.clock, formatClock(st.tracker.elapsedSec(now)))
      if (st.dist) setText(st.dist, formatDistance(st.tracker.distanceM, st.useMiles))
      if (st.confirmUntil && now > st.confirmUntil) {
        st.confirmUntil = 0
        setText(st.stopBtn, 'Stop')
        setText(st.hint, '')
      }
      if (now - st.lastSave > SAVE_EVERY_MS) {
        st.lastSave = now
        store.setActive({ ...st.tracker.snapshot(), savedAt: now })
      }
      // setPageBrightTime is capped, so renew it before it runs out.
      if (now - st.awakeAt > 540000) this.keepAwake()
    },

    togglePause() {
      const st = this.state
      const now = Date.now()
      if (st.tracker.paused) {
        st.tracker.resume(now)
        setText(st.pauseBtn, 'Pause')
        setMore(st.clock, { color: C.text })
      } else {
        st.tracker.pause(now)
        setText(st.pauseBtn, 'Resume')
        setMore(st.clock, { color: C.muted })
      }
      store.setActive({ ...st.tracker.snapshot(), savedAt: now })
      buzz()
    },

    /** Stop asks for a second tap, so a brush of the sleeve doesn't end the workout. */
    stop() {
      const st = this.state
      const now = Date.now()
      if (!st.confirmUntil || now > st.confirmUntil) {
        st.confirmUntil = now + CONFIRM_MS
        setText(st.stopBtn, 'Save?')
        setText(st.hint, 'Tap again to save')
        return
      }
      const saved = this.save(now)
      attempt(() => showToast({ content: saved ? 'Saved. Syncing to Stryde' : 'Under a minute: not saved' }))
      back()
    },

    /** Queues the workout for Stryde. Returns false when it was too short to keep. */
    save(now) {
      const st = this.state
      if (st.saved) return true
      st.saved = true
      if (st.ticker) clearInterval(st.ticker)
      this.stopSensors()
      const workout = st.tracker.finish(now)
      if (workout) store.setQueue(enqueue(store.queue(), workout))
      store.setActive(null)
      store.bump()
      buzz()
      return !!workout
    },

    onDestroy() {
      // Leaving mid-workout (swipe back, app closed) keeps it rather than throwing it away.
      if (!this.state.saved && this.state.tracker) this.save(Date.now())
      this.stopSensors()
      attempt(() => resetPageBrightTime())
      attempt(() => resetDropWristScreenOff())
      attempt(() => setWakeUpRelaunch({ relaunch: false }))
    },
  }),
)
