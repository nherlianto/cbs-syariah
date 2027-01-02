import { Alert, Button, Checkbox, Col, Form, Input, Row, Select, Typography } from 'antd'
import type { ReactNode } from 'react'
import type { FormProps } from '../editorKind.ts'
import { AddressFields, Field as AnyField, ListErrors, Section } from '../fields.tsx'
import { options, PURPOSES, RISK_LEVELS } from '../labels.ts'
import type { Rule } from '../rules.ts'
import { factsOf, totalPercentage, type EntityFormValues } from './formValues.ts'
import { ENTITY_SOURCES_OF_FUNDS, formatPercentage, LABELS, LEGAL_FORMS, LICENCE_TYPES, OWNER_TYPES } from './labels.ts'
import { PeopleFields } from './PeopleFields.tsx'
import { listsOwners, needsRegistration, RULES } from './rules.ts'

const DATE = <Input autoComplete="off" placeholder="hh/bb/tttt" />
const NUMBER = <Input autoComplete="off" inputMode="numeric" />
const EMPTY: EntityFormValues = { licences: [{}], owners: [], people: [{}] }

/** One field outside the lists. */
function Field({ path, rule, ...rest }: { path: string; children?: ReactNode; wide?: boolean; hint?: string; rule?: Partial<Rule> }) {
  return <AnyField name={path.split('.')} label={LABELS[path]} rule={{ ...RULES[path], ...rule }} {...rest} />
}

/** One field of an item of a list. */
function ItemField({ list, place, part, ...rest }: { list: string; place: number; part: string; children?: ReactNode; label?: string }) {
  return <AnyField name={[place, part]} label={LABELS[`${list}.${part}`]} rule={RULES[`${list}.${part}`]} {...rest} />
}

/** What decides which fields are shown. Nothing else that is typed renders the whole form again. */
const shape = (form: EntityFormValues) => ({
  legalForm: form.legalForm,
  worksElsewhere: form.worksElsewhere === true,
  otherFunds: form.sourceOfFunds === 'OTHER',
  otherPurpose: form.purpose === 'OTHER',
  amended: Boolean(form.amendmentNumber?.trim() || form.amendmentDate?.trim()),
  otherLicences: (form.licences ?? []).map((licence) => licence?.type === 'OTHER'),
  owningEntities: (form.owners ?? []).map((owner) => owner?.type === 'ENTITY'),
  people: (form.people ?? []).map(factsOf),
})

/** The form of an entity. What is typed lives only in `form`, in memory. */
export function EntityForm({ form, initial = EMPTY, onChange, onSubmit, children }: FormProps<EntityFormValues>) {
  const shown = Form.useWatch(shape, { form, preserve: true }) ?? shape(initial)
  const anyPep = shown.people.some((person) => person.isPep)
  const withOwners = listsOwners(shown.legalForm)

  const changed = (values: EntityFormValues) => {
    if (values.people) {
      const now = (form.getFieldsValue(true) as EntityFormValues).people?.some((person) => factsOf(person).isPep)
      // Always HIGH with a PEP among the people; otherwise the maker has to choose, as for an individual.
      if (now) form.setFieldValue('riskLevel', 'HIGH')
      else if (anyPep) form.setFieldValue('riskLevel', undefined)
    }
    // What the server said of a list as a whole may be put right in the other list, or by another legal form.
    form.setFields([{ name: 'owners', errors: [] }, { name: 'people', errors: [] }])
    onChange(values)
  }

  return (
    <Form
      form={form}
      layout="vertical"
      initialValues={initial}
      onValuesChange={changed}
      onFinish={() => onSubmit(form.getFieldsValue(true) as EntityFormValues)}
      scrollToFirstError={{ block: 'center' }}
      autoComplete="off"
    >
      <Section title="Identitas badan usaha">
        <Field path="legalForm">
          <Select options={options(LEGAL_FORMS)} />
        </Field>
        <Field path="name" hint="Tanpa bentuk badan usaha, misalnya tanpa PT atau CV." />
        <Field path="npwp" hint="NPWP lama 15 angka ditulis dengan angka 0 di depannya.">
          {NUMBER}
        </Field>
        <Field path="registrationNumber" rule={{ required: needsRegistration(shown.legalForm) }} />
        <Field path="establishedIn" />
        <Field path="establishedOn">{DATE}</Field>
        <Field path="deedNumber" hint="Untuk PT Perorangan: nomor pernyataan pendirian." />
        <Field path="deedDate">{DATE}</Field>
        <Field path="amendmentNumber" rule={{ required: shown.amended }} />
        <Field path="amendmentDate" rule={{ required: shown.amended }}>
          {DATE}
        </Field>
      </Section>

      <Section title="Izin usaha">
        <Col span={24} id="licences">
          <Form.List name="licences">
            {(licences, { add, remove }, { errors }) => (
              <>
                {licences.map(({ key, name }) => (
                  <Item key={key} title={`Izin ${name + 1}`} onRemove={licences.length > 1 ? () => remove(name) : undefined}>
                    <ItemField list="licences" place={name} part="type">
                      <Select options={options(LICENCE_TYPES)} />
                    </ItemField>
                    {shown.otherLicences[name] && <ItemField list="licences" place={name} part="typeOther" />}
                    <ItemField list="licences" place={name} part="number" />
                    <ItemField list="licences" place={name} part="issuedOn">
                      {DATE}
                    </ItemField>
                  </Item>
                ))}
                <Button onClick={() => add({})}>Tambah izin</Button>
                <ListErrors errors={errors} />
              </>
            )}
          </Form.List>
        </Col>
      </Section>

      <Section title="Kegiatan usaha">
        <Field path="lineOfBusiness" />
        <Field path="activities" wide>
          <Input.TextArea rows={2} />
        </Field>
      </Section>

      <Section title="Alamat terdaftar">
        <AddressFields name={['address']} path="address" rules={RULES} />
        <Col span={24}>
          <Form.Item name="worksElsewhere" valuePropName="checked" noStyle>
            <Checkbox>Tempat usaha berada di alamat lain</Checkbox>
          </Form.Item>
        </Col>
      </Section>
      {shown.worksElsewhere && (
        <Section title="Alamat tempat usaha">
          <AddressFields name={['businessAddress']} path="businessAddress" rules={RULES} />
        </Section>
      )}

      <Section title="Kontak">
        <Field path="phone" />
        <Field path="email" />
      </Section>

      <Section title="Hubungan dengan bank">
        <Field path="sourceOfFunds">
          <Select options={options(ENTITY_SOURCES_OF_FUNDS)} />
        </Field>
        {shown.otherFunds && <Field path="sourceOfFundsOther" />}
        <Field path="purpose">
          <Select options={options(PURPOSES)} />
        </Field>
        {shown.otherPurpose && <Field path="purposeOther" />}
      </Section>

      <Typography.Title level={4}>Orang di balik badan usaha</Typography.Title>
      <Alert
        type="info"
        style={{ marginBottom: 16 }}
        title="Tulis setiap orang sekali saja, lalu pilih semua perannya. Harus ada paling sedikit satu pengurus, satu wakil, dan satu pemilik manfaat."
      />
      <PeopleFields form={form} facts={shown.people} withShares={withOwners} />

      {withOwners && (
        <Section title="Pemilik lain">
          <Col span={24} id="owners">
            <Typography.Paragraph type="secondary">
              Badan usaha yang menjadi pemilik, dan orang yang menjadi pemilik tetapi tidak ditulis di atas.
            </Typography.Paragraph>
            <Form.List name="owners">
              {(owners, { add, remove }, { errors }) => (
                <>
                  {owners.map(({ key, name }) => (
                    <Item key={key} title={`Pemilik lain ${name + 1}`} onRemove={() => remove(name)}>
                      <ItemField list="owners" place={name} part="type">
                        <Select options={options(OWNER_TYPES)} />
                      </ItemField>
                      <ItemField list="owners" place={name} part="name" />
                      <ItemField list="owners" place={name} part="identityNumber" label={shown.owningEntities[name] ? 'NPWP pemilik' : 'NIK pemilik'}>
                        {NUMBER}
                      </ItemField>
                      <ItemField list="owners" place={name} part="percentage">
                        <Input autoComplete="off" inputMode="decimal" suffix="%" />
                      </ItemField>
                    </Item>
                  ))}
                  <Button onClick={() => add({})}>Tambah pemilik lain</Button>
                  <Total form={form} />
                  <ListErrors errors={errors} />
                </>
              )}
            </Form.List>
          </Col>
        </Section>
      )}

      <Section title="Pernyataan dan risiko">
        <Field
          path="ownersStatedOn"
          hint="Tanggal badan usaha menyatakan secara tertulis siapa pemilik manfaatnya dan dari mana dana mereka. Tanpa pernyataan itu, badan usaha belum dapat didaftarkan."
        >
          {DATE}
        </Field>
        <Field path="riskLevel" hint={anyPep ? 'Selalu tinggi jika ada PEP, keluarga atau pihak terkaitnya.' : 'Tidak lebih rendah dari tingkat risiko pemilik manfaat.'}>
          <Select options={options(RISK_LEVELS)} disabled={anyPep} />
        </Field>
        <Field path="riskReason" wide>
          <Input.TextArea rows={2} />
        </Field>
      </Section>

      {children}
    </Form>
  )
}

/** What everyone owns together, to compare with 100%. */
function Total({ form }: { form: FormProps<EntityFormValues>['form'] }) {
  const total = Form.useWatch(totalPercentage, { form, preserve: true }) ?? 0
  return <Typography.Paragraph style={{ marginTop: 16 }}>Jumlah kepemilikan: {formatPercentage((total / 100).toFixed(2))}</Typography.Paragraph>
}

/** One item of a list, inside a card. */
function Item({ title, onRemove, children }: { title: string; onRemove?: () => void; children: ReactNode }) {
  return (
    <div role="group" aria-label={title} style={{ marginBottom: 16 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 8 }}>
        <strong>{title}</strong>
        {onRemove && (
          <Button size="small" danger onClick={onRemove} aria-label={`Hapus ${title.toLowerCase()}`}>
            Hapus
          </Button>
        )}
      </div>
      <Row gutter={24}>{children}</Row>
    </div>
  )
}
