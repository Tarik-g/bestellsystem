import { test, expect, type Page } from '@playwright/test'

async function login(page: Page, station: string, pin: string) {
  await page.goto('/')
  await page.getByRole('button', { name: station }).click()
  await page.getByLabel('Sechsstellige PIN').fill(pin)
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Live verbunden')).toBeVisible()
}

async function csrf(page: Page) {
  const { headerName, token } = await (
    await page.request.get('/api/csrf')
  ).json()
  return { [headerName]: token }
}

test('Ein Tipp auf Fertig meldet die Nummer live an die Frauenkasse und übersteht Neuladen', async ({
  page,
  browser,
}) => {
  const grill = await browser.newPage({
    viewport: { width: 1024, height: 768 },
  })
  try {
    await login(grill, 'Grillplatz', '345678')
    await login(page, 'Frauenkasse', '012345')
    await page.getByRole('button', { name: /^Offen/ }).click()
    const products = await (await page.request.get('/api/products')).json()
    const result = await page.request.post('/api/orders', {
      headers: {
        ...(await csrf(page)),
        'Idempotency-Key': crypto.randomUUID(),
      },
      data: {
        items: products.map(({ id }: { id: number }) => ({
          productId: id,
          quantity: 2,
        })),
      },
    })
    expect(result.status()).toBe(201)
    const { orderNumber } = await result.json()
    for (const device of [page, grill]) {
      await expect(device.getByText(orderNumber)).toBeVisible()
      await expect(device.getByText('2 × Köfte')).toBeVisible()
    }
    await expect(page.getByText('2 × Ayran')).toBeVisible()
    await expect(grill.getByText('2 × Ayran')).toHaveCount(0)
    const totals = grill.getByRole('complementary', {
      name: 'Noch zuzubereiten',
    })
    await expect(totals).toContainText('Köfte')
    await expect(totals).toContainText('2')
    const row = grill.getByRole('article', { name: orderNumber })
    await expect(row.getByRole('button')).toHaveCount(1)
    await row.getByRole('button', { name: 'Fertig', exact: true }).click()
    for (const device of [page, grill]) {
      await expect(device.getByText('Keine offenen Bestellungen')).toBeVisible()
    }
    const finished = page.getByRole('region', { name: 'Fertig am Grill' })
    await expect(finished).toContainText(orderNumber + ' ist fertig')
    await page.reload()
    await expect(finished).toContainText(orderNumber + ' ist fertig')
    await finished
      .getByRole('button', { name: orderNumber + ' gesehen' })
      .click()
    await expect(finished).toHaveCount(0)
    await page.reload()
    await expect(page.getByText('Live verbunden')).toBeVisible()
    await expect(finished).toHaveCount(0)
  } finally {
    await page.request.post('/api/logout', { headers: await csrf(page) })
    await grill.close()
  }
})

test('F und M verkaufen gleichzeitig, der Grill schließt beide Aufträge einzeln ab', async ({
  page: f,
  browser,
}) => {
  const m = await browser.newPage({ viewport: { width: 390, height: 844 } })
  const grill = await browser.newPage({
    viewport: { width: 1024, height: 768 },
  })
  const phones = [f, m]
  const pay = (phone: Page) =>
    phone.getByRole('button', { name: 'Bezahlt & absenden' })
  const ticket = (number: string) =>
    grill.getByRole('article', { name: number, exact: true })
  try {
    await Promise.all([
      login(f, 'Frauenkasse', '012345'),
      login(m, 'Männerkasse', '234567'),
      login(grill, 'Grillplatz', '345678'),
    ])
    await Promise.all(
      phones.map(async (phone) => {
        await phone.getByRole('button', { name: /Köfte hinzufügen/ }).click()
        await phone
          .getByRole('button', {
            name: phone === f ? /Ayran hinzufügen/ : /Köfte hinzufügen/,
          })
          .click()
        await phone.getByRole('button', { name: 'Warenkorb prüfen' }).click()
        await expect(phone.getByLabel('Gesamtsumme')).toHaveText(
          phone === f ? '7,50 €' : '12,00 €',
        )
        await expect(pay(phone)).toBeEnabled()
      }),
    )
    await Promise.all(phones.map((phone) => pay(phone).click()))
    const fNumber = await f.getByText(/^F\d+$/).innerText()
    const mNumber = await m.getByText(/^M\d+$/).innerText()
    await expect(grill.getByRole('article')).toHaveCount(2)
    await expect(ticket(fNumber)).toContainText('1 × Köfte')
    await expect(ticket(mNumber)).toContainText('2 × Köfte')
    await expect(grill.getByText(/Ayran/)).toHaveCount(0)
    const totals = grill.getByRole('complementary', {
      name: 'Noch zuzubereiten',
    })
    await expect(totals.getByText('3', { exact: true })).toBeVisible()
    await Promise.all(
      phones.map(async (phone) => {
        await phone.getByRole('button', { name: 'Nächster Gast' }).click()
        await phone.getByRole('button', { name: /^Offen/ }).click()
        const list = phone.getByRole('region', { name: 'Offene Bestellungen' })
        await expect(list).toContainText(phone === f ? fNumber : mNumber)
        await expect(list).not.toContainText(phone === f ? mNumber : fNumber)
      }),
    )
    await ticket(fNumber).getByRole('button', { name: 'Fertig' }).click()
    await expect(f.getByText(fNumber + ' ist fertig')).toBeVisible()
    await expect(f.getByText('Keine offenen Bestellungen')).toBeVisible()
    await expect(totals.getByText('2', { exact: true })).toBeVisible()
    await f.getByRole('button', { name: fNumber + ' gesehen' }).click()
    await expect(f.getByText(fNumber + ' ist fertig')).toHaveCount(0)
    await ticket(mNumber).getByRole('button', { name: 'Fertig' }).click()
    for (const device of [grill, m])
      await expect(device.getByText('Keine offenen Bestellungen')).toBeVisible()
    for (const phone of phones)
      await expect(
        phone.getByRole('region', { name: 'Fertig am Grill' }),
      ).toHaveCount(0)
  } finally {
    await Promise.all(
      phones.map(async (phone) =>
        phone.request.post('/api/logout', { headers: await csrf(phone) }),
      ),
    )
    await Promise.all([m.close(), grill.close()])
  }
})

test('Ein stiller Verbindungsverlust wird auch ohne Schließen des Sockets erkannt', async ({
  page,
}) => {
  await page.clock.install()
  let connections = 0
  await page.route('**/api/grill/orders', (route) =>
    route.fulfill({ json: [] }),
  )
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    connections++
    ws.send(JSON.stringify({ type: 'READY' }))
    ws.onMessage(() => {}) // Simulate a connection that no longer returns a heartbeat.
  })
  await login(page, 'Grillplatz', '345678')
  const before = connections
  await page.clock.fastForward(16000)
  await page.clock.fastForward(7500)
  await expect(page.getByText('Verbindung unterbrochen')).toBeVisible()
  await page.clock.fastForward(1500)
  await expect(page.getByText('Live verbunden')).toBeVisible()
  expect(connections).toBeGreaterThan(before)
})

test('Eine langsame Antwort überschreibt keine neuere Übergabe', async ({
  page,
}) => {
  let notify: (type: string) => void
  let requests = 0
  let release: () => void
  const hold = new Promise<void>((resolve) => {
    release = resolve
  })
  await page.route('**/api/grill/orders', async (route) => {
    const current = ++requests
    if (current === 2) await hold
    await route.fulfill({ json: current === 2 ? [sample('F008')] : [] })
  })
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    notify = (type) => ws.send(JSON.stringify({ type, orderId: 8 }))
    ws.send(JSON.stringify({ type: 'READY' }))
  })
  await login(page, 'Grillplatz', '345678')
  notify!('ORDER_CREATED')
  await expect.poll(() => requests).toBe(2)
  notify!('ORDER_COMPLETED')
  await expect.poll(() => requests).toBe(3)
  const late = page.waitForResponse('**/api/grill/orders')
  release!()
  await (await late).finished()
  await expect(page.getByText('F008')).toHaveCount(0)
  await expect(page.getByText('Keine offenen Bestellungen')).toBeVisible()
})

test('Doppelte Meldungen lösen keinen weiteren Abruf aus', async ({ page }) => {
  let requests = 0
  let notify: (type: string) => void
  let orders: ReturnType<typeof sample>[] = []
  await page.route('**/api/grill/orders', (route) => {
    requests++
    return route.fulfill({ json: orders })
  })
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    notify = (type) => ws.send(JSON.stringify({ type, orderId: 7 }))
    ws.send(JSON.stringify({ type: 'READY' }))
  })
  await login(page, 'Grillplatz', '345678')
  orders = [sample('F007')]
  notify!('ORDER_CREATED')
  await expect(page.getByText('F007')).toBeVisible()
  expect(requests).toBe(2)
  notify!('ORDER_CREATED')
  orders = []
  notify!('ORDER_COMPLETED')
  await expect(page.getByText('Keine offenen Bestellungen')).toBeVisible()
  expect(requests).toBe(3)
})

test('Nach einem Abbruch ersetzt der neue Stand die veraltete Liste', async ({
  page,
}) => {
  let number = 'M011'
  let connections = 0
  let disconnect: () => void
  await page.route('**/api/grill/orders', (route) =>
    route.fulfill({ json: [sample(number)] }),
  )
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    connections++
    disconnect = () => void ws.close({ code: 1011 })
    ws.send(JSON.stringify({ type: 'READY' }))
  })
  await login(page, 'Grillplatz', '345678')
  await expect(page.getByText('M011')).toBeVisible()
  number = 'M012'
  disconnect!()
  await expect(page.getByText('Verbindung unterbrochen')).toBeVisible()
  await expect(page.getByText('M012')).toBeVisible()
  await expect(page.getByText('M011')).toHaveCount(0)
  await expect(page.getByText('Live verbunden')).toBeVisible()
  expect(connections).toBeGreaterThan(1)
})

function sample(orderNumber: string) {
  return {
    id: Number(orderNumber.slice(1)),
    orderNumber,
    status: 'OPEN',
    createdAt: '2026-07-12T12:30:00Z',
    items: [{ name: 'Köfte', quantity: 2 }],
  }
}

test('Tablet zeigt Wartezeiten, beide Kassen und die offenen Mengen rechts', async ({
  page,
}) => {
  await page.setViewportSize({ width: 1024, height: 768 })
  await page.clock.install({ time: new Date('2026-07-12T12:39:00Z') })
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    ws.send(JSON.stringify({ type: 'READY' }))
    ws.onMessage(() => ws.send(JSON.stringify({ type: 'PONG' })))
  })
  const tickets = [
    sample('F008'),
    {
      ...sample('M003'),
      id: 9,
      items: [
        { name: 'Köfte', quantity: 1 },
        { name: 'Pommes', quantity: 3 },
      ],
    },
  ]
  await page.route('**/api/grill/orders', (r) => r.fulfill({ json: tickets }))
  await login(page, 'Grillplatz', '345678')
  const rows = page.getByRole('article')
  await expect(rows).toHaveText([/F008/, /M003/])
  const aside = page.getByRole('complementary', { name: 'Noch zuzubereiten' })
  await expect(aside).toContainText('Köfte 3')
  await expect(aside).toContainText('Pommes 3')
  expect((await aside.boundingBox())!.x).toBeGreaterThan(
    (await rows.first().boundingBox())!.x,
  )
  const wait = rows.first().getByText('9 Min.', { exact: true })
  await expect(wait).toBeVisible()
  await page.clock.fastForward(60000)
  await expect(rows.first().getByText('10 Min.', { exact: true })).toHaveCSS(
    'color',
    'rgb(181, 76, 18)',
  )
  await page.clock.fastForward(300000)
  await expect(rows.first().getByText('15 Min.', { exact: true })).toHaveCSS(
    'color',
    'rgb(169, 30, 42)',
  )
  await page.setViewportSize({ width: 360, height: 740 })
  expect(await page.locator('html').evaluate((root) => root.scrollWidth)).toBe(
    360,
  )
})

test('Signalton nur einmal je neuer Bestellung, nicht beim Laden oder Statuswechsel', async ({
  page,
}) => {
  const sounds: string[] = []
  await page.addInitScript(
    "document.addEventListener('playing', event => { if (event.target instanceof HTMLAudioElement) console.info('Grillsignal') },true)",
  )
  page.on('console', (message) => {
    if (message.text() === 'Grillsignal') sounds.push(message.text())
  })
  let send: (type: string, id: number) => void
  const orders = [sample('F001')]
  await page.route('**/api/grill/orders', (r) => r.fulfill({ json: orders }))
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    send = (type, orderId) => ws.send(JSON.stringify({ type, orderId }))
    ws.send(JSON.stringify({ type: 'READY' }))
  })
  await login(page, 'Grillplatz', '345678')
  await expect(page.getByText('F001')).toBeVisible()
  expect(sounds).toHaveLength(0)
  orders.push(sample('F002'))
  send!('ORDER_CREATED', 2)
  await expect.poll(() => sounds.length).toBe(1)
  send!('ORDER_CREATED', 2)
  orders.pop()
  send!('ORDER_COMPLETED', 2)
  await expect(page.getByText('F002')).toHaveCount(0)
  await page.getByRole('button', { name: 'Ton ausschalten' }).click()
  orders.push(sample('M003'))
  send!('ORDER_CREATED', 3)
  await expect(page.getByText('M003')).toBeVisible()
  expect(sounds).toHaveLength(1)
})

test('Fehlende Bestätigung lädt den aktuellen Stand vor der nächsten Aktion', async ({
  page,
}) => {
  const orders = [sample('F008')]
  await page.route('**/api/grill/orders', (r) => r.fulfill({ json: orders }))
  await page.route('**/api/grill/orders/8/complete', (r) => {
    orders.pop()
    return r.abort('failed')
  })
  await login(page, 'Grillplatz', '345678')
  await expect(page.getByRole('button', { name: 'Fertig' })).toBeVisible()
  await page.getByRole('button', { name: 'Fertig' }).click()
  await expect(page.getByRole('alert')).toContainText('F008')
  await expect(page.getByText('Keine offenen Bestellungen')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Fertig' })).toHaveCount(0)
})

test('Beim Nachrücken schützt die bestätigte Übergabe die nächste Bestellung vor einem zweiten Tipp', async ({
  page,
}) => {
  await page.clock.install({ time: new Date('2026-07-12T12:39:00Z') })
  await page.setViewportSize({ width: 1024, height: 768 })
  let completed: () => void
  const orders = [sample('F001'), sample('M002'), sample('F003')]
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    ws.send(JSON.stringify({ type: 'READY' }))
    completed = () =>
      ws.send(JSON.stringify({ type: 'ORDER_COMPLETED', orderId: 1 }))
  })
  await page.route('**/api/grill/orders', (r) => r.fulfill({ json: orders }))
  await page.route('**/api/grill/orders/1/complete', async (r) => {
    orders.shift()
    await r.fulfill({ status: 204 })
    completed()
  })
  await login(page, 'Grillplatz', '345678')
  await page.clock.pauseAt(new Date('2026-07-12T12:40:00Z'))
  await page
    .getByRole('article', { name: 'F001' })
    .getByRole('button', { name: 'Fertig' })
    .click()
  await expect(page.getByText('F001')).toHaveCount(0)
  const next = page.getByRole('article', { name: 'M002' }).getByRole('button')
  await expect(next).toBeDisabled()
  await page.clock.fastForward(500)
  await expect(next).toBeEnabled()
})

test('Frauenkasse zeigt fertige Nummern beim nächsten Verkauf, bis sie einzeln gesehen wurden', async ({
  page,
}) => {
  let send: () => void
  const notices: { id: number; orderNumber: string }[] = []
  await page.routeWebSocket('**/api/orders/live', (ws) => {
    ws.send(JSON.stringify({ type: 'READY' }))
    send = () =>
      ws.send(JSON.stringify({ type: 'ORDER_COMPLETED', orderId: 10 }))
  })
  await page.route('**/api/orders/finished', (r) =>
    r.fulfill({ json: notices }),
  )
  await page.route('**/api/orders/finished/10/seen', (r) => {
    notices.shift()
    return r.fulfill({ status: 204 })
  })
  await login(page, 'Frauenkasse', '012345')
  try {
    await page.getByRole('button', { name: /Köfte hinzufügen/ }).click()
    notices.push(
      { id: 10, orderNumber: 'F010' },
      { id: 11, orderNumber: 'F011' },
    )
    send!()
    const messages = page.getByRole('region', { name: 'Fertig am Grill' })
    await expect(messages).toContainText('F010 ist fertig')
    await expect(messages).toContainText('F011 ist fertig')
    await messages.getByRole('button', { name: 'F010 gesehen' }).click()
    await expect(messages).not.toContainText('F010')
    await expect(messages).toContainText('F011')
    await expect(
      page.getByRole('button', { name: /Köfte hinzufügen/ }),
    ).toContainText('1')
  } finally {
    const result = await page.request.post('/api/logout', {
      headers: await csrf(page),
    })
    expect(result.status()).toBe(204)
  }
})

test('Frauenkasse holt eine verpasste Übergabe nach dem Wiederverbinden genau einmal nach', async ({
  page,
  browser,
}) => {
  const grill = await browser.newPage({
    viewport: { width: 1024, height: 768 },
  })
  let disconnect: () => Promise<void>
  await page.routeWebSocket('**/api/orders/live', (socket) => {
    socket.connectToServer()
    disconnect = () => socket.close({ code: 1011 })
  })
  try {
    await login(grill, 'Grillplatz', '345678')
    await login(page, 'Frauenkasse', '012345')
    await page.getByRole('button', { name: /Köfte hinzufügen/ }).click()
    await page.getByRole('button', { name: 'Warenkorb prüfen' }).click()
    await page.getByRole('button', { name: 'Bezahlt & absenden' }).click()
    const number = await page.getByText(/^F\d+$/).innerText()
    await page.getByRole('button', { name: 'Nächster Gast' }).click()
    await page.getByRole('button', { name: /^Offen/ }).click()
    await expect(page.getByText(number, { exact: true })).toBeVisible()

    // Keep retries offline until the real server has recorded the handover.
    await page.route('**/api/session', (route) => route.abort())
    await disconnect!()
    await expect(page.getByText('Verbindung unterbrochen')).toBeVisible()
    await grill
      .getByRole('article', { name: number })
      .getByRole('button', { name: 'Fertig' })
      .click()
    await expect(grill.getByText('Keine offenen Bestellungen')).toBeVisible()
    await expect(page.getByText(number + ' ist fertig')).toHaveCount(0)

    await page.unroute('**/api/session')
    await expect(page.getByText('Live verbunden')).toBeVisible({
      timeout: 10000,
    })
    await expect(page.getByText('Keine offenen Bestellungen')).toBeVisible()
    await expect(page.getByText(number + ' ist fertig')).toHaveCount(1)
    await page.getByRole('button', { name: number + ' gesehen' }).click()
    await expect(page.getByText(number + ' ist fertig')).toHaveCount(0)
  } finally {
    await page.request.post('/api/logout', { headers: await csrf(page) })
    await grill.close()
  }
})
