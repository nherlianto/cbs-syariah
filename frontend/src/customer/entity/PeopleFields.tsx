import { Button, Checkbox, Col, Form, Input, Select, Typography, type FormInstance } from 'antd'
import type { ReactNode } from 'react'
import { AddressFields, AmountInput, Field as AnyField, ListErrors, Section } from '../fields.tsx'
import { GENDERS, MARITAL_STATUSES, options, PEP_STATUSES, RISK_LEVELS, SOURCES_OF_FUNDS } from '../labels.ts'
import { employerNeedsName, type FormRule, type Rule } from '../rules.ts'
import { factsOf, type EntityFormValues, type PersonFacts } from './formValues.ts'
import { AUTHORITY_BASES, LABELS, OWNERSHIP_BASES } from './labels.ts'
import { RULES } from './rules.ts'

const ROLES = [
  { value: 'management', label: 'Pengurus' },
  { value: 'representative', label: 'Wakil yang bertindak ke bank' },
  { value: 'beneficialOwner', label: 'Pemilik manfaat' },
]

/** Everyone behind the entity. Each person is entered once, and their roles decide what is asked. */
export function PeopleFields({ form, facts, withShares }: { form: FormInstance<EntityFormValues>; facts: PersonFacts[]; withShares: boolean }) {
  return (
    <Form.List name="people">
      {(people, { add, remove }, { errors }) => (
        <div id="people" style={{ marginBottom: 16 }}>
          {people.map(({ key, name }) => (
            <PersonFields
              key={key}
              form={form}
              place={name}
              facts={facts[name] ?? factsOf(undefined)}
              withShare={withShares}
              onRemove={people.length > 1 ? () => remove(name) : undefined}
            />
          ))}
          <Button onClick={() => add({})}>Tambah orang</Button>
          <ListErrors errors={errors} />
        </div>
      )}
    </Form.List>
  )
}

function PersonFields({
  form,
  place,
  facts,
  withShare,
  onRemove,
}: {
  form: FormInstance<EntityFormValues>
  place: number
  facts: PersonFacts
  withShare: boolean
  onRemove?: () => void
}) {
  const title = `Orang ${place + 1}`
  /** One field of this person. */
  const field = (path: string, more: { children?: ReactNode; wide?: boolean; hint?: string; rule?: Partial<Rule>; rules?: FormRule[] } = {}) => (
    <AnyField
      name={[place, ...path.split('.')]}
      label={LABELS[`people.${path}`]}
      wide={more.wide}
      hint={more.hint}
      rules={more.rules}
      rule={{ ...RULES[`people.${path}`], ...more.rule }}
    >
      {more.children}
    </AnyField>
  )
  /** Always HIGH for a PEP; otherwise the maker has to choose, and not keep a level set for a PEP. */
  const pepChanged = (status: string) => {
    const level = ['people', place, 'beneficialOwner', 'riskLevel'] as const
    if (status !== 'NONE') form.setFieldValue([...level], 'HIGH')
    else if (facts.isPep) form.setFieldValue([...level], undefined)
  }

  return (
    <Section
      title={title}
      extra={
        onRemove && (
          <Button size="small" danger onClick={onRemove} aria-label={`Hapus orang ${place + 1}`}>
            Hapus
          </Button>
        )
      }
    >
      {field('fullName')}
      {field('nik', { children: <Input autoComplete="off" inputMode="numeric" /> })}
      {field('birthDate', { children: <Input autoComplete="off" placeholder="hh/bb/tttt" /> })}
      {field('pepStatus', { children: <Select options={options(PEP_STATUSES)} onChange={pepChanged} /> })}
      {withShare && (
        <AnyField
          name={[place, 'percentage']}
          label="Persentase kepemilikan"
          rule={RULES['people.percentage']}
          hint="Kosongkan jika orang ini bukan pemilik."
        >
          <Input autoComplete="off" inputMode="decimal" suffix="%" />
        </AnyField>
      )}
      <Col span={24}>
        <Form.Item
          name={[place, 'roles']}
          label="Peran"
          required
          rules={[
            {
              validator: (_, roles: string[] | undefined) =>
                roles?.length ? Promise.resolve() : Promise.reject(new Error(RULES['people.roles'].text)),
            },
          ]}
        >
          <Checkbox.Group options={ROLES} />
        </Form.Item>
      </Col>

      {facts.manages && (
        <>
          <Group>Sebagai pengurus</Group>
          {field('management.position')}
        </>
      )}

      {facts.represents && (
        <>
          <Group>Sebagai wakil</Group>
          {field('representative.basis', { children: <Select options={options(AUTHORITY_BASES)} /> })}
          {field('representative.mobileNumber')}
          {facts.byPower && field('representative.powerNumber')}
          {facts.byPower && field('representative.powerDate', { children: <Input autoComplete="off" placeholder="hh/bb/tttt" /> })}
        </>
      )}

      {facts.benefits && (
        <>
          <Group>Sebagai pemilik manfaat</Group>
          {field('beneficialOwner.basis', { children: <Select options={options(OWNERSHIP_BASES)} /> })}
          {field('beneficialOwner.riskLevel', {
            hint: facts.isPep ? 'Selalu tinggi untuk PEP, keluarga dan pihak terkaitnya.' : undefined,
            children: <Select options={options(RISK_LEVELS)} disabled={facts.isPep} />,
          })}
          {field('beneficialOwner.description', { wide: true, rule: { required: facts.controls } })}
          {field('beneficialOwner.birthPlace')}
          {field('beneficialOwner.alias')}
          {field('beneficialOwner.gender', { children: <Select options={options(GENDERS)} /> })}
          {field('beneficialOwner.maritalStatus', { children: <Select options={options(MARITAL_STATUSES)} /> })}
          {field('beneficialOwner.occupation')}
          {field('beneficialOwner.yearlyIncome', { children: <AmountInput /> })}
          {field('beneficialOwner.sourceOfFunds', { children: <Select options={options(SOURCES_OF_FUNDS)} /> })}
          {facts.otherFunds && field('beneficialOwner.sourceOfFundsOther')}
          {field('beneficialOwner.employer.name', {
            rules: [
              employerNeedsName(['people', place, 'beneficialOwner', 'employer'], RULES['people.beneficialOwner.employer.name']),
            ],
          })}
          {field('beneficialOwner.employer.address')}
          {field('beneficialOwner.employer.phone')}
          <Group>Alamat sesuai KTP</Group>
          <AddressFields name={[place, 'beneficialOwner', 'address']} path="people.beneficialOwner.address" rules={RULES} />
          <Col span={24} style={{ marginBottom: 16 }}>
            <Form.Item name={[place, 'beneficialOwner', 'livesElsewhere']} valuePropName="checked" noStyle>
              <Checkbox>Orang ini tinggal di alamat lain</Checkbox>
            </Form.Item>
          </Col>
          {facts.livesElsewhere && (
            <>
              <Group>Alamat tinggal sekarang</Group>
              <AddressFields name={[place, 'beneficialOwner', 'currentAddress']} path="people.beneficialOwner.currentAddress" rules={RULES} />
            </>
          )}
        </>
      )}
    </Section>
  )
}

function Group({ children }: { children: ReactNode }) {
  return (
    <Col span={24}>
      <Typography.Title level={5} style={{ marginTop: 8 }}>
        {children}
      </Typography.Title>
    </Col>
  )
}
