import { useMemo, useState, type ReactNode } from 'react'
import { CorrectionContext, type Correction } from './correction.ts'

export function CorrectionProvider({ children }: { children: ReactNode }) {
  const [correction, correct] = useState<Correction | null>(null)
  const value = useMemo(() => ({ correction, correct }), [correction])
  return <CorrectionContext value={value}>{children}</CorrectionContext>
}
