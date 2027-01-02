import type { EntityData } from './entity/types.ts'

export type Address = {
  street: string
  kelurahan: string
  kecamatan: string
  city: string
  province: string
  postalCode: string
}

export type Employer = { name: string; address: string | null; phone: string | null }

export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH'

/** What the bank holds about a customer, as the API takes and gives it. Dates and amounts are text. */
export type CustomerData = {
  nik: string
  fullName: string
  alias: string | null
  birthDate: string
  birthPlace: string
  gender: string
  maritalStatus: string
  nationality: string
  motherMaidenName: string
  address: Address
  currentAddress: Address | null
  mobileNumber: string
  email: string | null
  occupation: string
  employer: Employer | null
  sourceOfFunds: string
  sourceOfFundsOther: string | null
  yearlyIncome: string
  netWorth: string | null
  purpose: string
  purposeOther: string | null
  actsForSelf: boolean
  pepStatus: string
  riskLevel: RiskLevel
  riskReason: string
}

export type Customer = { customerType: 'INDIVIDUAL'; cifNumber: string; homeBranchCode: string; customer: CustomerData }
export type Entity = { customerType: 'ENTITY'; cifNumber: string; homeBranchCode: string; entity: EntityData }
/** The record of either type. */
export type Cif = Customer | Entity

export type CustomerRow = {
  cifNumber: string
  customerType: 'INDIVIDUAL' | 'ENTITY'
  /** The name of an entity stands here too, without its legal form. */
  fullName: string
  /** Only an individual has these two. The NIK is masked, all but the last 4 digits. */
  birthDate: string | null
  nik: string | null
  /** Only an entity has these two. The NPWP is masked as the NIK is. */
  legalForm: string | null
  npwp: string | null
  homeBranchCode: string
  riskLevel: RiskLevel
}

export type Page<T> = { content: T[]; page: number; size: number; totalElements: number }

export const CIF_NUMBER = /^\d{10}$/
