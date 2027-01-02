import { CustomerForm } from './CustomerForm.tsx'
import type { EditorKind } from './editorKind.ts'
import { toCustomer, toForm, type FormValues } from './formValues.ts'
import { differences } from './labels.ts'
import { RULES } from './rules.ts'
import type { CustomerData } from './types.ts'

/** Fields that exist only with a certain choice elsewhere in the form. */
function isShown(path: string, form: FormValues): boolean {
  if (path === 'sourceOfFundsOther') return form.sourceOfFunds === 'OTHER'
  if (path === 'purposeOther') return form.purpose === 'OTHER'
  if (path.startsWith('currentAddress.')) return form.livesElsewhere === true
  return path in RULES
}

export const INDIVIDUAL: EditorKind<CustomerData, FormValues> = {
  bodyKey: 'customer',
  Form: CustomerForm,
  toData: toCustomer,
  toForm,
  differences,
  placeOf: (path, form) => (isShown(path, form) ? { name: path.split('.'), text: RULES[path].text } : null),
  number: { field: 'nik', label: 'NIK', takenCode: 'NIK_TAKEN' },
  identity: ['fullName', 'birthDate', 'motherMaidenName'],
  duplicates: {
    title: 'Mungkin orang ini sudah menjadi nasabah',
    why: 'Tanggal lahirnya sama, dan nama atau nama gadis ibu kandungnya juga sama. Jika memang orang yang berbeda,',
    different: 'orang yang berbeda',
  },
}
