/** What a list of values may hold: a record from the API, or the before and after of an Approval Request. */
export type Values = Record<string, unknown>

/** A value, ready to show. */
export type Line = { path: string; label: string; text: string }

export const NOTHING = '—'

/** Nested values as `address.street`, so that each is shown and compared by itself. */
export function flatten(values: Values, prefix = ''): Map<string, unknown> {
  const flat = new Map<string, unknown>()
  for (const [key, value] of Object.entries(values)) {
    const path = prefix + key
    if (typeof value === 'object' && value !== null && !Array.isArray(value)) {
      for (const [inner, innerValue] of flatten(value as Values, `${path}.`)) flat.set(inner, innerValue)
    } else {
      flat.set(path, value)
    }
  }
  return flat
}

/** A value of a kind that the screens do not know. */
export const rawText = (value: unknown) =>
  value === null || value === undefined || value === '' ? NOTHING : typeof value === 'string' ? value : JSON.stringify(value)
