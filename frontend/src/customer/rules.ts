import { parseAmount, parseDate } from '../format.ts'

/**
 * What can be checked of a field without the server, which checks everything again (CustomerData and
 * CustomerRules in the backend). The text says what the field needs; it is also shown when the server
 * refuses the field.
 */
type Rule = { text: string; required: boolean; fits: (text: string) => boolean }

/** As the backend cleans it: no spaces around it, and one space for each run of them. */
export const clean = (text: string) => text.replace(/\s+/g, ' ').trim()

const noControlCharacters = (text: string) => !/\p{Cc}/u.test(text)

const text = (max: number, required: boolean): Rule => ({
  text: `${required ? 'Wajib diisi, paling' : 'Paling'} banyak ${max} karakter.`,
  required,
  fits: (value) => value.length <= max && noControlCharacters(value),
})
const pattern = (regex: RegExp, message: string, required: boolean): Rule => ({
  text: message,
  required,
  fits: (value) => regex.test(value),
})
const choice: Rule = { text: 'Wajib dipilih.', required: true, fits: () => true }

const amount = (required: boolean, mayBeNegative: boolean): Rule => ({
  text: `${required ? 'Wajib diisi dengan' : 'Isi dengan'} angka rupiah, misalnya 60.000.000 atau 60.000.000,50${mayBeNegative ? '' : ', dan tidak boleh negatif'}.`,
  required,
  fits: (value) => {
    const parsed = parseAmount(value)
    return parsed !== null && parsed.replace(/^-|\..*$/g, '').length <= 17 && (mayBeNegative || !parsed.startsWith('-'))
  },
})

const address = (prefix: string): Record<string, Rule> => ({
  [`${prefix}.street`]: text(200, true),
  [`${prefix}.kelurahan`]: text(100, true),
  [`${prefix}.kecamatan`]: text(100, true),
  [`${prefix}.city`]: text(100, true),
  [`${prefix}.province`]: text(100, true),
  [`${prefix}.postalCode`]: pattern(/^\d{5}$/, 'Wajib diisi dengan 5 angka.', true),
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
  mobileNumber: pattern(/^\+?\d{8,15}$/, 'Wajib diisi dengan 8 sampai 15 angka, boleh diawali +.', true),
  email: {
    text: 'Isi dengan alamat email yang benar, paling banyak 254 karakter.',
    required: false,
    fits: (value) => /^[^\s@]+@[^\s@]+$/.test(value) && value.length <= 254,
  },
  occupation: text(100, true),
  'employer.name': { ...text(200, false), text: 'Wajib diisi jika alamat atau telepon tempat kerja diisi, paling banyak 200 karakter.' },
  'employer.address': text(300, false),
  'employer.phone': pattern(/^\+?\d{5,15}$/, 'Isi dengan 5 sampai 15 angka, boleh diawali +.', false),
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

/** What is wrong with a field as typed, or null. */
export function check(path: string, value: string | undefined): string | null {
  const rule = RULES[path]
  const cleaned = clean(value ?? '')
  if (cleaned === '') return rule.required ? rule.text : null
  return rule.fits(cleaned) ? null : rule.text
}
