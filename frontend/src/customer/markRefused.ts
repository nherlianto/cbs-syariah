import type { FormInstance } from 'antd'
import type { FormValues } from './formValues.ts'
import { RULES } from './rules.ts'

/** Fields that exist only with a certain choice elsewhere in the form. */
function isShown(path: string, form: FormValues): boolean {
  if (path === 'sourceOfFundsOther') return form.sourceOfFunds === 'OTHER'
  if (path === 'purposeOther') return form.purpose === 'OTHER'
  if (path.startsWith('currentAddress.')) return form.livesElsewhere === true
  return path in RULES
}

/** Marks the fields that the server refused, and returns whether all of them are in the form. */
export function markRefused(form: FormInstance<FormValues>, paths: string[]): boolean {
  const shown = paths.filter((path) => isShown(path, form.getFieldsValue(true) as FormValues))
  form.setFields(shown.map((path) => ({ name: path.split('.') as never, errors: [RULES[path].text] })))
  if (shown.length > 0) form.scrollToField(shown[0].split('.') as never, { block: 'center' })
  return shown.length === paths.length
}
