const drawings = {
  F: (
    <>
      <path d="M5 10h14l3 7v3H2v-3l3-7ZM2 17h20M6 13.5h2m2 0h2m3 0h3M7 10V3h10v7m-7-4h4" />
    </>
  ),
  M: (
    <>
      <path d="M5 10h14l3 7v3H2v-3l3-7ZM2 17h20M6 13.5h2m2 0h2m3 0h3M8 10V7m8 3V7" />
      <rect x="5" y="2" width="14" height="5" rx="1.5" />
    </>
  ),
  GRILL: (
    <>
      <path d="M3 10h18a9 8 0 0 1-18 0Zm6 7-3 5m9-5 3 5M8 20h8M7 7c2-2-2-3 0-5m5 5c2-2-2-3 0-5m5 5c2-2-2-3 0-5" />
    </>
  ),
  ADMIN: (
    <>
      <path d="M12 2 3.5 5v6c0 5 4 9 8.5 11 4.5-2 8.5-6 8.5-11V5L12 2Z" />
      <path d="m8.5 11.5 2.5 2.5 4.5-5" />
    </>
  ),
  market: (
    <>
      <path d="M3 10 5 3h14l2 7a3 3 0 0 1-6 0 3 3 0 0 1-6 0 3 3 0 0 1-6 0Zm2 3v8h14v-8M9 10l1-7m5 7-1-7M10 21v-5h4v5" />
    </>
  ),
  arrow: <path d="m9 6 6 6-6 6" />,
  logout: <path d="M10 4H4v16h6 M9 12h12m-5-5 5 5-5 5" />,
  speaker: (
    <path d="M3 9h4l5-4v14l-5-4H3z M16 9a4 4 0 0 1 0 6 M19 6a8 8 0 0 1 0 12" />
  ),
  muted: <path d="M3 9h4l5-4v14l-5-4H3z M16 10l5 5m0-5-5 5" />,
  back: <path d="M20 12H4m7-7-7 7 7 7" />,
}

export default function StationIcon({ name }: { name: keyof typeof drawings }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {drawings[name]}
    </svg>
  )
}
