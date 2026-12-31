import { useEffect, useState, type FormEvent } from 'react'
import { currentRole, post, roles, type Role } from './session'
import StationIcon from './StationIcon'
import Grill from './Grill'
import Register from './Register'

const stations = Object.keys(roles) as Role[]

export default function App() {
  const [role, setRole] = useState<Role | null>(null)
  const [selected, setSelected] = useState<Role | null>(null)
  const [busy, setBusy] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    currentRole()
      .then((value) => {
        if (active) setRole(value)
      })
      .catch(() => {
        if (active)
          setError('Server nicht erreichbar. Bitte Verbindung prüfen.')
      })
      .finally(() => {
        if (active) setBusy(false)
      })
    return () => {
      active = false
    }
  }, [])

  function choose(station: Role | null) {
    setError('')
    setSelected(station)
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || !selected) return
    const form = event.currentTarget
    const data = new FormData(form)
    const admin = selected === 'ADMIN'
    setBusy(true)
    setError('')
    try {
      const result = admin
        ? await post('/api/admin/login', {
            username: String(data.get('username')),
            password: String(data.get('password')),
          })
        : await post('/api/pin/login', {
            role: selected,
            pin: String(data.get('pin')),
          })
      if (result.status === 409) {
        setError(
          'Diese Kasse ist bereits angemeldet. Melde sie zuerst auf dem anderen Handy ab.',
        )
        form.reset()
        return
      }
      if (result.status === 401 || result.status === 429) {
        const delay = result.headers.get('Retry-After') ?? '60'
        setError(
          result.status === 429
            ? `Dieser Arbeitsplatz ist gesperrt. Versuche es in ${delay} Sekunden erneut.`
            : admin
              ? 'Benutzername oder Passwort ist falsch.'
              : 'Die PIN ist falsch. Bitte erneut eingeben.',
        )
        form.reset()
        form.querySelector('input')?.focus()
        return
      }
      if (result.status !== 204) throw new Error()
      const confirmed = await currentRole()
      if (!confirmed) throw new Error()
      setRole(confirmed)
      choose(null)
    } catch {
      setError(
        'Anmeldung fehlgeschlagen. Prüfe die Verbindung und versuche es erneut.',
      )
      form.reset()
    } finally {
      setBusy(false)
    }
  }

  async function logout() {
    setBusy(true)
    try {
      const response = await post('/api/logout')
      if (!response.ok) throw new Error()
      setRole(null)
      choose(null)
    } catch {
      setError('Abmeldung fehlgeschlagen. Bitte erneut versuchen.')
    } finally {
      setBusy(false)
    }
  }

  if (role === 'GRILL')
    return (
      <Grill
        onSessionChange={setRole}
        logout={logout}
        busy={busy}
        error={error}
      />
    )
  if (role === 'F' || role === 'M') {
    return (
      <Register
        key={role}
        role={role}
        onSessionChange={setRole}
        logout={logout}
        busy={busy}
        error={error}
      />
    )
  }

  return (
    <main>
      <div className="brand">
        <StationIcon name="market" /> Festkasse
      </div>
      {role ? (
        <section className="panel">
          <span className={'icon ' + role}>
            <StationIcon name={role} />
          </span>
          <p>Angemeldet als</p>
          <h1>{roles[role]}</h1>
          <button
            type="button"
            className="primary"
            disabled={busy}
            onClick={logout}
          >
            Abmelden
          </button>
        </section>
      ) : selected ? (
        <section className="panel">
          <button
            className="back"
            type="button"
            onClick={() => choose(null)}
            disabled={busy}
          >
            <StationIcon name="back" /> Zurück
          </button>
          <span className={'icon ' + selected}>
            <StationIcon name={selected} />
          </span>
          <h1>{roles[selected]}</h1>
          <form onSubmit={submit}>
            {selected === 'ADMIN' ? (
              <>
                <label htmlFor="username">Benutzername</label>
                <input
                  id="username"
                  name="username"
                  autoComplete="username"
                  autoFocus
                  required
                />
                <label htmlFor="password">Passwort</label>
                <input
                  id="password"
                  name="password"
                  type="password"
                  autoComplete="current-password"
                  required
                />
              </>
            ) : (
              <>
                <label htmlFor="pin">Sechsstellige PIN</label>
                <input
                  id="pin"
                  name="pin"
                  type="password"
                  autoFocus
                  autoComplete="off"
                  inputMode="numeric"
                  pattern="[0-9]{6}"
                  maxLength={6}
                  required
                />
              </>
            )}
            {error && <p role="alert">{error}</p>}
            <button type="submit" className="primary" disabled={busy}>
              Anmelden
            </button>
          </form>
        </section>
      ) : (
        <>
          <h1>Wo arbeitest du?</h1>
          <p>Wähle deinen Arbeitsplatz, um dich anzumelden.</p>
          <div className="choices">
            {stations.map((station) => (
              <button
                key={station}
                type="button"
                className="choice"
                disabled={busy}
                onClick={() => choose(station)}
              >
                <span className={'icon ' + station}>
                  <StationIcon name={station} />
                </span>
                {roles[station]}
                <StationIcon name="arrow" />
              </button>
            ))}
          </div>
        </>
      )}
      {!selected && error && <p role="alert">{error}</p>}
    </main>
  )
}
