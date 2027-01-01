import GuardedButton from './GuardedButton'
import { useEffect, useEffectEvent, useState } from 'react'
import { changeDue, totalCents } from './cart'
import { useCheckout, type Receipt } from './checkout'
import { post, roles, type Role } from './session'
import { useQueue, type FinishNotice } from './liveOrders'
import { Connection, OrderList } from './OpenOrders'
import StationIcon from './StationIcon'

type Product = {
  id: number
  name: string
  category: 'FOOD' | 'DRINK'
  priceCents: number
}

const euro = new Intl.NumberFormat('de-DE', {
  style: 'currency',
  currency: 'EUR',
})
const money = (cents: number) => euro.format(cents / 100)

type Props = {
  role: 'F' | 'M'
  onSessionChange: (role: Role | null) => void
  logout: () => void
  busy: boolean
  error: string
}

type Line = Product & { quantity: number }
type CartProps = {
  lines: Line[]
  changeQuantity: (id: number, delta: number) => void
}

export default function Register(props: Props) {
  const { role, busy, error, logout } = props
  const queue = useQueue(props)
  const [open, setOpen] = useState(false)
  const [notice, setNotice] = useState('')
  const [cash, setCash] = useState('')
  const [review, setReview] = useState(false)
  const [products, setProducts] = useState<Product[] | null>(null)
  const [failed, setFailed] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const [quantities, setQuantities] = useState<Record<number, number>>({})
  function reload() {
    setFailed(false)
    setProducts(null)
    setAttempt((n) => n + 1)
  }
  const { pending, receipt, submit, retry, clear, sending } = useCheckout(
    role,
    (message, order) => {
      setNotice(message)
      setQuantities(
        Object.fromEntries(
          order.items.map((item) => [item.productId, item.quantity]),
        ),
      )
      setCash(order.cash)
      setReview(false)
      reload()
    },
  )
  function changeQuantity(id: number, delta: number) {
    setQuantities((current) => ({
      ...current,
      [id]: Math.max(0, (current[id] ?? 0) + delta),
    }))
  }

  const applyMenu = useEffectEvent((menu: Product[]) => {
    const current = new Map(menu.map((p) => [p.id, p]))
    const affected = products?.some((p) => {
      if (!quantities[p.id]) return false
      const next = current.get(p.id)
      return (
        !next ||
        next.priceCents !== p.priceCents ||
        next.name !== p.name ||
        next.category !== p.category
      )
    })
    if (affected && !pending && !receipt) {
      setReview(false)
      setNotice(
        'Das Sortiment hat sich geändert. Bitte den Warenkorb erneut prüfen.',
      )
    }
    setQuantities((items) =>
      Object.fromEntries(
        Object.entries(items).filter(([id]) => current.has(Number(id))),
      ),
    )
    setProducts(menu)
    setFailed(false)
  })

  useEffect(() => {
    const controller = new AbortController()
    fetch('/api/products', {
      cache: 'no-store',
      signal: AbortSignal.any([controller.signal, AbortSignal.timeout(10000)]),
    })
      .then((response) => {
        if (!response.ok) throw new Error()
        return response.json()
      })
      .then((menu) => {
        if (!controller.signal.aborted) applyMenu(menu)
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true)
      })
    return () => controller.abort()
  }, [attempt, queue.menuVersion])
  function retryMenu() {
    if (Object.values(quantities).some((quantity) => quantity > 0)) {
      setReview(false)
      setNotice('Sortiment neu geladen. Bitte den Warenkorb erneut prüfen.')
    }
    reload()
  }

  function nextGuest() {
    clear()
    setNotice('')
    setCash('')
    setQuantities({})
    setReview(false)
    reload()
  }

  return (
    <main className="register">
      <header>
        <strong className="station">{role}</strong>
        <div>
          <small>Angemeldet als</small>
          <h1>{roles[role]}</h1>
        </div>
        <Connection status={queue.status} />
        <button
          aria-label="Abmelden"
          title="Abmelden"
          onClick={logout}
          disabled={busy || sending}
        >
          <StationIcon name="logout" />
        </button>
      </header>
      {queue.status === 'live' && queue.finished.length > 0 && (
        <FinishedOrders notices={queue.finished} refresh={queue.refresh} />
      )}
      {error && <p role="alert">{error}</p>}
      {!review && !receipt && !pending && (
        <nav>
          <button aria-pressed={!open} onClick={() => setOpen(false)}>
            Neue Bestellung
          </button>
          <button aria-pressed={open} onClick={() => setOpen(true)}>
            Offen <span>{queue.orders?.length ?? '–'}</span>
          </button>
        </nav>
      )}
      {open ? <OrderList {...queue} /> : content()}
    </main>
  )

  function content() {
    if (pending)
      return (
        <section className="receipt">
          <h2>{money(pending.total)}</h2>
          {sending ? (
            <p role="status">Bestellung wird gesendet …</p>
          ) : (
            <>
              <p role="alert">
                Bestätigung fehlt. Bitte nicht erneut kassieren.
              </p>
              <button className="primary" onClick={retry}>
                Erneut senden
              </button>
            </>
          )}
        </section>
      )
    if (receipt) return <Confirmation receipt={receipt} nextGuest={nextGuest} />
    if (failed || products?.length === 0) {
      return (
        <section>
          <p role="alert">
            {failed
              ? 'Sortiment konnte nicht geladen werden.'
              : 'Keine Produkte verfügbar.'}
          </p>
          <button className="primary" onClick={retryMenu}>
            Erneut laden
          </button>
        </section>
      )
    }
    if (!products) return <p>Sortiment wird geladen …</p>
    const lines = products
      .filter((p) => quantities[p.id] > 0)
      .map((p) => ({ ...p, quantity: quantities[p.id] }))
    if (review)
      return (
        <Review
          lines={lines}
          changeQuantity={changeQuantity}
          cash={cash}
          setCash={setCash}
          back={() => setReview(false)}
          submit={submit}
        />
      )
    return (
      <Menu
        products={products}
        lines={lines}
        changeQuantity={changeQuantity}
        notice={notice}
        check={() => {
          setNotice('')
          setReview(true)
        }}
      />
    )
  }
}

function FinishedOrders({
  notices,
  refresh,
}: {
  notices: FinishNotice[]
  refresh: () => Promise<void>
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function seen(id: number) {
    if (busy) return
    setBusy(true)
    setError('')
    try {
      const response = await post(
        '/api/orders/finished/' + id + '/seen',
        {},
        AbortSignal.timeout(8000),
      )
      if (!response.ok) throw new Error()
      await refresh()
    } catch {
      setError('Verbindung prüfen und erneut bestätigen.')
    } finally {
      setBusy(false)
    }
  }
  return (
    <div
      role="region"
      aria-label="Fertig am Grill"
      className="finished-orders"
      aria-live="polite"
    >
      {notices.map((notice) => (
        <div key={notice.id}>
          <strong>{notice.orderNumber} ist fertig</strong>
          <button
            disabled={busy}
            aria-label={notice.orderNumber + ' gesehen'}
            onClick={() => seen(notice.id)}
          >
            Gesehen
          </button>
        </div>
      ))}
      {error && <p role="alert">{error}</p>}
    </div>
  )
}

function Menu({
  products,
  lines,
  changeQuantity,
  notice,
  check,
}: CartProps & {
  products: Product[]
  notice: string
  check: () => void
}) {
  const quantities = Object.fromEntries(lines.map((p) => [p.id, p.quantity]))
  const total = totalCents(lines)
  return (
    <>
      <section className="menu" aria-label="Neue Bestellung">
        {notice && <p role="alert">{notice}</p>}
        {(['FOOD', 'DRINK'] as const).map((category) => {
          const group = products.filter((p) => p.category === category)
          return (
            group.length > 0 && (
              <section key={category} className={category}>
                <h2>{category === 'FOOD' ? 'Essen' : 'Getränke'}</h2>
                <div className="tiles">
                  {group.map((p) => (
                    <button
                      className={quantities[p.id] ? 'selected' : ''}
                      key={p.id}
                      onClick={() => changeQuantity(p.id, 1)}
                      aria-label={
                        p.name +
                        ' hinzufügen, ' +
                        money(p.priceCents) +
                        ', ' +
                        (quantities[p.id] ?? 0) +
                        ' im Warenkorb'
                      }
                    >
                      <strong>{p.name}</strong>
                      <span>{money(p.priceCents)}</span>
                      <b>{quantities[p.id] || '+'}</b>
                    </button>
                  ))}
                </div>
              </section>
            )
          )
        })}
      </section>
      <footer>
        <div className="pair">
          <span>{lines.reduce((n, p) => n + p.quantity, 0)} Artikel</span>
          <output>{money(total)}</output>
        </div>
        {lines.length > 0 && (
          <div className="summary">
            {lines.map((p) => p.quantity + ' × ' + p.name).join(' · ')}
          </div>
        )}
        <button className="primary" onClick={check} disabled={!lines.length}>
          Warenkorb prüfen <StationIcon name="arrow" />
        </button>
      </footer>
    </>
  )
}

function Review({
  lines,
  changeQuantity,
  cash,
  setCash,
  back,
  submit,
}: CartProps & {
  cash: string
  setCash: (value: string) => void
  back: () => void
  submit: ReturnType<typeof useCheckout>['submit']
}) {
  const total = totalCents(lines)
  const change = changeDue(total, cash)
  return (
    <>
      <section className="review">
        <button className="back-link" onClick={back}>
          <StationIcon name="back" />
          Zurück zur Auswahl
        </button>
        <h2>Warenkorb prüfen</h2>
        {lines.map((p) => (
          <div className="line" key={p.id}>
            <strong>{p.name}</strong>
            <div className="stepper">
              <button
                aria-label={'Weniger ' + p.name}
                onClick={() => {
                  changeQuantity(p.id, -1)
                  if (lines.length === 1 && p.quantity === 1) back()
                }}
              >
                −
              </button>
              {p.quantity}
              <button
                aria-label={'Mehr ' + p.name}
                onClick={() => changeQuantity(p.id, 1)}
              >
                +
              </button>
            </div>
            <b>{money(p.quantity * p.priceCents)}</b>
          </div>
        ))}
        <label htmlFor="cash">Gegeben in € (optional)</label>
        <input
          id="cash"
          inputMode="decimal"
          value={cash}
          onChange={(event) => setCash(event.target.value)}
        />
        <div className="notes">
          {[5, 10, 20, 50].map((n) => (
            <button key={n} onClick={() => setCash(String(n))}>
              {n} €
            </button>
          ))}
          <button
            onClick={() => setCash((total / 100).toFixed(2).replace('.', ','))}
          >
            Passend
          </button>
        </div>
      </section>
      <footer>
        <div className="pair">
          Gesamt <output aria-label="Gesamtsumme">{money(total)}</output>
        </div>
        {change !== null &&
          (Number.isNaN(change) ? (
            <p role="alert">Bitte einen gültigen Betrag eingeben.</p>
          ) : change < 0 ? (
            <p role="alert">Es fehlen {money(-change)}.</p>
          ) : (
            <div className="pair">
              Rückgeld <output aria-label="Rückgeld">{money(change)}</output>
            </div>
          ))}
        <GuardedButton
          disabled={change !== null && (Number.isNaN(change) || change < 0)}
          onClick={() =>
            submit(
              lines.map(({ id, quantity }) => ({
                productId: id,
                quantity,
              })),
              total,
              cash,
            )
          }
        >
          Bezahlt &amp; absenden
        </GuardedButton>
      </footer>
    </>
  )
}
function Confirmation({
  receipt,
  nextGuest,
}: {
  receipt: Receipt
  nextGuest: () => void
}) {
  return (
    <>
      <section className="receipt">
        {receipt.items.some((item) => item.category === 'FOOD') && (
          <>
            <h2>Bestellnummer</h2>
            <strong className="number">{receipt.orderNumber}</strong>
          </>
        )}
        {receipt.items.some((item) => item.category === 'DRINK') && (
          <h2 className="self-service">Getränke selbst abholen</h2>
        )}
        <div className="pair">
          Bezahlt <strong>{money(receipt.totalCents)}</strong>
        </div>
        {receipt.change !== null && (
          <div className="pair">
            Rückgeld{' '}
            <output aria-label="Rückgeld">{money(receipt.change)}</output>
          </div>
        )}
      </section>
      <footer>
        <GuardedButton onClick={nextGuest}>Nächster Gast</GuardedButton>
      </footer>
    </>
  )
}
