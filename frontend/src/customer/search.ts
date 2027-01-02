import { createContext, useContext } from 'react'
import type { CustomerRow, Page } from './types.ts'

/** What is looked for, as it is sent. */
export type Criteria = { cifNumber?: string; nik?: string; npwp?: string; name?: string; birthDate?: string }

/** As typed. */
export type SearchForm = { cifNumber?: string; nik?: string; npwp?: string; name?: string; birthDate?: string }

export type LastSearch = { typed: SearchForm; criteria: Criteria; result: Page<CustomerRow> }

/** The last search, kept in memory for going back from a record: searching again would be audited again. */
export const SearchContext = createContext<{ last: LastSearch | null; keep: (search: LastSearch | null) => void } | null>(null)

export function useLastSearch() {
  const context = useContext(SearchContext)
  if (!context) throw new Error('useLastSearch needs SearchProvider around it')
  return context
}
