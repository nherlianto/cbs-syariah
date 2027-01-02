import { useMemo, useState, type ReactNode } from 'react'
import { SearchContext, type LastSearch } from './search.ts'

export function SearchProvider({ children }: { children: ReactNode }) {
  const [last, keep] = useState<LastSearch | null>(null)
  const value = useMemo(() => ({ last, keep }), [last])
  return <SearchContext value={value}>{children}</SearchContext>
}
