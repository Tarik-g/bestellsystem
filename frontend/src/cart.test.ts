import { expect, test } from 'vitest'
import { changeDue, totalCents } from './cart'

test('2 Köfte und 1 Ayran ergeben 13,50 Euro', () => {
  expect(
    totalCents([
      { priceCents: 600, quantity: 2 },
      { priceCents: 150, quantity: 1 },
    ]),
  ).toBe(1350)
  expect(totalCents([])).toBe(0)
})

test('Rückgeld in Cent, optional mit Komma oder Punkt und ohne Rundung', () => {
  expect(changeDue(1350, '')).toBeNull()
  expect(changeDue(1350, '20')).toBe(650)
  expect(changeDue(1350, '13,5')).toBe(0)
  expect(changeDue(1350, '13.51')).toBe(1)
  expect(changeDue(1350, '10')).toBe(-350)
  for (const entry of ['1,999', '-1', '1e2', 'abc'])
    expect(changeDue(1350, entry)).toBeNaN()
})
