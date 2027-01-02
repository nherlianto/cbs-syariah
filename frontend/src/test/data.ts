import type { Approval } from '../approval/kinds.ts'
import type { Staff } from '../auth/useStaff.ts'
import type { Customer, CustomerData, CustomerRow } from '../customer/types.ts'

// Invented people. Their NIKs start with region code 00, which is not issued.

export const staff = (roles: string[], changes: Partial<Staff> = {}): Staff => ({
  username: 'ujia.saya',
  fullName: 'Staf Uji',
  tenantId: 'ujia',
  branchCode: '002',
  roles,
  ...changes,
})

const address = (street: string) => ({
  street,
  kelurahan: 'Kelurahan Uji',
  kecamatan: 'Kecamatan Uji',
  city: 'Kota Uji',
  province: 'Provinsi Uji',
  postalCode: '00000',
})

/** A customer with every field filled in. */
export const person = (changes: Partial<CustomerData> = {}): CustomerData => ({
  nik: '0001010203850001',
  fullName: 'Nasabah Uji',
  alias: 'Alias Uji',
  birthDate: '1985-03-02',
  birthPlace: 'Tempat Uji',
  gender: 'MALE',
  maritalStatus: 'MARRIED',
  nationality: 'ID',
  motherMaidenName: 'Ibu Uji',
  address: address('Jalan KTP 1'),
  currentAddress: address('Jalan Tinggal 2'),
  mobileNumber: '080000000001',
  email: 'nasabah@contoh.test',
  occupation: 'Pedagang',
  employer: { name: 'Toko Uji', address: 'Pasar Uji', phone: '0210000000' },
  sourceOfFunds: 'OTHER',
  sourceOfFundsOther: 'Sewa rumah',
  yearlyIncome: '60000000.50',
  netWorth: '250000000.00',
  purpose: 'OTHER',
  purposeOther: 'Biaya umrah',
  actsForSelf: true,
  pepStatus: 'NONE',
  riskLevel: 'LOW',
  riskReason: 'Usaha kecil di pasar',
  ...changes,
})

export const customer = (changes: Partial<CustomerData> = {}, homeBranchCode = '002'): Customer => ({
  cifNumber: '0000000001',
  homeBranchCode,
  customer: person(changes),
})

export const row = (cifNumber: string, changes: Partial<CustomerRow> = {}): CustomerRow => ({
  cifNumber,
  fullName: 'Nasabah Uji',
  birthDate: '1985-03-02',
  nik: '************0001',
  homeBranchCode: '002',
  riskLevel: 'LOW',
  ...changes,
})

export const page = <T>(content: T[], totalElements = content.length, number = 0) => ({
  content,
  page: number,
  size: 20,
  totalElements,
})

/** A Pending registration made by someone else. */
export const approval = (changes: Partial<Approval> = {}): Approval => ({
  id: 41,
  kind: 'CUSTOMER_CREATE',
  subjectType: 'CUSTOMER',
  subjectId: '0001010203850001',
  maker: 'ujia.teller9',
  before: null,
  after: { homeBranchCode: '002', ...person(), nikFitsBirthDateAndGender: true, differentFrom: [] },
  status: 'PENDING',
  madeAt: '2020-01-02T03:04:05Z',
  businessDate: '2020-01-02',
  lastDecisionDate: '2020-01-09',
  decidedBy: null,
  decidedAt: null,
  reason: null,
  lastError: null,
  lastErrorAt: null,
  ...changes,
})
