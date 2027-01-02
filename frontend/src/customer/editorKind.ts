import type { FormInstance } from 'antd'
import type { ComponentType, ReactNode } from 'react'
import type { Difference } from '../values.ts'
import type { Place } from './markRefused.ts'
import type { RiskLevel } from './types.ts'

export type FormProps<F> = {
  form: FormInstance<F>
  initial?: F
  onChange: (changed: F) => void
  onSubmit: (values: F) => void
  children: ReactNode
}

/** What differs between the types of customer when one is entered: `D` is what is sent, `F` the form as typed. */
export type EditorKind<D extends { riskLevel: RiskLevel }, F> = {
  /** The name of the data in what is sent, and so in front of each refused field. */
  bodyKey: 'customer' | 'entity'
  Form: ComponentType<FormProps<F>>
  toData: (form: F) => D
  toForm: (data: D) => F
  differences: (before: D, after: D) => Difference[]
  placeOf: (path: string, form: F) => Place | null
  /** The number that only one customer can have. */
  number: { field: keyof F; label: string; takenCode: string }
  /** What the backend compares to find possible duplicates; changing one makes its last answer worthless. */
  identity: (keyof F)[]
  duplicates: { title: string; why: string; different: string }
}
