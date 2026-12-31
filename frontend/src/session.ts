export const roles = {
  F: 'Frauenkasse',
  M: 'Männerkasse',
  GRILL: 'Grillplatz',
  ADMIN: 'Administration',
} as const

export type Role = keyof typeof roles

export async function currentRole(signal?: AbortSignal): Promise<Role | null> {
  const response = await fetch('/api/session', { cache: 'no-store', signal })
  if (response.status === 401) return null
  if (!response.ok) throw new Error()
  const { role } = await response.json()
  if (!Object.hasOwn(roles, role)) throw new Error()
  return role
}

export async function csrfHeaders(signal?: AbortSignal) {
  const csrf = await fetch('/api/csrf', { cache: 'no-store', signal })
  if (!csrf.ok) throw new Error()
  const { headerName, token } = await csrf.json()
  return { [headerName]: token }
}

export async function post(
  path: string,
  fields: Record<string, string> = {},
  signal?: AbortSignal,
) {
  return fetch(path, {
    method: 'POST',
    signal,
    headers: await csrfHeaders(signal),
    body: new URLSearchParams(fields),
  })
}
