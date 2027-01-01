import { test, expect, type Page } from '@playwright/test'

test.use({ viewport: { width: 1280, height: 800 } })

async function login(page: Page) {
  await page.goto('/')
  await page.getByRole('button', { name: 'Administration' }).click()
  await page.getByLabel('Benutzername').fill('admin')
  await page.getByLabel('Passwort').fill('Test-admin!')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
}

test('Nur angemeldete Admins sehen das aktive Fest und die Kassenpreise', async ({
  page,
}) => {
  await login(page)
  await expect(page.getByRole('heading', { name: 'Testfest' })).toBeVisible()
  await expect(page.getByRole('row', { name: /Köfte/ })).toContainText('6,00 €')
  await expect(page.getByRole('row', { name: /Ayran/ })).toContainText('1,50 €')
  await page.getByRole('button', { name: 'Abmelden' }).click()
  await expect(
    page.getByRole('button', { name: 'Administration' }),
  ).toBeVisible()
  await expect(page.getByText('Testfest')).toHaveCount(0)
  expect((await page.request.get('/api/admin/products')).status()).toBe(401)
})

const button = (page: Page, name: string) =>
  page.getByRole('button', { name, exact: true })
const row = (page: Page, name: string) =>
  page.getByRole('row').filter({ hasText: name })
async function newProduct(page: Page, name: string) {
  await button(page, 'Produktkatalog').click()
  await button(page, 'Produkt anlegen').click()
  await page.getByLabel('Produktname').fill(name)
  await page.getByLabel('Kategorie').selectOption({ label: 'Getränk' })
  await page.getByLabel('Standardpreis in €').fill('1,25')
  await button(page, 'Speichern').click()
  await expect(row(page, name)).toContainText('1,25 €')
}
test('Neuer Katalogeintrag bleibt bis zur Auswahl vom Fest ausgeschlossen', async ({
  page,
}) => {
  await login(page)
  const name = 'Tee ' + crypto.randomUUID().slice(0, 6)
  await newProduct(page, name)
  await page.reload()
  await expect(row(page, name)).toContainText('Getränk')
  await expect(row(page, name)).toContainText('Nicht im Angebot')
  expect(await (await page.request.get('/api/products')).text()).not.toContain(
    name,
  )
})

test('Pflichtfelder und ungültige Preise werden vor dem Speichern erklärt', async ({
  page,
}) => {
  await login(page)
  await button(page, 'Produktkatalog').click()
  await button(page, 'Produkt anlegen').click()
  const save = button(page, 'Speichern')
  await page.getByLabel('Produktname').fill('   ')
  await save.click()
  await expect(page.getByRole('alert')).toContainText('Produktnamen')
  await page.getByLabel('Produktname').fill('Tee')
  for (const price of ['', '0', '-1', '1,234', '1e2', '21474836,48']) {
    await page.getByLabel('Standardpreis in €').fill(price)
    await save.click()
    await expect(page.getByRole('alert')).toContainText('Preis')
  }
  await button(page, 'Abbrechen').click()
  await expect(button(page, 'Produkt anlegen')).toBeVisible()
})

test('Bearbeiten und globales Deaktivieren mit Sicherheitsabfrage am Tablet', async ({
  page,
}) => {
  await page.setViewportSize({ width: 768, height: 1024 })
  await login(page)
  const name = 'Saft ' + crypto.randomUUID().slice(0, 6)
  await newProduct(page, name)
  const edit = (title: string) =>
    row(page, title).getByRole('button', { name: 'Bearbeiten' })
  await edit(name).click()
  const renamed = 'Apfel' + name
  await page.getByLabel('Produktname').fill(renamed)
  await page.getByLabel('Standardpreis in €').fill('2.50')
  await page.getByLabel('Produkt global aktiv').uncheck()
  const save = button(page, 'Speichern')
  await expect(save).toBeInViewport()
  page.once('dialog', (dialog) => dialog.dismiss())
  await save.click()
  await expect(save).toBeVisible()
  page.once('dialog', (dialog) => dialog.accept())
  await save.click()
  await expect(row(page, renamed)).toContainText('Deaktiviert')
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Testfest' })).toBeVisible()
  await expect(row(page, renamed)).toHaveCount(0)
  await button(page, 'Produktkatalog').click()
  await expect(row(page, renamed)).toContainText('2,50 €')
  await edit(renamed).click()
  await page.getByLabel('Produkt global aktiv').check()
  await save.click()
  await expect(row(page, renamed)).toContainText('Aktiv')
  await expect(
    page.locator('html').evaluate((el) => el.scrollWidth),
  ).resolves.toBe(768)
})

async function offer(page: Page, name: string, active: boolean, price: string) {
  await row(page, name).getByRole('button', { name: 'Ändern' }).click()
  await page.getByLabel('Beim Testfest anbieten').setChecked(active)
  await page.getByLabel(/Abweichender Preis/).fill(price)
  await button(page, 'Speichern').click()
}

test('Festpreis überschreiben, zurücksetzen und Produkt nur aus dem Sortiment nehmen', async ({
  page,
}) => {
  await login(page)
  const name = 'Wasser ' + crypto.randomUUID().slice(0, 6)
  await newProduct(page, name)
  await button(page, 'Sortiment fürs Fest').click()
  await offer(page, name, true, '0')
  await expect(page.getByRole('alert')).toContainText('Preis')
  await page.getByLabel(/Abweichender Preis/).fill('1,75')
  await button(page, 'Speichern').click()
  await expect(row(page, name)).toContainText('1,75 €')
  await page.reload()
  await expect(row(page, name)).toContainText('Nur für dieses Fest')
  const menu = async () =>
    (await (await page.request.get('/api/products')).json()).find(
      (p: { name: string }) => p.name === name,
    )
  expect(await menu()).toMatchObject({ priceCents: 175 })
  await offer(page, name, true, '')
  await expect(row(page, name).getByText('1,25 €')).toHaveCount(2)
  expect(await menu()).toMatchObject({ priceCents: 125 })
  await offer(page, name, false, '')
  await expect(row(page, name)).toContainText('Nicht im Angebot')
  expect(await menu()).toBeUndefined()
  await button(page, 'Produktkatalog').click()
  await expect(row(page, name)).toContainText('Aktiv')
})

async function register(page: Page, station: string, pin: string) {
  await page.goto('/')
  await button(page, station).click()
  await page.getByLabel('Sechsstellige PIN').fill(pin)
  await button(page, 'Anmelden').click()
  await expect(page.getByText('Live verbunden')).toBeVisible()
  await expect(
    page.getByRole('button', { name: /Köfte hinzufügen/ }),
  ).toBeVisible()
}

async function release(page: Page) {
  const { headerName, token } = await (
    await page.request.get('/api/csrf')
  ).json()
  await page.request.post('/api/logout', { headers: { [headerName]: token } })
  await page.close()
}

test('Livepreise auf beiden Kassen schützen laufende und bezahlte Bestellungen', async ({
  page,
  browser,
}) => {
  const f = await browser.newPage()
  const m = await browser.newPage()
  const name = 'Limo ' + crypto.randomUUID().slice(0, 6)
  const tile = (device: Page) =>
    device.getByRole('button', { name: new RegExp(name + ' hinzufügen') })
  try {
    await login(page)
    await newProduct(page, name)
    await button(page, 'Sortiment fürs Fest').click()
    await register(f, 'Frauenkasse', '012345')
    await register(m, 'Männerkasse', '234567')
    await offer(page, name, true, '1,50')
    for (const device of [f, m]) {
      await expect(tile(device)).toContainText('1,50 €')
      await tile(device).click()
      await button(device, 'Warenkorb prüfen').click()
    }
    await button(m, 'Bezahlt & absenden').click()
    await expect(button(m, 'Nächster Gast')).toBeVisible()
    await offer(page, name, true, '2,00')
    await expect(f.getByRole('alert')).toContainText('erneut prüfen')
    await expect(tile(f)).toContainText('2,00 €')
    await expect(button(f, 'Bezahlt & absenden')).toHaveCount(0)
    await button(f, 'Warenkorb prüfen').click()
    await expect(f.getByLabel('Gesamtsumme')).toHaveText('2,00 €')
    await expect(m.getByText('1,50 €')).toBeVisible()
    await button(m, 'Nächster Gast').click()
    await expect(tile(m)).toContainText('2,00 €')
    await expect(m.getByRole('alert')).toHaveCount(0)
    await button(page, 'Produktkatalog').click()
    await row(page, name).getByRole('button', { name: 'Bearbeiten' }).click()
    await page.getByLabel('Produkt global aktiv').uncheck()
    page.once('dialog', (dialog) => dialog.accept())
    await button(page, 'Speichern').click()
    await expect(row(page, name)).toContainText('Deaktiviert')
    await expect(tile(m)).toHaveCount(0)
    await expect(button(f, 'Warenkorb prüfen')).toBeDisabled()
    const events = await (await page.request.get('/api/admin/events')).json()
    const event = events.find((e: { active: boolean }) => e.active)
    const sales = await (
      await page.request.get('/api/admin/events/' + event.id + '/sales')
    ).json()
    expect(sales.products).toContainEqual(
      expect.objectContaining({ name, quantity: 1, totalCents: 150 }),
    )
  } finally {
    await Promise.all([release(f), release(m)])
  }
})

test('Touchziele und Kassenpreise passen auf Tablet und Laptop', async ({
  page,
}) => {
  await login(page)
  for (const viewport of [
    { width: 768, height: 1024 },
    { width: 1366, height: 768 },
  ]) {
    await page.setViewportSize(viewport)
    for (const tab of ['Produktkatalog', 'Sortiment fürs Fest']) {
      await button(page, tab).click()
      const action = row(page, 'Köfte').getByRole('button')
      await expect(action).toBeInViewport({ ratio: 1 })
      expect((await action.boundingBox())!.height).toBeGreaterThanOrEqual(44)
      expect(await page.locator('html').evaluate((el) => el.scrollWidth)).toBe(
        viewport.width,
      )
    }
  }
})

test('Nach Ladefehler muss die Kasse auch den geänderten Standardpreis erneut prüfen', async ({
  page,
  browser,
}) => {
  const phone = await browser.newPage()
  const name = 'Kaffee ' + crypto.randomUUID().slice(0, 6)
  try {
    await login(page)
    await newProduct(page, name)
    await button(page, 'Sortiment fürs Fest').click()
    await offer(page, name, true, '')
    await expect(row(page, name).getByText('1,25 €')).toHaveCount(2)
    await register(phone, 'Männerkasse', '234567')
    await phone
      .getByRole('button', { name: new RegExp(name + ' hinzufügen') })
      .click()
    await button(phone, 'Warenkorb prüfen').click()
    await expect(phone.getByLabel('Gesamtsumme')).toHaveText('1,25 €')
    await phone.route('**/api/products', (route) => route.abort(), { times: 1 })
    await button(page, 'Produktkatalog').click()
    await row(page, name).getByRole('button', { name: 'Bearbeiten' }).click()
    await page.getByLabel('Standardpreis in €').fill('1,75')
    await button(page, 'Speichern').click()
    await button(phone, 'Erneut laden').click()
    await expect(phone.getByRole('alert')).toContainText('erneut prüfen')
    await button(phone, 'Warenkorb prüfen').click()
    await expect(phone.getByLabel('Gesamtsumme')).toHaveText('1,75 €')
    await button(page, 'Sortiment fürs Fest').click()
    await offer(page, name, false, '')
    await expect(row(page, name)).toContainText('Nicht im Angebot')
  } finally {
    await release(phone)
  }
})
