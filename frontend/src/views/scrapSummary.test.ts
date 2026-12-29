import assert from 'node:assert/strict'
import test from 'node:test'
import type { Nonconformity, NonconformityDetail } from '../types/qms.ts'
import { buildScrapSummaryRows, scrapSummaryKey, withScrapRates } from './scrapSummary.ts'

function row(orderNo: string, factory: string, quantity: number, area: number,
  overrides: Partial<Nonconformity> = {}) {
  return {
    ncr: { status: 'APPROVED', dispositionMethod: 'SCRAP', sourceType: 'MANUAL', ...overrides } as Nonconformity,
    detail: { customerOrderNo: orderNo, internalProductNo: factory, scrapQuantity: quantity, scrapArea: area } as NonconformityDetail
  }
}

test('sums four-place scrap area and quantity by both order and factory number', () => {
  const result = buildScrapSummaryRows([
    row('PI-1', '02PT1', 2, 0.0104),
    row('PI-1', '02PT1', 3, 0.0311),
    row('PI-2', '02PT1', 4, 0.0415),
    row('PI-1', '02PT2', 5, 0.0519)
  ])
  assert.deepEqual(result, [
    { customerOrderNo: 'PI-1', internalProductNo: '02PT1', scrapQuantity: 5, scrapArea: 0.0415 },
    { customerOrderNo: 'PI-2', internalProductNo: '02PT1', scrapQuantity: 4, scrapArea: 0.0415 },
    { customerOrderNo: 'PI-1', internalProductNo: '02PT2', scrapQuantity: 5, scrapArea: 0.0519 }
  ])
})

test('uses the linked factory number for imported rows and ignores cancelled or non-scrap records', () => {
  const imported = row('PI-1', '43605', 2, 0.0208, { sourceType: 'EXCEL' })
  imported.detail.workOrderInternalProductNo = '02PT43605A01'
  const result = buildScrapSummaryRows([
    imported,
    row('PI-1', '02PT43605A01', 1, 0.0104),
    row('PI-1', '02PT43605A01', 5, 0.052, { status: 'CANCELLED' }),
    row('PI-1', '02PT43605A01', 6, 0.0624, { dispositionMethod: 'REWORK' })
  ])
  assert.deepEqual(result, [{ customerOrderNo: 'PI-1', internalProductNo: '02PT43605A01', scrapQuantity: 3, scrapArea: 0.0312 }])
})

test('calculates scrap rate from the material area of the same order and factory number', () => {
  const rows = buildScrapSummaryRows([
    row('PI-1', '02PT1', 2, 0.0104),
    row('PI-1', '02PT1', 3, 0.0311),
    row('PI-2', '02PT1', 1, 0.0104)
  ])
  const totals = new Map([[scrapSummaryKey('PI-1', '02PT1'), 20]])
  const result = withScrapRates(rows, totals)

  assert.equal(result[0].totalMaterialArea, 20)
  assert.equal(result[0].scrapRate?.toFixed(3), '0.208')
  assert.equal(result[1].totalMaterialArea, null)
  assert.equal(result[1].scrapRate, null)
  assert.equal(withScrapRates(rows, new Map([[scrapSummaryKey('PI-1', '02PT1'), 0]]))[0].scrapRate, null)
})

test('uses precise ERP unit area and truncates the summary while preserving its source value', () => {
  const imported = row('DD10004987', '44600', 24, 1.5852, { sourceType: 'EXCEL' })
  imported.detail.singlePcsArea = 0.066049
  imported.detail.workOrderInternalProductNo = '03PH44600A01'

  const summary = buildScrapSummaryRows([imported])
  const withRate = withScrapRates(summary, new Map([[scrapSummaryKey('DD10004987', '03PH44600A01'), 1.5851]]))

  assert.equal(imported.detail.scrapArea, 1.5852)
  assert.deepEqual(summary, [{ customerOrderNo: 'DD10004987', internalProductNo: '03PH44600A01',
    scrapQuantity: 24, scrapArea: 1.5851 }])
  assert.equal(withRate[0].scrapRate, 100)
})

test('keeps manually adjusted and independently supplied Excel areas', () => {
  const adjusted = row('DD-1', '44600', 24, 1.5852, { sourceType: 'EXCEL' })
  adjusted.detail.singlePcsArea = 0.066049
  adjusted.detail.manuallyAdjusted = true
  const supplied = row('DD-2', '44600', 24, 1.584, { sourceType: 'EXCEL' })
  supplied.detail.singlePcsArea = 0.066049

  assert.deepEqual(buildScrapSummaryRows([adjusted, supplied]).map((item) => item.scrapArea), [1.5852, 1.584])
})

test('truncates the precise combined area once rather than truncating each imported line', () => {
  const records = [row('PI10103871', '02PH45190A01', 3, 0.0740, { sourceType: 'EXCEL' }),
    row('PI10103871', '02PH45190A01', 4, 0.0987, { sourceType: 'EXCEL' }),
    row('PI10103871', '02PH45190A01', 5, 0.1233, { sourceType: 'EXCEL' })]
  records.forEach(record => { record.detail.singlePcsArea = 0.02466975 })

  const [summary] = buildScrapSummaryRows(records)

  assert.equal(summary.scrapQuantity, 12)
  assert.equal(summary.scrapArea.toFixed(4), '0.2960')
  assert.deepEqual(records.map(record => record.detail.scrapArea), [0.0740, 0.0987, 0.1233])
})

test('split automatically calculated lines have the same total as one combined line', () => {
  const records = [3, 4, 5].map(quantity => {
    const record = row('PI10103871', '02PH45190A01', quantity, Math.trunc(0.02466975 * quantity * 10000) / 10000)
    record.detail.singlePcsArea = 0.02466975
    return record
  })
  const combined = row('PI10103871', '02PH45190A01', 12, 0.2960)
  combined.detail.singlePcsArea = 0.02466975

  assert.equal(buildScrapSummaryRows(records)[0].scrapArea.toFixed(4), '0.2960')
  assert.deepEqual(buildScrapSummaryRows(records), buildScrapSummaryRows([combined]))
})

test('quantity edits retain precise calculation even when marked manually adjusted', () => {
  const edited = row('PI10103871', '02PH45190A01', 1, 0.0246, { sourceType: 'EXCEL' })
  edited.detail.singlePcsArea = 0.02466975
  edited.detail.manuallyAdjusted = true
  const imported = row('PI10103871', '02PH45190A01', 11, 0.2713, { sourceType: 'EXCEL' })
  imported.detail.singlePcsArea = 0.02466975

  assert.equal(buildScrapSummaryRows([edited, imported])[0].scrapArea.toFixed(4), '0.2960')
})
