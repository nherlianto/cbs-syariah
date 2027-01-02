import { Card, Col, Form, Input, Row, Typography } from 'antd'
import type { ReactNode } from 'react'
import { amountToInput, parseAmount } from '../format.ts'
import { ADDRESS_LABELS } from './labels.ts'
import { broken, type FormRule, type Rule } from './rules.ts'

type Name = (string | number)[]

/** One field with its label and its rule. In a list, `name` starts with the item's place in it. */
export function Field({
  name,
  label,
  rule,
  rules = [],
  children,
  wide,
  hint,
}: {
  name: Name
  label: string
  rule: Rule
  rules?: FormRule[]
  children?: ReactNode
  wide?: boolean
  hint?: string
}) {
  return (
    <Col span={wide ? 24 : 12}>
      <Form.Item
        name={name}
        label={label}
        required={rule.required}
        extra={hint}
        validateFirst
        rules={[
          {
            validator: (_, value: string | undefined) => {
              const wrong = broken(rule, value)
              return wrong ? Promise.reject(new Error(wrong)) : Promise.resolve()
            },
          },
          ...rules,
        ]}
      >
        {children ?? <Input autoComplete="off" />}
      </Form.Item>
    </Col>
  )
}

/** An amount stays the text that was typed; leaving the field only adds the dots between thousands. */
export function AmountInput({ value, onChange, ...rest }: { value?: string; onChange?: (value: string) => void; id?: string }) {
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

/** `path` is the address's place in the whole form, and `name` its place in the list around it. */
export function AddressFields({ name, rules, path }: { name: Name; rules: Record<string, Rule>; path: string }) {
  return Object.entries(ADDRESS_LABELS).map(([part, label]) => (
    <Field key={part} name={[...name, part]} label={label} rule={rules[`${path}.${part}`]} wide={part === 'street'} />
  ))
}

/** What is wrong with a list as a whole. */
export function ListErrors({ errors }: { errors: ReactNode[] }) {
  return errors.map((error, i) => (
    <Typography.Paragraph key={i} type="danger" role="alert" style={{ marginTop: 8 }}>
      {error}
    </Typography.Paragraph>
  ))
}

export function Section({ title, extra, children }: { title: string; extra?: ReactNode; children: ReactNode }) {
  return (
    <Card title={title} extra={extra} size="small" style={{ marginBottom: 16 }}>
      <Row gutter={24}>{children}</Row>
    </Card>
  )
}
