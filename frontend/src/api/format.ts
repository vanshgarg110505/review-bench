export const pct = (v: number | null | undefined) => (v == null ? '—' : `${(v * 100).toFixed(1)}%`)
export const ms = (v: number | null | undefined) => (v == null ? '—' : `${Math.round(v)} ms`)
export const usd = (v: number | null | undefined) => (v == null ? '—' : `$${v.toFixed(4)}`)
export const label = (s: string) => s.toLowerCase().replace(/_/g, ' ')
export const pctDelta = (v: number | null | undefined) =>
  v == null ? '—' : `${v > 0 ? '+' : ''}${(v * 100).toFixed(1)} pp`
