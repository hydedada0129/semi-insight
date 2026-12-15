/** Display formatting only. All percentages are computed by the backend. */
export const pct = (v: number) => `${v.toFixed(2)}%`
export const int = (v: number) => v.toLocaleString('en-US')
/** '2026-11-02' -> 'Nov 2' (date strings are UTC calendar dates; no timezone shift). */
export const shortDate = (d: string) => {
  const [y, m, day] = d.split('-').map(Number)
  return new Date(Date.UTC(y!, m! - 1, day!)).toLocaleDateString('en-US', { month: 'short', day: 'numeric', timeZone: 'UTC' })
}
