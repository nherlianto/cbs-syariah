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

/** Values in a group. A group that stands for one item of a list has a key, which its title may not be. */
export type Section = { key?: string; title: string; lines: Line[] }

export type ComparedLine = Line & { before: string; changed: boolean }
export type ComparedSection = { key: string; title: string; isItem: boolean; state: 'kept' | 'added' | 'removed'; lines: ComparedLine[] }

const keyOf = (section: Section) => section.key ?? section.title

/** Every value of both, side by side: also the values and the items that are there only before. */
export function compare(before: Section[], after: Section[]): ComparedSection[] {
  const old = new Map(before.flatMap((section) => section.lines.map((line) => [line.path, line])))
  const present = new Set(after.flatMap((section) => section.lines.map((line) => line.path)))
  const beforeByKey = new Map(before.map((section) => [keyOf(section), section]))
  const afterKeys = new Set(after.map(keyOf))

  const line = (it: Line, earlier: string, later: string): ComparedLine => ({ ...it, before: earlier, text: later, changed: earlier !== later })
  const removed = (section: Section | undefined) =>
    (section?.lines ?? []).filter((it) => !present.has(it.path)).map((it) => line(it, it.text, NOTHING))
  return [
    ...after.map((section): ComparedSection => ({
      key: keyOf(section),
      title: section.title,
      isItem: section.key !== undefined,
      state: beforeByKey.has(keyOf(section)) ? 'kept' : 'added',
      lines: [...section.lines.map((it) => line(it, old.get(it.path)?.text ?? NOTHING, it.text)), ...removed(beforeByKey.get(keyOf(section)))],
    })),
    ...before
      .filter((section) => !afterKeys.has(keyOf(section)))
      .map((section): ComparedSection => ({
        key: keyOf(section),
        title: section.title,
        isItem: section.key !== undefined,
        state: 'removed',
        lines: removed(section),
      })),
  ]
}

export type Difference = { path: string; label: string; before: string; after: string }

/** What staff would read differently. `suffixes` tells apart fields of the same name, by the start of their path. */
export function differencesOf(before: Section[], after: Section[], suffixes: Record<string, string>): Difference[] {
  const label = (section: ComparedSection, line: Line) => {
    const suffix = Object.entries(suffixes).find(([start]) => line.path.startsWith(start))?.[1]
    return `${section.isItem ? `${section.title}: ` : ''}${line.label}${suffix ? ` ${suffix}` : ''}`
  }
  return compare(before, after).flatMap((section) => {
    if (section.isItem && section.state === 'added') return [{ path: section.key, label: section.title, before: NOTHING, after: 'Ditambahkan' }]
    if (section.isItem && section.state === 'removed') return [{ path: section.key, label: section.title, before: 'Tercatat', after: 'Dihapus' }]
    return section.lines
      .filter((line) => line.changed)
      .map((line) => ({ path: line.path, label: label(section, line), before: line.before, after: line.text }))
  })
}
