import { useEffect, useState } from 'react'
import { currentRole, type Role } from './session'

export type Station = Exclude<Role, 'ADMIN'>
export type OpenOrder = {
  id: number
  orderNumber: string
  status: 'OPEN'
  createdAt: string
  items: { name: string; quantity: number }[]
}

export type FinishNotice = Pick<OpenOrder, 'id' | 'orderNumber'>
export type QueueState =
  | { status: 'connecting' | 'offline'; orders?: undefined }
  | {
      status: 'live'
      orders: OpenOrder[]
      finished: FinishNotice[]
      refresh: () => Promise<void>
    }

async function snapshot<T>(path: string, signal: AbortSignal): Promise<T[]> {
  const response = await fetch(path, { cache: 'no-store', signal })
  if (!response.ok) throw new Error()
  return response.json()
}

export function watchOrders(
  role: Station,
  update: (state: QueueState) => void,
  onSessionChange: (role: Role | null) => void,
  onNewOrder?: () => void,
  onMenuChanged?: () => void,
) {
  const url = new URL('/api/orders/live', window.location.href)
  url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
  const path = role === 'GRILL' ? '/api/grill/orders' : '/api/orders'
  let stopped = false
  let delay = 1000
  let dispose = () => {}
  let timer = window.setTimeout(connect, 0)

  function retry() {
    if (stopped) return
    update({ status: 'offline' })
    timer = window.setTimeout(async () => {
      try {
        const session = await currentRole(AbortSignal.timeout(8000))
        if (stopped) return
        if (session !== role) return onSessionChange(session)
        connect()
      } catch {
        retry()
      }
    }, delay)
    delay = Math.min(delay * 2, 15000)
  }

  function connect() {
    const socket = new WebSocket(url)
    const controller = new AbortController()
    const { signal } = controller
    let timeout = window.setTimeout(disconnect, 10000)
    let heartbeat: number
    let ready = false
    const seen = new Set<string>()
    let revision = 0

    dispose = () => {
      controller.abort()
      clearTimeout(timeout)
      clearInterval(heartbeat)
      socket.onclose = null
      socket.onmessage = null
      socket.close()
    }

    function disconnect() {
      if (signal.aborted) return
      dispose()
      retry()
    }

    async function refresh() {
      // Requests can finish out of order. Only the newest snapshot can change the view.
      const request = ++revision
      try {
        const requestSignal = AbortSignal.any([
          signal,
          AbortSignal.timeout(8000),
        ])
        const [orders, finished] = await Promise.all([
          snapshot<OpenOrder>(path, requestSignal),
          role === 'F'
            ? snapshot<FinishNotice>('/api/orders/finished', requestSignal)
            : [],
        ])
        if (signal.aborted || request !== revision) return
        delay = 1000
        update({ status: 'live', orders, finished, refresh })
      } catch {
        if (request === revision) disconnect()
      }
    }

    socket.onclose = disconnect
    socket.onmessage = ({ data }) => {
      try {
        const { type, orderId } = JSON.parse(data)
        if (type === 'READY') {
          if (ready) return
          ready = true
          // Reload after subscribing to include changes missed while disconnected.
          onMenuChanged?.()
          clearTimeout(timeout)
          heartbeat = window.setInterval(() => {
            socket.send('PING')
            timeout = window.setTimeout(disconnect, 7000)
          }, 15000)
        } else if (type === 'MENU_CHANGED') {
          if (ready) onMenuChanged?.()
          return
        } else if (type === 'PONG') {
          clearTimeout(timeout)
          return
        } else {
          if (!ready || !['ORDER_CREATED', 'ORDER_COMPLETED'].includes(type))
            return
          const key = type + ':' + orderId
          if (seen.has(key)) return
          seen.add(key)
          if (type === 'ORDER_CREATED') onNewOrder?.()
        }
        void refresh()
      } catch {
        disconnect()
      }
    }
  }

  return () => {
    stopped = true
    clearTimeout(timer)
    dispose()
  }
}

export function useQueue({
  role,
  onSessionChange,
  onNewOrder,
}: {
  role: Station
  onSessionChange: (role: Role | null) => void
  onNewOrder?: () => void
}) {
  const [queue, setQueue] = useState<QueueState>({
    status: 'connecting',
  })
  const [attempt, setAttempt] = useState(0)
  const [menuVersion, setMenuVersion] = useState(0)
  useEffect(
    () =>
      watchOrders(
        role,
        setQueue,
        onSessionChange,
        onNewOrder,
        role === 'GRILL' ? undefined : () => setMenuVersion((n) => n + 1),
      ),
    [role, onSessionChange, onNewOrder, attempt],
  )

  function reconnect() {
    setQueue({ status: 'connecting' })
    setAttempt((n) => n + 1)
  }
  return { ...queue, reconnect, menuVersion }
}
