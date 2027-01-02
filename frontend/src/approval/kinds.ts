import { describeCustomer } from '../customer/labels.ts'
import { flatten, rawText, type Line, type Values } from '../values.ts'

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'EXPIRED'

/** An Approval Request, as the API gives it. */
export type Approval = {
  id: number
  kind: string
  subjectType: string
  /** For a registration this is the customer's NIK, so it is not shown as such. */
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

type Sections = { title: string; lines: Line[] }[]
type Kind = { label: string; describe: (values: Values) => Sections; isRegistration?: boolean }

/** Shown as warnings above the values, in words. */
const CUSTOMER_WARNINGS = ['nikFitsBirthDateAndGender', 'differentFrom']
const describeRequestedCustomer = (values: Values) => describeCustomer(values, CUSTOMER_WARNINGS)

const STAFF_LABELS: Record<string, string> = {
  id: 'Nomor staf',
  username: 'Nama pengguna',
  fullName: 'Nama lengkap',
  email: 'Email',
  branchCode: 'Kantor cabang',
  status: 'Status',
}
const describeStaff = (values: Values): Sections => [
  {
    title: 'Staf',
    lines: [...flatten(values)].map(([path, value]) => ({
      path,
      label: STAFF_LABELS[path] ?? path,
      text: path === 'status' ? ({ ACTIVE: 'Aktif', INACTIVE: 'Nonaktif' }[String(value)] ?? rawText(value)) : rawText(value),
    })),
  },
]

const KINDS: Record<string, Kind> = {
  CUSTOMER_CREATE: { label: 'Pendaftaran nasabah', describe: describeRequestedCustomer, isRegistration: true },
  CUSTOMER_CREATE_HIGH_RISK: { label: 'Pendaftaran nasabah risiko tinggi', describe: describeRequestedCustomer, isRegistration: true },
  CUSTOMER_UPDATE: { label: 'Perubahan data nasabah', describe: describeRequestedCustomer },
  CUSTOMER_UPDATE_HIGH_RISK: { label: 'Perubahan data nasabah risiko tinggi', describe: describeRequestedCustomer },
  STAFF_MEMBER_CREATE: { label: 'Penambahan staf', describe: describeStaff },
  STAFF_MEMBER_UPDATE: { label: 'Perubahan data staf', describe: describeStaff },
}

/** Undefined for a kind that these screens do not know yet: it can be read, and not decided. */
export const kindOf = (approval: Approval): Kind | undefined => KINDS[approval.kind]

export const describeUnknown = (values: Values): Sections => [
  { title: 'Data', lines: [...flatten(values)].map(([path, value]) => ({ path, label: path, text: rawText(value) })) },
]

/** Whose record it is, without ever giving a NIK. */
export function subjectOf(approval: Approval): string {
  const name = (approval.before ?? approval.after).fullName
  if (!kindOf(approval) || typeof name !== 'string') return '—'
  return approval.subjectType === 'CUSTOMER' && approval.before ? `${name} (CIF ${approval.subjectId})` : name
}
