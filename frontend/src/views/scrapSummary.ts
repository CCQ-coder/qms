import type { Nonconformity, NonconformityDetail } from '../types/qms'
import { factoryNo } from './nonconformityDetailDisplay.ts'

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
  const grouped = new Map<string, { customerOrderNo: string; internalProductNo: string; scrapQuantity: number; areaUnits: bigint }>()
  for (const { ncr, detail } of rows) {
    if (ncr.status === 'CANCELLED' || ncr.dispositionMethod !== 'SCRAP') continue
    const customerOrderNo = detail.customerOrderNo?.trim() ?? ''
    const internalProductNo = factoryNo(ncr, detail)?.trim() ?? ''
    const key = scrapSummaryKey(customerOrderNo, internalProductNo)
    const group = grouped.get(key) ?? { customerOrderNo, internalProductNo, scrapQuantity: 0, areaUnits: 0n }
    group.scrapQuantity += detail.scrapQuantity
    // Keep eight-place integer units until the complete order/factory total is known.
    const calculatedUnits = detail.singlePcsArea == null ? null
      : BigInt(Math.round(Number(detail.singlePcsArea) * 100_000_000)) * BigInt(detail.scrapQuantity)
    const storedUnits = detail.scrapArea == null ? null : BigInt(Math.round(Number(detail.scrapArea) * 100_000_000))
    // Quantity edits also set manuallyAdjusted. A stored truncated calculation is still derived.
    const derivedArea = calculatedUnits != null
      && (storedUnits == null || storedUnits === calculatedUnits
        || storedUnits === calculatedUnits / 10_000n * 10_000n
        || detail.manuallyAdjusted !== true && storedUnits === (calculatedUnits + 5_000n) / 10_000n * 10_000n)
    group.areaUnits += derivedArea ? calculatedUnits : storedUnits ?? calculatedUnits ?? 0n
    grouped.set(key, group)
  }
  return [...grouped.values()].map(({ areaUnits, ...group }) => ({ ...group, scrapArea: Number(areaUnits / 10_000n) / 10000 }))
}

export function withScrapRates(rows: ScrapSummaryRow[], materialAreas: ReadonlyMap<string, number>): ScrapSummaryWithRate[] {
  return rows.map((row) => {
    const totalMaterialArea = materialAreas.get(scrapSummaryKey(row.customerOrderNo, row.internalProductNo)) ?? null
    const rate = totalMaterialArea != null && totalMaterialArea > 0 ? row.scrapArea / totalMaterialArea * 100 : null
    return { ...row, totalMaterialArea,
      scrapRate: rate == null ? null : Math.round(rate * 1000 + Number.EPSILON * 1000) / 1000 }
  })
}
