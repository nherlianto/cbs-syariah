import type { FormInstance } from 'antd'

/** A field of the form, and what to say when the server refuses it. */
export type Place = { name: (string | number)[]; text: string }

/**
 * Marks the fields that the server refused, and returns whether all of them are in the form. `placeOf`
 * gives a field's place, or null when it is not shown.
 */
export function markRefused<F>(form: FormInstance<F>, paths: string[], placeOf: (path: string, values: F) => Place | null): boolean {
  const values = form.getFieldsValue(true) as F
  const places = paths.map((path) => placeOf(path, values)).filter((place) => place !== null)
  form.setFields(places.map(({ name, text }) => ({ name: name as never, errors: [text] })))
  if (places.length > 0) form.scrollToField(places[0].name as never, { block: 'center' })
  return places.length === paths.length
}
