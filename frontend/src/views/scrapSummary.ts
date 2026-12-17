import type { Nonconformity, NonconformityDetail } from '../types/qms'
import { factoryNo } from './nonconformityDetailDisplay.ts'

export type ScrapSummaryRow = {
  customerOrderNo: string
  internalProductNo: string
  scrapQuantity: number
  scrapArea: number
}

export function buildScrapSummaryRows(rows: Array<{ ncr: Nonconformity; detail: NonconformityDetail }>): ScrapSummaryRow[] {
  const grouped = new Map<string, { customerOrderNo: string; internalProductNo: string; scrapQuantity: number; areaUnits: number }>()
  for (const { ncr, detail } of rows) {
    if (ncr.status === 'CANCELLED' || ncr.dispositionMethod !== 'SCRAP') continue
    const customerOrderNo = detail.customerOrderNo?.trim() ?? ''
    const internalProductNo = factoryNo(ncr, detail)?.trim() ?? ''
    const key = JSON.stringify([customerOrderNo, internalProductNo])
    const group = grouped.get(key) ?? { customerOrderNo, internalProductNo, scrapQuantity: 0, areaUnits: 0 }
    group.scrapQuantity += detail.scrapQuantity
    const area = detail.scrapArea ?? (detail.singlePcsArea == null ? 0 : detail.singlePcsArea * detail.scrapQuantity)
    group.areaUnits += Math.round(Number(area) * 10000)
    grouped.set(key, group)
  }
  return [...grouped.values()].map(({ areaUnits, ...group }) => ({ ...group, scrapArea: areaUnits / 10000 }))
}
