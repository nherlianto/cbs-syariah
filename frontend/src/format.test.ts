import { afterEach, expect, test, vi } from 'vitest'
import { amountToInput, dateToInput, formatAmount, formatDate, formatDateTime, parseAmount, parseDate } from './format.ts'

afterEach(() => {
  vi.unstubAllEnvs()
})

test.each(['America/New_York', 'Asia/Jakarta'])('a date is shown in Indonesian and never moves with the time zone (%s)', (tz) => {
  vi.stubEnv('TZ', tz)
  expect(new Date('2020-01-01T12:00:00Z').getHours()).toBe(tz === 'Asia/Jakarta' ? 19 : 7)
  expect(formatDate('1985-03-02')).toBe('2 Maret 1985')
  expect(formatDate('2020-12-31')).toBe('31 Desember 2020')
  expect(dateToInput('1985-03-02')).toBe('02/03/1985')
})

test.each([
  ['02/03/1985', '1985-03-02'],
  [' 2/3/1985 ', '1985-03-02'],
  ['29/02/2000', '2000-02-29'],
  ['29/02/1900', null],
  ['29/02/2001', null],
  ['31/04/2001', null],
  ['00/01/2001', null],
  ['01/13/2001', null],
  ['1985-03-02', null],
  ['02/03/85', null],
  ['', null],
])('the typed date %s is %s', (typed, date) => expect(parseDate(typed)).toBe(date))

test.each([
  ['60.000.000,50', '60000000.50'],
  ['60000000', '60000000.00'],
  ['1.000,5', '1000.50'],
  ['-5.000', '-5000.00'],
  ['007', '7.00'],
  ['12345678901234567,89', '12345678901234567.89'],
  // Dots only between thousands, and a comma before the cents: nothing is guessed.
  ['1.5', null],
  ['60,000,000', null],
  ['1.0000', null],
  ['1,234', null],
  ['Rp5', null],
  ['', null],
])('the typed amount %s is %s', (typed, amount) => expect(parseAmount(typed)).toBe(amount))

test('an amount keeps every digit', () => {
  expect(formatAmount('12345678901234567.89')).toBe('Rp12.345.678.901.234.567,89')
  expect(formatAmount('60000000.5')).toBe('Rp60.000.000,50')
  expect(amountToInput('-250')).toBe('-250,00')
})

test('a time names its time zone', () => {
  vi.stubEnv('TZ', 'Asia/Jakarta')
  expect(formatDateTime('2020-01-02T03:04:05Z')).toMatch(/2 Jan 2020.*10[.:]04 WIB/)
})
