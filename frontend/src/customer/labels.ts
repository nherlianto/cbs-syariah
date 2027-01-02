import { formatAmount, formatDate } from '../format.ts'
import { flatten, NOTHING, rawText, type Line, type Values } from '../values.ts'

export const GENDERS = { MALE: 'Laki-laki', FEMALE: 'Perempuan' }
export const MARITAL_STATUSES = { SINGLE: 'Belum kawin', MARRIED: 'Kawin', DIVORCED: 'Cerai hidup', WIDOWED: 'Cerai mati' }
export const SOURCES_OF_FUNDS = {
  SALARY: 'Gaji',
  BUSINESS: 'Usaha',
  INVESTMENT: 'Hasil investasi',
  INHERITANCE: 'Warisan',
  GIFT: 'Hibah atau hadiah',
  OTHER: 'Lainnya',
}
export const PURPOSES = {
  SAVING: 'Menabung',
  INVESTMENT: 'Investasi',
  TRANSACTION: 'Transaksi',
  FINANCING: 'Pembiayaan',
  OTHER: 'Lainnya',
}
export const PEP_STATUSES = {
  NONE: 'Bukan PEP',
  PEP: 'PEP (orang yang populer secara politis)',
  FAMILY_OR_ASSOCIATE: 'Keluarga atau pihak terkait PEP',
}
export const RISK_LEVELS = { LOW: 'Rendah', MEDIUM: 'Menengah', HIGH: 'Tinggi' }

const ADDRESS = {
  street: 'Alamat',
  kelurahan: 'Kelurahan/desa',
  kecamatan: 'Kecamatan',
  city: 'Kota/kabupaten',
  province: 'Provinsi',
  postalCode: 'Kode pos',
}
export const ADDRESS_LABELS: Record<string, string> = ADDRESS

/** Every field, in the groups and the order in which it is shown. */
export const SECTIONS: { title: string; fields: Record<string, string> }[] = [
  {
    title: 'Identitas',
    fields: {
      homeBranchCode: 'Kantor cabang asal',
      nik: 'NIK',
      fullName: 'Nama lengkap',
      alias: 'Alias',
      birthDate: 'Tanggal lahir',
      birthPlace: 'Tempat lahir',
      gender: 'Jenis kelamin',
      maritalStatus: 'Status perkawinan',
      nationality: 'Kewarganegaraan',
      motherMaidenName: 'Nama gadis ibu kandung',
    },
  },
  {
    title: 'Alamat sesuai KTP',
    fields: Object.fromEntries(Object.entries(ADDRESS).map(([key, label]) => [`address.${key}`, label])),
  },
  {
    title: 'Alamat tinggal sekarang',
    fields: Object.fromEntries(Object.entries(ADDRESS).map(([key, label]) => [`currentAddress.${key}`, label])),
  },
  { title: 'Kontak', fields: { mobileNumber: 'Nomor HP', email: 'Email' } },
  {
    title: 'Pekerjaan dan keuangan',
    fields: {
      occupation: 'Pekerjaan',
      'employer.name': 'Nama tempat kerja',
      'employer.address': 'Alamat tempat kerja',
      'employer.phone': 'Telepon tempat kerja',
      sourceOfFunds: 'Sumber dana',
      sourceOfFundsOther: 'Keterangan sumber dana',
      yearlyIncome: 'Penghasilan rata-rata per tahun',
      netWorth: 'Kekayaan bersih',
    },
  },
  {
    title: 'Hubungan dengan bank',
    fields: {
      purpose: 'Tujuan hubungan usaha',
      purposeOther: 'Keterangan tujuan',
      actsForSelf: 'Bertindak untuk diri sendiri',
    },
  },
  { title: 'Risiko', fields: { pepStatus: 'Status PEP', riskLevel: 'Tingkat risiko', riskReason: 'Alasan tingkat risiko' } },
]

const CHOICES: Record<string, Record<string, string>> = {
  gender: GENDERS,
  maritalStatus: MARITAL_STATUSES,
  nationality: { ID: 'Indonesia' },
  sourceOfFunds: SOURCES_OF_FUNDS,
  purpose: PURPOSES,
  pepStatus: PEP_STATUSES,
  riskLevel: RISK_LEVELS,
}

function textOf(path: string, value: unknown): string {
  if (value === null || value === undefined || value === '') return NOTHING
  if (typeof value === 'boolean') return value ? 'Ya' : 'Tidak'
  if (typeof value !== 'string') return rawText(value)
  if (path === 'birthDate') return formatDate(value)
  if (path === 'yearlyIncome' || path === 'netWorth') return formatAmount(value)
  return CHOICES[path]?.[value] ?? value
}

/**
 * A customer's values by section, as staff read them. A value without a label is shown under its own
 * name rather than left out, except those in `elsewhere`.
 */
export function describeCustomer(values: Values, elsewhere: string[] = []): { title: string; lines: Line[] }[] {
  const flat = flatten(values)
  // A missing group comes as one empty value.
  for (const group of ['address', 'currentAddress', 'employer']) if (!flat.get(group)) flat.delete(group)
  const sections = SECTIONS.map(({ title, fields }) => ({
    title,
    lines: Object.entries(fields)
      .filter(([path]) => path !== 'homeBranchCode' || flat.has(path))
      .map(([path, label]) => {
        const text = textOf(path, flat.get(path))
        flat.delete(path)
        return { path, label, text }
      }),
  }))
  const rest = [...flat].filter(([path]) => !elsewhere.includes(path))
  if (rest.length > 0) {
    sections.push({ title: 'Lainnya', lines: rest.map(([path, value]) => ({ path, label: path, text: rawText(value) })) })
  }
  return sections
}

export type Difference = { path: string; label: string; before: string; after: string }

/** The fields that staff would read differently. */
export function differences(before: Values, after: Values): Difference[] {
  const old = new Map(describeCustomer(before).flatMap((s) => s.lines.map((line) => [line.path, line.text])))
  return describeCustomer(after).flatMap((section) =>
    section.lines
      .filter((line) => line.text !== (old.get(line.path) ?? NOTHING))
      .map((line) => ({
        path: line.path,
        label: line.path.startsWith('currentAddress.') ? `${line.label} (tinggal sekarang)` : line.label,
        before: old.get(line.path) ?? NOTHING,
        after: line.text,
      })),
  )
}
