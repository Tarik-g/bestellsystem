import { useEffect, useState } from 'react'

// A second tap can land on the next screen's action at the same coordinates.
export default function GuardedButton({
  disabled,
  onClick,
  children,
}: {
  disabled?: boolean
  onClick: () => void
  children: string
}) {
  const [ready, setReady] = useState(false)
  useEffect(() => {
    const timer = window.setTimeout(() => setReady(true), 350)
    return () => clearTimeout(timer)
  }, [])
  return (
    <button className="primary" disabled={!ready || disabled} onClick={onClick}>
      {children}
    </button>
  )
}
