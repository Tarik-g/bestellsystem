// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import GuardedButton from './GuardedButton'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

test('Ein zweiter Tipp beim Seitenwechsel darf keinen Verkauf auslösen', () => {
  vi.useFakeTimers()
  const sell = vi.fn()
  const { rerender } = render(
    <GuardedButton onClick={sell}>Bezahlt &amp; absenden</GuardedButton>,
  )
  const pay = screen.getByRole('button', { name: 'Bezahlt & absenden' })
  pay.click()
  expect(sell).not.toHaveBeenCalled()

  rerender(
    <GuardedButton disabled onClick={sell}>
      Bezahlt &amp; absenden
    </GuardedButton>,
  )
  act(() => vi.advanceTimersByTime(1000))
  pay.click()
  expect(sell).not.toHaveBeenCalled()

  rerender(<GuardedButton onClick={sell}>Bezahlt &amp; absenden</GuardedButton>)
  pay.click()
  expect(sell).toHaveBeenCalledTimes(1)
})
