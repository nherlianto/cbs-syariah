// Dates without a time stay dates, and amounts stay text: neither goes through a time zone or a
// JavaScript number, which would shift a birth date or lose digits of an amount.

const MONTHS = ['Januari', 'Februari', 'Maret', 'April', 'Mei', 'Juni', 'Juli', 'Agustus', 'September', 'Oktober', 'November', 'Desember']

/** `1985-03-02` as `2 Maret 1985`. */
export function formatDate(iso: string): string {
  const [year, month, day] = iso.split('-')
  return `${Number(day)} ${MONTHS[Number(month) - 1]} ${year}`
}

/** `1985-03-02` as it is typed: `02/03/1985`. */
export const dateToInput = (iso: string) => iso.split('-').reverse().join('/')

/** What was typed as dd/mm/yyyy, as `yyyy-mm-dd`; null when there is no such day. */
export function parseDate(text: string): string | null {
  const match = /^(\d{1,2})\/(\d{1,2})\/(\d{4})$/.exec(text.trim())
  if (!match) return null
  const [day, month, year] = [Number(match[1]), Number(match[2]), Number(match[3])]
  const leap = (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0
  const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
  if (year < 1 || month < 1 || month > 12 || day < 1 || day > days[month - 1]) return null
  return `${match[3]}-${match[2].padStart(2, '0')}-${match[1].padStart(2, '0')}`
}

/** A moment, in the computer's own time zone and with its name. */
export const formatDateTime = (iso: string) =>
  new Intl.DateTimeFormat('id-ID', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    timeZoneName: 'short',
  }).format(new Date(iso))

/** `60000000.5` as it is typed: `60.000.000,50`. */
export function amountToInput(amount: string): string {
  const [, sign, whole, cents = ''] = /^(-?)(\d+)(?:\.(\d+))?$/.exec(amount) ?? [undefined, '', amount]
  return `${sign}${whole.replace(/\B(?=(\d{3})+$)/g, '.')},${cents.padEnd(2, '0')}`
}

export const formatAmount = (amount: string) => `Rp${amountToInput(amount)}`

/** What was typed, with or without dots between thousands, as `60000000.50`; null when it is not an amount. */
export function parseAmount(text: string): string | null {
  const match = /^(-?)(\d{1,3}(?:\.\d{3})+|\d+)(?:,(\d{1,2}))?$/.exec(text.trim())
  if (!match) return null
  const whole = match[2].replaceAll('.', '').replace(/^0+(?=\d)/, '')
  return `${match[1]}${whole}.${(match[3] ?? '').padEnd(2, '0')}`
}
