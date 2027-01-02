import { describe, expect, test } from 'vitest'
import { commissioner, company, director, DIRECTOR_NIK, owner } from '../../test/data.ts'
import { broken } from '../rules.ts'
import { placeOf, toEntity, toEntityForm, totalPercentage } from './formValues.ts'
import { describeEntity, entityDifferences } from './labels.ts'
import { listsOwners, needsRegistration, RULES } from './rules.ts'

const x = (length: number) => 'x'.repeat(length)
const digits = (length: number) => '1'.repeat(length)
const date: [string[], string[]] = [['01/01/1800', '1/1/2020'], ['31/12/1799', '30/02/2010', '2010-03-02', '']]
const name100: [string[], string[]] = [['x', x(100)], [x(101), '', ' ']]
const sixteen: [string[], string[]] = [[digits(16)], [digits(15), digits(17), `${digits(15)}a`, '']]

describe('each field at its edges', () => {
  test.each<[string, string[], string[]]>([
    ['name', ['x', '1', x(200)], [x(201), '', '...', 'a\u0000b']],
    ['npwp', ...sixteen],
    ['establishedIn', ...name100],
    ['establishedOn', ...date],
    ['deedNumber', ...name100],
    ['deedDate', ...date],
    ['amendmentNumber', ['', x(100)], [x(101)]],
    ['amendmentDate', ['', '01/01/1800'], ['31/12/1799']],
    ['registrationNumber', ['', x(100)], [x(101)]],
    ['licences.type', ['NIB'], ['']],
    ['licences.typeOther', ...name100],
    ['licences.number', ['1', x(100)], [x(101), '', '--']],
    ['licences.issuedOn', ...date],
    ['lineOfBusiness', ...name100],
    ['activities', [x(1000)], [x(1001), '']],
    ['address.postalCode', ['00000'], ['0000', '']],
    ['businessAddress.street', [x(200)], [x(201), '']],
    ['phone', [digits(8), `+${digits(15)}`], [digits(7), digits(16), '']],
    ['email', ['', 'a@b'], ['a']],
    ['sourceOfFundsOther', ...name100],
    ['purposeOther', ...name100],
    ['owners.name', [x(200)], [x(201), '']],
    ['owners.identityNumber', ...sixteen],
    ['owners.percentage', ['0,01', '33,33', '33,3', '100', '100,00', '25 %'], ['0', '0,00', '100,01', '101', '1,234', '33.33', '-1', '']],
    ['ownersStatedOn', ...date],
    ['people.fullName', [x(200)], [x(201), '']],
    ['people.nik', ...sixteen],
    ['people.birthDate', ['01/01/1900'], ['31/12/1899', '']],
    ['people.pepStatus', ['NONE'], ['']],
    ['people.percentage', ['', '0,01', '100'], ['0', '100,01']],
    ['people.management.position', ...name100],
    ['people.representative.basis', ['POSITION'], ['']],
    ['people.representative.powerNumber', ...name100],
    ['people.representative.powerDate', ...date],
    ['people.representative.mobileNumber', [digits(8)], [digits(7), '']],
    ['people.beneficialOwner.basis', ['CONTROL'], ['']],
    ['people.beneficialOwner.description', ['', x(500)], [x(501)]],
    ['people.beneficialOwner.alias', ['', x(200)], [x(201)]],
    ['people.beneficialOwner.birthPlace', ...name100],
    ['people.beneficialOwner.address.city', ...name100],
    ['people.beneficialOwner.currentAddress.city', ...name100],
    ['people.beneficialOwner.occupation', ...name100],
    ['people.beneficialOwner.employer.name', ['', x(200)], [x(201)]],
    ['people.beneficialOwner.employer.address', ['', x(300)], [x(301)]],
    ['people.beneficialOwner.employer.phone', ['', digits(5)], [digits(4)]],
    ['people.beneficialOwner.yearlyIncome', ['0', digits(17)], ['-1', digits(18), '']],
    ['riskReason', [x(500)], [x(501), '']],
  ])('%s', (path, good, bad) => {
    for (const value of good) expect(broken(RULES[path], value), `"${value.slice(0, 20)}" (${value.length})`).toBeNull()
    for (const value of bad) expect(broken(RULES[path], value), `"${value.slice(0, 20)}" (${value.length})`).toBe(RULES[path].text)
  })

  test.each([
    ['PT', true, true],
    ['PT_PERORANGAN', true, true],
    ['CV', true, false],
    ['FIRMA', true, false],
    ['KOPERASI', false, true],
    ['YAYASAN', false, true],
    ['PERKUMPULAN', false, true],
  ])('a %s lists its owners: %s, needs a registration: %s', (form, owners, registration) => {
    expect([listsOwners(form), needsRegistration(form)]).toEqual([owners, registration])
  })
})

describe('what is sent', () => {
  test('a whole record survives the form unchanged', () => {
    expect(toEntity(toEntityForm(company()))).toEqual(company())
  })

  test('a record without optional data does too', () => {
    const bare = company({
      legalForm: 'YAYASAN',
      amendmentNumber: null,
      amendmentDate: null,
      licences: [{ type: 'NIB', typeOther: null, number: '1', issuedOn: '2011-01-01' }],
      businessAddress: null,
      email: null,
      sourceOfFunds: 'DONATIONS',
      sourceOfFundsOther: null,
      purpose: 'SAVING',
      purposeOther: null,
      owners: [],
      people: [
        commissioner({
          representative: { basis: 'POSITION', powerNumber: null, powerDate: null, mobileNumber: '080000000002' },
          beneficialOwner: {
            ...director().beneficialOwner!,
            description: null,
            alias: null,
            currentAddress: null,
            employer: null,
            sourceOfFunds: 'BUSINESS',
            sourceOfFundsOther: null,
          },
        }),
      ],
    })
    expect(toEntity(toEntityForm(bare))).toEqual(bare)
  })

  test('what no longer applies is left out', () => {
    const form = toEntityForm(company())
    Object.assign(form, { legalForm: 'KOPERASI', worksElsewhere: false, sourceOfFunds: 'REVENUE', purpose: 'SAVING' })
    form.licences![1]!.type = 'NIB'
    Object.assign(form.people![0]!, { roles: ['representative'] })
    form.people![0]!.representative!.basis = 'POSITION'
    const sent = toEntity(form)
    expect(sent).toMatchObject({ owners: [], businessAddress: null, sourceOfFundsOther: null, purposeOther: null })
    expect(sent.licences[1].typeOther).toBeNull()
    expect(sent.people[0]).toMatchObject({
      management: null,
      representative: { basis: 'POSITION', powerNumber: null, powerDate: null },
      beneficialOwner: null,
    })
  })

  test('an owner with the NIK of a person but another name is not changed by opening the form', () => {
    const owners = [owner('Nama Lain', DIRECTOR_NIK, '100.00')]
    expect(toEntity(toEntityForm(company({ owners }))).owners).toEqual(owners)
  })

  test('percentages add up without losing a hundredth', () => {
    const third = (i: number) => owner(`Pemilik ${i}`, `000101020385800${i}`, '33.33')
    expect(totalPercentage(toEntityForm(company({ owners: [third(1), third(2), third(3)] })))).toBe(9999)
    expect(totalPercentage(toEntityForm(company()))).toBe(10_000)
  })
})

describe('where a refused field is', () => {
  const form = toEntityForm(company())
  test.each<[string, (string | number)[] | null]>([
    ['name', ['name']],
    ['address.city', ['address', 'city']],
    ['licences[1].number', ['licences', 1, 'number']],
    ['licences[1].typeOther', ['licences', 1, 'typeOther']],
    ['licences[0].typeOther', null],
    ['licences[5].number', null],
    // The first two owners are the two people.
    ['owners[1].percentage', ['people', 1, 'percentage']],
    ['owners[1].identityNumber', ['people', 1, 'nik']],
    ['owners[0].name', ['people', 0, 'fullName']],
    ['owners[0].type', null],
    ['owners[2].percentage', ['owners', 0, 'percentage']],
    ['owners[3].percentage', null],
    ['owners', ['owners']],
    ['people', ['people']],
    ['people[1]', ['people', 1, 'roles']],
    ['people[1].birthDate', ['people', 1, 'birthDate']],
    ['people[7].birthDate', null],
    ['people[0].representative.powerNumber', ['people', 0, 'representative', 'powerNumber']],
    ['people[1].representative.basis', null],
    ['people[0].beneficialOwner.currentAddress.postalCode', ['people', 0, 'beneficialOwner', 'currentAddress', 'postalCode']],
    ['people[0].beneficialOwner.sourceOfFundsOther', ['people', 0, 'beneficialOwner', 'sourceOfFundsOther']],
    ['homeBranchCode', null],
    ['constructor', null],
  ])('%s', (path, name) => {
    expect(placeOf(path, form)?.name ?? null).toEqual(name)
  })

  test.each(['owners', 'owners[2].name', 'businessAddress.city', 'sourceOfFundsOther', 'purposeOther'])('%s, when it is not shown', (path) => {
    const hidden = { ...form, legalForm: 'YAYASAN', worksElsewhere: false, sourceOfFunds: 'REVENUE', purpose: 'SAVING' }
    expect(placeOf(path, hidden)).toBeNull()
  })
})

describe('differences', () => {
  test('nothing differs from itself, also in another order', () => {
    const { licences, owners, people } = company()
    const turned = company({ licences: licences.toReversed(), owners: owners.toReversed(), people: people.toReversed() })
    expect(entityDifferences(company(), turned)).toEqual([])
  })

  test('are found in the lists, by what identifies each item', () => {
    const changed = company({
      legalForm: 'CV',
      businessAddress: { ...company().businessAddress!, street: 'Jalan Baru 9' },
      licences: [{ type: 'NIB', typeOther: null, number: 'NIB-1', issuedOn: '2011-01-02' }],
      owners: [owner('Direktur Uji', DIRECTOR_NIK, '100.00')],
      people: [director({ fullName: 'Nama Baru', management: null }), commissioner({ nik: '0001010203857003', fullName: 'Orang Baru' })],
    })
    expect(entityDifferences(company(), changed).map(({ label, before, after }) => [label, before, after])).toEqual([
      ['Bentuk badan usaha', 'PT', 'CV'],
      ['NIB', 'Nomor NIB-1, tanggal 1 Januari 2011', 'Nomor NIB-1, tanggal 2 Januari 2011'],
      ['Izin lain', 'Izin gudang, nomor IZIN-2, tanggal 2 Februari 2012', '—'],
      ['Alamat (tempat usaha)', 'Jalan Gudang 2', 'Jalan Baru 9'],
      ['Orang', 'Direktur Uji, NIK 0001010203857001, 60,00%', 'Direktur Uji, NIK 0001010203857001, 100,00%'],
      ['Orang', 'Komisaris Uji, NIK 0001010203857002, 15,50%', '—'],
      ['Badan usaha', 'Induk Uji, NPWP 0000000000000009, 24,50%', '—'],
      ['Nama Baru (wakil, pemilik manfaat): Nama lengkap', 'Direktur Uji', 'Nama Baru'],
      ['Nama Baru (wakil, pemilik manfaat): Jabatan', 'Direktur Utama', '—'],
      ['Orang Baru (pengurus)', '—', 'Ditambahkan'],
      ['Komisaris Uji (pengurus)', 'Tercatat', 'Dihapus'],
    ])
  })

  test.each<[string, (entity: ReturnType<typeof company>) => void]>([
    ['the description of a licence', (e) => void (e.licences[1].typeOther = 'Izin parkir')],
    ['the date of a licence', (e) => void (e.licences[1].issuedOn = '2012-02-03')],
    ['the number of a licence', (e) => void (e.licences[1].number = 'IZIN-9')],
    ['the type of a licence', (e) => void (e.licences[1].type = 'NIB')],
    ['the name of an owner', (e) => void (e.owners[2].name = 'Induk Lain')],
    ['the type of an owner', (e) => void (e.owners[2].type = 'PERSON')],
    ['the number of an owner', (e) => void (e.owners[2].identityNumber = '0000000000000008')],
    ['the percentage of an owner', (e) => void (e.owners[2].percentage = '24.49')],
  ])('%s alone is a difference', (_, edit) => {
    const changed = structuredClone(company())
    edit(changed)
    expect(entityDifferences(company(), changed)).not.toEqual([])
  })

  test('a value without a label is shown under its own name, wherever it is', () => {
    const values = { ...company(), hobi: 'Memancing', people: [{ ...director(), sidik: 'x1' }], licences: [{ ...company().licences[0], kota: 'Uji' }] }
    const lines = describeEntity(values).flatMap((section) => section.lines)
    expect(lines).toContainEqual(expect.objectContaining({ label: 'hobi', text: 'Memancing' }))
    expect(lines).toContainEqual(expect.objectContaining({ label: 'sidik', text: 'x1' }))
    expect(lines).toContainEqual(expect.objectContaining({ text: 'Nomor NIB-1, tanggal 1 Januari 2011, kota: Uji' }))
  })
})
