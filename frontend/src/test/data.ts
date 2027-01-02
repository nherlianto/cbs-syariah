import type { Approval } from '../approval/kinds.ts'
import type { Staff } from '../auth/useStaff.ts'
import type { EntityData, Owner, Person } from '../customer/entity/types.ts'
import type { Customer, CustomerData, CustomerRow, Entity } from '../customer/types.ts'
import type { Account, Movement, Product } from '../deposit/types.ts'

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
  customerType: 'INDIVIDUAL',
  cifNumber: '0000000001',
  homeBranchCode,
  customer: person(changes),
})

export const row = (cifNumber: string, changes: Partial<CustomerRow> = {}): CustomerRow => ({
  cifNumber,
  customerType: 'INDIVIDUAL',
  fullName: 'Nasabah Uji',
  birthDate: '1985-03-02',
  nik: '************0001',
  legalForm: null,
  npwp: null,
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

export const DIRECTOR_NIK = '0001010203857001'
export const COMMISSIONER_NIK = '0001010203857002'
const NPWP = '0000000000000001'

/** Someone in all three roles, with every field filled in. */
export const director = (changes: Partial<Person> = {}): Person => ({
  fullName: 'Direktur Uji',
  nik: DIRECTOR_NIK,
  birthDate: '1985-03-02',
  pepStatus: 'NONE',
  management: { position: 'Direktur Utama' },
  representative: { basis: 'POWER_OF_ATTORNEY', powerNumber: 'KUASA-1', powerDate: '2019-04-05', mobileNumber: '080000000002' },
  beneficialOwner: {
    basis: 'CONTROL',
    description: 'Mengendalikan usaha',
    riskLevel: 'LOW',
    alias: 'Alias Direktur',
    birthPlace: 'Tempat Lahir Uji',
    gender: 'FEMALE',
    maritalStatus: 'WIDOWED',
    address: address('Jalan KTP Direktur 3'),
    currentAddress: address('Jalan Tinggal Direktur 4'),
    occupation: 'Pengusaha',
    employer: { name: 'Kantor Uji', address: 'Jalan Kantor 5', phone: '0210000005' },
    sourceOfFunds: 'OTHER',
    sourceOfFundsOther: 'Dividen',
    yearlyIncome: '120000000.50',
  },
  ...changes,
})

/** Only a member of management. */
export const commissioner = (changes: Partial<Person> = {}): Person => ({
  fullName: 'Komisaris Uji',
  nik: COMMISSIONER_NIK,
  birthDate: '1980-06-07',
  pepStatus: 'NONE',
  management: { position: 'Komisaris' },
  representative: null,
  beneficialOwner: null,
  ...changes,
})

export const owner = (name: string, identityNumber: string, percentage: string, type = 'PERSON'): Owner => ({
  type,
  name,
  identityNumber,
  percentage,
})

/** An entity with every field filled in. */
export const company = (changes: Partial<EntityData> = {}): EntityData => ({
  name: 'Usaha Uji',
  legalForm: 'PT',
  npwp: NPWP,
  establishedIn: 'Kota Pendirian',
  establishedOn: '2010-05-04',
  deedNumber: 'AKTA-12',
  deedDate: '2010-05-03',
  amendmentNumber: 'AKTA-34',
  amendmentDate: '2015-06-07',
  registrationNumber: 'AHU-UJI-1',
  licences: [
    { type: 'NIB', typeOther: null, number: 'NIB-1', issuedOn: '2011-01-01' },
    { type: 'OTHER', typeOther: 'Izin gudang', number: 'IZIN-2', issuedOn: '2012-02-02' },
  ],
  lineOfBusiness: 'Perdagangan',
  activities: 'Menjual bahan pokok',
  address: address('Jalan Usaha 1'),
  businessAddress: address('Jalan Gudang 2'),
  phone: '0210000000',
  email: 'usaha@contoh.test',
  sourceOfFunds: 'OTHER',
  sourceOfFundsOther: 'Sewa gedung',
  purpose: 'OTHER',
  purposeOther: 'Gaji karyawan',
  owners: [
    owner('Direktur Uji', DIRECTOR_NIK, '60.00'),
    owner('Komisaris Uji', COMMISSIONER_NIK, '15.50'),
    owner('Induk Uji', '0000000000000009', '24.50', 'ENTITY'),
  ],
  ownersStatedOn: '2020-01-01',
  people: [director(), commissioner()],
  riskLevel: 'LOW',
  riskReason: 'Usaha lama',
  ...changes,
})

export const entity = (changes: Partial<EntityData> = {}, homeBranchCode = '002'): Entity => ({
  customerType: 'ENTITY',
  cifNumber: '0000000001',
  homeBranchCode,
  entity: company(changes),
})

/** A Pending registration of an entity, made by someone else. */
export const entityApproval = (data: Partial<EntityData> = {}, changes: Partial<Approval> = {}): Approval =>
  approval({
    kind: 'CUSTOMER_ENTITY_CREATE',
    subjectId: `NPWP-${NPWP}`,
    after: { homeBranchCode: '002', ...company(data), entityOwnersAbove25: [], differentFrom: [] },
    ...changes,
  })

export const product = (changes: Partial<Product> = {}): Product => ({
  code: 'UJI',
  version: 2,
  name: 'Tabungan Uji',
  akad: 'WADIAH',
  minimumFirstDeposit: '50000.00',
  minimumBalance: '10000.50',
  fatwa: 'Fatwa Uji 1',
  ...changes,
})

export const movement = (sequence: number, changes: Partial<Movement> = {}): Movement => ({
  sequence,
  businessDate: '2020-01-03',
  occurredAt: '2020-01-03T03:04:05Z',
  type: 'CASH_DEPOSIT',
  amount: '1500000.50',
  balanceAfter: '1500000.50',
  cashBranchCode: '003',
  madeBy: 'ujia.teller9',
  journalNumber: 12,
  reverses: null,
  ...changes,
})

export const account = (content: Movement[] = [], changes: Partial<Account> = {}): Account => ({
  accountNumber: '000000000018',
  cifNumber: '0000000001',
  customerName: 'Nasabah Uji',
  branchCode: '002',
  openedOn: '2020-01-02',
  balance: '1100000.25',
  product: product(),
  movements: page(content),
  ...changes,
})

/** A Pending request for an account, made by someone else. */
export const openingApproval = (changes: Partial<Approval> = {}): Approval =>
  approval({
    kind: 'TABUNGAN_OPEN',
    subjectType: 'TABUNGAN',
    subjectId: '0000000001 UJI',
    after: {
      // In the order in which the database gives them back.
      fullName: 'Nasabah Uji',
      cifNumber: '0000000001',
      riskLevel: 'LOW',
      branchCode: '002',
      productCode: 'UJI',
      productName: 'Tabungan Uji',
      customerType: 'INDIVIDUAL',
      akadConfirmed: true,
      minimumBalance: '10000.50',
      productVersion: 2,
      minimumFirstDeposit: '50000.00',
    },
    ...changes,
  })

const productValues = { code: 'UJI', version: 1, name: 'Tabungan Lama', akad: 'WADIAH', minimumFirstDeposit: '20000.00', minimumBalance: '10000.50', fatwa: 'Fatwa Uji 1', opinionNumber: 'OPINI-1', opinionDate: '2019-12-01' }
/** A Pending request for a new version of a product, made by someone else. */
export const productApproval = (changes: Partial<Approval> = {}): Approval =>
  approval({
    kind: 'TABUNGAN_PRODUCT',
    subjectType: 'TABUNGAN_PRODUCT',
    subjectId: 'UJI',
    before: productValues,
    after: { ...productValues, version: 2, name: 'Tabungan Uji', minimumFirstDeposit: '50000.00', opinionNumber: 'OPINI-2', opinionDate: '2020-01-02' },
    ...changes,
  })
