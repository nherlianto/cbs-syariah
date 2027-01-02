import type { Address, Employer, RiskLevel } from '../types.ts'

export type Licence = { type: string; typeOther: string | null; number: string; issuedOn: string }

/** The identity number is a person's NIK or an entity's NPWP. */
export type Owner = { type: string; name: string; identityNumber: string; percentage: string }

export type Representative = { basis: string; powerNumber: string | null; powerDate: string | null; mobileNumber: string }

export type BeneficialOwner = {
  basis: string
  description: string | null
  riskLevel: RiskLevel
  alias: string | null
  birthPlace: string
  gender: string
  maritalStatus: string
  address: Address
  currentAddress: Address | null
  occupation: string
  employer: Employer | null
  sourceOfFunds: string
  sourceOfFundsOther: string | null
  yearlyIncome: string
}

/** Someone behind an entity, once whatever their roles; a role they do not have is null. */
export type Person = {
  fullName: string
  nik: string
  birthDate: string
  pepStatus: string
  management: { position: string } | null
  representative: Representative | null
  beneficialOwner: BeneficialOwner | null
}

/** What the bank holds about an entity, as the API takes and gives it. Dates, percentages and amounts are text. */
export type EntityData = {
  name: string
  legalForm: string
  npwp: string
  establishedIn: string
  establishedOn: string
  deedNumber: string
  deedDate: string
  amendmentNumber: string | null
  amendmentDate: string | null
  registrationNumber: string | null
  licences: Licence[]
  lineOfBusiness: string
  activities: string
  address: Address
  businessAddress: Address | null
  phone: string
  email: string | null
  sourceOfFunds: string
  sourceOfFundsOther: string | null
  purpose: string
  purposeOther: string | null
  owners: Owner[]
  ownersStatedOn: string
  people: Person[]
  riskLevel: RiskLevel
  riskReason: string
}
