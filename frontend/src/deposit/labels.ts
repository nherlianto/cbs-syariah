import { formatAmount, formatDate } from '../format.ts'
import { flatten, rawText, type Section, type Values } from '../values.ts'
import type { Product } from './types.ts'
import { RISK_LEVELS } from '../customer/labels.ts'

/** Fatwa DSN-MUI 02/2000: a bonus wadiah is never promised, so it is always named together with this. */
export const BONUS_NOTE = 'Bonus bersifat sukarela dari bank dan tidak dijanjikan, baik ada tidaknya maupun besarnya.'

export const MOVEMENT_TYPES: Record<string, string> = {
  CASH_DEPOSIT: 'Setoran tunai',
  CASH_WITHDRAWAL: 'Penarikan tunai',
  REVERSAL: 'Pembalikan',
}

const AKAD: Record<string, string> = { WADIAH: 'Wadiah (titipan)' }

const PRODUCT_LABELS: Record<string, string> = {
  code: 'Kode produk',
  version: 'Versi',
  name: 'Nama produk',
  akad: 'Akad',
  minimumFirstDeposit: 'Setoran awal minimum',
  minimumBalance: 'Saldo minimum',
  fatwa: 'Fatwa',
  opinionNumber: 'Nomor opini DPS',
  opinionDate: 'Tanggal opini DPS',
}
const OPENING_LABELS: Record<string, string> = {
  fullName: 'Nama nasabah',
  cifNumber: 'Nomor CIF',
  customerType: 'Jenis nasabah',
  riskLevel: 'Tingkat risiko',
  branchCode: 'Kantor cabang',
  productName: 'Nama produk',
  productCode: 'Kode produk',
  productVersion: 'Versi produk',
  minimumFirstDeposit: 'Setoran awal minimum',
  minimumBalance: 'Saldo minimum',
  akadConfirmed: 'Akad',
}
const CUSTOMER_TYPES: Record<string, string> = { INDIVIDUAL: 'Perorangan', ENTITY: 'Badan usaha' }

function text(field: string, value: unknown): string {
  if (field === 'akadConfirmed') {
    return value === true ? 'Akad wadiah sudah ditandatangani, dan nasabah tahu bahwa bonus sukarela dan tidak dijanjikan' : rawText(value)
  }
  if (typeof value !== 'string') return rawText(value)
  if (field === 'minimumFirstDeposit' || field === 'minimumBalance') return formatAmount(value)
  if (field === 'opinionDate') return formatDate(value)
  if (field === 'akad') return AKAD[value] ?? value
  if (field === 'customerType') return CUSTOMER_TYPES[value] ?? value
  if (field === 'riskLevel') return (RISK_LEVELS as Record<string, string>)[value] ?? value
  return rawText(value)
}

/** In the order of the labels, because the database keeps none. A value without a label comes last, and is never left out. */
const describe = (title: string, labels: Record<string, string>, values: Values): Section => {
  const ordered = Object.keys(labels).filter((key) => key in values).map((key) => [key, values[key]] as const)
  return {
    title,
    lines: [...flatten({ ...Object.fromEntries(ordered), ...values })].map(([path, value]) => ({
      path,
      label: labels[path] ?? path,
      text: text(path, value),
    })),
  }
}

export const describeProduct = (values: Values): Section[] => [describe('Produk tabungan', PRODUCT_LABELS, values)]
export const describeOpening = (values: Values): Section[] => [describe('Rekening yang diminta', OPENING_LABELS, values)]
export const describeTerms = (product: Product): Section => describe('Ketentuan produk', PRODUCT_LABELS, product)
