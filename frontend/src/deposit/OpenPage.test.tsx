import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { open } from '../test/app.tsx'
import { customer, entity, product, staff } from '../test/data.ts'
import { choose, shows } from '../test/fields.ts'

const VIEW = 'GET /api/customers/0000000001'
const PRODUCTS = 'GET /api/tabungan/products'
const OPEN = 'POST /api/tabungan'
const PATH = '/customers/0000000001/tabungan/new'
const accepted = { status: 202, body: { approvalRequestId: 90 } }

const form = async (routes = {}, role = 'TELLER') => {
  const api = await open(PATH, staff([role]), {
    [VIEW]: { body: customer() },
    [PRODUCTS]: { body: [product(), product({ code: 'LAIN', name: 'Tabungan Lain', minimumFirstDeposit: '0.00' })] },
    ...routes,
  })
  await screen.findByRole('combobox', { name: 'Produk' })
  return api
}
const sendButton = () => screen.getByRole('button', { name: 'Kirim untuk disetujui' })
const confirm = () => userEvent.click(screen.getByRole('checkbox', { name: /sudah menandatangani akad wadiah/ }))

test('shows the product\'s terms, and sends once a product is chosen and the akad confirmed', async () => {
  const api = await form({ [OPEN]: accepted })
  const main = document.querySelector('main')!
  expect(main).toHaveTextContent('NamaNasabah Uji')
  expect(main).toHaveTextContent('Tingkat risikoRendah')
  expect(main).toHaveTextContent('Bonus bersifat sukarela dari bank dan tidak dijanjikan')
  expect(screen.getByRole('checkbox')).not.toBeChecked()
  expect(sendButton()).toBeDisabled()

  await choose('Produk', 'Tabungan Uji')
  expect(main).toHaveTextContent('Setoran awal minimumRp50.000,00')
  expect(main).toHaveTextContent('Saldo minimumRp10.000,50')
  expect(main).toHaveTextContent('AkadWadiah (titipan)')
  expect(sendButton()).toBeDisabled()
  await confirm()
  await userEvent.click(sendButton())

  await shows(/Permintaan nomor 90 menunggu persetujuan supervisor cabang atau staf kantor pusat\. Rekening ini belum ada/)
  expect(api.to(OPEN).map((c) => c.body)).toEqual([{ cifNumber: '0000000001', productCode: 'UJI', akadConfirmed: true }])
})

test('products that cannot be loaded are told as such', async () => {
  await open(PATH, staff(['TELLER']), { [VIEW]: { body: customer() }, [PRODUCTS]: { status: 500 } })
  await shows(/Server sedang bermasalah/)
  expect(screen.queryByRole('button', { name: 'Kirim untuk disetujui' })).not.toBeInTheDocument()
})

test('the confirmation alone is not enough', async () => {
  await form()
  await confirm()
  expect(sendButton()).toBeDisabled()
})

test.each([
  ['an individual', customer({ riskLevel: 'HIGH' })],
  ['an entity', entity({ riskLevel: 'HIGH' })],
])('only HQ approves for %s at high risk', async (_, body) => {
  await form({ [VIEW]: { body }, [OPEN]: accepted })
  await choose('Produk', 'Tabungan Lain')
  await confirm()
  await userEvent.click(sendButton())
  await shows(/menunggu persetujuan staf kantor pusat\./)
})

test('two quick clicks send once', async () => {
  const api = await form({ [OPEN]: () => new Promise<never>(() => {}) })
  await choose('Produk', 'Tabungan Uji')
  await confirm()
  const button = sendButton()
  act(() => {
    button.click()
    button.click()
  })
  await waitFor(() => expect(api.to(OPEN)).toHaveLength(1))
})

test.each([
  [409, 'PENDING_REQUEST_EXISTS', /Masih ada permintaan pembukaan tabungan dengan produk ini/],
  [404, 'NOT_FOUND', /tidak ditemukan/],
  [400, 'INVALID', /isinya tidak sesuai/],
])('a refusal %i %s is explained, and the form stays', async (status, code, text) => {
  await form({ [OPEN]: { status, body: { code, detail: 'English text' } } })
  await choose('Produk', 'Tabungan Uji')
  await confirm()
  await userEvent.click(sendButton())
  await shows(text)
  expect(document.body).not.toHaveTextContent('English text')
  expect(sendButton()).toBeEnabled()
})

test('leaving with something filled in asks first', async () => {
  await form()
  await choose('Produk', 'Tabungan Uji')
  await userEvent.click(screen.getByRole('link', { name: 'Kembali ke data nasabah' }))
  expect(await screen.findByRole('dialog')).toHaveTextContent('Tinggalkan isian ini?')
  expect(window.location.pathname).toBe(PATH)
})

test('without a product there is nothing to choose', async () => {
  await open(PATH, staff(['TELLER']), { [VIEW]: { body: customer() }, [PRODUCTS]: { body: [] } })
  await shows(/Belum ada produk tabungan/)
})

test('a customer of another branch is opened there', async () => {
  const api = await open(PATH, staff(['HQ', 'TELLER']), { [VIEW]: { body: customer({}, '001') } })
  await shows(/terdaftar di cabang lain/)
  expect(api.to(PRODUCTS)).toHaveLength(0)
})

test.each(['SUPERVISOR', 'HQ', 'ACCOUNTING', 'DPS'])('%s has no access, and nothing is asked for', async (role) => {
  await open(PATH, staff([role]))
  await shows('Tidak ada akses')
})
