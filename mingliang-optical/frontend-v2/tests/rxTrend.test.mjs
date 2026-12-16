import { test } from 'node:test'
import assert from 'node:assert/strict'
import { rxTrend } from '../packages/ui/src/components/rxTrend.js'

const start = { id: 1, examDate: '2024-02-29', odSph: '-2.00', odCyl: -1, osSph: 0, osCyl: null }
const end = { id: 2, examDate: '2025-02-28', odSph: -3, odCyl: -1, osSph: 0.25, reviewStatus: 'APPROVED' }

test('分眼排序，按日历天数计算最近两次变化和系统提醒日', () => {
  const od = rxTrend([end, start], 'od')
  assert.deepEqual(od.rows.map(r => r.value), [-2.5, -3.5])
  assert.equal(od.days, 365)
  assert.equal(od.change, -1)
  assert.equal(od.annual, -1)
  assert.equal(od.reminder, '2026-01-24')
  assert.equal(rxTrend([start, end], 'os').annual, 0.25)
})

test('无权限与无效处方不入图，空球镜不当成零', () => {
  for (const invalid of [
    { disclosureLevel: 'MASKED' }, { disclosureLevel: 'HIDDEN' }, { formStatus: 'DRAFT' },
    { reviewStatus: 'PENDING' }, { reviewStatus: 'REJECTED' }, { superseded: true },
    { odSph: null }, { odSph: '' }, { odCyl: '—' }, { examDate: '2025-02-29' }
  ]) {
    const result = rxTrend([start, { ...end, ...invalid }], 'od')
    assert.equal(result.rows.length, 1)
    assert.equal(result.annual, undefined)
  }
})

test('同日保留最新记录，按最近两个不同日期折算', () => {
  const newer = { ...end, id: 3, odSph: -2.5 }
  const final = { ...end, id: 4, examDate: '2025-04-29', odSph: -2.25 }
  assert.equal(rxTrend([end, newer], 'od').rows.length, 1)
  const result = rxTrend([newer, end, start, final], 'od')
  assert.equal(result.days, 60)
  assert.equal(result.change, 0.25)
  assert.equal(result.annual, 0.25 * 365 / 60)
})
