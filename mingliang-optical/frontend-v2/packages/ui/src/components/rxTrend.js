import { validDay } from '@ml/shared'

const dayMs = 86400000

// Stay within the supplied page and the server's field-level disclosure policy.
export function rxTrend(records, eye) {
  const byDay = new Map()
  for (const r of records) {
    if (!r || !validDay(r.examDate) || r.superseded || r.formStatus === 'DRAFT') continue
    if (r.reviewStatus && !['NOT_REQUIRED', 'APPROVED'].includes(r.reviewStatus)) continue
    if (r.disclosureLevel && r.disclosureLevel !== 'FULL') continue
    const sph = r[eye + 'Sph'], cyl = r[eye + 'Cyl'] ?? 0
    if (sph == null || !String(sph).trim() || !Number.isFinite(+sph) || !Number.isFinite(+cyl)) continue
    const id = Number(r.id) || 0
    const date = r.examDate
    if (byDay.has(date) && byDay.get(date).id >= id) continue
    byDay.set(date, { id, date, time: Date.parse(date), value: Number(sph) + Number(cyl) / 2 })
  }
  const rows = [...byDay.values()].sort((a, b) => a.time - b.time)
  if (rows.length < 2) return { rows }
  const previous = rows.at(-2), latest = rows.at(-1)
  const days = (latest.time - previous.time) / dayMs
  const change = latest.value - previous.value
  // Same reminder interval as ml-store ReminderService.followUpReminders, no medical risk grading.
  const reminder = new Date(latest.time + 330 * dayMs).toISOString().slice(0, 10)
  return { rows, previous, latest, days, change, annual: change * 365 / days, reminder }
}
