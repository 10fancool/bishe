/** 店铺端零散格式化工具（跨页面复用，不放进 shared——那是三端共用的） */

/** shared 里的 tone（success/warning/danger/info/muted）映射到 Element Plus 的 el-tag type */
export function elTagType(tone) {
  const map = { success: 'success', warning: 'warning', danger: 'danger', info: 'info', muted: 'info' }
  return map[tone] || 'info'
}

/** 后端 LocalTime 序列化为 HH:mm:ss，界面只展示 HH:mm */
export function timeText(value) {
  if (value === null || value === undefined || value === '') return '—'
  return String(value).slice(0, 5)
}

/** 草稿历史等场景里兼容 null/undefined 数组 */
export function asList(value) {
  return Array.isArray(value) ? value : []
}
