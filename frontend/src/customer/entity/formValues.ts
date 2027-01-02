import { amountToInput, dateToInput, parseAmount, parseDate } from '../../format.ts'
import type { Place } from '../markRefused.ts'
import { clean } from '../rules.ts'
import type { Address, Employer, RiskLevel } from '../types.ts'
import { listsOwners, parsePercentage, RULES } from './rules.ts'
import type { BeneficialOwner, EntityData, Licence, Owner, Person } from './types.ts'

type Typed<T> = { [K in keyof T]?: string }

export type Role = 'management' | 'representative' | 'beneficialOwner'

export type PersonForm = {
  fullName?: string
  nik?: string
  birthDate?: string
  pepStatus?: string
  roles?: Role[]
  /** What part of the entity is theirs, so that an owner in this list is not typed again among the owners. */
  percentage?: string
  management?: { position?: string }
  representative?: Typed<NonNullable<Person['representative']>>
  beneficialOwner?: Typed<Omit<BeneficialOwner, 'address' | 'currentAddress' | 'employer'>> & {
    address?: Typed<Address>
    livesElsewhere?: boolean
    currentAddress?: Typed<Address>
    employer?: Typed<Employer>
  }
}

/** The form as typed: every field is text, and one that was never touched is missing. */
export type EntityFormValues = Typed<
  Omit<EntityData, 'address' | 'businessAddress' | 'licences' | 'owners' | 'people'>
> & {
  address?: Typed<Address>
  worksElsewhere?: boolean
  businessAddress?: Typed<Address>
  licences?: (Typed<Licence> | undefined)[]
  /** The owners who are not among the people. */
  owners?: (Typed<Owner> | undefined)[]
  people?: (PersonForm | undefined)[]
}

const required = (value: string | undefined) => clean(value ?? '')
const optional = (value: string | undefined) => clean(value ?? '') || null
const date = (value: string | undefined) => parseDate(value ?? '') ?? ''
const optionalDate = (value: string | undefined) => parseDate(value ?? '')
const address = (typed: Typed<Address> | undefined): Address => ({
  street: required(typed?.street),
  kelurahan: required(typed?.kelurahan),
  kecamatan: required(typed?.kecamatan),
  city: required(typed?.city),
  province: required(typed?.province),
  postalCode: required(typed?.postalCode),
})

/** Which of the people have a part of the entity, by their place in the form. */
const sharers = (form: EntityFormValues) =>
  (form.people ?? []).flatMap((person, i) => (required(person?.percentage) ? [i] : []))

function toPerson(typed: PersonForm = {}): Person {
  const has = (role: Role) => typed.roles?.includes(role) === true
  const byPower = typed.representative?.basis === 'POWER_OF_ATTORNEY'
  return {
    fullName: required(typed.fullName),
    nik: required(typed.nik),
    birthDate: date(typed.birthDate),
    pepStatus: required(typed.pepStatus),
    management: has('management') ? { position: required(typed.management?.position) } : null,
    representative: has('representative')
      ? {
          basis: required(typed.representative?.basis),
          powerNumber: byPower ? optional(typed.representative?.powerNumber) : null,
          powerDate: byPower ? optionalDate(typed.representative?.powerDate) : null,
          mobileNumber: required(typed.representative?.mobileNumber),
        }
      : null,
    beneficialOwner: has('beneficialOwner') ? toBeneficialOwner(typed.beneficialOwner) : null,
  }
}

function toBeneficialOwner(typed: PersonForm['beneficialOwner'] = {}): BeneficialOwner {
  const employer = {
    name: required(typed.employer?.name),
    address: optional(typed.employer?.address),
    phone: optional(typed.employer?.phone),
  }
  return {
    basis: required(typed.basis),
    description: optional(typed.description),
    riskLevel: required(typed.riskLevel) as RiskLevel,
    alias: optional(typed.alias),
    birthPlace: required(typed.birthPlace),
    gender: required(typed.gender),
    maritalStatus: required(typed.maritalStatus),
    address: address(typed.address),
    currentAddress: typed.livesElsewhere ? address(typed.currentAddress) : null,
    occupation: required(typed.occupation),
    employer: employer.name || employer.address || employer.phone ? employer : null,
    sourceOfFunds: required(typed.sourceOfFunds),
    sourceOfFundsOther: typed.sourceOfFunds === 'OTHER' ? optional(typed.sourceOfFundsOther) : null,
    yearlyIncome: parseAmount(typed.yearlyIncome ?? '') ?? '',
  }
}

function toOwners(form: EntityFormValues): Owner[] {
  if (!listsOwners(form.legalForm)) return []
  const people = sharers(form).map((i) => {
    const person = form.people?.[i]
    return {
      type: 'PERSON',
      name: required(person?.fullName),
      identityNumber: required(person?.nik),
      percentage: parsePercentage(person?.percentage ?? '') ?? '',
    }
  })
  const others = (form.owners ?? []).map((owner) => ({
    type: required(owner?.type),
    name: required(owner?.name),
    identityNumber: required(owner?.identityNumber),
    percentage: parsePercentage(owner?.percentage ?? '') ?? '',
  }))
  return [...people, ...others]
}

/** What is sent, from a form that passed its checks. */
export function toEntity(form: EntityFormValues): EntityData {
  return {
    name: required(form.name),
    legalForm: required(form.legalForm),
    npwp: required(form.npwp),
    establishedIn: required(form.establishedIn),
    establishedOn: date(form.establishedOn),
    deedNumber: required(form.deedNumber),
    deedDate: date(form.deedDate),
    amendmentNumber: optional(form.amendmentNumber),
    amendmentDate: optionalDate(form.amendmentDate),
    registrationNumber: optional(form.registrationNumber),
    licences: (form.licences ?? []).map((licence) => ({
      type: required(licence?.type),
      typeOther: licence?.type === 'OTHER' ? optional(licence.typeOther) : null,
      number: required(licence?.number),
      issuedOn: date(licence?.issuedOn),
    })),
    lineOfBusiness: required(form.lineOfBusiness),
    activities: required(form.activities),
    address: address(form.address),
    businessAddress: form.worksElsewhere ? address(form.businessAddress) : null,
    phone: required(form.phone),
    email: optional(form.email),
    sourceOfFunds: required(form.sourceOfFunds),
    sourceOfFundsOther: form.sourceOfFunds === 'OTHER' ? optional(form.sourceOfFundsOther) : null,
    purpose: required(form.purpose),
    purposeOther: form.purpose === 'OTHER' ? optional(form.purposeOther) : null,
    owners: toOwners(form),
    ownersStatedOn: date(form.ownersStatedOn),
    people: (form.people ?? []).map(toPerson),
    riskLevel: required(form.riskLevel) as RiskLevel,
    riskReason: required(form.riskReason),
  }
}

const typed = (value: string | null) => value ?? undefined
const typedDate = (value: string | null) => (value === null ? undefined : dateToInput(value))
const percentageToInput = (percentage: string) => percentage.replace('.', ',')

/** The form filled in with an existing record or an earlier request. */
export function toEntityForm(entity: EntityData): EntityFormValues {
  // An owner under another name than the person with the same NIK stays as it is, for staff to put right.
  const shareOf = (person: Person) =>
    entity.owners.find((o) => o.type === 'PERSON' && o.identityNumber === person.nik && o.name === person.fullName)
  const shared = entity.people.map(shareOf)
  return {
    name: entity.name,
    legalForm: entity.legalForm,
    npwp: entity.npwp,
    establishedIn: entity.establishedIn,
    establishedOn: dateToInput(entity.establishedOn),
    deedNumber: entity.deedNumber,
    deedDate: dateToInput(entity.deedDate),
    amendmentNumber: typed(entity.amendmentNumber),
    amendmentDate: typedDate(entity.amendmentDate),
    registrationNumber: typed(entity.registrationNumber),
    licences: entity.licences.map((licence) => ({
      type: licence.type,
      typeOther: typed(licence.typeOther),
      number: licence.number,
      issuedOn: dateToInput(licence.issuedOn),
    })),
    lineOfBusiness: entity.lineOfBusiness,
    activities: entity.activities,
    address: { ...entity.address },
    worksElsewhere: entity.businessAddress !== null,
    businessAddress: entity.businessAddress ? { ...entity.businessAddress } : undefined,
    phone: entity.phone,
    email: typed(entity.email),
    sourceOfFunds: entity.sourceOfFunds,
    sourceOfFundsOther: typed(entity.sourceOfFundsOther),
    purpose: entity.purpose,
    purposeOther: typed(entity.purposeOther),
    owners: entity.owners
      .filter((owner) => !shared.includes(owner))
      .map((owner) => ({ ...owner, percentage: percentageToInput(owner.percentage) })),
    ownersStatedOn: dateToInput(entity.ownersStatedOn),
    people: entity.people.map((person, i) => toPersonForm(person, shared[i])),
    riskLevel: entity.riskLevel,
    riskReason: entity.riskReason,
  }
}

function toPersonForm(person: Person, share: Owner | undefined): PersonForm {
  const { management, representative, beneficialOwner } = person
  const roles: Role[] = []
  if (management) roles.push('management')
  if (representative) roles.push('representative')
  if (beneficialOwner) roles.push('beneficialOwner')
  return {
    fullName: person.fullName,
    nik: person.nik,
    birthDate: dateToInput(person.birthDate),
    pepStatus: person.pepStatus,
    roles,
    percentage: share && percentageToInput(share.percentage),
    management: management ? { ...management } : undefined,
    representative: representative
      ? {
          basis: representative.basis,
          powerNumber: typed(representative.powerNumber),
          powerDate: typedDate(representative.powerDate),
          mobileNumber: representative.mobileNumber,
        }
      : undefined,
    beneficialOwner: beneficialOwner
      ? {
          basis: beneficialOwner.basis,
          description: typed(beneficialOwner.description),
          riskLevel: beneficialOwner.riskLevel,
          alias: typed(beneficialOwner.alias),
          birthPlace: beneficialOwner.birthPlace,
          gender: beneficialOwner.gender,
          maritalStatus: beneficialOwner.maritalStatus,
          address: { ...beneficialOwner.address },
          livesElsewhere: beneficialOwner.currentAddress !== null,
          currentAddress: beneficialOwner.currentAddress ? { ...beneficialOwner.currentAddress } : undefined,
          occupation: beneficialOwner.occupation,
          employer: beneficialOwner.employer
            ? {
                name: beneficialOwner.employer.name,
                address: typed(beneficialOwner.employer.address),
                phone: typed(beneficialOwner.employer.phone),
              }
            : undefined,
          sourceOfFunds: beneficialOwner.sourceOfFunds,
          sourceOfFundsOther: typed(beneficialOwner.sourceOfFundsOther),
          yearlyIncome: amountToInput(beneficialOwner.yearlyIncome),
        }
      : undefined,
  }
}

export type PersonFacts = ReturnType<typeof factsOf>

/** What decides which of someone's fields are shown. */
export const factsOf = (person: PersonForm | undefined) => ({
  isPep: person?.pepStatus !== undefined && person.pepStatus !== 'NONE',
  manages: person?.roles?.includes('management') === true,
  represents: person?.roles?.includes('representative') === true,
  benefits: person?.roles?.includes('beneficialOwner') === true,
  byPower: person?.representative?.basis === 'POWER_OF_ATTORNEY',
  controls: person?.beneficialOwner?.basis === 'CONTROL',
  livesElsewhere: person?.beneficialOwner?.livesElsewhere === true,
  otherFunds: person?.beneficialOwner?.sourceOfFunds === 'OTHER',
})

/** All percentages together, in hundredths of a percent; what cannot be read yet counts as nothing. */
export function totalPercentage(form: EntityFormValues): number {
  const all = [...(form.people ?? []), ...(form.owners ?? [])].map((it) => parsePercentage(it?.percentage ?? '') ?? '0')
  return all.reduce((sum, percentage) => sum + Math.round(Number(percentage) * 100), 0)
}

/** `people[1].nik` as `['people', 1, 'nik']`. */
const parse = (path: string) => path.split(/[.[\]]+/).filter(Boolean).map((part) => (/^\d+$/.test(part) ? Number(part) : part))

/** Where the server's field is in the form, or null when it is not shown there. */
export function placeOf(path: string, form: EntityFormValues): Place | null {
  let name = parse(path)
  if (name[0] === 'owners' && typeof name[1] === 'number') {
    // The people with a percentage were sent first, and then the other owners.
    const among = sharers(form)
    const person = among[name[1]]
    const part = { name: 'fullName', identityNumber: 'nik', percentage: 'percentage' }[String(name[2])]
    if (person === undefined) name = ['owners', name[1] - among.length, ...name.slice(2)]
    else if (part) name = ['people', person, part]
    else return null
  }
  if (name[0] === 'people' && name.length === 2) name = [...name, 'roles']
  const field = name.filter((part) => typeof part === 'string').join('.')
  return Object.hasOwn(RULES, field) && isShown(name, form) ? { name, text: RULES[field].text } : null
}

/** Whether a field that exists only with a certain choice elsewhere in the form is there. */
function isShown(name: (string | number)[], form: EntityFormValues): boolean {
  const [list, i, group, field] = name
  if (list === 'owners') return listsOwners(form.legalForm) && (i === undefined || form.owners?.[Number(i)] !== undefined)
  if (list === 'licences') {
    if (i === undefined) return true
    const licence = form.licences?.[Number(i)]
    return licence !== undefined && (group !== 'typeOther' || licence.type === 'OTHER')
  }
  if (list === 'people') {
    if (i === undefined) return true
    const person = form.people?.[Number(i)]
    if (!person) return false
    if (group === 'percentage') return listsOwners(form.legalForm)
    if (field === undefined) return true
    if (!person.roles?.includes(group as Role)) return false
    if (field === 'powerNumber' || field === 'powerDate') return person.representative?.basis === 'POWER_OF_ATTORNEY'
    if (group === 'beneficialOwner' && field === 'sourceOfFundsOther') return person.beneficialOwner?.sourceOfFunds === 'OTHER'
    if (field === 'currentAddress') return person.beneficialOwner?.livesElsewhere === true
    return true
  }
  if (list === 'businessAddress') return form.worksElsewhere === true
  if (list === 'sourceOfFundsOther') return form.sourceOfFunds === 'OTHER'
  if (list === 'purposeOther') return form.purpose === 'OTHER'
  return true
}
