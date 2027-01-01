import { useState, useEffect, type FormEvent } from 'react'
import { csrfHeaders } from './session'
import StationIcon from './StationIcon'
import './admin.css'

type Product = {
  id: number
  name: string
  category: 'FOOD' | 'DRINK'
  priceCents: number
  active: boolean
}
type Festival = {
  id: number
  name: string
  startDate: string
  endDate: string
  active: boolean
}
type Offer = {
  productId: number
  active: boolean
  priceOverrideCents: number | null
}
type Data = {
  products: Product[]
  festival?: Festival
  offers: Map<number, Offer>
}

async function read<T>(path: string, signal: AbortSignal): Promise<T[]> {
  const response = await fetch('/api/admin/' + path, {
    cache: 'no-store',
    signal,
  })
  if (!response.ok) throw new Error()
  return response.json()
}
async function load(signal: AbortSignal): Promise<Data> {
  const [products, events] = await Promise.all([
    read<Product>('products', signal),
    read<Festival>('events', signal),
  ])
  const festival = events.find((event) => event.active)
  const offers = festival
    ? await read<Offer>('events/' + festival.id + '/products', signal)
    : []
  return {
    products,
    festival,
    offers: new Map(offers.map((o) => [o.productId, o])),
  }
}
const currency = new Intl.NumberFormat('de-DE', {
  style: 'currency',
  currency: 'EUR',
})
const money = (cents: number) => currency.format(cents / 100)
const date = new Intl.DateTimeFormat('de-DE', {
  dateStyle: 'medium',
  timeZone: 'UTC',
})

type Props = { busy: boolean; logout: () => void; error: string }
export default function Admin({ busy, logout, error }: Props) {
  const [data, setData] = useState<Data>()
  const [failed, setFailed] = useState(false)
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    load(AbortSignal.any([controller.signal, AbortSignal.timeout(10000)]))
      .then((result) => {
        if (!controller.signal.aborted) setData(result)
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true)
      })
    return () => controller.abort()
  }, [attempt])
  return (
    <main className="admin">
      <header>
        <StationIcon name="market" />
        <div>
          <small>Angemeldet als</small>
          <h1>Administration</h1>
        </div>
        <button onClick={logout} disabled={busy}>
          Abmelden
        </button>
      </header>
      {error && <p role="alert">{error}</p>}
      {failed ? (
        <>
          <p role="alert">
            Daten konnten nicht geladen werden. Bitte Anmeldung und Verbindung
            prüfen.
          </p>
          <button
            onClick={() => {
              setFailed(false)
              setAttempt((n) => n + 1)
            }}
          >
            Erneut laden
          </button>
        </>
      ) : data ? (
        <Products {...data} />
      ) : (
        <p>Produkte werden geladen …</p>
      )}
    </main>
  )
}

function Products({
  products: initialProducts,
  festival,
  offers: initialOffers,
}: Data) {
  const [offers, setOffers] = useState(initialOffers)
  const [products, setProducts] = useState(initialProducts)
  const [catalog, setCatalog] = useState(false)
  const [editing, setEditing] = useState<Product | 'new' | null>(null)
  const [message, setMessage] = useState('')
  function select(value: boolean) {
    setMessage('')
    setCatalog(value)
  }
  const shown = products.filter((p) => catalog || p.active)
  return (
    <>
      <nav>
        <button
          disabled={!!editing}
          aria-pressed={!catalog}
          onClick={() => select(false)}
        >
          Sortiment fürs Fest
        </button>
        <button
          disabled={!!editing}
          aria-pressed={catalog}
          onClick={() => select(true)}
        >
          Produktkatalog
        </button>
      </nav>
      {editing ? (
        <Editor
          product={editing === 'new' ? undefined : editing}
          festival={catalog ? undefined : festival}
          offer={editing === 'new' ? undefined : offers.get(editing.id)}
          cancel={() => setEditing(null)}
          saved={(p, offer) => {
            if (offer) setOffers(new Map(offers).set(p.id, offer))
            else
              setProducts(
                [...products.filter((item) => item.id !== p.id), p].sort(
                  (a, b) => a.name.localeCompare(b.name, 'de'),
                ),
              )
            setEditing(null)
            setMessage(p.name + ' gespeichert.')
          }}
        />
      ) : (
        <>
          <div className="admin-bar">
            {catalog ? (
              <>
                <div>
                  <h2>Alle Produkte</h2>
                  <small>Für alle Veranstaltungen</small>
                </div>
                <button className="save" onClick={() => setEditing('new')}>
                  Produkt anlegen
                </button>
              </>
            ) : festival ? (
              <div>
                <h2>{festival.name}</h2>
                <small>
                  Aktive Veranstaltung ·{' '}
                  {date.formatRange(
                    new Date(festival.startDate),
                    new Date(festival.endDate),
                  )}
                </small>
              </div>
            ) : (
              <h2>Keine aktive Veranstaltung</h2>
            )}
          </div>
          {message && <p role="status">{message}</p>}
          {(catalog || festival) &&
            (shown.length ? (
              <ProductTable
                products={shown}
                catalog={catalog}
                offers={offers}
                edit={setEditing}
              />
            ) : (
              <p>Keine Produkte vorhanden.</p>
            ))}
        </>
      )}
    </>
  )
}

function ProductTable({
  products,
  catalog,
  offers,
  edit,
}: {
  products: Product[]
  catalog: boolean
  offers: Map<number, Offer>
  edit: (product: Product) => void
}) {
  return (
    <table>
      <thead>
        <tr>
          <th>Produkt</th>
          <th>Standardpreis</th>
          <th>{catalog ? 'Status' : 'Kassenpreis'}</th>
          <th aria-label="Aktion" />
        </tr>
      </thead>
      <tbody>
        {products.map((p) => {
          const offer = offers.get(p.id)
          return (
            <tr key={p.id}>
              <th scope="row">
                {p.name}
                <small className={p.category}>
                  {p.category === 'FOOD' ? 'Essen' : 'Getränk'}
                </small>
              </th>
              <td data-label="Standard">{money(p.priceCents)}</td>
              <td data-label={catalog ? 'Status' : 'Kasse'}>
                {catalog ? (
                  p.active ? (
                    'Aktiv'
                  ) : (
                    'Deaktiviert'
                  )
                ) : offer?.active ? (
                  <>
                    <strong>
                      {money(offer.priceOverrideCents ?? p.priceCents)}
                    </strong>
                    {offer.priceOverrideCents != null && (
                      <small className="special">Nur für dieses Fest</small>
                    )}
                  </>
                ) : (
                  'Nicht im Angebot'
                )}
              </td>
              <td>
                <button onClick={() => edit(p)}>
                  {catalog ? 'Bearbeiten' : 'Ändern'}
                </button>
              </td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}

function decimal(cents?: number | null) {
  return cents == null ? '' : (cents / 100).toFixed(2).replace('.', ',')
}
function Editor({
  product,
  festival,
  offer,
  cancel,
  saved,
}: {
  product?: Product
  festival?: Festival
  offer?: Offer
  cancel: () => void
  saved: (product: Product, offer?: Offer) => void
}) {
  const forEvent = !!festival && !!product
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const name = String(form.get('name') ?? '').trim()
    const price = String(form.get('price')).trim()
    if (!forEvent && !name)
      return setError('Bitte einen Produktnamen eingeben.')
    const [whole, fraction = ''] = price.split(/[.,]/)
    const priceCents = Number(whole) * 100 + Number(fraction.padEnd(2, '0'))
    if (
      (!forEvent || price) &&
      (!/^\d+([.,]\d{1,2})?$/.test(price) ||
        priceCents < 1 ||
        priceCents > 2147483647)
    )
      return setError(
        'Bitte einen Preis von 0,01 € bis 21.474.836,47 € mit höchstens zwei Nachkommastellen eingeben.',
      )
    const active = form.has('active')
    if (
      !forEvent &&
      product?.active &&
      !active &&
      !window.confirm(
        product.name +
          ' für alle Veranstaltungen deaktivieren? Bereits bezahlte Bestellungen bleiben erhalten.',
      )
    )
      return
    setSaving(true)
    try {
      const signal = AbortSignal.timeout(10000)
      const path = forEvent
        ? '/api/admin/events/' + festival.id + '/products/' + product.id
        : product
          ? '/api/admin/products/' + product.id
          : '/api/admin/products'
      const assignment = {
        priceOverrideCents: price ? priceCents : null,
        active,
      }
      const response = await fetch(path, {
        method: product ? 'PUT' : 'POST',
        signal,
        headers: {
          ...(await csrfHeaders(signal)),
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(
          forEvent
            ? assignment
            : { name, category: form.get('category'), priceCents, active },
        ),
      })
      if (!response.ok) throw new Error()
      if (forEvent) saved(product, { productId: product.id, ...assignment })
      else saved(await response.json())
    } catch {
      setError(
        'Speichern fehlgeschlagen. Bitte Anmeldung und Verbindung prüfen.',
      )
    } finally {
      setSaving(false)
    }
  }
  return (
    <form onSubmit={submit}>
      <fieldset disabled={saving}>
        {forEvent ? (
          <>
            <h2>{product.name}</h2>
            <small>
              {festival.name} · Standardpreis {money(product.priceCents)}
            </small>
            <div className="fields">
              <label>
                Abweichender Preis in € (optional)
                <input
                  inputMode="decimal"
                  name="price"
                  placeholder={decimal(product.priceCents)}
                  defaultValue={decimal(offer?.priceOverrideCents)}
                />
              </label>
            </div>
            <label className="check">
              <input
                type="checkbox"
                name="active"
                defaultChecked={offer?.active ?? false}
              />
              Beim {festival.name} anbieten
            </label>
            <small>Ohne abweichenden Preis gilt der Standardpreis.</small>
          </>
        ) : (
          <>
            <h2>{product ? 'Produkt bearbeiten' : 'Produkt anlegen'}</h2>
            <small>Globaler Produktkatalog</small>
            <div className="fields">
              <label>
                Produktname
                <input name="name" defaultValue={product?.name} />
              </label>
              <label>
                Kategorie
                <select name="category" defaultValue={product?.category}>
                  <option value="FOOD">Essen</option>
                  <option value="DRINK">Getränk</option>
                </select>
              </label>
              <label>
                Standardpreis in €
                <input
                  inputMode="decimal"
                  name="price"
                  placeholder="z. B. 3,50"
                  defaultValue={decimal(product?.priceCents)}
                />
              </label>
            </div>
            <label className="check">
              <input
                type="checkbox"
                name="active"
                defaultChecked={product?.active ?? true}
              />
              Produkt global aktiv
            </label>
            <small>
              Deaktivierte Produkte sind bei keinem Fest erhältlich.
            </small>
          </>
        )}
        {error && <p role="alert">{error}</p>}
        <div className="actions">
          <button type="button" onClick={cancel}>
            Abbrechen
          </button>
          <button className="save">Speichern</button>
        </div>
      </fieldset>
    </form>
  )
}
