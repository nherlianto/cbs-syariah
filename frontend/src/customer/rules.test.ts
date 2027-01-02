import { describe, expect, test } from 'vitest'
import { person } from '../test/data.ts'
import { toCustomer, toForm } from './formValues.ts'
import { differences } from './labels.ts'
import { check, RULES } from './rules.ts'

const x = (length: number) => 'x'.repeat(length)
const digits = (length: number) => '1'.repeat(length)

describe('each field at its edges', () => {
  test.each<[string, string[], string[]]>([
    ['nik', [digits(16)], [digits(15), digits(17), `${digits(15)}a`, '']],
    ['fullName', ['x', x(200)], [x(201), '', '  ', 'a\u0000b']],
    ['alias', ['', x(200)], [x(201)]],
    ['birthDate', ['01/01/1900', '1/1/2020'], ['31/12/1899', '30/02/1985', '1985-03-02', '']],
    ['birthPlace', [x(100)], [x(101), '']],
    ['motherMaidenName', [x(200)], [x(201), '']],
    ['address.street', [x(200)], [x(201), '']],
    ['address.kelurahan', [x(100)], [x(101), '']],
    ['address.postalCode', ['00000'], ['0000', '000000', '']],
    ['currentAddress.province', [x(100)], [x(101), '']],
    ['mobileNumber', [digits(8), `+${digits(15)}`], [digits(7), digits(16), '0812-3456', '']],
    ['email', ['', 'a@b', `${x(250)}@b.c`], ['a', 'a@', 'a b@c', `${x(251)}@b.c`]],
    ['occupation', [x(100)], [x(101), '']],
    ['employer.name', ['', x(200)], [x(201)]],
    ['employer.address', ['', x(300)], [x(301)]],
    ['employer.phone', ['', digits(5), `+${digits(15)}`], [digits(4), digits(16)]],
    ['sourceOfFundsOther', [x(100)], [x(101), '']],
    ['purposeOther', [x(100)], [x(101), '']],
    ['yearlyIncome', ['0', digits(17), '1.000,50'], ['-1', digits(18), '1.5', '']],
    ['netWorth', ['', '-1.000'], ['abc', digits(18)]],
    ['riskReason', [x(500)], [x(501), '']],
    ['gender', ['MALE'], ['']],
    ['pepStatus', ['NONE'], ['']],
    ['riskLevel', ['LOW'], ['']],
  ])('%s', (path, good, bad) => {
    for (const value of good) expect(check(path, value), `"${value.slice(0, 20)}" (${value.length})`).toBeNull()
    for (const value of bad) expect(check(path, value), `"${value.slice(0, 20)}" (${value.length})`).toBe(RULES[path].text)
  })
})

describe('what is sent', () => {
  test('a whole record survives the form unchanged', () => {
    expect(toCustomer(toForm(person()))).toEqual(person())
  })

  test('a record without optional data does too', () => {
    const bare = person({
      alias: null,
      currentAddress: null,
      email: null,
      employer: null,
      sourceOfFunds: 'SALARY',
      sourceOfFundsOther: null,
      netWorth: null,
      purpose: 'SAVING',
      purposeOther: null,
      actsForSelf: false,
    })
    expect(toCustomer(toForm(bare))).toEqual(bare)
  })

  test('what no longer applies is left out', () => {
    const form = { ...toForm(person()), sourceOfFunds: 'SALARY', purpose: 'SAVING', livesElsewhere: false }
    expect(toCustomer(form)).toMatchObject({ sourceOfFundsOther: null, purposeOther: null, currentAddress: null })
  })
})

describe('differences', () => {
  test('are found in nested values and shown as staff read them', () => {
    const after = person({
      riskLevel: 'HIGH',
      birthDate: '1985-03-03',
      yearlyIncome: '60000001.00',
      currentAddress: { ...person().address, street: 'Jalan Baru 3' },
      employer: null,
    })
    expect(differences(person(), after)).toEqual([
      { path: 'birthDate', label: 'Tanggal lahir', before: '2 Maret 1985', after: '3 Maret 1985' },
      { path: 'currentAddress.street', label: 'Alamat (tinggal sekarang)', before: 'Jalan Tinggal 2', after: 'Jalan Baru 3' },
      { path: 'employer.name', label: 'Nama tempat kerja', before: 'Toko Uji', after: '—' },
      { path: 'employer.address', label: 'Alamat tempat kerja', before: 'Pasar Uji', after: '—' },
      { path: 'employer.phone', label: 'Telepon tempat kerja', before: '0210000000', after: '—' },
      { path: 'yearlyIncome', label: 'Penghasilan rata-rata per tahun', before: 'Rp60.000.000,50', after: 'Rp60.000.001,00' },
      { path: 'riskLevel', label: 'Tingkat risiko', before: 'Rendah', after: 'Tinggi' },
    ])
  })

  test('the same amount written otherwise is no difference', () => {
    expect(differences(person({ netWorth: '250000000' }), person())).toEqual([])
  })
})
