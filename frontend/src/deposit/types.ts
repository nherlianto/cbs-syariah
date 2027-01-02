/** A product version, as the API gives it. Amounts are text. */
export type Product = {
  code: string
  version: number
  name: string
  akad: string
  minimumFirstDeposit: string
  minimumBalance: string
  fatwa: string
}

/** One of a customer's accounts. */
export type AccountSummary = {
  accountNumber: string
  productCode: string
  productName: string
  branchCode: string
  openedOn: string
  balance: string
}

export type Movement = {
  sequence: number
  businessDate: string
  occurredAt: string
  type: string
  /** With its sign: a withdrawal is negative. */
  amount: string
  balanceAfter: string
  cashBranchCode: string
  madeBy: string
  /** None for a reversal, which refers to the movement that it undoes. */
  journalNumber: number | null
  reverses: number | null
}

export type Account = {
  accountNumber: string
  cifNumber: string
  customerName: string
  branchCode: string
  openedOn: string
  balance: string
  /** The terms it was opened under. */
  product: Product
  movements: { content: Movement[]; page: number; size: number; totalElements: number }
}

export const ACCOUNT_NUMBER = /^\d{12}$/
