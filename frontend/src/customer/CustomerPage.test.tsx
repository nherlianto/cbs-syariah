import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import type { AccountSummary } from '../deposit/types.ts'
import { open } from '../test/app.tsx'
import { account, customer, product, staff } from '../test/data.ts'
import { shows } from '../test/fields.ts'

const VIEW = 'GET /api/customers/0000000001'
const ACCOUNTS = 'GET /api/tabungan'
const summary = (changes: Partial<AccountSummary> = {}): AccountSummary => ({
  accountNumber: '000000000018',
  productCode: 'UJI',
  productName: 'Tabungan Uji',
  branchCode: '002',
  openedOn: '2020-01-02',
  balance: '1500000.50',
  ...changes,
})

test('lists the customer\'s tabungan, each leading to its own screen', async () => {
  const api = await open('/customers/0000000001', staff(['SUPERVISOR']), {
    [VIEW]: { body: customer() },
    [ACCOUNTS]: { body: [summary(), summary({ accountNumber: '000000000026', balance: '0.00' })] },
    'GET /api/tabungan/000000000018': { body: account() },
  })
  const panel = await screen.findByRole('region', { name: 'Tabungan' })
  await within(panel).findByRole('link', { name: '000000000018' })
  const rows = within(panel).getAllByRole('row').slice(1).map((r) => within(r).getAllByRole('cell').map((c) => c.textContent))
  expect(rows).toEqual([
    ['000000000018', 'Tabungan Uji', '002', '2 Januari 2020', 'Rp1.500.000,50'],
    ['000000000026', 'Tabungan Uji', '002', '2 Januari 2020', 'Rp0,00'],
  ])
  expect(api.to(ACCOUNTS).map((c) => c.query.toString())).toEqual(['cifNumber=0000000001'])

  await userEvent.click(within(panel).getByRole('link', { name: '000000000018' }))
  await screen.findByRole('heading', { name: 'Tabungan Uji' })
  expect(window.location.pathname).toBe('/tabungan/000000000018')
})

test('says so when there is none', async () => {
  await open('/customers/0000000001', staff(['HQ']), { [VIEW]: { body: customer() }, [ACCOUNTS]: { body: [] } })
  await shows('Nasabah ini belum memiliki tabungan.')
})

test('a failure to load them leaves the record readable', async () => {
  await open('/customers/0000000001', staff(['HQ']), { [VIEW]: { body: customer() }, [ACCOUNTS]: { status: 500 } })
  await shows(/Server sedang bermasalah/)
  expect(screen.getByRole('heading', { name: 'Nasabah Uji' })).toBeVisible()
  expect(screen.queryByText('Nasabah ini belum memiliki tabungan.')).toBeNull()
})

test.each([
  [['TELLER'], '002', true],
  [['BACKOFFICE'], '002', true],
  [['SUPERVISOR'], '002', false],
  [['HQ'], '002', false],
  [['HQ', 'TELLER'], '001', false],
])('%s is offered to open one for a customer of branch %s: %s', async (roles, branch, offered) => {
  await open('/customers/0000000001', staff(roles), {
    [VIEW]: { body: customer({}, branch) },
    [ACCOUNTS]: { body: [] },
    'GET /api/tabungan/products': { body: [product()] },
  })
  await shows('Nasabah ini belum memiliki tabungan.')
  const button = screen.queryByRole('button', { name: 'Buka tabungan' })
  expect(button !== null).toBe(offered)
  if (button) {
    await userEvent.click(button)
    await waitFor(() => expect(window.location.pathname).toBe('/customers/0000000001/tabungan/new'))
    await screen.findByRole('combobox', { name: 'Produk' })
  }
})
