import { createWidget, deleteWidget, widget, align, prop, text_style } from '@zos/ui'
import { getDeviceInfo } from '@zos/device'
import { PALETTE } from '../../shared/core'

/** Screen size and a scale against the Bip 6's 390 px width, so round watches lay out too. */
export function screen() {
  const { width, height } = getDeviceInfo()
  return { w: width, h: height, s: width / 390 }
}

export const C = PALETTE

export function background(sc) {
  return createWidget(widget.FILL_RECT, { x: 0, y: 0, w: sc.w, h: sc.h, color: C.bg })
}

export function label(opts) {
  return createWidget(widget.TEXT, {
    x: opts.x,
    y: opts.y,
    w: opts.w,
    h: opts.h,
    text: opts.text || '',
    color: opts.color === undefined ? C.text : opts.color,
    text_size: Math.round(opts.size),
    align_h: opts.align === 'left' ? align.LEFT : opts.align === 'right' ? align.RIGHT : align.CENTER_H,
    align_v: align.CENTER_V,
    text_style: opts.wrap ? text_style.WRAP : text_style.ELLIPSIS,
  })
}

export function button(opts) {
  return createWidget(widget.BUTTON, {
    x: Math.round(opts.x),
    y: Math.round(opts.y),
    w: Math.round(opts.w),
    h: Math.round(opts.h),
    radius: Math.round(opts.h / 2),
    text: opts.text,
    text_size: Math.round(opts.size),
    color: opts.textColor === undefined ? C.text : opts.textColor,
    normal_color: opts.color,
    press_color: opts.pressColor === undefined ? opts.color : opts.pressColor,
    click_func: opts.onClick,
  })
}

export function dot(cx, cy, r, color) {
  return createWidget(widget.CIRCLE, { center_x: Math.round(cx), center_y: Math.round(cy), radius: Math.round(r), color })
}

/** A ring segment. ARC's 0° is three o'clock; callers pass angles from shared/core.js ringArc. */
export function arc(cx, cy, r, lineWidth, start, end, color) {
  return createWidget(widget.ARC, {
    x: Math.round(cx - r),
    y: Math.round(cy - r),
    w: Math.round(r * 2),
    h: Math.round(r * 2),
    start_angle: start,
    end_angle: end,
    color,
    line_width: Math.round(lineWidth),
  })
}

export function image(x, y, src) {
  return createWidget(widget.IMG, { x: Math.round(x), y: Math.round(y), src })
}

export function setText(w, text) {
  if (w) w.setProperty(prop.TEXT, text)
}

export function setMore(w, props) {
  if (w) w.setProperty(prop.MORE, props)
}

export function setVisible(w, visible) {
  if (w) w.setProperty(prop.VISIBLE, visible)
}

/** Removes widgets made by a previous render, so a refresh can draw the page again. */
export function clear(widgets) {
  while (widgets.length > 0) {
    const w = widgets.pop()
    try {
      deleteWidget(w)
    } catch (e) {
      // Already gone with the page.
    }
  }
}
