import { useCallback, useEffect, useRef, useState } from 'react'
import './grill.css'
import { useQueue, type OpenOrder } from './liveOrders'
import { Connection } from './OpenOrders'
import { post, type Role } from './session'
import StationIcon from './StationIcon'

type Props = {
  onSessionChange: (role: Role | null) => void
  logout: () => void
  busy: boolean
  error: string
}

export default function Grill({ onSessionChange, logout, busy, error }: Props) {
  const sound = useRef<HTMLAudioElement>(null)
  const [tone, setTone] = useState<'on' | 'off' | 'blocked'>('on')
  const play = useCallback(() => {
    const audio = sound.current
    if (!audio || audio.muted) return
    audio.currentTime = 0
    void audio.play().catch(() => setTone('blocked'))
  }, [])
  const queue = useQueue({ role: 'GRILL', onSessionChange, onNewOrder: play })
  const [warning, setWarning] = useState('')
  async function change(order: OpenOrder) {
    setWarning('')
    try {
      const response = await post(
        '/api/grill/orders/' + order.id + '/complete',
        {},
        AbortSignal.timeout(8000),
      )
      if (response.status !== 204) throw new Error()
    } catch {
      setWarning(
        order.orderNumber +
          ' – Bestätigung fehlt. Bitte den aktuellen Stand prüfen.',
      )
      queue.reconnect()
    }
  }
  function toggle() {
    if (tone === 'on') setTone('off')
    else if (sound.current) {
      sound.current.muted = false
      setTone('on')
      play()
    }
  }
  return (
    <main className="grill">
      <header>
        <StationIcon name="GRILL" />
        <div>
          <small>Angemeldet als</small>
          <h1>Grillplatz</h1>
        </div>
        {queue.orders && (
          <span className="tickets-count">{queue.orders.length} offen</span>
        )}
        <Connection status={queue.status} />
        <audio
          ref={sound}
          preload="auto"
          muted={tone !== 'on'}
          src="/grillsignal.wav"
        />
        <button
          aria-label={tone === 'on' ? 'Ton ausschalten' : 'Ton einschalten'}
          onClick={toggle}
        >
          <StationIcon name={tone === 'on' ? 'speaker' : 'muted'} />
          {tone === 'on'
            ? 'Ton an'
            : tone === 'off'
              ? 'Ton aus'
              : 'Ton aktivieren'}
        </button>
        <button aria-label="Abmelden" onClick={logout} disabled={busy}>
          <StationIcon name="logout" />
        </button>
      </header>
      {(error || warning) && <p role="alert">{error || warning}</p>}
      {queue.status === 'offline' && <p>Neuer Versuch läuft automatisch.</p>}
      {queue.status === 'live' && (
        <Board orders={queue.orders} onChange={change} />
      )}
    </main>
  )
}

function Board({
  orders,
  onChange,
}: {
  orders: OpenOrder[]
  onChange: (order: OpenOrder) => Promise<void>
}) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 5000)
    return () => clearInterval(timer)
  }, [])
  const [busy, setBusy] = useState(false)
  const totals = new Map<string, number>()
  for (const order of orders) {
    for (const item of order.items)
      totals.set(item.name, (totals.get(item.name) ?? 0) + item.quantity)
  }

  async function change(order: OpenOrder) {
    if (busy) return
    setBusy(true)
    // A row can move under the finger when a confirmed pickup disappears.
    await Promise.all([
      onChange(order),
      new Promise((resolve) => window.setTimeout(resolve, 350)),
    ])
    setBusy(false)
  }

  if (!orders.length)
    return <p className="grill-empty">Keine offenen Bestellungen</p>
  return (
    <div className="board">
      <section aria-label="Bestellungen">
        {orders.map((order) => {
          const minutes = Math.max(
            0,
            Math.floor((now - Date.parse(order.createdAt)) / 60000),
          )
          return (
            <article key={order.id} aria-label={order.orderNumber}>
              <div className="ticket">
                <strong>{order.orderNumber}</strong>
                <span
                  className={
                    minutes >= 15 ? 'late' : minutes >= 10 ? 'waiting' : ''
                  }
                >
                  {minutes} Min.
                </span>
                <time dateTime={order.createdAt}>
                  {new Date(order.createdAt).toLocaleTimeString('de-DE', {
                    hour: '2-digit',
                    minute: '2-digit',
                  })}
                </time>
              </div>
              <div className="dishes">
                {order.items.map((item, index) => (
                  <div key={index}>
                    <b>{item.quantity} ×</b> {item.name}
                  </div>
                ))}
              </div>
              <button
                className="primary"
                disabled={busy}
                onClick={() => change(order)}
              >
                Fertig
              </button>
            </article>
          )
        })}
      </section>
      <aside aria-label="Noch zuzubereiten">
        <h2>Noch zuzubereiten</h2>
        {Array.from(totals, ([name, count]) => (
          <div key={name}>
            {name} <b>{count}</b>
          </div>
        ))}
      </aside>
    </div>
  )
}
