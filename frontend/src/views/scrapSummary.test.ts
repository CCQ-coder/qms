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
