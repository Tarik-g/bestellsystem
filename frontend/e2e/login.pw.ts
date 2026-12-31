import { test, expect } from '@playwright/test'

test('Eine belegte Kasse kann erst nach Abmeldung auf ein zweites Handy wechseln', async ({
  page,
  browser,
}) => {
  const second = await browser.newPage()
  try {
    for (const phone of [page, second]) {
      await phone.goto('/')
      await phone.getByRole('button', { name: 'Frauenkasse' }).click()
      await phone.getByLabel('Sechsstellige PIN').fill('012345')
      await phone.getByRole('button', { name: 'Anmelden', exact: true }).click()
      if (phone === page)
        await expect(page.getByText('Angemeldet als')).toBeVisible()
    }
    await expect(second.getByRole('alert')).toContainText('bereits angemeldet')
    await page.getByRole('button', { name: 'Abmelden' }).click()
    await expect(
      page.getByRole('button', { name: 'Frauenkasse' }),
    ).toBeVisible()
    await second.getByLabel('Sechsstellige PIN').fill('012345')
    await second.getByRole('button', { name: 'Anmelden', exact: true }).click()
    await expect(second.getByText('Angemeldet als')).toBeVisible()
    await second.getByRole('button', { name: 'Abmelden' }).click()
    await expect(
      second.getByRole('button', { name: 'Frauenkasse' }),
    ).toBeVisible()
  } finally {
    await second.close()
  }
})

test('Administration verwendet Benutzername und Passwort statt einer PIN', async ({
  page,
}) => {
  await page.setViewportSize({ width: 1024, height: 768 })
  await page.goto('/')
  await page.getByRole('button', { name: 'Administration' }).click()
  await expect(page.getByLabel('Benutzername')).toBeVisible()
  await expect(page.getByLabel('Sechsstellige PIN')).toHaveCount(0)
  await page.getByLabel('Benutzername').fill('admin')
  await page.getByLabel('Passwort').fill('Test-admin!')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Angemeldet als')).toBeVisible()
  await expect(
    page.getByRole('heading', { name: 'Administration' }),
  ).toBeVisible()
  await page.getByRole('button', { name: 'Abmelden' }).click()
  await expect(
    page.getByRole('button', { name: 'Administration' }),
  ).toBeVisible()
})

test('Ein falscher Code wird gelöscht und die Sperre wird angezeigt', async ({
  page,
}) => {
  await page.goto('/')
  await page.getByRole('button', { name: 'Grillplatz' }).click()
  const pin = page.getByLabel('Sechsstellige PIN')
  await pin.fill('345678')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Angemeldet als')).toBeVisible()
  await page.getByRole('button', { name: 'Abmelden' }).click()
  await page.getByRole('button', { name: 'Grillplatz' }).click()
  for (let attempt = 0; attempt < 5; attempt++) {
    await pin.fill('000000')
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
    await expect(pin).toHaveValue('')
    await expect(page.getByRole('alert')).toContainText('PIN ist falsch')
  }
  await pin.fill('345678')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByRole('alert')).toContainText('gesperrt')
  await page.getByRole('button', { name: 'Zurück' }).click()
  await page.getByRole('button', { name: 'Männerkasse' }).click()
  await pin.fill('234567')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Angemeldet als')).toBeVisible()
  await page.getByRole('button', { name: 'Abmelden' }).click()
  await expect(page.getByRole('button', { name: 'Männerkasse' })).toBeVisible()
})

test('PIN mit führender Null meldet die Frauenkasse bis zum Abmelden an', async ({
  page,
}) => {
  await page.goto('/')
  await page.getByRole('button', { name: 'Frauenkasse' }).click()
  const pin = page.getByLabel('Sechsstellige PIN')
  await expect(pin).toHaveAttribute('type', 'password')
  await expect(pin).toHaveAttribute('inputmode', 'numeric')
  await pin.fill('012345')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.getByText('Angemeldet als')).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Frauenkasse' })).toBeVisible()
  await page.getByRole('button', { name: 'Abmelden' }).click()
  await expect(page.getByRole('button', { name: 'Frauenkasse' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: 'Frauenkasse' })).toBeVisible()
})

test('Die Startseite bietet alle vier Arbeitsplätze an', async ({ page }) => {
  await page.goto('/')
  for (const role of [
    'Frauenkasse',
    'Männerkasse',
    'Grillplatz',
    'Administration',
  ]) {
    await expect(page.getByRole('button', { name: role })).toBeVisible()
  }
  await expect(
    page.getByRole('button', { name: 'Administration' }),
  ).toBeInViewport()
})
