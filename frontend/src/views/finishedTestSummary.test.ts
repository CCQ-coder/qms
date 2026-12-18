import assert from 'node:assert/strict'
import test from 'node:test'
import { groupFinishedTestSummary, summarizeFinishedTestDevices } from './finishedTestSummary.ts'

const rows = [
  { inspectionDate: '2026-11-10', equipmentCode: 'WTD-1', workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1', internalProductNo: 'IN-1', pcbMaterialNo: 'PCB-1', customerOrderQuantity: 100, materialInputQuantity: 120, panelCount: 4, aBoardPanelQuantity: 25, bBoardPanelQuantity: 5, totalCount: 3, goodCount: 2, badCount: 1, passRate: 66.67 },
  { inspectionDate: '2026-11-09', equipmentCode: 'WTD-1', workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1', internalProductNo: 'IN-1', pcbMaterialNo: 'PCB-1', totalCount: 2, goodCount: 2, badCount: 0, passRate: 100 },
  { inspectionDate: '2026-11-10', equipmentCode: 'WTD-2', workOrderNo: 'WO-2', customerOrderNo: 'ORDER-2', internalProductNo: 'IN-1', pcbMaterialNo: 'PCB-2', totalCount: 5, goodCount: 3, badCount: 2, passRate: 60 },
  { inspectionDate: '2026-11-10', equipmentCode: 'WTD-1', workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1', internalProductNo: 'IN-1', pcbMaterialNo: 'PCB-3', totalCount: 1, goodCount: 1, badCount: 0, passRate: 100 }
]

test('groups device counts by production order, internal number or date plus device plus order', () => {
  assert.deepEqual(groupFinishedTestSummary(rows, 'workOrderNo').map(({ key, pcbMaterialNo, totalCount, passRate }) => ({ key, pcbMaterialNo, totalCount, passRate })), [
    { key: 'WO-2', pcbMaterialNo: 'PCB-2', totalCount: 5, passRate: 60 },
    { key: 'WO-1', pcbMaterialNo: 'PCB-1、PCB-3', totalCount: 6, passRate: 83.33 }
  ])
  assert.deepEqual(groupFinishedTestSummary(rows, 'internalProductNo').map(({ key, totalCount, goodCount, badCount }) => ({ key, totalCount, goodCount, badCount })), [
    { key: 'IN-1', totalCount: 11, goodCount: 8, badCount: 3 }
  ])
  assert.deepEqual(groupFinishedTestSummary(rows, 'dateEquipmentOrder').map(({ inspectionDate, equipmentCode, workOrderNo, totalCount }) => ({ inspectionDate, equipmentCode, workOrderNo, totalCount })), [
    { inspectionDate: '2026-11-10', equipmentCode: 'WTD-2', workOrderNo: 'WO-2', totalCount: 5 },
    { inspectionDate: '2026-11-10', equipmentCode: 'WTD-1', workOrderNo: 'WO-1', totalCount: 4 },
    { inspectionDate: '2026-11-09', equipmentCode: 'WTD-1', workOrderNo: 'WO-1', totalCount: 2 }
  ])
  assert.deepEqual(groupFinishedTestSummary(rows, 'workOrderNo').map(({ workOrderNo, customerOrderNo }) => ({ workOrderNo, customerOrderNo })), [
    { workOrderNo: 'WO-2', customerOrderNo: 'ORDER-2' },
    { workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1' }
  ])
  assert.deepEqual(groupFinishedTestSummary(rows, 'dateEquipmentOrder').map(({ workOrderNo, customerOrderNo }) => ({ workOrderNo, customerOrderNo })), [
    { workOrderNo: 'WO-2', customerOrderNo: 'ORDER-2' },
    { workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1' },
    { workOrderNo: 'WO-1', customerOrderNo: 'ORDER-1' }
  ])
  const order = groupFinishedTestSummary(rows, 'workOrderNo').find((row) => row.workOrderNo === 'WO-1')
  assert.ok(order)
  assert.equal(order.customerOrderQuantity, 100)
  assert.equal(order.materialInputQuantity, 120)
  assert.equal(order.panelCount, 4)
  assert.equal(order.aBoardPanelQuantity, 25)
  assert.equal(order.bBoardPanelQuantity, 5)
})

test('summarizes device boards by detection date with the same counts as the monitor', () => {
  assert.deepEqual(summarizeFinishedTestDevices(rows, '2026-11-10', '2026-11-10'), {
    totalCount: 9,
    goodCount: 6,
    badCount: 3,
    passRate: 66.67,
    dailyTrend: [{ inspectionDate: '2026-11-10', totalCount: 9, goodCount: 6, badCount: 3, passRate: 66.67 }]
  })
  assert.equal(summarizeFinishedTestDevices(rows).totalCount, 11)
})
