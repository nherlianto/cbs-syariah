import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test } from 'vitest'
import { open } from '../test/app.tsx'
import { customer, page, row, staff } from '../test/data.ts'
import { fill, shows } from '../test/fields.ts'

const SEARCH = 'POST /api/customers/search'
const VIEW = 'GET /api/customers/0000000001'
const search = () => userEvent.click(screen.getByRole('button', { name: 'Cari' }))

describe('searching', () => {
  test('nothing is sent before it is asked for', async () => {
    const api = await open('/customers', staff(['SUPERVISOR']))
    fill('Huruf awal nama', 'Nasabah')
    expect(api.calls.map((c) => c.path)).toEqual(['/api/me'])
  })

  test('the criteria go in the body, and nothing of them in the address', async () => {
    const api = await open('/customers', staff(['HQ']), { [SEARCH]: { body: page([]) } })
    fill('Nomor CIF', '0000000001')
    fill('NIK', '0001010203850001')
    fill('Huruf awal nama', ' Nasabah ')
    fill('Tanggal lahir', '2/3/1985')
    await search()
    await screen.findByText('Tidak ada nasabah yang cocok.')
    const [call] = api.to(SEARCH)
    expect(call.body).toEqual({ cifNumber: '0000000001', nik: '0001010203850001', name: 'Nasabah', birthDate: '1985-03-02' })
    expect(call.query.toString()).toBe('page=0&size=20')
    expect(window.location.href).toBe('http://localhost:3000/customers')
  })

  test.each([
    ['Nomor CIF', '123', 'Nomor CIF terdiri dari 10 angka.'],
    ['NIK', '123', 'NIK terdiri dari 16 angka.'],
    ['Huruf awal nama', 'ab', 'Isi paling sedikit 3 huruf awal nama.'],
    ['Tanggal lahir', '31/02/1985', 'Isi tanggal sebagai hh/bb/tttt.'],
    ['Tanggal lahir', '02/03/1985', /Tanggal lahir saja tidak cukup/],
  ])('%s of "%s" is not sent', async (label, text, problem) => {
    const api = await open('/customers', staff(['TELLER']))
    fill(label, text)
    await search()
    await shows(problem)
    expect(api.to(SEARCH)).toHaveLength(0)
  })

  test('3 letters of a name are enough', async () => {
    const api = await open('/customers', staff(['TELLER']), { [SEARCH]: { body: page([]) } })
    fill('Huruf awal nama', 'abc')
    await search()
    await waitFor(() => expect(api.to(SEARCH)).toHaveLength(1))
  })

  test('a result shows what a search may show', async () => {
    await open('/customers', staff(['TELLER']), { [SEARCH]: { body: page([row('0000000001', { riskLevel: 'HIGH' })]) } })
    fill('Huruf awal nama', 'Nasabah')
    await search()
    await screen.findByRole('link', { name: '0000000001' })
    const headers = screen.getAllByRole('columnheader').map((h) => h.textContent)
    const cells = within(screen.getAllByRole('row')[1]).getAllByRole('cell').map((c) => c.textContent)
    expect(Object.fromEntries(headers.map((h, i) => [h, cells[i]]))).toEqual({
      'Nomor CIF': '0000000001',
      Nama: 'Nasabah Uji',
      'Tanggal lahir': '2 Maret 1985',
      NIK: '************0001',
      Cabang: '002',
      Risiko: 'Tinggi',
    })
  })

  test('another page is asked for with the criteria that were searched, not those typed since', async () => {
    const rows = Array.from({ length: 20 }, (_, i) => row(String(i + 1).padStart(10, '0')))
    const api = await open('/customers', staff(['TELLER']), {
      [SEARCH]: [{ body: page(rows, 21) }, { body: page([row('0000000021')], 21, 1) }],
    })
    fill('Huruf awal nama', 'Nasabah')
    await search()
    await screen.findByText('21 nasabah')
    fill('Huruf awal nama', 'Lain')
    await userEvent.click(screen.getByRole('button', { name: 'Halaman 2' }))
    expect(await screen.findByRole('link', { name: '0000000021' })).toBeVisible()
    expect(api.to(SEARCH)[1].body).toEqual({ name: 'Nasabah' })
    expect(api.to(SEARCH)[1].query.get('page')).toBe('1')
  })

  test.each([
    ['TELLER', /hanya mencakup cabang Anda \(002\)/],
    ['HQ', /^Tidak ada nasabah yang cocok\.$/],
  ])('no result, for %s', async (role, text) => {
    await open('/customers', staff([role]), { [SEARCH]: { body: page([]) } })
    fill('Huruf awal nama', 'Nasabah')
    await search()
    await shows(text)
  })

  test('a failure is shown instead of the earlier results', async () => {
    await open('/customers', staff(['TELLER']), { [SEARCH]: [{ body: page([row('0000000001')]) }, { status: 500 }] })
    fill('Huruf awal nama', 'Nasabah')
    await search()
    await screen.findByRole('link', { name: '0000000001' })
    await search()
    await shows(/Server sedang bermasalah/)
    expect(screen.queryByRole('link', { name: '0000000001' })).not.toBeInTheDocument()
  })
})

describe('a record', () => {
  test('shows every value, and going back searches nothing again', async () => {
    const api = await open('/customers', staff(['TELLER']), {
      [SEARCH]: { body: page([row('0000000001')]) },
      [VIEW]: { body: customer() },
    })
    fill('Huruf awal nama', 'Nasabah')
    await search()
    await userEvent.click(await screen.findByRole('link', { name: '0000000001' }))
    await screen.findByRole('heading', { name: 'Nasabah Uji' })
    const shown = document.querySelector('main')!.textContent
    for (const text of [
      'CIF 0000000001', 'Kantor cabang asal002', '0001010203850001', 'Alias Uji', '2 Maret 1985', 'Tempat Uji', 'Laki-laki', 'Kawin',
      'Indonesia', 'Ibu Uji', 'Jalan KTP 1', 'Jalan Tinggal 2', 'Kelurahan Uji', 'Kecamatan Uji', 'Kota Uji', 'Provinsi Uji', '00000',
      '080000000001', 'nasabah@contoh.test', 'Pedagang', 'Toko Uji', 'Pasar Uji', '0210000000', 'Sewa rumah', 'Rp60.000.000,50',
      'Rp250.000.000,00', 'Biaya umrah', 'Bertindak untuk diri sendiriYa', 'Bukan PEP', 'Rendah', 'Usaha kecil di pasar',
    ]) {
      expect(shown).toContain(text)
    }

    await userEvent.click(screen.getByRole('link', { name: 'Kembali ke pencarian' }))
    expect(screen.getByRole('link', { name: '0000000001' })).toBeVisible()
    expect(screen.getByLabelText('Huruf awal nama')).toHaveValue('Nasabah')
    expect(api.to(SEARCH)).toHaveLength(1)
    expect(api.to(VIEW)).toHaveLength(1)
  })

  test('one that does not exist, or is another branch\'s, gives one message', async () => {
    await open('/customers/0000000001', staff(['TELLER']), { [VIEW]: { status: 404, body: { code: 'NOT_FOUND' } } })
    await shows(/tidak ditemukan, atau terdaftar di cabang lain/)
  })

  test('an address that holds no CIF number is not asked for', async () => {
    const api = await open('/customers/abc', staff(['TELLER']))
    expect(screen.getByText(/tidak ditemukan, atau terdaftar di cabang lain/)).toBeVisible()
    expect(api.calls).toHaveLength(1)
  })

  test.each([
    [['TELLER'], '002', true],
    [['BACKOFFICE'], '002', true],
    [['SUPERVISOR'], '002', false],
    [['HQ'], '002', false],
    [['HQ', 'TELLER'], '001', false],
  ])('%s is offered to change a customer of branch %s: %s', async (roles, branch, offered) => {
    await open('/customers/0000000001', staff(roles), { [VIEW]: { body: customer({}, branch) } })
    await screen.findByRole('heading', { name: 'Nasabah Uji' })
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Ubah data' }) !== null).toBe(offered))
  })
})
