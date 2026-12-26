import { BasePage } from '@zeppos/zml/base-page'
import { replace } from '@zos/router'
import { DEFAULT_TYPES } from '../../shared/core'
import { store } from '../lib/store'
import { C, background, button, dot, label, screen } from '../lib/ui'

/** The activity types to start. They come from Stryde's last sync, or defaults before it. */
Page(
  BasePage({
    build() {
      const sc = screen()
      const { w, h, s } = sc
      const summary = store.summary()
      const synced = summary && summary.types.length > 0 ? summary.types : null
      const types = (synced || DEFAULT_TYPES).slice(0, 12)

      const rowH = 66 * s
      const gap = 12 * s
      const top = h * 0.14
      // The page scrolls when the list is taller than the screen, so the background covers it all.
      const contentH = Math.max(h, top + types.length * (rowH + gap) + h * 0.14)
      background({ w, h: contentH })
      label({ x: 0, y: h * 0.04, w, h: 34 * s, text: 'Start', size: 26 * s, color: C.text })

      types.forEach((type, i) => {
        const y = top + i * (rowH + gap)
        button({
          x: w * 0.12, y, w: w * 0.76, h: rowH, size: 24 * s,
          text: type.name, color: C.surface2, pressColor: C.surface3, textColor: C.text,
          // replace, not push: when the workout ends, back() returns straight to home.
          onClick: () => replace({ url: 'page/workout/index.page', params: JSON.stringify(type) }),
        })
        dot(w * 0.12 + rowH / 2, y + rowH / 2, 9 * s, type.color === undefined ? C.volt : type.color)
      })
      if (!synced) {
        label({
          x: w * 0.12, y: top + types.length * (rowH + gap), w: w * 0.76, h: 56 * s, wrap: true,
          text: 'Sync once to see your Stryde activities', size: 17 * s, color: C.muted,
        })
      }
    },
  }),
)
