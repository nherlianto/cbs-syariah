import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { open } from '../test/app.tsx'
import { customer, person, staff } from '../test/data.ts'
import { choose, fill, send, shows } from '../test/fields.ts'

const VIEW = 'GET /api/customers/0000000001'
const CHANGE = 'PUT /api/customers/0000000001'
const accepted = { status: 202, body: { approvalRequestId: 78 } }
const review = () => userEvent.click(screen.getByRole('button', { name: 'Periksa perubahan' }))

const change = async (routes = {}, current = customer()) => {
  const api = await open('/customers/0000000001/edit', staff(['TELLER']), { [VIEW]: { body: current }, ...routes })
  await screen.findByLabelText('NIK')
  return api
}

test('lists what will change, and sends the whole record after that', async () => {
  const api = await change({ [CHANGE]: accepted })
  fill('Pekerjaan', 'Guru')
  fill('Penghasilan rata-rata per tahun', '75000000')
  await review()
  const dialog = await screen.findByRole('dialog', { name: 'Yang akan berubah' })
  expect(within(dialog).getAllByRole('row').slice(1).map((r) => r.textContent)).toEqual([
    'PekerjaanPedagangGuru',
    'Penghasilan rata-rata per tahunRp60.000.000,50Rp75.000.000,00',
  ])
  expect(api.to(CHANGE)).toHaveLength(0)

  await send()
  await shows('Perubahan terkirim')
  expect(screen.getByText(/Permintaan nomor 78/)).toHaveTextContent('supervisor cabang 002 atau kantor pusat')
  expect(screen.getByText(/belum berubah sampai/)).toBeVisible()
  expect(api.to(CHANGE)[0].body).toEqual({
    customer: person({ occupation: 'Guru', yearlyIncome: '75000000.00' }),
    differentFrom: [],
  })
})

test('cannot be sent without a change', async () => {
  const toTop = vi.spyOn(window, 'scrollTo')
  const api = await change()
  await review()
  await shows('Belum ada data yang diubah.')
  expect(toTop).toHaveBeenCalledOnce()
  fill('Pekerjaan', ' Pedagang ')
  await review()
  await shows('Belum ada data yang diubah.')
  expect(api.to(CHANGE)).toHaveLength(0)
})

test.each([
  ['LOW', 'Tinggi'],
  ['HIGH', 'Rendah'],
] as const)('from %s to %s is approved by HQ only', async (from, to) => {
  await change({ [CHANGE]: accepted }, customer({ riskLevel: from }))
  await choose('Tingkat risiko', to)
  await review()
  await screen.findByRole('dialog')
  await send()
  expect(await screen.findByText(/Permintaan nomor 78/)).toHaveTextContent('kantor pusat, karena tingkat risikonya tinggi')
})

test('a PEP stays HIGH from the start', async () => {
  await change({}, customer({ pepStatus: 'PEP', riskLevel: 'HIGH' }))
  await waitFor(() => expect(screen.getByRole('combobox', { name: 'Tingkat risiko' })).toBeDisabled())
})

test('a possible duplicate is handled as in a registration', async () => {
  const existing = [{ cifNumber: '0000000005', homeBranchCode: '001' }]
  const api = await change({ [CHANGE]: [{ status: 409, body: { code: 'POSSIBLE_DUPLICATE', existing } }, accepted] })
  fill('Nama lengkap', 'Nama Lain')
  await review()
  await screen.findByRole('dialog')
  await send()
  await userEvent.click(await screen.findByRole('checkbox', { name: /CIF 0000000005 \(cabang 001\)/ }))
  await review()
  await send()
  await shows('Perubahan terkirim')
  expect(api.to(CHANGE)[1].body).toMatchObject({ differentFrom: ['0000000005'] })
})

test('a customer of another branch cannot be changed, also by someone who is HQ too', async () => {
  await open('/customers/0000000001/edit', staff(['HQ', 'TELLER']), { [VIEW]: { body: customer({}, '001') } })
  await shows('Hanya staf cabang 001 yang dapat mengubah data nasabah ini.')
  expect(screen.queryByLabelText('NIK')).not.toBeInTheDocument()
})
