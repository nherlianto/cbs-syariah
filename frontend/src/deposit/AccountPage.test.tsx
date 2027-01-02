import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { open } from '../test/app.tsx'
import { account, movement, page, staff } from '../test/data.ts'
import { fill, shows } from '../test/fields.ts'
import type { Account } from './types.ts'

const PATH = '/tabungan/000000000018'
const VIEW = `GET /api${PATH}`
const view = (body: Account, role = 'TELLER') => open(PATH, staff([role]), { [VIEW]: { body } })

test('shows the balance, the terms and every movement', async () => {
  await view(
    account([
      movement(3, { type: 'REVERSAL', amount: '-1500000.50', balanceAfter: '1100000.25', journalNumber: null, reverses: 1, businessDate: '2020-01-06' }),
      movement(2, { type: 'CASH_WITHDRAWAL', amount: '-400000.25', balanceAfter: '2600000.75', cashBranchCode: '002' }),
      movement(1),
    ]),
  )
  await screen.findByRole('heading', { name: 'Tabungan Uji' })
  const main = document.querySelector('main')!
  for (const text of [
    'Rekening 000000000018 · Nasabah Uji', 'SaldoRp1.100.000,25', 'Nomor CIF0000000001', 'Kantor cabang002', 'Tanggal dibuka2 Januari 2020',
    'AkadWadiah (titipan)', 'Setoran awal minimumRp50.000,00', 'Saldo minimumRp10.000,50', 'FatwaFatwa Uji 1', 'Versi2',
    'Bonus bersifat sukarela dari bank dan tidak dijanjikan',
  ]) {
    expect(main).toHaveTextContent(text)
  }
  const rows = within(screen.getByRole('columnheader', { name: 'Jenis' }).closest('table')!).getAllByRole('row').slice(1).map((r) => within(r).getAllByRole('cell').map((c) => c.textContent))
  expect(rows.map((cells) => cells[2])).toEqual(Array(3).fill(expect.stringMatching(/\d{2}[.:]\d{2}/)))
  expect(rows.map((cells) => cells.filter((_, i) => i !== 2))).toEqual([
    ['3', '6 Januari 2020', 'Pembalikan mutasi no. 1', '003', '—', 'ujia.teller9', 'Rp-1.500.000,50', 'Rp1.100.000,25'],
    ['2', '3 Januari 2020', 'Penarikan tunai', '002', '12', 'ujia.teller9', 'Rp-400.000,25', 'Rp2.600.000,75'],
    ['1', '3 Januari 2020', 'Setoran tunai', '003', '12', 'ujia.teller9', 'Rp1.500.000,50', 'Rp1.500.000,50'],
  ])
  expect(screen.getByRole('link', { name: 'Ke data nasabah' })).toHaveAttribute('href', '/customers/0000000001')
})

test('offers nothing that moves cash', async () => {
  await view(account())
  await shows('Tidak ada mutasi.')
  const names = within(document.querySelector('main')!).getAllByRole('button').map((b) => b.textContent)
  expect(names.filter((name) => name)).toEqual(['Tampilkan'])
  const links = within(document.querySelector('main')!).getAllByRole('link').map((a) => a.textContent)
  expect(links).toEqual(['Ke data nasabah'])
})

test('limits the movements by date and goes through the pages', async () => {
  const api = await open(PATH, staff(['HQ']), { [VIEW]: { body: account([], { movements: page([movement(1)], 21) }) } })
  await screen.findByRole('heading', { name: 'Tabungan Uji' })
  fill('Dari tanggal', '01/01/2020')
  fill('Sampai tanggal', '3/1/2020')
  expect(api.to(VIEW)).toHaveLength(1)
  await userEvent.click(screen.getByRole('button', { name: 'Tampilkan' }))
  await waitFor(() => expect(api.to(VIEW)).toHaveLength(2))
  await userEvent.click(await screen.findByRole('button', { name: 'Halaman 2' }))
  await waitFor(() => expect(api.to(VIEW)).toHaveLength(3))
  expect(api.to(VIEW).map((c) => c.query.toString())).toEqual([
    'page=0&size=20',
    'page=0&size=20&from=2020-01-01&to=2020-01-03',
    'page=1&size=20&from=2020-01-01&to=2020-01-03',
  ])
})

test.each([
  ['32/01/2020', '', 'Isi sebagai hh/bb/tttt.'],
  ['04/01/2020', '03/01/2020', 'Tidak boleh sebelum tanggal awal.'],
])('dates from %s to %s are not sent', async (from, to, message) => {
  const api = await view(account())
  await screen.findByRole('heading', { name: 'Tabungan Uji' })
  fill('Dari tanggal', from)
  fill('Sampai tanggal', to)
  await userEvent.click(screen.getByRole('button', { name: 'Tampilkan' }))
  await shows(message)
  expect(api.to(VIEW)).toHaveLength(1)
})

test('an account that is not there, or elsewhere, is told the same way', async () => {
  await open(PATH, staff(['TELLER']), { [VIEW]: { status: 404, body: { code: 'NOT_FOUND' } } })
  await shows(/tidak ditemukan, atau berada di cabang lain/)
})

test('a number that cannot be one is not asked for', async () => {
  await open('/tabungan/123', staff(['TELLER']))
  await shows(/tidak ditemukan, atau berada di cabang lain/)
})

test('a failure can be tried again', async () => {
  await open(PATH, staff(['TELLER']), { [VIEW]: [{ status: 500 }, { body: account() }] })
  await shows(/Server sedang bermasalah/)
  await userEvent.click(screen.getByRole('button', { name: /Muat ulang/ }))
  await screen.findByRole('heading', { name: 'Tabungan Uji' })
})

test.each(['ACCOUNTING', 'DPS'])('%s has no access, and nothing is asked for', async (role) => {
  await open(PATH, staff([role]))
  await shows('Tidak ada akses')
})
