import { amountToInput, dateToInput, parseAmount, parseDate } from '../format.ts'
import { clean } from './rules.ts'
import type { Address, CustomerData } from './types.ts'

type AddressText = { [K in keyof Address]?: string }

/** The form as typed: every field is text, and one that was never touched is missing. */
export type FormValues = {
  [K in Exclude<keyof CustomerData, 'address' | 'currentAddress' | 'employer' | 'actsForSelf'>]?: string
} & {
  address?: AddressText
  livesElsewhere?: boolean
  currentAddress?: AddressText
  employer?: { name?: string; address?: string; phone?: string }
  actsForSelf?: 'yes' | 'no'
}

/** What is sent, from a form that passed its checks. */
export function toCustomer(form: FormValues): CustomerData {
  const required = (value: string | undefined) => clean(value ?? '')
  const optional = (value: string | undefined) => clean(value ?? '') || null
  const address = (typed: AddressText | undefined): Address => ({
    street: required(typed?.street),
    kelurahan: required(typed?.kelurahan),
    kecamatan: required(typed?.kecamatan),
    city: required(typed?.city),
    province: required(typed?.province),
    postalCode: required(typed?.postalCode),
  })
  const employer = {
    name: required(form.employer?.name),
    address: optional(form.employer?.address),
    phone: optional(form.employer?.phone),
  }
  return {
    nik: required(form.nik),
    fullName: required(form.fullName),
    alias: optional(form.alias),
    birthDate: parseDate(form.birthDate ?? '') ?? '',
    birthPlace: required(form.birthPlace),
    gender: required(form.gender),
    maritalStatus: required(form.maritalStatus),
    nationality: 'ID',
    motherMaidenName: required(form.motherMaidenName),
    address: address(form.address),
    currentAddress: form.livesElsewhere ? address(form.currentAddress) : null,
    mobileNumber: required(form.mobileNumber),
    email: optional(form.email),
    occupation: required(form.occupation),
    employer: employer.name || employer.address || employer.phone ? employer : null,
    sourceOfFunds: required(form.sourceOfFunds),
    sourceOfFundsOther: form.sourceOfFunds === 'OTHER' ? optional(form.sourceOfFundsOther) : null,
    yearlyIncome: parseAmount(form.yearlyIncome ?? '') ?? '',
    netWorth: parseAmount(form.netWorth ?? ''),
    purpose: required(form.purpose),
    purposeOther: form.purpose === 'OTHER' ? optional(form.purposeOther) : null,
    actsForSelf: form.actsForSelf === 'yes',
    pepStatus: required(form.pepStatus),
    riskLevel: required(form.riskLevel) as CustomerData['riskLevel'],
    riskReason: required(form.riskReason),
  }
}

/** The form filled in with an existing record or an earlier request. */
export function toForm(customer: CustomerData): FormValues {
  const typed = (value: string | null) => value ?? undefined
  return {
    nik: customer.nik,
    fullName: customer.fullName,
    alias: typed(customer.alias),
    birthDate: dateToInput(customer.birthDate),
    birthPlace: customer.birthPlace,
    gender: customer.gender,
    maritalStatus: customer.maritalStatus,
    motherMaidenName: customer.motherMaidenName,
    address: { ...customer.address },
    livesElsewhere: customer.currentAddress !== null,
    currentAddress: customer.currentAddress ? { ...customer.currentAddress } : undefined,
    mobileNumber: customer.mobileNumber,
    email: typed(customer.email),
    occupation: customer.occupation,
    employer: customer.employer
      ? { name: customer.employer.name, address: typed(customer.employer.address), phone: typed(customer.employer.phone) }
      : undefined,
    sourceOfFunds: customer.sourceOfFunds,
    sourceOfFundsOther: typed(customer.sourceOfFundsOther),
    yearlyIncome: amountToInput(customer.yearlyIncome),
    netWorth: customer.netWorth === null ? undefined : amountToInput(customer.netWorth),
    purpose: customer.purpose,
    purposeOther: typed(customer.purposeOther),
    actsForSelf: customer.actsForSelf ? 'yes' : 'no',
    pepStatus: customer.pepStatus,
    riskLevel: customer.riskLevel,
    riskReason: customer.riskReason,
  }
}
