import { BaseSideService } from '@zeppos/zml/base-side'
import { readSetting, syncWithStryde } from '../shared/bridge'

// Runs inside the Zepp phone app. It relays between the watch and Stryde's loopback bridge
// (app/src/main/java/com/dailyactive/zepp/LocalBridge.kt) on the same phone.

function writeStatus(service, result) {
  service.settings.setItem('status', JSON.stringify({ at: Date.now(), ok: result.ok, error: result.error || null }))
}

AppSideService(
  BaseSideService({
    onInit() {},
    onRun() {},
    onDestroy() {},

    run(workouts) {
      const code = readSetting(this.settings.getItem('pairingCode'))
      return syncWithStryde({ fetch: (opts) => this.fetch(opts), code, workouts }).then((result) => {
        writeStatus(this, result)
        return result
      })
    },

    onRequest(req, res) {
      // Other methods belong to ZML's built-in plugins: leave them alone.
      if (!req || req.method !== 'stryde.sync') return
      const workouts = req.params && Array.isArray(req.params.workouts) ? req.params.workouts : []
      this.run(workouts).then(
        (result) => res(null, result),
        () => res(null, { ok: false, error: 'unreachable', accepted: [] }),
      )
    },

    onSettingsChange({ key }) {
      // "Test connection" in the Settings App, or a new pairing code: check it right away.
      if (key === 'testAt' || key === 'pairingCode') void this.run([])
    },
  }),
)
