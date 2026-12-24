import type { Nonconformity, NonconformityDetail } from '../types/qms'
import { factoryNo } from './nonconformityDetailDisplay.ts'
import { scrapAreaFourPlaceUnits } from './scrapArea.ts'

export type ScrapSummaryRow = {
  customerOrderNo: string
  internalProductNo: string
  scrapQuantity: number
  scrapArea: number
}

export type ScrapSummaryWithRate = ScrapSummaryRow & {
  totalMaterialArea: number | null
  scrapRate: number | null
}

export const scrapSummaryKey = (customerOrderNo: string, internalProductNo: string) =>
  JSON.stringify([customerOrderNo, internalProductNo])

export function buildScrapSummaryRows(rows: Array<{ ncr: Nonconformity; detail: NonconformityDetail }>): ScrapSummaryRow[] {
  const grouped = new Map<string, { customerOrderNo: string; internalProductNo: string; scrapQuantity: number; areaUnits: number }>()
  for (const { ncr, detail } of rows) {
    if (ncr.status === 'CANCELLED' || ncr.dispositionMethod !== 'SCRAP') continue
    const customerOrderNo = detail.customerOrderNo?.trim() ?? ''
    const internalProductNo = factoryNo(ncr, detail)?.trim() ?? ''
    const key = scrapSummaryKey(customerOrderNo, internalProductNo)
    const group = grouped.get(key) ?? { customerOrderNo, internalProductNo, scrapQuantity: 0, areaUnits: 0 }
    group.scrapQuantity += detail.scrapQuantity
    const calculatedUnits = detail.singlePcsArea == null ? null
      : scrapAreaFourPlaceUnits(detail.singlePcsArea, detail.scrapQuantity)
    const storedUnits = detail.scrapArea == null ? null : Math.round(Number(detail.scrapArea) * 10_000)
    // An unedited Excel area that exactly matches the rounded ERP calculation
    // can be shown with ERP's four-place truncation. Keep other source values.
    const roundedImport = ncr.sourceType === 'EXCEL' && detail.manuallyAdjusted !== true
      && calculatedUnits != null && storedUnits === Math.round(calculatedUnits)
    group.areaUnits += roundedImport ? Math.trunc(calculatedUnits)
      : storedUnits ?? (calculatedUnits == null ? 0 : Math.trunc(calculatedUnits))
    grouped.set(key, group)
  }
  return [...grouped.values()].map(({ areaUnits, ...group }) => ({ ...group, scrapArea: areaUnits / 10000 }))
}

export function withScrapRates(rows: ScrapSummaryRow[], materialAreas: ReadonlyMap<string, number>): ScrapSummaryWithRate[] {
  return rows.map((row) => {
    const totalMaterialArea = materialAreas.get(scrapSummaryKey(row.customerOrderNo, row.internalProductNo)) ?? null
    const rate = totalMaterialArea != null && totalMaterialArea > 0 ? row.scrapArea / totalMaterialArea * 100 : null
    return { ...row, totalMaterialArea,
      scrapRate: rate == null ? null : Math.round(rate * 1000 + Number.EPSILON * 1000) / 1000 }
  })
}
