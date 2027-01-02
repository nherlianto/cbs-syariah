import { useLocation } from 'react-router'
import { Registration } from '../Registration.tsx'
import { ENTITY } from './entity.ts'

/** Registers an entity. Choosing the menu again starts a new, empty form. */
export function RegisterEntityPage() {
  return <Registration key={useLocation().key} kind={ENTITY} path="/api/customers/entities" what="badan usaha" initialOf={(from) => from.entity} />
}
