import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test, vi } from 'vitest'
import { open } from '../test/app.tsx'
import { page, staff } from '../test/data.ts'
import { choose, fill, fillAddress, fillRequired, section, send, shows } from '../test/fields.ts'

const REGISTER = 'POST /api/customers'
const accepted = { status: 202, body: { approvalRequestId: 77 } }
const conflict = (code: string, existing: unknown[] = []) => ({
  status: 409,
  body: { code, reason: code, existing, detail: 'English text' },
})
const form = (routes = {}) => open('/customers/new', staff(['TELLER']), routes)
const sent = () => screen.findByText('Pendaftaran terkirim')

describe('the form', () => {
  test('sends exactly what was filled in, as clean text', async () => {
    const api = await form({ [REGISTER]: accepted })
    await fillRequired()
    await send()
    await sent()
    expect(api.to(REGISTER)[0].body).toEqual({
      differentFrom: [],
      customer: {
        nik: '0001010203850001',
        fullName: 'Nasabah Uji',
        alias: null,
        birthDate: '1985-03-02',
        birthPlace: 'Tempat Uji',
        gender: 'MALE',
        maritalStatus: 'MARRIED',
        nationality: 'ID',
        motherMaidenName: 'Ibu Uji',
        address: {
          street: 'Jalan KTP 1',
          kelurahan: 'Kelurahan Uji',
          kecamatan: 'Kecamatan Uji',
          city: 'Kota Uji',
          province: 'Provinsi Uji',
          postalCode: '00000',
        },
        currentAddress: null,
        mobileNumber: '080000000001',
        email: null,
        occupation: 'Pedagang',
        employer: null,
        sourceOfFunds: 'BUSINESS',
        sourceOfFundsOther: null,
        yearlyIncome: '60000000.50',
        netWorth: null,
        purpose: 'SAVING',
        purposeOther: null,
        actsForSelf: true,
        pepStatus: 'NONE',
        riskLevel: 'LOW',
        riskReason: 'Usaha kecil di pasar',
      },
    })
  })

  test('sends the optional data too', async () => {
    const api = await form({ [REGISTER]: accepted })
    await fillRequired()
    fill('Alias', 'Alias Uji')
    fill('Email', 'nasabah@contoh.test')
    fill('Nama tempat kerja', 'Toko Uji')
    fill('Alamat tempat kerja', 'Pasar Uji')
    fill('Telepon tempat kerja', '0210000000')
    fill('Kekayaan bersih', '-5.000')
    await userEvent.click(screen.getByRole('checkbox', { name: 'Nasabah tinggal di alamat lain' }))
    fillAddress('Alamat tinggal sekarang', 'Jalan Tinggal 2')
    await choose('Sumber dana', 'Lainnya')
    fill('Keterangan sumber dana', 'Sewa rumah')
    await choose('Tujuan hubungan usaha', 'Lainnya')
    fill('Keterangan tujuan', 'Biaya umrah')
    await send()
    await sent()
    expect(api.to(REGISTER)[0].body).toMatchObject({
      customer: {
        alias: 'Alias Uji',
        email: 'nasabah@contoh.test',
        employer: { name: 'Toko Uji', address: 'Pasar Uji', phone: '0210000000' },
        netWorth: '-5000.00',
        currentAddress: { street: 'Jalan Tinggal 2', postalCode: '00000' },
        sourceOfFunds: 'OTHER',
        sourceOfFundsOther: 'Sewa rumah',
        purpose: 'OTHER',
        purposeOther: 'Biaya umrah',
      },
    })
  })

  test('chooses nothing for the maker, and sends nothing while something required is missing', async () => {
    const api = await form()
    for (const name of ['Ya', 'Tidak']) expect(screen.getByRole('radio', { name })).not.toBeChecked()
    await send()
    // 16 fields of text or choice, and the 6 of the address.
    await waitFor(() => expect(document.querySelectorAll('.ant-form-item-explain-error')).toHaveLength(22))
    for (const label of ['Status PEP', 'Tingkat risiko']) {
      const item = screen.getByRole('combobox', { name: label }).closest('.ant-form-item')!
      expect(item).toHaveTextContent('Wajib dipilih.')
    }
    expect(screen.getByLabelText('Kewarganegaraan')).toHaveValue('Indonesia')
    expect(screen.getByLabelText('Kewarganegaraan')).toBeDisabled()
    expect(screen.queryByLabelText('Keterangan sumber dana')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Keterangan tujuan')).not.toBeInTheDocument()
    expect(api.to(REGISTER)).toHaveLength(0)
  })

  test('marks what is required and not what is optional', async () => {
    await form()
    const marked = (label: string) => screen.getByText(label, { selector: 'label' }).classList.contains('ant-form-item-required')
    for (const label of ['NIK', 'Nomor HP', 'Penghasilan rata-rata per tahun', 'Status PEP']) expect(marked(label), label).toBe(true)
    for (const label of ['Alias', 'Email', 'Nama tempat kerja', 'Kekayaan bersih']) expect(marked(label), label).toBe(false)
  })

  test('a PEP or someone close to one is HIGH, and the maker cannot change that', async () => {
    const api = await form({ [REGISTER]: accepted })
    await fillRequired()
    const level = screen.getByRole('combobox', { name: 'Tingkat risiko' })
    await choose('Status PEP', 'Keluarga atau pihak terkait PEP')
    await waitFor(() => expect(level).toBeDisabled())
    expect(level.closest('.ant-select')).toHaveTextContent('Tinggi')

    // No longer a PEP: the maker chooses anew.
    await choose('Status PEP', 'Bukan PEP')
    await waitFor(() => expect(level).toBeEnabled())
    expect(level.closest('.ant-select')).not.toHaveTextContent('Tinggi')

    await choose('Status PEP', 'PEP (orang yang populer secara politis)')
    await send()
    await sent()
    expect(api.to(REGISTER)[0].body).toMatchObject({ customer: { pepStatus: 'PEP', riskLevel: 'HIGH' } })
  })

  test('someone acting for another person cannot be registered', async () => {
    const api = await form()
    await fillRequired()
    await userEvent.click(screen.getByRole('radio', { name: 'Tidak' }))
    await send()
    await shows(/hanya nasabah yang bertindak untuk diri sendiri/)
    expect(api.to(REGISTER)).toHaveLength(0)
  })

  test('an employer needs a name once something else of it is given', async () => {
    const api = await form()
    await fillRequired()
    fill('Telepon tempat kerja', '0210000000')
    await send()
    await shows(/Wajib diisi jika alamat atau telepon tempat kerja diisi/)
    expect(api.to(REGISTER)).toHaveLength(0)
  })

  test('the age is left to the server, which knows the business date', async () => {
    const api = await form({
      [REGISTER]: { status: 400, body: { code: 'INVALID', errors: { 'customer.birthDate': 'English text' } } },
    })
    await fillRequired()
    fill('Tanggal lahir', '01/01/2026')
    await send()
    await shows(/Nasabah harus berusia 17 tahun/)
    expect(api.to(REGISTER)).toHaveLength(1)
  })
})

describe('after sending', () => {
  test.each([
    ['Rendah', 'supervisor cabang 002 atau kantor pusat'],
    ['Menengah', 'supervisor cabang 002 atau kantor pusat'],
    ['Tinggi', 'kantor pusat, karena tingkat risikonya tinggi'],
  ])('at risk level %s it says who can approve', async (level, who) => {
    await form({ [REGISTER]: accepted, 'GET /api/approvals': { body: page([]) } })
    await fillRequired()
    await choose('Tingkat risiko', level)
    await send()
    await sent()
    expect(screen.getByText(/Permintaan nomor 77/)).toHaveTextContent(`menunggu persetujuan ${who}.`)
    expect(screen.getByText(/Nasabah belum terdaftar/)).toBeVisible()

    // Nothing is unsent any more, so nothing is asked.
    await userEvent.click(screen.getByRole('link', { name: 'Lihat permintaan saya' }))
    expect(await screen.findByRole('tab', { name: 'Permintaan saya', selected: true })).toBeVisible()
  })

  test('the next registration starts empty', async () => {
    await form({ [REGISTER]: accepted })
    await fillRequired()
    await send()
    await sent()
    await userEvent.click(screen.getByRole('button', { name: 'Daftarkan nasabah lain' }))
    expect(screen.getByLabelText('NIK')).toHaveValue('')
  })

  test('choosing the menu again after sending starts an empty form', async () => {
    await form({ [REGISTER]: accepted })
    await fillRequired()
    await send()
    await sent()
    await userEvent.click(screen.getByRole('link', { name: 'Daftarkan nasabah' }))
    expect(await screen.findByLabelText('NIK')).toHaveValue('')
  })

  test('choosing the menu again asks before it empties an unsent form', async () => {
    await form()
    await userEvent.type(screen.getByLabelText('Nama lengkap'), 'Nasabah Uji')
    await userEvent.click(screen.getByRole('link', { name: 'Daftarkan nasabah' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Tetap di sini' }))
    expect(screen.getByLabelText('Nama lengkap')).toHaveValue('Nasabah Uji')
  })

  test('two quick clicks send once', async () => {
    let answer: (value: typeof accepted) => void = () => {}
    const api = await form({ [REGISTER]: () => new Promise<typeof accepted>((resolve) => (answer = resolve)) })
    await fillRequired()
    const button = screen.getByRole('button', { name: 'Kirim untuk disetujui' })
    await userEvent.dblClick(button)
    await waitFor(() => expect(api.to(REGISTER)).toHaveLength(1))
    await userEvent.click(button)
    answer(accepted)
    await sent()
    expect(api.to(REGISTER)).toHaveLength(1)
  })
})

describe('a refusal', () => {
  test('marks the fields by our own text, and keeps what was typed', async () => {
    const toTop = vi.spyOn(window, 'scrollTo')
    await form({
      [REGISTER]: {
        status: 400,
        body: { code: 'INVALID', errors: { 'customer.nik': 'English text', 'customer.address.postalCode': 'English text' } },
      },
    })
    await fillRequired()
    await send()
    await shows('Wajib diisi dengan 16 angka.')
    await shows('Wajib diisi dengan 5 angka.', section('Alamat sesuai KTP'))
    expect(document.body).not.toHaveTextContent('English text')
    expect(screen.getByLabelText('Nama lengkap')).toHaveValue('  Nasabah   Uji ')
    // The screen is at the first marked field, and stays there.
    expect(toTop).not.toHaveBeenCalled()
  })

  test.each(['customer.lain', 'customer.currentAddress.street', 'customer.sourceOfFundsOther'])(
    'of %s, which is not in the form, is shown above the form',
    async (field) => {
      const toTop = vi.spyOn(window, 'scrollTo')
      await form({ [REGISTER]: { status: 400, body: { code: 'INVALID', errors: { [field]: 'English text' } } } })
      await fillRequired()
      await send()
      await shows(/ditolak karena isinya tidak sesuai/)
      const message = screen.getByText(/ditolak karena isinya tidak sesuai/)
      expect(message.compareDocumentPosition(screen.getByLabelText('NIK'))).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
      expect(toTop).toHaveBeenCalledOnce()
    },
  )

  test.each([
    [conflict('PENDING_REQUEST_EXISTS'), /Masih ada permintaan untuk nasabah ini/],
    [{ status: 500, body: '<html>' }, /Server sedang bermasalah/],
    [
      () => {
        throw new TypeError('offline')
      },
      /Server tidak dapat dihubungi/,
    ],
  ])('with a reason of its own can be tried again (%#)', async (answer, text) => {
    const api = await form({ [REGISTER]: [answer, accepted] })
    await fillRequired()
    await send()
    await shows(text)
    expect(document.body).not.toHaveTextContent('English text')
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(2)
  })
})
