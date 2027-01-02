import { describeCustomer } from '../customer/labels.ts'
import { describeOpening, describeProduct } from '../deposit/labels.ts'
import { describeEntity } from '../customer/entity/labels.ts'
import { formatAmount, formatDate } from '../format.ts'
import { flatten, rawText, type Section, type Values } from '../values.ts'

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'EXPIRED'

/** An Approval Request, as the API gives it. */
export type Approval = {
  id: number
  kind: string
  subjectType: string
  /** For a registration this is the customer's NIK or NPWP, so it is not shown as such. */
  subjectId: string
  maker: string
  before: Values | null
  after: Values
  status: ApprovalStatus
  madeAt: string
  businessDate: string
  lastDecisionDate: string
  decidedBy: string | null
  decidedAt: string | null
  reason: string | null
  lastError: string | null
  lastErrorAt: string | null
}

export const STATUS_LABELS: Record<ApprovalStatus, string> = {
  PENDING: 'Menunggu',
  APPROVED: 'Disetujui',
  REJECTED: 'Ditolak',
  WITHDRAWN: 'Ditarik',
  EXPIRED: 'Kedaluwarsa',
}
export const STATUS_COLORS: Record<ApprovalStatus, string> = {
  PENDING: 'blue',
  APPROVED: 'green',
  REJECTED: 'red',
  WITHDRAWN: 'default',
  EXPIRED: 'default',
}

type Kind = {
  label: string
  describe: (values: Values) => Section[]
  isRegistration?: boolean
  /** The values are an entity's, and not a person's. */
  isEntity?: boolean
  /** What approving does, for a kind that is not about a person or an entity. */
  consequence?: (approval: Approval) => string
  /** Everything there is to read, for a request that changes none of the values in `before`. They are then not compared. */
  describeWhole?: (approval: Approval) => Section[]
}

/** Shown as warnings above the values, in words. */
const CUSTOMER_WARNINGS = ['nikFitsBirthDateAndGender', 'differentFrom']
const describeRequestedCustomer = (values: Values) => describeCustomer(values, CUSTOMER_WARNINGS)

const describeRequestedEntity = (values: Values) => describeEntity(values, ['entityOwnersAbove25', 'differentFrom'])
const entityKind = { describe: describeRequestedEntity, isEntity: true }

const STAFF_LABELS: Record<string, string> = {
  id: 'Nomor staf',
  username: 'Nama pengguna',
  fullName: 'Nama lengkap',
  email: 'Email',
  branchCode: 'Kantor cabang',
  status: 'Status',
}
const describeStaff = (values: Values): Section[] => [
  {
    title: 'Staf',
    lines: [...flatten(values)].map(([path, value]) => ({
      path,
      label: STAFF_LABELS[path] ?? path,
      text: path === 'status' ? ({ ACTIVE: 'Aktif', INACTIVE: 'Nonaktif' }[String(value)] ?? rawText(value)) : rawText(value),
    })),
  },
]

const EOD_LABELS: Record<string, string> = { businessDate: 'Tanggal yang ditutup', nextBusinessDate: 'Tanggal berikutnya' }
const describeEod = (values: Values): Section[] => [
  {
    title: 'Tutup hari',
    lines: [...flatten(values)].map(([path, value]) => ({
      path,
      label: EOD_LABELS[path] ?? path,
      text: path in EOD_LABELS && typeof value === 'string' ? formatDate(value) : rawText(value),
    })),
  },
]

const JOURNAL_LABELS: Record<string, string> = {
  number: 'Nomor jurnal',
  businessDate: 'Tanggal bisnis',
  transactionType: 'Jenis transaksi',
  product: 'Produk',
  reference: 'Referensi',
  postedBy: 'Dibukukan oleh',
  postedByKind: 'Jenis pembuku',
}
const LINE_LABELS: Record<string, string> = {
  role: 'Peran',
  glAccountCode: 'Akun GL',
  glAccountName: 'Nama akun',
  branchCode: 'Kantor cabang',
  side: 'Sisi',
  amount: 'Jumlah',
}
const JOURNAL_WORDS: Record<string, string> = { STAFF: 'Staf', SYSTEM: 'Sistem', DEBIT: 'Debit', CREDIT: 'Kredit' }
function journalText(field: string, value: unknown): string {
  if (typeof value !== 'string') return rawText(value)
  if (field === 'businessDate') return formatDate(value)
  if (field === 'amount') return formatAmount(value)
  return field === 'side' || field === 'postedByKind' ? (JOURNAL_WORDS[value] ?? value) : rawText(value)
}
const describeJournal = (values: Values): Section[] => {
  const { lines, ...head } = values
  // The database keeps no order of fields, so the labels give it. A field without a label comes last.
  const section = (title: string, of: Values, labels: Record<string, string>, prefix = ''): Section => ({
    title,
    lines: [...flatten({ ...Object.fromEntries(Object.keys(labels).filter((key) => key in of).map((key) => [key, of[key]])), ...of })].map(([path, value]) => ({ path: prefix + path, label: labels[path] ?? path, text: journalText(path, value) })),
  })
  return [
    section('Jurnal yang dibalik', head, JOURNAL_LABELS),
    ...(Array.isArray(lines) ? (lines as Values[]) : []).map(({ lineNumber, ...line }) =>
      section(`Baris ${rawText(lineNumber)}`, line, LINE_LABELS, `lines.${rawText(lineNumber)}.`),
    ),
  ]
}
const describeReversal = ({ before, after }: Approval): Section[] => [
  {
    title: 'Permintaan',
    lines: [...flatten(after)].map(([path, value]) => ({
      path: `after.${path}`,
      label: path === 'reason' ? 'Alasan pembalikan' : path,
      text: rawText(value),
    })),
  },
  ...describeJournal(before ?? {}),
]

/** The account does not exist yet, so the request tells whose it will be. */
const openingKind: Omit<Kind, 'label'> = {
  describe: describeOpening,
  consequence: ({ after }) => `Rekening ${rawText(after.productName)} atas nama ${rawText(after.fullName)} langsung dibuka dengan saldo nol.`,
}

const KINDS: Record<string, Kind> = {
  CUSTOMER_CREATE: { label: 'Pendaftaran nasabah', describe: describeRequestedCustomer, isRegistration: true },
  CUSTOMER_CREATE_HIGH_RISK: { label: 'Pendaftaran nasabah risiko tinggi', describe: describeRequestedCustomer, isRegistration: true },
  CUSTOMER_UPDATE: { label: 'Perubahan data nasabah', describe: describeRequestedCustomer },
  CUSTOMER_UPDATE_HIGH_RISK: { label: 'Perubahan data nasabah risiko tinggi', describe: describeRequestedCustomer },
  CUSTOMER_ENTITY_CREATE: { ...entityKind, label: 'Pendaftaran badan usaha', isRegistration: true },
  CUSTOMER_ENTITY_CREATE_HIGH_RISK: { ...entityKind, label: 'Pendaftaran badan usaha risiko tinggi', isRegistration: true },
  CUSTOMER_ENTITY_UPDATE: { ...entityKind, label: 'Perubahan data badan usaha' },
  CUSTOMER_ENTITY_UPDATE_HIGH_RISK: { ...entityKind, label: 'Perubahan data badan usaha risiko tinggi' },
  STAFF_MEMBER_CREATE: { label: 'Penambahan staf', describe: describeStaff },
  STAFF_MEMBER_UPDATE: { label: 'Perubahan data staf', describe: describeStaff },
  TABUNGAN_PRODUCT: {
    label: 'Produk tabungan',
    describe: describeProduct,
    consequence: ({ after }) =>
      `${rawText(after.name)} versi ${rawText(after.version)} langsung berlaku untuk rekening yang dibuka sesudahnya. Rekening yang sudah ada tidak berubah. Persetujuan ini dicatat sebagai persetujuan DPS.`,
  },
  TABUNGAN_OPEN: { ...openingKind, label: 'Pembukaan tabungan' },
  TABUNGAN_OPEN_HIGH_RISK: { ...openingKind, label: 'Pembukaan tabungan nasabah risiko tinggi' },
  EOD_RUN: {
    label: 'Tutup hari (EOD)',
    describe: describeEod,
    consequence: ({ after }) =>
      `Tutup hari langsung berjalan. Selama berjalan, transaksi tidak dapat dibukukan. Setelah selesai, tanggal bisnis menjadi ${formatDate(String(after.nextBusinessDate))}.`,
  },
  JOURNAL_REVERSAL: {
    label: 'Pembalikan jurnal',
    describe: describeJournal,
    describeWhole: describeReversal,
    consequence: ({ subjectId }) =>
      `Jurnal ${subjectId} langsung dibalik: semua barisnya dibukukan kembali di sisi sebaliknya pada tanggal bisnis hari ini. Pembalikan tidak dapat dibatalkan.`,
  },
}

/** Undefined for a kind that these screens do not know yet: it can be read, and not decided. */
export const kindOf = (approval: Approval): Kind | undefined => KINDS[approval.kind]

export const describeUnknown = (values: Values): Section[] => [
  { title: 'Data', lines: [...flatten(values)].map(([path, value]) => ({ path, label: path, text: rawText(value) })) },
]

/** Whose record it is, without ever giving a NIK or NPWP. */
export function subjectOf(approval: Approval): string {
  if (approval.kind === 'JOURNAL_REVERSAL') return `Jurnal ${approval.subjectId}`
  if (approval.kind === 'TABUNGAN_PRODUCT') return `Produk ${approval.subjectId}`
  const kind = kindOf(approval)
  const values = approval.before ?? approval.after
  const name = kind?.isEntity ? values.name : values.fullName
  if (!kind || typeof name !== 'string') return '—'
  return approval.subjectType === 'CUSTOMER' && approval.before ? `${name} (CIF ${approval.subjectId})` : name
}
