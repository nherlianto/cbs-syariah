import { formatAmount, formatDate } from '../../format.ts'
import { differencesOf, flatten, rawText, type Difference, type Line, type Section, type Values } from '../../values.ts'
import { ADDRESS_LABELS, GENDERS, MARITAL_STATUSES, PEP_STATUSES, PURPOSES, RISK_LEVELS, SOURCES_OF_FUNDS } from '../labels.ts'

export const LEGAL_FORMS: Record<string, string> = {
  PT: 'PT',
  PT_PERORANGAN: 'PT Perorangan',
  CV: 'CV',
  FIRMA: 'Firma',
  KOPERASI: 'Koperasi',
  YAYASAN: 'Yayasan',
  PERKUMPULAN: 'Perkumpulan berbadan hukum',
}
export const LICENCE_TYPES = { NIB: 'NIB', OTHER: 'Izin lain' }
export const OWNER_TYPES = { PERSON: 'Orang', ENTITY: 'Badan usaha' }
export const AUTHORITY_BASES = { POSITION: 'Jabatan', POWER_OF_ATTORNEY: 'Surat kuasa' }
export const OWNERSHIP_BASES = {
  OWNERSHIP: 'Kepemilikan',
  CONTROL: 'Pengendalian atau manfaat tanpa kepemilikan',
  POSITION: 'Jabatan, karena tidak ada yang memenuhi dasar lain',
}
export const ENTITY_SOURCES_OF_FUNDS = {
  REVENUE: 'Pendapatan usaha',
  CAPITAL: 'Modal pemilik',
  CONTRIBUTIONS: 'Iuran atau simpanan anggota',
  DONATIONS: 'Donasi atau hibah',
  FINANCING: 'Pembiayaan',
  OTHER: 'Lainnya',
}

const address = (prefix: string) => Object.fromEntries(Object.entries(ADDRESS_LABELS).map(([key, label]) => [`${prefix}.${key}`, label]))

/** Every field outside the lists, in the groups and the order in which it is shown. */
const SECTIONS: { title: string; fields: Record<string, string> }[] = [
  {
    title: 'Identitas badan usaha',
    fields: {
      homeBranchCode: 'Kantor cabang asal',
      name: 'Nama badan usaha',
      legalForm: 'Bentuk badan usaha',
      npwp: 'NPWP',
      establishedIn: 'Tempat pendirian',
      establishedOn: 'Tanggal pendirian',
      deedNumber: 'Nomor akta pendirian',
      deedDate: 'Tanggal akta pendirian',
      amendmentNumber: 'Nomor akta perubahan terakhir',
      amendmentDate: 'Tanggal akta perubahan terakhir',
      registrationNumber: 'Nomor pengesahan Kementerian Hukum',
    },
  },
  { title: 'Kegiatan usaha', fields: { lineOfBusiness: 'Bidang usaha', activities: 'Uraian kegiatan usaha' } },
  { title: 'Alamat terdaftar', fields: address('address') },
  { title: 'Alamat tempat usaha', fields: address('businessAddress') },
  { title: 'Kontak', fields: { phone: 'Nomor telepon', email: 'Email' } },
  {
    title: 'Hubungan dengan bank',
    fields: {
      sourceOfFunds: 'Sumber dana',
      sourceOfFundsOther: 'Keterangan sumber dana',
      purpose: 'Tujuan hubungan usaha',
      purposeOther: 'Keterangan tujuan',
    },
  },
  {
    title: 'Pernyataan dan risiko',
    fields: { ownersStatedOn: 'Tanggal pernyataan pemilik manfaat', riskLevel: 'Tingkat risiko', riskReason: 'Alasan tingkat risiko' },
  },
]

export const LICENCE_FIELDS = { type: 'Jenis izin', typeOther: 'Keterangan jenis izin', number: 'Nomor izin', issuedOn: 'Tanggal izin' }
export const OWNER_FIELDS = { type: 'Jenis pemilik', name: 'Nama pemilik', identityNumber: 'NIK atau NPWP pemilik', percentage: 'Persentase' }

/** What is held about a person, by the role that needs it. */
const PERSON_FIELDS: Record<string, string> = {
  fullName: 'Nama lengkap',
  nik: 'NIK',
  birthDate: 'Tanggal lahir',
  pepStatus: 'Status PEP',
}
const ROLE_FIELDS: Record<string, { title: string; fields: Record<string, string> }> = {
  management: { title: 'pengurus', fields: { 'management.position': 'Jabatan' } },
  representative: {
    title: 'wakil',
    fields: {
      'representative.basis': 'Dasar kewenangan',
      'representative.powerNumber': 'Nomor surat kuasa',
      'representative.powerDate': 'Tanggal surat kuasa',
      'representative.mobileNumber': 'Nomor HP',
    },
  },
  beneficialOwner: {
    title: 'pemilik manfaat',
    fields: {
      'beneficialOwner.basis': 'Dasar sebagai pemilik manfaat',
      'beneficialOwner.description': 'Keterangan dasar',
      'beneficialOwner.alias': 'Alias',
      'beneficialOwner.birthPlace': 'Tempat lahir',
      'beneficialOwner.gender': 'Jenis kelamin',
      'beneficialOwner.maritalStatus': 'Status perkawinan',
      ...address('beneficialOwner.address'),
      ...Object.fromEntries(
        Object.entries(address('beneficialOwner.currentAddress')).map(([path, label]) => [path, `${label} (tinggal sekarang)`]),
      ),
      'beneficialOwner.occupation': 'Pekerjaan',
      'beneficialOwner.employer.name': 'Nama tempat kerja',
      'beneficialOwner.employer.address': 'Alamat tempat kerja',
      'beneficialOwner.employer.phone': 'Telepon tempat kerja',
      'beneficialOwner.sourceOfFunds': 'Sumber dana',
      'beneficialOwner.sourceOfFundsOther': 'Keterangan sumber dana',
      'beneficialOwner.yearlyIncome': 'Penghasilan rata-rata per tahun',
      'beneficialOwner.riskLevel': 'Tingkat risiko',
    },
  },
}

/** The label of each field of the form; those of a list's items start with the list's name. */
export const LABELS: Record<string, string> = {
  ...Object.assign({}, ...SECTIONS.map((section) => section.fields)),
  ...Object.fromEntries(Object.entries(LICENCE_FIELDS).map(([key, label]) => [`licences.${key}`, label])),
  ...Object.fromEntries(Object.entries(OWNER_FIELDS).map(([key, label]) => [`owners.${key}`, label])),
  ...Object.fromEntries(
    [PERSON_FIELDS, ...Object.values(ROLE_FIELDS).map((role) => role.fields)]
      .flatMap((fields) => Object.entries(fields))
      .map(([key, label]) => [`people.${key}`, label]),
  ),
}

const CHOICES: Record<string, Record<string, string>> = {
  legalForm: LEGAL_FORMS,
  sourceOfFunds: ENTITY_SOURCES_OF_FUNDS,
  purpose: PURPOSES,
  riskLevel: RISK_LEVELS,
  pepStatus: PEP_STATUSES,
  'representative.basis': AUTHORITY_BASES,
  'beneficialOwner.basis': OWNERSHIP_BASES,
  'beneficialOwner.gender': GENDERS,
  'beneficialOwner.maritalStatus': MARITAL_STATUSES,
  'beneficialOwner.sourceOfFunds': SOURCES_OF_FUNDS,
  'beneficialOwner.riskLevel': RISK_LEVELS,
}
const DATES = ['establishedOn', 'deedDate', 'amendmentDate', 'ownersStatedOn', 'birthDate', 'representative.powerDate']

function textOf(path: string, value: unknown): string {
  if (typeof value !== 'string' || value === '') return rawText(value)
  if (DATES.includes(path)) return formatDate(value)
  if (path === 'beneficialOwner.yearlyIncome') return formatAmount(value)
  return CHOICES[path]?.[value] ?? value
}

const isValues = (value: unknown): value is Values => typeof value === 'object' && value !== null && !Array.isArray(value)
const LISTS = ['licences', 'owners', 'people']
const isList = (value: unknown): value is Values[] => Array.isArray(value) && value.every(isValues)
const text = (value: unknown) => (typeof value === 'string' ? value : rawText(value))

/** `80.00` as `80,00%`. */
export const formatPercentage = (percentage: string) => `${percentage.replace('.', ',')}%`

/** One line for each, told apart by what identifies it, so that the same one is compared with itself. */
function itemLines(list: string, items: Values[], identify: (item: Values) => string, describe: (item: Values) => { label: string; text: string }, known: string[]): Line[] {
  const seen = new Map<string, number>()
  return items.map((item) => {
    const identity = identify(item)
    const nth = (seen.get(identity) ?? 0) + 1
    seen.set(identity, nth)
    const { label, text: described } = describe(item)
    const rest = Object.entries(item).filter(([key, value]) => !known.includes(key) && value !== null)
    return {
      path: `${list}:${identity}:${nth}`,
      label,
      text: [described, ...rest.map(([key, value]) => `${key}: ${rawText(value)}`)].join(', '),
    }
  })
}

const licenceLines = (licences: Values[]) =>
  itemLines(
    'licences',
    licences,
    (l) => `${text(l.type)}:${text(l.number)}`,
    (l) => ({
      label: LICENCE_TYPES[l.type as keyof typeof LICENCE_TYPES] ?? text(l.type),
      // Only the text is compared, so all that can change has to be in it.
      text: `${l.typeOther ? `${text(l.typeOther)}, nomor` : 'Nomor'} ${text(l.number)}, tanggal ${typeof l.issuedOn === 'string' ? formatDate(l.issuedOn) : rawText(l.issuedOn)}`,
    }),
    Object.keys(LICENCE_FIELDS),
  )

const ownerLines = (owners: Values[]) =>
  itemLines(
    'owners',
    owners,
    (o) => `${text(o.type)}:${text(o.identityNumber)}`,
    (o) => ({
      label: OWNER_TYPES[o.type as keyof typeof OWNER_TYPES] ?? text(o.type),
      text: `${text(o.name)}, ${o.type === 'ENTITY' ? 'NPWP' : 'NIK'} ${text(o.identityNumber)}, ${formatPercentage(text(o.percentage))}`,
    }),
    Object.keys(OWNER_FIELDS),
  )

/** Someone's values, with those of the roles they have. People are told apart by their NIK. */
function describePerson(person: Values): Section {
  const key = `people:${text(person.nik)}`
  const flat = flatten(person)
  const roles = Object.entries(ROLE_FIELDS).filter(([role]) => isValues(person[role]))
  for (const group of [...Object.keys(ROLE_FIELDS), 'beneficialOwner.currentAddress', 'beneficialOwner.employer']) if (!flat.get(group)) flat.delete(group)
  const fields = { ...PERSON_FIELDS, ...Object.assign({}, ...roles.map(([, role]) => role.fields)) } as Record<string, string>
  const lines = Object.entries(fields).map(([path, label]) => {
    const value = flat.get(path)
    flat.delete(path)
    return { path: `${key}.${path}`, label, text: textOf(path, value) }
  })
  const rest = [...flat].map(([path, value]) => ({ path: `${key}.${path}`, label: path, text: rawText(value) }))
  const titles = roles.map(([, role]) => role.title).join(', ')
  return { key, title: titles ? `${text(person.fullName)} (${titles})` : text(person.fullName), lines: [...lines, ...rest] }
}

/**
 * An entity's values by section, as staff read them, with a section for each person. A value without a
 * label is shown under its own name rather than left out, except those in `elsewhere`.
 */
export function describeEntity(values: Values, elsewhere: string[] = []): Section[] {
  const flat = flatten(values)
  // A missing group comes as one empty value.
  for (const group of ['address', 'businessAddress']) if (!flat.get(group)) flat.delete(group)
  const [licences, owners, people] = LISTS.map((list) => {
    const items = values[list]
    if (!isList(items)) return []
    flat.delete(list)
    return items
  })
  const sections: Section[] = SECTIONS.map(({ title, fields }) => ({
    title,
    lines: Object.entries(fields)
      .filter(([path]) => path !== 'homeBranchCode' || flat.has(path))
      .map(([path, label]) => {
        const value = flat.get(path)
        flat.delete(path)
        return { path, label, text: textOf(path, value) }
      }),
  }))
  sections.splice(1, 0, { title: 'Izin usaha', lines: licenceLines(licences) })
  // Only some legal forms have owners with a percentage.
  if (owners.length > 0) sections.push({ title: 'Pemilik', lines: ownerLines(owners) })
  sections.push(...people.map(describePerson))
  const rest = [...flat].filter(([path]) => !elsewhere.includes(path))
  if (rest.length > 0) {
    sections.push({ title: 'Lainnya', lines: rest.map(([path, value]) => ({ path, label: path, text: rawText(value) })) })
  }
  return sections
}

export const entityDifferences = (before: Values, after: Values): Difference[] =>
  differencesOf(describeEntity(before), describeEntity(after), { 'businessAddress.': '(tempat usaha)' })

/** The name as staff read it, with its legal form. */
export const entityTitle = (name: string, legalForm: string | null) => (legalForm ? `${name} (${LEGAL_FORMS[legalForm] ?? legalForm})` : name)

/** What a checker should know of the people, by name. */
export function peopleToNotice(values: Values): { pep: string[]; byPosition: string[] } {
  const people = isList(values.people) ? values.people : []
  const names = (which: (person: Values) => boolean) => people.filter(which).map((person) => text(person.fullName))
  return {
    pep: names((person) => person.pepStatus !== 'NONE'),
    byPosition: names((person) => isValues(person.beneficialOwner) && person.beneficialOwner.basis === 'POSITION'),
  }
}
