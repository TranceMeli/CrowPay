import test from 'node:test'
import assert from 'node:assert/strict'
import { euros, fundingSplit } from '../src/paymentDisplay.ts'

test('merchant credit is spent first', () => {
  assert.deepEqual(fundingSplit('30', '25', '75'), {
    credit: '25.00', wallet: '5.00', remaining: '70.00', insufficient: false,
  })
})
test('credit is capped at the purchase amount', () => {
  assert.equal(fundingSplit('0.01', '30', '0').credit, '0.01')
})
test('one cent short blocks the payment', () => {
  assert.equal(fundingSplit('1.01', '0.9', '0.10').insufficient, true)
})
test('an exact payment leaves zero', () => {
  assert.equal(fundingSplit('0.3', '0.1', '0.2').remaining, '0.00')
})
test('unknown balance stays unknown', () => {
  assert.equal(fundingSplit('1', '0', null).remaining, null)
})
test('formatting preserves large values and trailing cents', () => {
  assert.equal(euros('9007199254740993.1'), '€9,007,199,254,740,993.10')
})
