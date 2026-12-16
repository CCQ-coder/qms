import assert from 'node:assert/strict'
import test from 'node:test'
import { buildScrapAnalysisRows, displayScrapAnalysis } from './scrapAnalysis.ts'

test('groups four-place scrap areas by department and divides by the same monthly receipt area', () => {
  const rows = buildScrapAnalysisRows([{
    month: '2026-08', receiptArea: 100,
    scrapAreas: { 钻孔: 0.1234, 双线路: 0.3456, 其它: 0.0512 }
  }])
  assert.equal(rows[0].values['总合计'], 0.5202)
  assert.equal(displayScrapAnalysis(rows[0], '钻孔'), '0.12')
  assert.equal(displayScrapAnalysis(rows[1], '双线路'), '100.00')
  assert.equal(displayScrapAnalysis(rows[2], '总合计'), '0.520%')
  assert.equal(displayScrapAnalysis(rows[3], '总合计'), '1.35%')
})

test('shows no rate when monthly receipt area is zero', () => {
  const rows = buildScrapAnalysisRows([{ month: '2026-09', receiptArea: 0, scrapAreas: { 成型: 1 } }])
  assert.equal(displayScrapAnalysis(rows[2], '成型'), '—')
})
