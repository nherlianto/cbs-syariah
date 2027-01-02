import { useLocation } from 'react-router'
import { INDIVIDUAL } from './individual.ts'
import { Registration } from './Registration.tsx'

/** Registers an individual. Choosing the menu again starts a new, empty form. */
export function RegisterPage() {
  return <Registration key={useLocation().key} kind={INDIVIDUAL} path="/api/customers" what="nasabah" initialOf={(from) => from.customer} />
}
