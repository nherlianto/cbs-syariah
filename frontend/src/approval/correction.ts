import { createContext, useContext } from 'react'
import type { CustomerData } from '../customer/types.ts'

/** A registration that was not approved, for the form to start with. */
export type Correction = { customer: CustomerData; requestId: number; reason: string | null }

/**
 * Passed from the inbox to the form through memory. The router's own state would put a customer's data
 * in the browser's history.
 */
export const CorrectionContext = createContext<{ correction: Correction | null; correct: (c: Correction | null) => void } | null>(null)

export function useCorrection() {
  const context = useContext(CorrectionContext)
  if (!context) throw new Error('useCorrection needs CorrectionProvider around it')
  return context
}
