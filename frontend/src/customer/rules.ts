import type { FormInstance } from 'antd'
import { parseAmount, parseDate } from '../format.ts'

/**
 * What can be checked of a field without the server, which checks everything again (CustomerData and
 * CustomerRules in the backend). The text says what the field needs; it is also shown when the server
 * refuses the field.
 */
export type Rule = { text: string; required: boolean; fits: (text: string) => boolean }

/** As the backend cleans it: no spaces around it, and one space for each run of them. */
export const clean = (text: string) => text.replace(/\s+/g, ' ').trim()

const noControlCharacters = (text: string) => !/\p{Cc}/u.test(text)

export const text = (max: number, required: boolean): Rule => ({
  text: `${required ? 'Wajib diisi, paling' : 'Paling'} banyak ${max} karakter.`,
  required,
  fits: (value) => value.length <= max && noControlCharacters(value),
})
export const pattern = (regex: RegExp, message: string, required: boolean): Rule => ({
  text: message,
  required,
  fits: (value) => regex.test(value),
})
export const choice: Rule = { text: 'Wajib dipilih.', required: true, fits: () => true }

export const amount = (required: boolean, mayBeNegative: boolean): Rule => ({
  text: `${required ? 'Wajib diisi dengan' : 'Isi dengan'} angka rupiah, misalnya 60.000.000 atau 60.000.000,50${mayBeNegative ? '' : ', dan tidak boleh negatif'}.`,
  required,
  fits: (value) => {
    const parsed = parseAmount(value)
    return parsed !== null && parsed.replace(/^-|\..*$/g, '').length <= 17 && (mayBeNegative || !parsed.startsWith('-'))
  },
})

export const address = (prefix: string): Record<string, Rule> => ({
  [`${prefix}.street`]: text(200, true),
  [`${prefix}.kelurahan`]: text(100, true),
  [`${prefix}.kecamatan`]: text(100, true),
  [`${prefix}.city`]: text(100, true),
  [`${prefix}.province`]: text(100, true),
  [`${prefix}.postalCode`]: pattern(/^\d{5}$/, 'Wajib diisi dengan 5 angka.', true),
})

export const phone = pattern(/^\+?\d{8,15}$/, 'Wajib diisi dengan 8 sampai 15 angka, boleh diawali +.', true)

export const email: Rule = {
  text: 'Isi dengan alamat email yang benar, paling banyak 254 karakter.',
  required: false,
  fits: (value) => /^[^\s@]+@[^\s@]+$/.test(value) && value.length <= 254,
}

export const employer = (prefix: string): Record<string, Rule> => ({
  [`${prefix}.name`]: { ...text(200, false), text: 'Wajib diisi jika alamat atau telepon tempat kerja diisi, paling banyak 200 karakter.' },
  [`${prefix}.address`]: text(300, false),
  [`${prefix}.phone`]: pattern(/^\+?\d{5,15}$/, 'Isi dengan 5 sampai 15 angka, boleh diawali +.', false),
})

export const RULES: Record<string, Rule> = {
  nik: pattern(/^\d{16}$/, 'Wajib diisi dengan 16 angka.', true),
  fullName: text(200, true),
  alias: text(200, false),
  birthDate: {
    text: 'Wajib diisi sebagai hh/bb/tttt, mulai tahun 1900. Nasabah harus berusia 17 tahun atau lebih.',
    required: true,
    fits: (value) => (parseDate(value) ?? '') >= '1900-01-01',
  },
  birthPlace: text(100, true),
  gender: choice,
  maritalStatus: choice,
  nationality: { ...choice, text: 'Untuk saat ini hanya warga negara Indonesia yang dapat didaftarkan.' },
  motherMaidenName: text(200, true),
  ...address('address'),
  ...address('currentAddress'),
  mobileNumber: phone,
  email,
  occupation: text(100, true),
  ...employer('employer'),
  sourceOfFunds: choice,
  sourceOfFundsOther: text(100, true),
  yearlyIncome: amount(true, false),
  netWorth: amount(false, true),
  purpose: choice,
  purposeOther: text(100, true),
  actsForSelf: { ...choice, text: 'Untuk saat ini hanya nasabah yang bertindak untuk diri sendiri yang dapat didaftarkan.' },
  pepStatus: choice,
  riskLevel: { ...choice, text: 'Wajib dipilih. PEP, keluarga dan pihak terkaitnya selalu berisiko tinggi.' },
  riskReason: text(500, true),
}

/** What is wrong with what was typed, or null. */
export function broken(rule: Rule, value: string | undefined): string | null {
  const cleaned = clean(value ?? '')
  if (cleaned === '') return rule.required ? rule.text : null
  return rule.fits(cleaned) ? null : rule.text
}

export const check = (path: string, value: string | undefined) => broken(RULES[path], value)

type Validator = { validator: (_: unknown, value: string | undefined) => Promise<void> }
/** A check that looks at the rest of the form too. */
export type FormRule = (form: Pick<FormInstance, 'getFieldValue'>) => Validator

/** An employer needs a name once its address or phone number is given. `at` is its place in the whole form. */
export const employerNeedsName =
  (at: (string | number)[], rule: Rule): FormRule =>
  ({ getFieldValue }) => ({
    validator: (_, value) => {
      const given = (part: string) => (getFieldValue([...at, part]) as string | undefined)?.trim()
      return !value?.trim() && (given('address') || given('phone')) ? Promise.reject(new Error(rule.text)) : Promise.resolve()
    },
  })
