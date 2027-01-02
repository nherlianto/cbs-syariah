import { createContext, useContext } from 'react'

/** The logged-in staff member, as the backend sees them (GET /api/me). */
export type Staff = {
  username: string
  fullName: string
  tenantId: string
  branchCode: string
  roles: string[]
}

export const StaffContext = createContext<Staff | null>(null)

export function useStaff(): Staff {
  const staff = useContext(StaffContext)
  if (!staff) throw new Error('useStaff needs StaffProvider around it')
  return staff
}

const ROLE_LABELS: Record<string, string> = {
  TELLER: 'teller',
  SUPERVISOR: 'supervisor',
  BACKOFFICE: 'back office',
  HQ: 'kantor pusat',
  ACCOUNTING: 'akuntansi',
  DPS: 'DPS',
}

export const roleLabel = (role: string) => ROLE_LABELS[role] ?? role

const hasAny = (staff: Staff, roles: string[]) => staff.roles.some((role) => roles.includes(role))

// What to offer, not what is permitted: the backend checks every call (CustomerRoleInterceptor, TabunganRoleInterceptor).
export const mayMakeCustomers = (staff: Staff) => hasAny(staff, ['TELLER', 'BACKOFFICE'])
export const mayReadCustomers = (staff: Staff) => hasAny(staff, ['TELLER', 'BACKOFFICE', 'SUPERVISOR', 'HQ'])
export const mayOpenAccounts = (staff: Staff) => hasAny(staff, ['TELLER', 'BACKOFFICE'])
export const mayReadAccounts = (staff: Staff) => hasAny(staff, ['TELLER', 'BACKOFFICE', 'SUPERVISOR', 'HQ'])
export const isHq = (staff: Staff) => hasAny(staff, ['HQ'])
/** Some kind of Approval Request exists that this role checks. */
export const checksRequests = (staff: Staff) => hasAny(staff, ['SUPERVISOR', 'HQ', 'ACCOUNTING', 'DPS'])
