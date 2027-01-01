import assert from 'node:assert/strict'
import { get } from 'node:https'
import { chromium, expect as baseExpect } from '@playwright/test'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { hashSync } from 'bcryptjs'

const root = fileURLToPath(new URL('../../', import.meta.url))
const project = 'fest-test-' + randomUUID()
const directory = mkdtempSync(join(tmpdir(), 'fest-'))
const envFile = join(directory, 'test.env')
const env = { ...process.env }
const pi = process.argv.includes('--pi')
// Allow the emulated JVM to finish within the checkout's own 12 s request timeout.
const expect = pi ? baseExpect.configure({ timeout: 15000 }) : baseExpect
if (pi) env.DOCKER_DEFAULT_PLATFORM = 'linux/arm64'
const up = ['up', '--no-build', '--wait', '--wait-timeout', '180']
if (pi) up.push('--pull', 'never')
const settings = {
  DB_NAME: 'festtest',
  DB_USER: 'festtest',
  DB_PASSWORD: randomUUID(),
  PIN_F_HASH: hashSync('012345', 4),
  PIN_M_HASH: hashSync('234567', 4),
  PIN_GRILL_HASH: hashSync('345678', 4),
  ADMIN_PASSWORD_HASH: hashSync('Test-admin!', 4),
  HTTP_PORT: 0,
  APP_IMAGE: pi ? 'bestellsystem:pi' : 'bestellsystem:smoke-test',
  FEST_HOST: 'localhost',
  HTTPS_BIND: '127.0.0.1',
  HTTPS_PORT: 0,
}
for (const key of Object.keys(settings)) delete env[key]
writeFileSync(
  envFile,
  Object.entries(settings)
    .map(([k, v]) => k + "='" + v + "'")
    .join('\n'),
  { mode: 0o600 },
)
const files = ['-f', 'compose.app.yaml']
function compose(args, options = {}) {
  return execFileSync(
    'docker',
    ['compose', '-p', project, '--env-file', envFile, ...files, ...args],
    {
      cwd: root,
      env,
      encoding: 'utf8',
      stdio: 'inherit',
      ...options,
    },
  )
}
const output = (...args) =>
  compose(args, { stdio: ['ignore', 'pipe', 'inherit'] }).trim()
async function login(page, base, role, pin) {
  await page.goto(base)
  await page.getByRole('button', { name: role }).click()
  await page.getByLabel('Sechsstellige PIN').fill(pin)
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Live verbunden')).toBeVisible({ timeout: 15000 })
}
async function sale(base, tls) {
  const browser = await chromium.launch({
    channel:
      process.env.PW_CHANNEL ||
      (process.platform === 'win32' ? 'msedge' : 'chromium'),
  })
  try {
    // The test CA has already been checked in Node and is never installed on the host.
    const grill = await browser.newPage({ ignoreHTTPSErrors: tls })
    const phone = await browser.newPage({ ignoreHTTPSErrors: tls })
    await login(grill, base, 'Grillplatz', '345678')
    if (tls) await expect(grill.getByText('F001')).toBeVisible()
    await login(phone, base, 'Frauenkasse', '012345')
    await phone.getByRole('button', { name: /Köfte hinzufügen/ }).click()
    await phone.getByRole('button', { name: 'Warenkorb prüfen' }).click()
    const start = Date.now()
    await phone.getByRole('button', { name: 'Bezahlt & absenden' }).click()
    const number = tls ? 'F002' : 'F001'
    await expect(phone.getByText(number)).toBeVisible()
    console.log(number, 'sichtbar nach', Date.now() - start, 'ms')
    const ticket = grill.getByRole('article', { name: number })
    await expect(ticket).toContainText('1 × Köfte')
    if (tls) {
      const cookies = await phone.context().cookies()
      assert.ok(cookies.some((c) => c.name === 'JSESSIONID' && c.secure))
      await ticket.getByRole('button', { name: 'Fertig' }).click()
      await expect(phone.getByText(number + ' ist fertig')).toBeVisible()
    }
  } finally {
    await browser.close()
  }
}
const tlsFile = ['-f', 'compose.https.yaml']
let started = false
try {
  const tls = JSON.parse(
    output(...tlsFile, 'config', '--format', 'json'),
  ).services
  assert.ok(!tls.app.ports?.length && !tls.db.ports?.length)
  if (!pi) compose(['build', 'app'])
  started = true
  compose(up)
  const url = 'http://' + output('port', 'app', '8081')
  assert.equal(
    (await (await fetch(url + '/actuator/health')).json()).status,
    'UP',
  )
  assert.deepEqual(await (await fetch(url + '/api/products')).json(), [])
  assert.match(await (await fetch(url)).text(), /\/assets\/.*\.js/)
  console.log('OK: Compose, Health, leeres Sortiment und React-Build')
  compose(
    [
      'exec',
      '-T',
      'db',
      'psql',
      '-U',
      'festtest',
      '-d',
      'festtest',
      '-v',
      'ON_ERROR_STOP=1',
    ],
    {
      input: readFileSync(
        new URL('../e2e/db/V9000__test_festival.sql', import.meta.url),
      ),
      stdio: ['pipe', 'inherit', 'inherit'],
    },
  )
  await sale(url, false)
  console.log('OK: Kasse und Grill live über HTTP')
  compose(['down'])
  files.push(...tlsFile)
  compose(up)
  const httpsUrl =
    'https://localhost:' + output('port', 'proxy', '443').split(':').at(-1)
  const ca = output(
    'exec',
    '-T',
    'proxy',
    'cat',
    '/data/caddy/pki/authorities/local/root.crt',
  )
  await new Promise((resolve, reject) => {
    get(
      httpsUrl + '/actuator/health',
      { ca, family: 4, timeout: 10000 },
      (res) => {
        res.resume()
        if (res.statusCode === 200) resolve()
        else reject(new Error('HTTPS ' + res.statusCode))
      },
    )
      .on('error', reject)
      .on('timeout', function () {
        this.destroy(new Error('HTTPS timeout'))
      })
  })
  await sale(httpsUrl, true)
  console.log(
    'OK: Datenerhalt nach Neuerstellung, HTTPS, WSS, F002 und Übergabe',
  )
} finally {
  // Only this run's unique test project owns these volumes.
  try {
    if (started) compose(['down', '--volumes'], { timeout: 60000 })
  } finally {
    rmSync(directory, { recursive: true })
  }
}
