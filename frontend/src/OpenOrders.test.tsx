// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import { Connection, OrderList } from './OpenOrders'
import type { QueueState } from './liveOrders'

afterEach(cleanup)

test('Bei Abbruch sieht die Kasse die Warnung statt veralteter Aufträge oder einer leeren Liste', () => {
  function view(state: QueueState) {
    return (
      <>
        <Connection status={state.status} />
        <OrderList {...state} />
      </>
    )
  }

  const live = {
    status: 'live',
    finished: [],
    refresh: async () => {},
    orders: [
      {
        id: 8,
        orderNumber: 'M008',
        status: 'OPEN',
        createdAt: '2026-06-13T16:00:00Z',
        items: [{ name: 'Köfte', quantity: 2 }],
      },
    ],
  } satisfies QueueState
  const { rerender } = render(view(live))
  expect(screen.getByText('M008')).toBeTruthy()
  expect(screen.getByText('2 × Köfte')).toBeTruthy()

  rerender(view({ status: 'offline' }))
  expect(screen.getByRole('status').textContent).toBe('Verbindung unterbrochen')
  expect(screen.getByText('Neuer Versuch läuft automatisch.')).toBeTruthy()
  expect(screen.queryByText('M008')).toBeNull()
  expect(screen.queryByText('Keine offenen Bestellungen')).toBeNull()

  rerender(view({ ...live, orders: [] }))
  expect(screen.getByRole('status').textContent).toBe('Live verbunden')
  expect(screen.getByText('Keine offenen Bestellungen')).toBeTruthy()
  expect(screen.queryByText('Neuer Versuch läuft automatisch.')).toBeNull()
})
