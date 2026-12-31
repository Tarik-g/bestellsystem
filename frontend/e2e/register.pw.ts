import { test, expect, type Page } from '@playwright/test'

async function login(page: Page, role = 'Frauenkasse') {
  await page.goto('/')
  await page.getByRole('button', { name: role }).click()
  await page
    .getByLabel('Sechsstellige PIN')
    .fill(role === 'Frauenkasse' ? '012345' : '234567')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Live verbunden')).toBeVisible()
}

test.afterEach(async ({ page }) => {
  const { headerName, token } = await (
    await page.request.get('/api/csrf')
  ).json()
  await page.request.post('/api/logout', { headers: { [headerName]: token } })
})

test('Mehrfaches Tippen addiert Mengen und Gesamtpreis', async ({ page }) => {
  await login(page)
  const food = page.getByRole('button', { name: /Köfte hinzufügen/ })
  await food.click()
  await food.click()
  await page.getByRole('button', { name: /Ayran hinzufügen/ }).click()
  await expect(page.getByText('13,50 €')).toBeVisible()
  await expect(food).toContainText('2')
  await expect(
    page.getByRole('button', { name: 'Warenkorb prüfen' }),
  ).toBeEnabled()
})

test('Sortiment zeigt Festpreise und startet mit leerem Warenkorb', async ({
  page,
}) => {
  await login(page)
  await expect(
    page.getByRole('button', { name: /Köfte hinzufügen/ }),
  ).toContainText('6,00 €')
  await expect(
    page.getByRole('button', { name: /Ayran hinzufügen/ }),
  ).toContainText('1,50 €')
  await expect(
    page.getByRole('button', { name: 'Warenkorb prüfen' }),
  ).toBeDisabled()
  await expect(page.getByText('0,00 €')).toBeVisible()
})

const button = (page: Page, name: string | RegExp) =>
  page.getByRole('button', { name })

test('Prüfen, Mengen korrigieren und zurück zur Auswahl', async ({ page }) => {
  await login(page)
  await button(page, /Köfte hinzufügen/).click()
  await button(page, /Warenkorb prüfen/).click()
  await expect(
    page.getByRole('heading', { name: 'Warenkorb prüfen' }),
  ).toBeVisible()
  await button(page, 'Mehr Köfte').click()
  await expect(page.getByLabel('Gesamtsumme')).toHaveText('12,00 €')
  await button(page, 'Zurück zur Auswahl').click()
  await expect(button(page, /Köfte hinzufügen/)).toContainText('2')
  await button(page, 'Warenkorb prüfen').click()
  await button(page, 'Weniger Köfte').click()
  await button(page, 'Weniger Köfte').click()
  await expect(button(page, 'Warenkorb prüfen')).toBeDisabled()
})

test('Mischbestellung mit Rückgeld bleibt bis zum nächsten Gast sichtbar', async ({
  page,
}) => {
  await login(page)
  await button(page, /Köfte hinzufügen/).click()
  await button(page, /Ayran hinzufügen/).click()
  await button(page, 'Warenkorb prüfen').click()
  await page.getByLabel('Gegeben').fill('5')
  const pay = button(page, 'Bezahlt & absenden')
  await expect(pay).toBeDisabled()
  await expect(page.getByRole('alert')).toContainText('2,50 €')
  await button(page, /^10\s*€/).click()
  await expect(page.getByLabel('Rückgeld')).toHaveText('2,50 €')
  const submitted = page.waitForResponse(
    (r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST',
  )
  await pay.click()
  const receipt = await (await submitted).json()
  expect(receipt).toMatchObject({
    paymentStatus: 'PAID',
    status: 'OPEN',
    totalCents: 750,
    orderNumber: expect.stringMatching(/^F\d+$/),
  })
  await expect(
    page.getByText(receipt.orderNumber, { exact: true }),
  ).toBeVisible()
  await expect(page.getByLabel('Rückgeld')).toHaveText('2,50 €')
  await expect(button(page, 'Warenkorb prüfen')).toHaveCount(0)
  await page.reload()
  await expect(
    page.getByText(receipt.orderNumber, { exact: true }),
  ).toBeVisible()
  await button(page, 'Nächster Gast').click()
  await expect(button(page, 'Warenkorb prüfen')).toBeDisabled()
})

test('Getränkeverkauf an der Männerkasse ohne Abholnummer und ohne Rückgeldeingabe', async ({
  page,
}) => {
  await login(page, 'Männerkasse')
  await expect(page.getByText('M', { exact: true })).toBeVisible()
  await button(page, /Ayran hinzufügen/).click()
  await button(page, 'Warenkorb prüfen').click()
  await button(page, 'Bezahlt & absenden').click()
  await expect(button(page, 'Nächster Gast')).toBeVisible()
  await expect(page.getByText(/^M\d+$/)).toHaveCount(0)
  await expect(page.getByText(/Getränke selbst abholen/)).toBeVisible()
  await expect(page.getByText('1,50 €')).toBeVisible()
  await button(page, 'Nächster Gast').click()
  await button(page, /^Offen/).click()
  await expect(page.getByText('Keine offenen Bestellungen')).toBeVisible()
})

test('Doppeltipp und Antwortverlust führen auch nach Neuladen nur zu einer Bestellung', async ({
  page,
}) => {
  await login(page)
  const keys: string[] = []
  const ids: number[] = []
  await page.route('**/api/orders', async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    keys.push(route.request().headers()['idempotency-key'])
    const response = await route.fetch()
    ids.push((await response.json()).id)
    if (ids.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await button(page, /Köfte hinzufügen/).click()
  await button(page, 'Warenkorb prüfen').click()
  await button(page, 'Bezahlt & absenden').dblclick()
  await expect(page.getByRole('alert')).toContainText('Bestätigung fehlt')
  expect(ids).toHaveLength(1)
  await page.reload()
  await expect(button(page, 'Mehr Köfte')).toHaveCount(0)
  await button(page, 'Erneut senden').click()
  await expect(button(page, 'Nächster Gast')).toBeVisible()
  expect(keys[0]).toBeTruthy()
  expect(keys).toEqual([keys[0], keys[0]])
  expect(ids).toEqual([ids[0], ids[0]])
  const number = await page.getByText(/^F\d+$/).innerText()
  await button(page, 'Nächster Gast').click()
  await button(page, /^Offen/).click()
  await expect(page.getByText(number, { exact: true })).toHaveCount(1)
})

test('Auf einem schmalen Handy bleiben Sortiment und Warenkorb bedienbar', async ({
  page,
}) => {
  await page.setViewportSize({ width: 320, height: 568 })
  await page.route('**/api/products', (route) =>
    route.fulfill({
      json: Array.from({ length: 20 }, (_, id) => ({
        id: id + 1,
        name: 'Apfelsaftschorle ' + (id + 1),
        priceCents: 150,
        category: 'DRINK',
      })),
    }),
  )
  await login(page)
  const check = button(page, 'Warenkorb prüfen')
  await expect(check).toBeInViewport({ ratio: 1 })
  await button(page, /Apfelsaftschorle 20 hinzufügen/).click()
  await expect(check).toBeInViewport({ ratio: 1 })
  await expect(page.getByText('1 Artikel')).toBeVisible()
  expect(await page.locator('html').evaluate((root) => root.scrollWidth)).toBe(
    320,
  )
  await check.click()
  await expect(button(page, 'Bezahlt & absenden')).toBeInViewport({ ratio: 1 })
  expect(await page.locator('html').evaluate((root) => root.scrollWidth)).toBe(
    320,
  )
})

test('Preiswechsel verlangt vor dem Bezahlen eine neue Prüfung', async ({
  page,
}) => {
  await page.route('**/api/products', async (route) => {
    const response = await route.fetch()
    const menu = await response.json()
    await route.fulfill({
      json: menu.map((product: { name: string }) =>
        product.name === 'Köfte' ? { ...product, priceCents: 500 } : product,
      ),
    })
  })
  await login(page)
  await button(page, /Köfte hinzufügen/).click()
  await button(page, 'Warenkorb prüfen').click()
  await expect(page.getByLabel('Gesamtsumme')).toHaveText('5,00 €')
  await page.unroute('**/api/products')
  await button(page, 'Bezahlt & absenden').click()
  await expect(page.getByRole('alert')).toContainText('Preis geändert')
  await expect(button(page, /Köfte hinzufügen/)).toContainText('6,00 €')
  await button(page, 'Warenkorb prüfen').click()
  await expect(page.getByLabel('Gesamtsumme')).toHaveText('6,00 €')
})

test('Doppeltippen auf Warenkorb prüfen löst noch keinen Verkauf aus', async ({
  page,
}) => {
  await login(page)
  await button(page, /Köfte hinzufügen/).click()
  await button(page, 'Warenkorb prüfen').dblclick()
  await expect(button(page, 'Bezahlt & absenden')).toBeEnabled()
  await expect(page.getByLabel('Gesamtsumme')).toHaveText('6,00 €')
})
