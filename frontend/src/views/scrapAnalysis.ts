import type { ScrapAnalysisMonth } from '@/types/qms'

export const scrapDepartments = ['钻孔', '双线路', '阻焊', '成型', '品质', '工程', '计划', '其它/市场', '单线路', '外协', '板材/物料']
const targets: Record<string, number | null> = {
  钻孔: 0.20, 双线路: 0.35, 阻焊: 0.25, 成型: 0.20, 品质: null, 工程: null,
  计划: null, '其它/市场': 0.05, 单线路: 0.10, 外协: 0.20, '板材/物料': null, 总合计: 1.35
}
export type ScrapAnalysisRow = { label: string; kind: 'area' | 'receipt' | 'rate' | 'target'; values: Record<string, number | null> }

function departmentKey(name: string) {
  if (name.includes('双线')) return '双线路'
  if (name.includes('单线')) return '单线路'
  if (name.includes('板材') || name.includes('物料')) return '板材/物料'
  return scrapDepartments.includes(name) ? name : '其它/市场'
}

export function buildScrapAnalysisRows(months: ScrapAnalysisMonth[]): ScrapAnalysisRow[] {
  const result: ScrapAnalysisRow[] = []
  for (const month of months) {
    const area: Record<string, number> = Object.fromEntries(scrapDepartments.map((name) => [name, 0]))
    for (const [name, value] of Object.entries(month.scrapAreas)) area[departmentKey(name)] += Math.round(Number(value) * 10000)
    const total = scrapDepartments.reduce((sum, name) => sum + area[name], 0) / 10000
    const displayArea = Object.fromEntries(scrapDepartments.map((name) => [name, area[name] / 10000]))
    const [year, monthNumber] = month.month.split('-')
    const prefix = `${year.slice(-2)}年${Number(monthNumber)}月`
    result.push({ label: `${prefix}报废面积(m²)`, kind: 'area', values: { ...displayArea, 总合计: total } })
    result.push({ label: `${prefix}入库面积(m²)`, kind: 'receipt', values: Object.fromEntries([...scrapDepartments, '总合计'].map((name) => [name, Number(month.receiptArea)])) })
    result.push({ label: `${prefix}报废率`, kind: 'rate', values: Object.fromEntries([...scrapDepartments, '总合计'].map((name) =>
      [name, month.receiptArea > 0 ? (name === '总合计' ? total : displayArea[name]) / Number(month.receiptArea) * 100 : null])) })
  }
  result.push({ label: '各工序报废目标', kind: 'target', values: targets })
  return result
}

export function displayScrapAnalysis(row: ScrapAnalysisRow, department: string) {
  const value = row.values[department]
  if (value == null) return '—'
  return row.kind === 'rate' ? `${value.toFixed(3)}%`
    : row.kind === 'target' ? `${value.toFixed(2)}%` : value.toFixed(2)
}
