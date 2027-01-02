import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test } from 'vitest'
import { open } from '../../test/app.tsx'
import { company, director, DIRECTOR_NIK, entityApproval, page, staff } from '../../test/data.ts'
import { choose, fill, fillAddress, fillRequiredEntity, item, section, send, shows, tick } from '../../test/fields.ts'

const REGISTER = 'POST /api/customers/entities'
const accepted = { status: 202, body: { approvalRequestId: 77 } }
const match = (cifNumber: string, homeBranchCode: string) => ({ cifNumber, homeBranchCode })
const conflict = (code: string, existing: unknown[] = []) => ({ status: 409, body: { code, existing, detail: 'English text' } })
const refusal = (...fields: string[]) => ({
  status: 400,
  body: { code: 'INVALID', errors: Object.fromEntries(fields.map((field) => [field, 'English text'])) },
})
const form = (routes = {}) => open('/customers/entities/new', staff(['TELLER']), routes)
/** The form with every field filled in, from a registration that was rejected. */
const filled = async (answers: unknown, data = {}) => {
  const api = await open('/approvals', staff(['TELLER']), {
    'GET /api/approvals': { body: page([entityApproval(data, { maker: 'ujia.saya', status: 'REJECTED' })]) },
    [REGISTER]: answers as never,
  })
  await userEvent.click(await screen.findByRole('button', { name: 'Buka permintaan 41' }))
  await userEvent.click(screen.getByRole('button', { name: 'Perbaiki dan kirim ulang' }))
  await screen.findByLabelText('Nama badan usaha')
  return api
}
const sent = () => screen.findByText('Pendaftaran terkirim')
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const person = (n: number) => section(`Orang ${n}`)
const level = (container: HTMLElement) => within(container).getByRole('combobox', { name: 'Tingkat risiko' })

describe('the form', () => {
  test('sends exactly what was filled in, with a person who is everything typed once', async () => {
    const api = await form({ [REGISTER]: accepted })
    await fillRequiredEntity()
    expect(screen.getByText('Jumlah kepemilikan: 100,00%')).toBeVisible()
    await send()
    await sent()
    expect(screen.getByText(/Permintaan nomor 77/)).toHaveTextContent('supervisor cabang 002 atau kantor pusat')
    const address = { kelurahan: 'Kelurahan Uji', kecamatan: 'Kecamatan Uji', city: 'Kota Uji', province: 'Provinsi Uji', postalCode: '00000' }
    expect(api.to(REGISTER)[0].body).toEqual({
      differentFrom: [],
      entity: {
        name: 'Usaha Uji',
        legalForm: 'PT',
        npwp: '0000000000000001',
        establishedIn: 'Kota Pendirian',
        establishedOn: '2010-05-04',
        deedNumber: 'AKTA-12',
        deedDate: '2010-05-03',
        amendmentNumber: null,
        amendmentDate: null,
        registrationNumber: 'AHU-UJI-1',
        licences: [{ type: 'NIB', typeOther: null, number: 'NIB-1', issuedOn: '2011-01-01' }],
        lineOfBusiness: 'Perdagangan',
        activities: 'Menjual bahan pokok',
        address: { street: 'Jalan Usaha 1', ...address },
        businessAddress: null,
        phone: '0210000000',
        email: null,
        sourceOfFunds: 'REVENUE',
        sourceOfFundsOther: null,
        purpose: 'SAVING',
        purposeOther: null,
        owners: [{ type: 'PERSON', name: 'Direktur Uji', identityNumber: DIRECTOR_NIK, percentage: '100.00' }],
        ownersStatedOn: '2020-01-01',
        people: [
          {
            fullName: 'Direktur Uji',
            nik: DIRECTOR_NIK,
            birthDate: '1985-03-02',
            pepStatus: 'NONE',
            management: { position: 'Direktur Utama' },
            representative: { basis: 'POSITION', powerNumber: null, powerDate: null, mobileNumber: '080000000002' },
            beneficialOwner: {
              basis: 'OWNERSHIP',
              description: null,
              riskLevel: 'LOW',
              alias: null,
              birthPlace: 'Tempat Lahir Uji',
              gender: 'FEMALE',
              maritalStatus: 'WIDOWED',
              address: { street: 'Jalan KTP Direktur 3', ...address },
              currentAddress: null,
              occupation: 'Pengusaha',
              employer: null,
              sourceOfFunds: 'BUSINESS',
              sourceOfFundsOther: null,
              yearlyIncome: '120000000.50',
            },
          },
        ],
        riskLevel: 'LOW',
        riskReason: 'Usaha lama',
      },
    })
  })

  test('sends nothing while something required is missing, and chooses nothing for the maker', async () => {
    const api = await form()
    await send()
    const wrong = () => document.querySelectorAll('.ant-form-item-explain-error').length
    // Identity, licence, business, address, contact, relationship, the person without a role, and the statement with the risk.
    await waitFor(() => expect(wrong()).toBe(8 + 3 + 2 + 6 + 1 + 2 + 5 + 3))
    for (const role of ['Pengurus', 'Wakil yang bertindak ke bank', 'Pemilik manfaat']) {
      expect(screen.getByRole('checkbox', { name: role })).not.toBeChecked()
    }
    await shows(/Pilih paling sedikit satu peran/)
    expect(api.to(REGISTER)).toHaveLength(0)
  })

  test('each role asks for its own fields, and only once it is ticked', async () => {
    await form()
    const asked = (label: string) => within(person(1)).queryByLabelText(label) !== null
    const position = 'Jabatan'
    const mobile = 'Nomor HP'
    const income = 'Penghasilan rata-rata per tahun'
    expect([position, mobile, income].map(asked)).toEqual([false, false, false])
    await tick('Pengurus', person(1))
    expect([position, mobile, income].map(asked)).toEqual([true, false, false])
    await tick('Wakil yang bertindak ke bank', person(1))
    expect([position, mobile, income].map(asked)).toEqual([true, true, false])
    expect(asked('Nomor surat kuasa')).toBe(false)
    await choose('Dasar kewenangan', 'Surat kuasa', person(1))
    expect([asked('Nomor surat kuasa'), asked('Tanggal surat kuasa')]).toEqual([true, true])
    await tick('Pengurus', person(1))
    await tick('Pemilik manfaat', person(1))
    expect([position, mobile, income].map(asked)).toEqual([false, true, true])
    await choose('Sumber dana', 'Lainnya', person(1))
    expect(asked('Keterangan sumber dana')).toBe(true)
  })

  test.each<[string, () => unknown, RegExp]>([
    ['the date of an amendment with a number', () => fill('Nomor akta perubahan terakhir', 'AKTA-9'), /^Wajib diisi jika nomornya diisi/],
    ['the number of an amendment with a date', () => fill('Tanggal akta perubahan terakhir', '01/01/2015'), /^Wajib diisi jika tanggalnya diisi/],
    ['how someone controls it', () => choose('Dasar sebagai pemilik manfaat', 'Pengendalian atau manfaat tanpa kepemilikan', person(1)), /^Wajib diisi untuk pengendalian/],
    ['the name of an employer with a phone number', () => fill('Telepon tempat kerja', '0210000000', person(1)), /^Wajib diisi jika alamat atau telepon/],
  ])('%s is needed', async (_, give, text) => {
    const bare = director({ beneficialOwner: { ...director().beneficialOwner!, basis: 'OWNERSHIP', description: null, employer: null } })
    const api = await filled(accepted, { amendmentNumber: null, amendmentDate: null, people: [bare] })
    await give()
    await send()
    await shows(text)
    expect(document.querySelectorAll('.ant-form-item-explain-error')).toHaveLength(1)
    expect(api.to(REGISTER)).toHaveLength(0)
  })

  test('owners are asked for only where the legal form has them', async () => {
    await form()
    const asked = () => [screen.queryByText('Pemilik lain') !== null, screen.queryByLabelText('Persentase kepemilikan') !== null]
    const registrationNeeded = () =>
      screen.getByText('Nomor pengesahan Kementerian Hukum', { selector: 'label' }).classList.contains('ant-form-item-required')
    expect(asked()).toEqual([false, false])
    await choose('Bentuk badan usaha', 'CV')
    expect(asked()).toEqual([true, true])
    expect(registrationNeeded()).toBe(false)
    await choose('Bentuk badan usaha', 'Koperasi')
    expect(asked()).toEqual([false, false])
    expect(registrationNeeded()).toBe(true)
  })

  test('lists grow and shrink, and what is left keeps its values', async () => {
    const api = await filled(accepted)
    await press('Tambah izin')
    await choose('Jenis izin', 'Izin lain', item('Izin 3'))
    fill('Keterangan jenis izin', 'Izin parkir', item('Izin 3'))
    fill('Nomor izin', 'IZIN-3', item('Izin 3'))
    fill('Tanggal izin', '03/03/2013', item('Izin 3'))
    await press('Hapus izin 1')
    await press('Tambah pemilik lain')
    await choose('Jenis pemilik', 'Orang', item('Pemilik lain 2'))
    fill('Nama pemilik', 'Pemilik Kecil', item('Pemilik lain 2'))
    fill('NIK pemilik', '0001010203857009', item('Pemilik lain 2'))
    fill('Persentase', '15,5', item('Pemilik lain 2'))
    await press('Hapus orang 2')
    expect(screen.getByText('Jumlah kepemilikan: 100,00%')).toBeVisible()
    // One of each has to stay.
    expect(screen.queryByRole('button', { name: 'Hapus orang 1' })).not.toBeInTheDocument()
    await send()
    await sent()
    const { entity } = api.to(REGISTER)[0].body as { entity: ReturnType<typeof company> }
    expect(entity.licences).toEqual([
      company().licences[1],
      { type: 'OTHER', typeOther: 'Izin parkir', number: 'IZIN-3', issuedOn: '2013-03-03' },
    ])
    expect(entity.people).toEqual([director()])
    expect(entity.owners).toEqual([
      company().owners[0],
      company().owners[2],
      { type: 'PERSON', name: 'Pemilik Kecil', identityNumber: '0001010203857009', percentage: '15.50' },
    ])
  })

  test('removing the first person leaves the second with the right fields', async () => {
    await filled(accepted)
    await press('Hapus orang 1')
    expect(within(person(1)).getByLabelText('Nama lengkap')).toHaveValue('Komisaris Uji')
    expect(within(person(1)).getByLabelText('Jabatan')).toHaveValue('Komisaris')
    expect(within(person(1)).queryByLabelText('Nomor HP')).not.toBeInTheDocument()
  })

  test('another address is asked for when ticked', async () => {
    const api = await filled(accepted, { businessAddress: null })
    await userEvent.click(screen.getByRole('checkbox', { name: 'Tempat usaha berada di alamat lain' }))
    fillAddress('Alamat tempat usaha', 'Jalan Baru 9')
    await userEvent.click(screen.getByRole('checkbox', { name: 'Orang ini tinggal di alamat lain' }))
    await send()
    await sent()
    expect(api.to(REGISTER)[0].body).toMatchObject({
      entity: { businessAddress: { street: 'Jalan Baru 9' }, people: [{ beneficialOwner: { currentAddress: null } }, {}] },
    })
  })
})

describe('a PEP among the people', () => {
  test('makes the entity and the person HIGH, until there is none', async () => {
    const api = await filled(accepted)
    const entityLevel = () => level(section('Pernyataan dan risiko'))
    await choose('Status PEP', 'PEP (orang yang populer secara politis)', person(1))
    await waitFor(() => expect(entityLevel()).toBeDisabled())
    expect(level(person(1))).toBeDisabled()
    expect(level(person(1)).closest('.ant-select')).toHaveTextContent('Tinggi')
    expect(entityLevel().closest('.ant-select')).toHaveTextContent('Tinggi')

    // Someone without a level of their own counts too.
    await choose('Status PEP', 'Keluarga atau pihak terkait PEP', person(2))
    await choose('Status PEP', 'Bukan PEP', person(1))
    await waitFor(() => expect(level(person(1))).toBeEnabled())
    expect(level(person(1)).closest('.ant-select')).not.toHaveTextContent('Tinggi')
    expect(entityLevel()).toBeDisabled()

    await press('Hapus orang 2')
    await waitFor(() => expect(entityLevel()).toBeEnabled())
    expect(entityLevel().closest('.ant-select')).not.toHaveTextContent('Tinggi')

    await choose('Status PEP', 'PEP (orang yang populer secara politis)', person(1))
    fill('Persentase kepemilikan', '75,5', person(1))
    await send()
    expect(await screen.findByText(/Permintaan nomor 77/)).toHaveTextContent('kantor pusat, karena tingkat risikonya tinggi')
    expect(api.to(REGISTER)[0].body).toMatchObject({
      entity: { riskLevel: 'HIGH', people: [{ pepStatus: 'PEP', beneficialOwner: { riskLevel: 'HIGH' } }] },
    })
  })

  test('stays HIGH from the start in a form that is filled in', async () => {
    await filled(accepted, { people: [director({ pepStatus: 'PEP' })], riskLevel: 'HIGH' })
    await waitFor(() => expect(level(section('Pernyataan dan risiko'))).toBeDisabled())
    expect(level(person(1))).toBeDisabled()
  })
})

describe('a refusal', () => {
  test('marks the fields inside the lists, by our own text', async () => {
    const api = await filled([refusal(
      'entity.npwp',
      'entity.licences[1].number',
      'entity.owners[1].percentage',
      'entity.owners[2].identityNumber',
      'entity.people[1]',
      'entity.people[0].beneficialOwner.address.postalCode',
    ), accepted])
    await send()
    await shows(/Beberapa isian ditolak/)
    await shows('Wajib diisi dengan 16 angka.', section('Identitas badan usaha'))
    await shows(/paling sedikit satu huruf atau angka/, item('Izin 2'))
    expect(item('Izin 1')).not.toHaveTextContent(/huruf atau angka/)
    await shows(/lebih dari 25% harus dicatat sebagai pemilik manfaat/, person(2))
    await shows(/Pilih paling sedikit satu peran/, person(2))
    await shows(/Setiap pemilik ditulis sekali saja/, item('Pemilik lain 1'))
    await shows('Wajib diisi dengan 5 angka.', person(1))
    expect(document.body).not.toHaveTextContent('English text')

    // What the server refused can be sent again: only the server knows whether it is right now.
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(2)
  })

  test.each([
    ['entity.people', /Harus ada paling sedikit satu pengurus, satu wakil, dan satu pemilik manfaat, dan/],
    ['entity.owners', /Jumlah persentase semua pemilik harus 100%/],
    ['entity.licences', /Isi 1 sampai 20 izin usaha/],
  ])('of %s as a whole is shown at the list, and can be sent again', async (field, text) => {
    const api = await filled([refusal(field), accepted])
    await send()
    await shows(text)
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(2)
  })

  test('of the percentages is gone once someone\'s share is changed, in either list', async () => {
    await filled(refusal('entity.owners'))
    await send()
    await shows(/Jumlah persentase semua pemilik harus 100%/)
    fill('Persentase kepemilikan', '61', person(1))
    expect(screen.queryByText(/Jumlah persentase semua pemilik/)).not.toBeInTheDocument()
    await shows('Jumlah kepemilikan: 101,00%')
  })

  test('of a field that is not shown stands above the form', async () => {
    await filled(refusal('entity.people[1].representative.basis'))
    await send()
    await shows(/ditolak karena isinya tidak sesuai/)
  })
})

describe('an entity that may be a customer already', () => {
  test('a taken NPWP leaves no way on with that NPWP', async () => {
    const api = await filled([conflict('NPWP_TAKEN', [match('0000000005', '001')]), accepted])
    await send()
    await shows('NPWP ini sudah dimiliki nasabah lain')
    await shows(/CIF 0000000005 \(cabang 001\)\. Satu NPWP/)
    expect(screen.getByRole('button', { name: 'Kirim untuk disetujui' })).toBeDisabled()
    fill('NPWP', '0000000000000002')
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(2)
  })

  test('possible duplicates are ticked as other entities, until the name or a licence changes', async () => {
    const api = await filled([
      conflict('POSSIBLE_DUPLICATE', [match('0000000005', '001')]),
      conflict('POSSIBLE_DUPLICATE', [match('0000000006', '001')]),
      conflict('POSSIBLE_DUPLICATE', [match('0000000007', '001')]),
      accepted,
    ])
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: 'CIF 0000000005 (cabang 001) adalah badan usaha yang berbeda' }))
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: /0000000006/ }))
    fill('Bidang usaha', 'Jasa')
    expect(screen.getByRole('checkbox', { name: /0000000006/ })).toBeChecked()
    fill('Nama badan usaha', 'Nama Lain')
    expect(screen.queryByRole('checkbox', { name: /0000000006/ })).not.toBeInTheDocument()
    await send()
    await screen.findByRole('checkbox', { name: /0000000007/ })
    fill('Nomor izin', 'NIB-9', item('Izin 1'))
    expect(screen.queryByRole('checkbox', { name: /0000000007/ })).not.toBeInTheDocument()
    await send()
    await sent()
    expect(api.to(REGISTER).map((c) => (c.body as { differentFrom: string[] }).differentFrom)).toEqual([[], ['0000000005'], [], []])
  })
})

test('unsent data is asked about before leaving', async () => {
  await form()
  fill('NPWP', '0001')
  await userEvent.click(screen.getByRole('link', { name: 'Cari nasabah' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Tetap di sini' }))
  expect(screen.getByLabelText('NPWP')).toHaveValue('0001')
})

test('the next registration starts empty', async () => {
  await filled(accepted)
  await send()
  await sent()
  await press('Daftarkan badan usaha lain')
  expect(screen.getByLabelText('NPWP')).toHaveValue('')
  expect(within(person(1)).getByLabelText('NIK')).toHaveValue('')
  expect(screen.queryByText('Orang 2')).not.toBeInTheDocument()
})
