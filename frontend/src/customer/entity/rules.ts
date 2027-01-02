import { parseDate } from '../../format.ts'
import { address, amount, choice, email, employer, pattern, phone, text, type Rule } from '../rules.ts'

/** Legal forms that list their owners with a percentage, and those that need no registration (LegalForm in the backend). */
export const listsOwners = (legalForm: string | undefined) => ['PT', 'PT_PERORANGAN', 'CV', 'FIRMA'].includes(legalForm ?? '')
export const needsRegistration = (legalForm: string | undefined) => !['CV', 'FIRMA'].includes(legalForm ?? '')

const number16 = (message: string) => pattern(/^\d{16}$/, message, true)

/** Possible duplicates are found by letters and digits alone, so there has to be one. */
const withLetterOrDigit = (max: number): Rule => {
  const any = text(max, true)
  return {
    ...any,
    text: `Wajib diisi dengan paling sedikit satu huruf atau angka, paling banyak ${max} karakter.`,
    fits: (value) => any.fits(value) && /[\p{L}\p{N}]/u.test(value),
  }
}

const date = (required: boolean, more = ''): Rule => ({
  text: `${required ? 'Wajib diisi sebagai' : 'Isi sebagai'} hh/bb/tttt, mulai tahun 1800 dan tidak setelah hari ini.${more}`,
  required,
  fits: (value) => (parseDate(value) ?? '') >= '1800-01-01',
})

/** `33,33` as `33.33`; null when it is not a percentage above 0 and up to 100 with at most two decimals. */
export function parsePercentage(typed: string): string | null {
  const match = /^(\d{1,3})(?:,(\d{1,2}))?$/.exec(typed.trim().replace(/\s*%$/, ''))
  if (!match) return null
  const hundredths = Number(match[1]) * 100 + Number((match[2] ?? '').padEnd(2, '0'))
  return hundredths > 0 && hundredths <= 10_000 ? `${Number(match[1])}.${(match[2] ?? '').padEnd(2, '0')}` : null
}

const percentage = (required: boolean, more: string): Rule => ({
  text: `${required ? 'Wajib diisi' : 'Isi'} dengan angka lebih dari 0 sampai 100, misalnya 33,33. ${more}`,
  required,
  fits: (value) => parsePercentage(value) !== null,
})

/**
 * What can be checked of a field without the server, which checks everything again (EntityData and
 * EntityRules in the backend). Rules about several people at once are left to the server, and the text
 * says what they ask. Fields in a list are named without their place in it.
 */
export const RULES: Record<string, Rule> = {
  name: withLetterOrDigit(200),
  legalForm: choice,
  npwp: number16('Wajib diisi dengan 16 angka.'),
  establishedIn: text(100, true),
  establishedOn: date(true),
  deedNumber: text(100, true),
  deedDate: date(true),
  amendmentNumber: { ...text(100, false), text: 'Wajib diisi jika tanggalnya diisi, paling banyak 100 karakter.' },
  amendmentDate: { ...date(false), text: 'Wajib diisi jika nomornya diisi, sebagai hh/bb/tttt dan tidak setelah hari ini.' },
  registrationNumber: { ...text(100, false), text: 'Wajib diisi kecuali untuk CV dan firma, paling banyak 100 karakter.' },
  licences: { ...choice, text: 'Isi 1 sampai 20 izin usaha.' },
  'licences.type': choice,
  'licences.typeOther': text(100, true),
  'licences.number': withLetterOrDigit(100),
  'licences.issuedOn': date(true),
  lineOfBusiness: text(100, true),
  activities: text(1000, true),
  ...address('address'),
  ...address('businessAddress'),
  phone,
  email,
  sourceOfFunds: choice,
  sourceOfFundsOther: text(100, true),
  purpose: choice,
  purposeOther: text(100, true),
  owners: { ...choice, text: 'Jumlah persentase semua pemilik harus 100%, termasuk orang yang persentasenya diisi di atas.' },
  'owners.type': choice,
  'owners.name': text(200, true),
  'owners.identityNumber': number16('Wajib diisi dengan 16 angka. Setiap pemilik ditulis sekali saja.'),
  'owners.percentage': percentage(true, 'Orang yang memiliki lebih dari 25% harus dicatat di atas sebagai pemilik manfaat.'),
  ownersStatedOn: date(true),
  people: { ...choice, text: 'Harus ada paling sedikit satu pengurus, satu wakil, dan satu pemilik manfaat, dan paling banyak 50 orang.' },
  'people.roles': { ...choice, text: 'Pilih paling sedikit satu peran. Pemilik tanpa peran ini cukup ditulis di daftar pemilik lain.' },
  'people.fullName': text(200, true),
  'people.nik': number16('Wajib diisi dengan 16 angka. Setiap orang ditulis sekali saja, dengan semua perannya.'),
  'people.birthDate': {
    text: 'Wajib diisi sebagai hh/bb/tttt, mulai tahun 1900. Pengurus dan wakil harus berusia 17 tahun atau lebih.',
    required: true,
    fits: (value) => (parseDate(value) ?? '') >= '1900-01-01',
  },
  'people.pepStatus': choice,
  'people.percentage': percentage(false, 'Orang yang memiliki lebih dari 25% harus dicatat sebagai pemilik manfaat.'),
  'people.management.position': text(100, true),
  'people.representative.basis': { ...choice, text: 'Wajib dipilih. Jabatan hanya untuk orang yang juga pengurus.' },
  'people.representative.powerNumber': text(100, true),
  'people.representative.powerDate': date(true),
  'people.representative.mobileNumber': phone,
  'people.beneficialOwner.basis': {
    ...choice,
    text: 'Wajib dipilih. Jabatan hanya untuk pengurus, dan hanya jika tidak ada orang lain yang memenuhi dasar lain.',
  },
  'people.beneficialOwner.description': { ...text(500, false), text: 'Wajib diisi untuk pengendalian, paling banyak 500 karakter.' },
  'people.beneficialOwner.alias': text(200, false),
  'people.beneficialOwner.birthPlace': text(100, true),
  'people.beneficialOwner.gender': choice,
  'people.beneficialOwner.maritalStatus': choice,
  ...address('people.beneficialOwner.address'),
  ...address('people.beneficialOwner.currentAddress'),
  'people.beneficialOwner.occupation': text(100, true),
  ...employer('people.beneficialOwner.employer'),
  'people.beneficialOwner.sourceOfFunds': choice,
  'people.beneficialOwner.sourceOfFundsOther': text(100, true),
  'people.beneficialOwner.yearlyIncome': amount(true, false),
  'people.beneficialOwner.riskLevel': { ...choice, text: 'Wajib dipilih. PEP, keluarga dan pihak terkaitnya selalu berisiko tinggi.' },
  riskLevel: { ...choice, text: 'Wajib dipilih, tidak lebih rendah dari tingkat risiko pemilik manfaat. Selalu tinggi jika ada PEP.' },
  riskReason: text(500, true),
}
