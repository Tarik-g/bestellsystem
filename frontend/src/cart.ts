export function totalCents(lines: { priceCents: number; quantity: number }[]) {
  return lines.reduce((sum, line) => sum + line.quantity * line.priceCents, 0)
}

export function changeDue(total: number, cash: string) {
  if (!cash) return null
  if (!/^\d{1,10}([,.]\d{0,2})?$/.test(cash)) return NaN
  const [whole, fraction = ''] = cash.split(/[,.]/)
  return Number(whole) * 100 + Number(fraction.padEnd(2, '0')) - total
}
