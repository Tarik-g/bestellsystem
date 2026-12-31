import { useState } from 'react'
import { csrfHeaders } from './session'
import { changeDue } from './cart'

type Pending = {
  key: string
  items: { productId: number; quantity: number }[]
  total: number
  cash: string
}

export type Receipt = {
  orderNumber: string | null
  totalCents: number
  change: number | null
  items: { category: 'FOOD' | 'DRINK' }[]
}

type Sale =
  { pending: Pending; receipt?: never } | { receipt: Receipt; pending?: never }

// Plain HTTP in a local network may lack crypto.randomUUID.
function requestId() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 15) | 64
  bytes[8] = (bytes[8] & 63) | 128
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join('-')
}

export function useCheckout(
  role: 'F' | 'M',
  onRejected: (message: string, order: Pending) => void,
) {
  const storageKey = 'sale-' + role
  const [sale, setSale] = useState<Sale | null>(() =>
    JSON.parse(sessionStorage.getItem(storageKey) ?? 'null'),
  )
  const [sending, setSending] = useState(false)

  function save(value: Sale | null) {
    if (value) sessionStorage.setItem(storageKey, JSON.stringify(value))
    else sessionStorage.removeItem(storageKey)
    setSale(value)
  }

  async function send(pending: Pending) {
    if (sending) return
    setSending(true)
    try {
      // Persist the exact request before sending, even if the page reloads mid-flight.
      save({ pending })
      const signal = AbortSignal.timeout(12000)
      const response = await fetch('/api/orders', {
        method: 'POST',
        signal,
        headers: {
          ...(await csrfHeaders(signal)),
          'Content-Type': 'application/json',
          'Idempotency-Key': pending.key,
        },
        body: JSON.stringify({
          items: pending.items,
          expectedTotalCents: pending.total,
        }),
      })
      if (response.status === 409 || response.status === 400) {
        const { detail } = await response.json()
        save(null)
        onRejected(detail ?? 'Bitte den Warenkorb erneut prüfen.', pending)
        return
      }
      if (response.status !== 201) return
      const { orderNumber, totalCents, items } = await response.json()
      save({
        receipt: {
          orderNumber,
          totalCents,
          items,
          change: changeDue(totalCents, pending.cash),
        },
      })
    } catch {
      // The order may already be paid and saved. Keep its key for manual retry.
    } finally {
      setSending(false)
    }
  }

  return {
    sending,
    receipt: sale?.receipt,
    pending: sale?.pending,
    submit: (items: Pending['items'], total: number, cash: string) =>
      send({ key: requestId(), items, total, cash }),
    retry: () => sale?.pending && send(sale.pending),
    clear: () => save(null),
  }
}
