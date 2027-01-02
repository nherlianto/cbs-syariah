import { Card, Checkbox, Col, Form, Input, Radio, Row, Select, type FormInstance } from 'antd'
import type { ReactNode } from 'react'
import { amountToInput, parseAmount } from '../format.ts'
import type { FormValues } from './formValues.ts'
import {
  ADDRESS_LABELS,
  GENDERS,
  MARITAL_STATUSES,
  PEP_STATUSES,
  PURPOSES,
  RISK_LEVELS,
  SECTIONS,
  SOURCES_OF_FUNDS,
} from './labels.ts'
import { check, RULES } from './rules.ts'

const LABELS: Record<string, string> = Object.assign({}, ...SECTIONS.map((section) => section.fields))

const options = (choices: Record<string, string>) => Object.entries(choices).map(([value, label]) => ({ value, label }))

/** One field with its label and its rule. */
function Field({ path, children, wide, hint }: { path: string; children?: ReactNode; wide?: boolean; hint?: string }) {
  return (
    <Col span={wide ? 24 : 12}>
      <Form.Item
        name={path.split('.')}
        label={LABELS[path]}
        required={RULES[path].required}
        extra={hint}
        validateFirst
        rules={[
          {
            validator: (_, value: string | undefined) => {
              const wrong = check(path, value)
              return wrong ? Promise.reject(new Error(wrong)) : Promise.resolve()
            },
          },
          ...(path === 'actsForSelf'
            ? [{ validator: (_: unknown, v: unknown) => (v === 'no' ? Promise.reject(new Error(RULES[path].text)) : Promise.resolve()) }]
            : []),
          ...(path === 'employer.name'
            ? [
                ({ getFieldValue }: { getFieldValue: FormInstance['getFieldValue'] }) => ({
                  validator: (_: unknown, v: string | undefined) => {
                    const needed = !v?.trim() && (getFieldValue(['employer', 'address'])?.trim() || getFieldValue(['employer', 'phone'])?.trim())
                    return needed ? Promise.reject(new Error(RULES[path].text)) : Promise.resolve()
                  },
                }),
              ]
            : []),
        ]}
      >
        {children ?? <Input autoComplete="off" />}
      </Form.Item>
    </Col>
  )
}

/** An amount stays the text that was typed; leaving the field only adds the dots between thousands. */
function AmountInput({ value, onChange, ...rest }: { value?: string; onChange?: (value: string) => void; id?: string }) {
  return (
    <Input
      {...rest}
      autoComplete="off"
      inputMode="decimal"
      prefix="Rp"
      value={value}
      onChange={(e) => onChange?.(e.target.value)}
      onBlur={() => {
        const amount = parseAmount(value ?? '')
        if (amount) onChange?.(amountToInput(amount))
      }}
    />
  )
}

function AddressFields({ prefix }: { prefix: 'address' | 'currentAddress' }) {
  return Object.keys(ADDRESS_LABELS).map((part) => <Field key={part} path={`${prefix}.${part}`} wide={part === 'street'} />)
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card title={title} size="small" style={{ marginBottom: 16 }}>
      <Row gutter={24}>{children}</Row>
    </Card>
  )
}

/** The customer form. What is typed lives only in `form`, in memory. */
export function CustomerForm({
  form,
  initial,
  onChange,
  onSubmit,
  children,
}: {
  form: FormInstance<FormValues>
  initial?: FormValues
  onChange: (changed: FormValues) => void
  onSubmit: (values: FormValues) => void
  children: ReactNode
}) {
  const sourceOfFunds = Form.useWatch('sourceOfFunds', form)
  const purpose = Form.useWatch('purpose', form)
  const livesElsewhere = Form.useWatch('livesElsewhere', form)
  const pepStatus = Form.useWatch('pepStatus', form)
  const isPep = pepStatus !== undefined && pepStatus !== 'NONE'

  const changed = (values: FormValues) => {
    if (values.pepStatus) {
      // Always HIGH for a PEP; otherwise the maker has to choose, and not keep a level set for a PEP.
      if (values.pepStatus !== 'NONE') form.setFieldValue('riskLevel', 'HIGH')
      else if (isPep) form.setFieldValue('riskLevel', undefined)
    }
    onChange(values)
  }

  return (
    <Form
      form={form}
      layout="vertical"
      initialValues={initial}
      onValuesChange={changed}
      onFinish={() => onSubmit(form.getFieldsValue(true) as FormValues)}
      scrollToFirstError={{ block: 'center' }}
      autoComplete="off"
    >
      <Section title="Identitas (sesuai KTP)">
        <Field path="nik">
          <Input autoComplete="off" inputMode="numeric" />
        </Field>
        <Field path="fullName" />
        <Field path="birthPlace" />
        <Field path="birthDate">
          <Input autoComplete="off" placeholder="hh/bb/tttt" />
        </Field>
        <Field path="gender">
          <Select options={options(GENDERS)} />
        </Field>
        <Field path="maritalStatus">
          <Select options={options(MARITAL_STATUSES)} />
        </Field>
        <Field path="motherMaidenName" />
        <Field path="alias" />
        <Col span={12}>
          <Form.Item label={LABELS.nationality} htmlFor="nationality">
            <Input id="nationality" value="Indonesia" disabled />
          </Form.Item>
        </Col>
      </Section>

      <Section title="Alamat sesuai KTP">
        <AddressFields prefix="address" />
        <Col span={24}>
          <Form.Item name="livesElsewhere" valuePropName="checked" noStyle>
            <Checkbox>Nasabah tinggal di alamat lain</Checkbox>
          </Form.Item>
        </Col>
      </Section>
      {livesElsewhere && (
        <Section title="Alamat tinggal sekarang">
          <AddressFields prefix="currentAddress" />
        </Section>
      )}

      <Section title="Kontak">
        <Field path="mobileNumber" />
        <Field path="email" />
      </Section>

      <Section title="Pekerjaan dan keuangan">
        <Field path="occupation" />
        <Field path="employer.name" />
        <Field path="employer.address" />
        <Field path="employer.phone" />
        <Field path="sourceOfFunds">
          <Select options={options(SOURCES_OF_FUNDS)} />
        </Field>
        {sourceOfFunds === 'OTHER' && <Field path="sourceOfFundsOther" />}
        <Field path="yearlyIncome">
          <AmountInput />
        </Field>
        <Field path="netWorth">
          <AmountInput />
        </Field>
      </Section>

      <Section title="Hubungan dengan bank">
        <Field path="purpose">
          <Select options={options(PURPOSES)} />
        </Field>
        {purpose === 'OTHER' && <Field path="purposeOther" />}
        <Field path="actsForSelf" wide hint="Pilih Ya hanya jika tidak ada pemilik manfaat lain.">
          <Radio.Group
            options={[
              { value: 'yes', label: 'Ya' },
              { value: 'no', label: 'Tidak' },
            ]}
          />
        </Field>
      </Section>

      <Section title="Risiko">
        <Field path="pepStatus">
          <Select options={options(PEP_STATUSES)} />
        </Field>
        <Field path="riskLevel" hint={isPep ? 'Selalu tinggi untuk PEP, keluarga dan pihak terkaitnya.' : undefined}>
          <Select options={options(RISK_LEVELS)} disabled={isPep} />
        </Field>
        <Field path="riskReason" wide>
          <Input.TextArea rows={2} />
        </Field>
      </Section>

      {children}
    </Form>
  )
}
