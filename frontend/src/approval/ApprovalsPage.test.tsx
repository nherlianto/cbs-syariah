import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test, vi } from 'vitest'
import { open } from '../test/app.tsx'
import { approval, commissioner, company, customer, director, entityApproval, openingApproval, owner, page, person, productApproval, staff } from '../test/data.ts'
import { choose, shows } from '../test/fields.ts'
import type { Approval } from './kinds.ts'

const LIST = 'GET /api/approvals'
const inbox = (role: string, content: Approval[], routes = {}) =>
  open('/approvals', staff([role]), { [LIST]: { body: page(content) }, ...routes })
const openRequest = async (id = 41) => userEvent.click(await screen.findByRole('button', { name: `Buka permintaan ${id}` }))
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))
const offered = () =>
  ['Setujui', 'Tolak', 'Tarik permintaan', 'Perbaiki dan kirim ulang'].filter((name) => screen.queryByRole('button', { name }))

const staffUpdate = approval({
  id: 42,
  kind: 'STAFF_MEMBER_UPDATE',
  subjectType: 'STAFF_MEMBER',
  subjectId: 'ujia.staf',
  before: { id: 9, username: 'ujia.staf', fullName: 'Nama Lama', email: 'lama@contoh.test', branchCode: '001', status: 'ACTIVE' },
  after: { id: 9, username: 'ujia.staf', fullName: 'Nama Baru', email: 'lama@contoh.test', branchCode: '002', status: 'ACTIVE' },
})
const before = { homeBranchCode: '002', ...person() }
const customerUpdate = (changes: Partial<ReturnType<typeof person>> = { occupation: 'Guru' }, old = {}) =>
  approval({
    id: 43,
    kind: 'CUSTOMER_UPDATE',
    subjectId: '0000000001',
    before: { ...before, ...old },
    after: { ...before, ...changes, nikFitsBirthDateAndGender: true, differentFrom: [] },
  })
const entityUpdate = (changes: Parameters<typeof company>[0], old: typeof changes = {}) =>
  entityApproval(changes, { kind: 'CUSTOMER_ENTITY_UPDATE', subjectId: '0000000001', before: { homeBranchCode: '002', ...company(old) } })
const unknown = approval({ id: 44, kind: 'JURNAL_BALIK', subjectType: 'JOURNAL', subjectId: 'J1', after: { alasan: 'salah', rinci: { nilai: 5 } } })
const eod = approval({
  id: 45,
  kind: 'EOD_RUN',
  subjectType: 'BUSINESS_DATE',
  subjectId: '2020-01-03',
  before: { businessDate: '2020-01-03' },
  after: { businessDate: '2020-01-03', nextBusinessDate: '2020-01-06' },
})
const line = (lineNumber: number, glAccountCode: string, glAccountName: string, branchCode: string, side: string, role = 'RAK') => ({
  // In the order in which the database gives them back.
  role, side, amount: '1500000.50', branchCode, lineNumber, glAccountCode, glAccountName,
})
const reversal = approval({
  id: 46,
  kind: 'JOURNAL_REVERSAL',
  subjectType: 'JOURNAL',
  subjectId: '12',
  before: {
    number: 12,
    businessDate: '2020-01-03',
    transactionType: 'TABUNGAN_CASH_DEPOSIT',
    product: 'TABUNGAN_WADIAH',
    reference: 'TAB-9',
    postedBy: 'ujia.teller9',
    postedByKind: 'STAFF',
    lines: [
      line(1, '101.02', 'Kas Teller', '002', 'DEBIT', 'CASH'),
      line(2, '210.01', 'Tabungan Wadiah', '001', 'CREDIT', 'CUSTOMER_ACCOUNT'),
      line(3, '190.01', 'RAK', '001', 'DEBIT'),
      line(4, '190.01', 'RAK', '002', 'CREDIT'),
    ],
  },
  after: { reason: 'Salah cabang' },
})

describe('the lists', () => {
  test.each([
    ['SUPERVISOR', 'Perlu saya periksa'],
    ['HQ', 'Perlu saya periksa'],
    ['TELLER', 'Permintaan saya'],
    ['ACCOUNTING', 'Perlu saya periksa'],
    ['DPS', 'Perlu saya periksa'],
  ])('%s starts at "%s"', async (role, tab) => {
    await inbox(role, [])
    expect(screen.getByRole('tab', { name: tab, selected: true })).toBeVisible()
  })

  test('ask the server for each list by itself', async () => {
    const api = await inbox('SUPERVISOR', [])
    await screen.findByText('Tidak ada permintaan yang menunggu Anda.')
    expect(api.to(LIST).map((c) => c.query.toString())).toEqual(['list=TO_CHECK&page=0&size=20&status=PENDING'])

    await userEvent.click(screen.getByRole('tab', { name: 'Permintaan saya' }))
    await waitFor(() => expect(api.to(LIST)).toHaveLength(2))
    expect(api.to(LIST)[1].query.toString()).toBe('list=MADE_BY_ME&page=0&size=20')
    await choose('Status', 'Ditolak')
    await waitFor(() => expect(api.to(LIST)).toHaveLength(3))
    expect(api.to(LIST)[2].query.get('status')).toBe('REJECTED')
  })

  test('start at the first page again for another status', async () => {
    const api = await inbox('TELLER', [], { [LIST]: { body: page([approval({ maker: 'ujia.saya' })], 21) } })
    await userEvent.click(await screen.findByRole('button', { name: 'Halaman 2' }))
    await waitFor(() => expect(api.to(LIST)).toHaveLength(2))
    await choose('Status', 'Ditolak')
    await waitFor(() => expect(api.to(LIST)).toHaveLength(3))
    expect(api.to(LIST)[2].query.toString()).toBe('list=MADE_BY_ME&page=0&size=20&status=REJECTED')
  })

  test('come back when the menu is chosen while a request is open', async () => {
    const api = await inbox('SUPERVISOR', [approval()])
    await openRequest()
    await userEvent.click(screen.getByRole('link', { name: 'Persetujuan' }))
    expect(await screen.findByRole('button', { name: 'Buka permintaan 41' })).toBeVisible()
    expect(api.to(LIST)).toHaveLength(2)
  })

  test('have pages', async () => {
    const api = await open('/approvals', staff(['HQ']), { [LIST]: { body: page([approval()], 21) } })
    await userEvent.click(await screen.findByRole('button', { name: 'Halaman 2' }))
    await waitFor(() => expect(api.to(LIST).at(-1)!.query.get('page')).toBe('1'))
  })

  test('show what a request is, and never a NIK or a way to decide', async () => {
    await inbox('HQ', [approval(), staffUpdate, customerUpdate(), unknown])
    await screen.findByText('Pendaftaran nasabah')
    expect(screen.getAllByRole('columnheader').map((h) => h.textContent)).toEqual([
      'Jenis', 'Atas nama', 'Pembuat', 'Dibuat', 'Batas keputusan', 'Status', '',
    ])
    const rows = screen.getAllByRole('row').slice(1).map((r) => within(r).getAllByRole('cell').map((c) => c.textContent))
    expect(rows.map((cells) => [cells[0], cells[1]])).toEqual([
      ['Pendaftaran nasabah', 'Nasabah Uji'],
      ['Perubahan data staf', 'Nama Lama'],
      ['Perubahan data nasabah', 'Nasabah Uji (CIF 0000000001)'],
      ['JURNAL_BALIK', '—'],
    ])
    expect(rows[0].slice(2, 6)).toEqual(['ujia.teller9', expect.stringContaining('2 Jan 2020'), '9 Januari 2020', 'Menunggu'])
    expect(document.body).not.toHaveTextContent('0001010203850001')
    expect(offered()).toEqual([])
  })

  test('load when opened and when asked, and never by themselves', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const api = await inbox('HQ', [approval()])
    await screen.findByText('Pendaftaran nasabah')
    await act(() => vi.advanceTimersByTimeAsync(10 * 60_000))
    act(() => void window.dispatchEvent(new Event('focus')))
    expect(api.to(LIST)).toHaveLength(1)
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
    await user.click(screen.getByRole('button', { name: /Muat ulang/ }))
    await waitFor(() => expect(api.to(LIST)).toHaveLength(2))
  })

  test('a failure is shown, and can be tried again', async () => {
    await open('/approvals', staff(['HQ']), { [LIST]: [{ status: 500 }, { body: page([approval()]) }] })
    await shows(/Server sedang bermasalah/)
    await userEvent.click(screen.getByRole('button', { name: /Muat ulang/ }))
    await shows('Pendaftaran nasabah')
  })
})

describe('an opened request', () => {
  test('of a registration shows every value, also one that has no label yet', async () => {
    await inbox('HQ', [approval({ after: { ...approval().after, hobi: 'Memancing' } })])
    await openRequest()
    const shown = document.querySelector('main')!.textContent
    for (const text of [
      'ujia.teller9', '9 Januari 2020', '0001010203850001', 'Nasabah Uji', 'Alias Uji', '2 Maret 1985', 'Tempat Uji', 'Laki-laki',
      'Kawin', 'Indonesia', 'Ibu Uji', 'Jalan KTP 1', 'Jalan Tinggal 2', '080000000001', 'nasabah@contoh.test', 'Pedagang', 'Toko Uji',
      'Pasar Uji', '0210000000', 'Sewa rumah', 'Rp60.000.000,50', 'Rp250.000.000,00', 'Biaya umrah', 'Bukan PEP', 'Rendah',
      'Usaha kecil di pasar', 'hobiMemancing',
    ]) {
      expect(shown).toContain(text)
    }
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  const values = () =>
    screen
      .getAllByRole('row')
      .map((r) => within(r).queryAllByRole('cell').map((c) => c.textContent))
      .filter((cells) => cells.length === 4)

  test('of a customer\'s change shows before and after, with the differences marked', async () => {
    await inbox('HQ', [customerUpdate({ occupation: 'Guru', employer: null })])
    await openRequest(43)
    const rows = values()
    expect(rows).toContainEqual(['NIK', '0001010203850001', '0001010203850001', ''])
    expect(rows.filter((cells) => cells[3] === 'Berubah')).toEqual([
      ['Pekerjaan', 'Pedagang', 'Guru', 'Berubah'],
      ['Nama tempat kerja', 'Toko Uji', '—', 'Berubah'],
      ['Alamat tempat kerja', 'Pasar Uji', '—', 'Berubah'],
      ['Telepon tempat kerja', '0210000000', '—', 'Berubah'],
    ])
  })

  test('of a staff member shows before and after', async () => {
    await inbox('HQ', [staffUpdate])
    await openRequest(42)
    expect(values()).toEqual([
      ['Nomor staf', '9', '9', ''],
      ['Nama pengguna', 'ujia.staf', 'ujia.staf', ''],
      ['Nama lengkap', 'Nama Lama', 'Nama Baru', 'Berubah'],
      ['Email', 'lama@contoh.test', 'lama@contoh.test', ''],
      ['Kantor cabang', '001', '002', 'Berubah'],
      ['Status', 'Aktif', 'Aktif', ''],
    ])
    expect(offered()).toEqual(['Setujui', 'Tolak'])
  })

  test('of an unknown kind can be read and not decided', async () => {
    await inbox('HQ', [unknown])
    await openRequest(44)
    expect(screen.getByRole('alert')).toHaveTextContent('hanya dapat dibaca')
    const shown = document.querySelector('main')!.textContent
    expect(shown).toContain('alasansalah')
    expect(shown).toContain('rinci.nilai5')
    expect(offered()).toEqual([])
  })

  test.each<[string, Approval, RegExp]>([
    ['a NIK that does not fit', approval({ after: { ...approval().after, nikFitsBirthDateAndGender: false } }), /^NIK tidak sesuai/],
    ['possible duplicates', approval({ after: { ...approval().after, differentFrom: ['0000000005', '0000000006'] } }), /CIF 0000000005, 0000000006\.$/],
    ['a high risk', approval({ kind: 'CUSTOMER_CREATE_HIGH_RISK', after: { ...approval().after, riskLevel: 'HIGH' } }), /^Tingkat risiko nasabah ini tinggi\.$/],
    ['a risk that was high', { ...customerUpdate({ riskLevel: 'LOW' }, { riskLevel: 'HIGH' }), id: 41 }, /tinggi sebelum perubahan ini/],
    ['an approval that failed', approval({ lastError: 'KEYCLOAK_UNAVAILABLE', lastErrorAt: '2020-01-02T03:04:05Z' }), /^Persetujuan terakhir gagal/],
  ])('warns of %s, and of nothing else', async (_, request, text) => {
    await inbox('HQ', [request])
    await openRequest()
    const alerts = screen.getAllByRole('alert')
    expect(alerts).toHaveLength(1)
    expect(alerts[0].textContent).toMatch(text)
  })
})

describe('a request to reverse a journal', () => {
  test('is listed by the journal', async () => {
    await inbox('ACCOUNTING', [reversal])
    await screen.findByText('Pembalikan jurnal')
    expect(screen.getByRole('cell', { name: 'Jurnal 12' })).toBeVisible()
  })

  test('shows the reason and the whole journal, without comparing them', async () => {
    await inbox('ACCOUNTING', [reversal])
    await openRequest(46)
    const shown = document.querySelector('main')!.textContent
    for (const text of [
      'Alasan pembalikanSalah cabang', 'Nomor jurnal12', 'Tanggal bisnis3 Januari 2020', 'Jenis transaksiTABUNGAN_CASH_DEPOSIT',
      'ProdukTABUNGAN_WADIAH', 'ReferensiTAB-9', 'Dibukukan olehujia.teller9', 'Jenis pembukuStaf',
      'Baris 1PeranCASHAkun GL101.02Nama akunKas TellerKantor cabang002SisiDebitJumlahRp1.500.000,50',
      'Baris 2PeranCUSTOMER_ACCOUNTAkun GL210.01Nama akunTabungan WadiahKantor cabang001SisiKreditJumlahRp1.500.000,50',
      'Baris 3PeranRAKAkun GL190.01Nama akunRAKKantor cabang001SisiDebitJumlahRp1.500.000,50',
      'Baris 4PeranRAKAkun GL190.01Nama akunRAKKantor cabang002SisiKreditJumlahRp1.500.000,50',
    ]) {
      expect(shown).toContain(text)
    }
    expect(screen.queryByText('Sebelum')).toBeNull()
    expect(screen.queryByText(/dihapus/i)).toBeNull()
  })

  test('says what approving does, and can be approved by ACCOUNTING', async () => {
    const api = await inbox('ACCOUNTING', [reversal], { 'POST /api/approvals/46/approve': { body: { ...reversal, status: 'APPROVED' } } })
    await openRequest(46)
    await press('Setujui')
    expect(await screen.findByRole('dialog')).toHaveTextContent('Jurnal 12 langsung dibalik')
    await press('Ya, setujui')
    await waitFor(() => expect(api.to('POST /api/approvals/46/approve')).toHaveLength(1))
    expect(await screen.findByText('Disetujui')).toBeVisible()
  })

  test.each([
    ['ALREADY_REVERSED', /sudah dibalik/],
    ['IS_A_REVERSAL', /adalah jurnal pembalik/],
    ['POSTINGS_HELD', /Tutup hari sedang berjalan/],
  ])('explains %s', async (code, text) => {
    await inbox('ACCOUNTING', [reversal], { 'POST /api/approvals/46/approve': { status: 409, body: { code } } })
    await openRequest(46)
    await press('Setujui')
    await press('Ya, setujui')
    await shows(text)
  })
})

describe('a request to close the day', () => {
  test('shows both dates and says what approving does', async () => {
    const api = await inbox('HQ', [eod], { 'POST /api/approvals/45/approve': { body: { ...eod, status: 'APPROVED' } } })
    await openRequest(45)
    expect(screen.getByRole('heading', { name: 'Tutup hari (EOD)' })).toBeVisible()
    const row = (name: string) => screen.getByRole('cell', { name }).closest('tr')!
    expect(row('Tanggal yang ditutup')).toHaveTextContent('3 Januari 2020')
    expect(row('Tanggal berikutnya')).toHaveTextContent('6 Januari 2020')
    expect(screen.queryByText('Atas nama')).toBeNull()

    await press('Setujui')
    const question = await screen.findByRole('dialog')
    expect(question).toHaveTextContent('transaksi tidak dapat dibukukan')
    expect(question).toHaveTextContent('tanggal bisnis menjadi 6 Januari 2020')
    expect(question).not.toHaveTextContent('atas nama')
    await press('Ya, setujui')
    await waitFor(() => expect(api.to('POST /api/approvals/45/approve')).toHaveLength(1))
    expect(await screen.findByText('Disetujui')).toBeVisible()
  })
})

// Every kind that the backend has (CustomerKind, StaffApprovalHandler, EodRunHandler, ReversalHandler, TabunganKind).
describe.each([
  ['CUSTOMER_CREATE', 'Pendaftaran nasabah', true],
  ['CUSTOMER_CREATE_HIGH_RISK', 'Pendaftaran nasabah risiko tinggi', true],
  ['CUSTOMER_UPDATE', 'Perubahan data nasabah', false],
  ['CUSTOMER_UPDATE_HIGH_RISK', 'Perubahan data nasabah risiko tinggi', false],
  ['CUSTOMER_ENTITY_CREATE', 'Pendaftaran badan usaha', true],
  ['CUSTOMER_ENTITY_CREATE_HIGH_RISK', 'Pendaftaran badan usaha risiko tinggi', true],
  ['CUSTOMER_ENTITY_UPDATE', 'Perubahan data badan usaha', false],
  ['CUSTOMER_ENTITY_UPDATE_HIGH_RISK', 'Perubahan data badan usaha risiko tinggi', false],
  ['STAFF_MEMBER_CREATE', 'Penambahan staf', false],
  ['STAFF_MEMBER_UPDATE', 'Perubahan data staf', false],
  ['EOD_RUN', 'Tutup hari (EOD)', false],
  ['JOURNAL_REVERSAL', 'Pembalikan jurnal', false],
  ['TABUNGAN_PRODUCT', 'Produk tabungan', false],
  ['TABUNGAN_OPEN', 'Pembukaan tabungan', false],
  ['TABUNGAN_OPEN_HIGH_RISK', 'Pembukaan tabungan nasabah risiko tinggi', false],
])('the kind %s', (kind, label, registration) => {
  const source = kind === 'EOD_RUN' ? eod : kind === 'JOURNAL_REVERSAL' ? reversal : kind === 'TABUNGAN_PRODUCT' ? productApproval() : kind.startsWith('TABUNGAN') ? openingApproval() : kind.startsWith('STAFF') ? staffUpdate : kind.startsWith('CUSTOMER_ENTITY') ? entityUpdate({ phone: '0210000009' }) : customerUpdate()
  const request = (changes = {}) => ({ ...source, id: 41, kind, before: kind.includes('UPDATE') ? source.before : null, ...changes })

  test('has its own name and can be decided', async () => {
    await inbox('HQ', [request()])
    await openRequest()
    expect(screen.getByRole('heading', { name: label })).toBeVisible()
    expect(offered()).toEqual(['Setujui', 'Tolak'])
  })

  test(`${registration ? 'can' : 'cannot'} be corrected by its maker`, async () => {
    await inbox('TELLER', [request({ maker: 'ujia.saya', status: 'REJECTED' })])
    await openRequest()
    expect(offered()).toEqual(registration ? ['Perbaiki dan kirim ulang'] : [])
  })
})

describe('requests about tabungan', () => {
  const cells = () => screen.getAllByRole('row').map((r) => within(r).queryAllByRole('cell').map((c) => c.textContent))

  test('are listed by the product and by the customer', async () => {
    await inbox('HQ', [productApproval(), openingApproval({ id: 42 })])
    await screen.findByText('Produk tabungan')
    expect(cells().slice(1).map((row) => row.slice(0, 2))).toEqual([
      ['Produk tabungan', 'Produk UJI'],
      ['Pembukaan tabungan', 'Nasabah Uji'],
    ])
  })

  test('a product shows the version in force beside the one asked for, and the DPS can approve it', async () => {
    const APPROVE = 'POST /api/approvals/41/approve'
    const api = await inbox('DPS', [productApproval()], { [APPROVE]: { body: productApproval({ status: 'APPROVED' }) } })
    await openRequest()
    expect(cells().filter((row) => row.length === 4)).toEqual([
      ['Kode produk', 'UJI', 'UJI', ''],
      ['Versi', '1', '2', 'Berubah'],
      ['Nama produk', 'Tabungan Lama', 'Tabungan Uji', 'Berubah'],
      ['Akad', 'Wadiah (titipan)', 'Wadiah (titipan)', ''],
      ['Setoran awal minimum', 'Rp20.000,00', 'Rp50.000,00', 'Berubah'],
      ['Saldo minimum', 'Rp10.000,50', 'Rp10.000,50', ''],
      ['Fatwa', 'Fatwa Uji 1', 'Fatwa Uji 1', ''],
      ['Nomor opini DPS', 'OPINI-1', 'OPINI-2', 'Berubah'],
      ['Tanggal opini DPS', '1 Desember 2019', '2 Januari 2020', 'Berubah'],
    ])
    await press('Setujui')
    expect(await screen.findByRole('dialog')).toHaveTextContent('Tabungan Uji versi 2 langsung berlaku')
    await press('Ya, setujui')
    await waitFor(() => expect(api.to(APPROVE)).toHaveLength(1))
  })

  test('an opening shows whose account it will be and under which terms', async () => {
    await inbox('SUPERVISOR', [openingApproval()])
    await openRequest()
    const shown = document.querySelector('main')!
    for (const text of [
      'Nama nasabahNasabah Uji', 'Nomor CIF0000000001', 'Jenis nasabahPerorangan', 'Tingkat risikoRendah', 'Kantor cabang002', 'Nama produkTabungan Uji',
      'Versi produk2', 'Setoran awal minimumRp50.000,00', 'Saldo minimumRp10.000,50', 'Akad wadiah sudah ditandatangani',
    ]) {
      expect(shown).toHaveTextContent(text)
    }
    await press('Setujui')
    expect(await screen.findByRole('dialog')).toHaveTextContent('Rekening Tabungan Uji atas nama Nasabah Uji langsung dibuka dengan saldo nol.')
  })

  test('an opening for a customer at high risk warns of it', async () => {
    await inbox('HQ', [openingApproval({ kind: 'TABUNGAN_OPEN_HIGH_RISK', after: { ...openingApproval().after, riskLevel: 'HIGH' } })])
    await openRequest()
    expect(screen.getByRole('alert')).toHaveTextContent('Tingkat risiko nasabah ini tinggi.')
  })
})

describe('a request about an entity', () => {
  const alerts = () => screen.queryAllByRole('alert').map((alert) => alert.textContent)

  test('is listed by name, without its NPWP', async () => {
    await inbox('HQ', [entityApproval(), { ...entityUpdate({ name: 'Nama Baru' }), id: 42 }])
    await screen.findByText('Pendaftaran badan usaha')
    const rows = screen.getAllByRole('row').slice(1).map((r) => within(r).getAllByRole('cell').map((c) => c.textContent))
    expect(rows.map((cells) => cells[1])).toEqual(['Usaha Uji', 'Usaha Uji (CIF 0000000001)'])
    expect(document.body).not.toHaveTextContent('0000000000000001')
  })

  test('shows every value and every person, and warns of nothing when nothing is due', async () => {
    await inbox('HQ', [entityApproval()])
    await openRequest()
    const shown = document.querySelector('main')!.textContent
    for (const text of [
      '0000000000000001', 'AHU-UJI-1', 'Izin gudang, nomor IZIN-2, tanggal 2 Februari 2012', 'Induk Uji, NPWP 0000000000000009, 24,50%',
      'Direktur Uji (pengurus, wakil, pemilik manfaat)', 'KUASA-1', 'Rp120.000.000,50', 'Komisaris Uji (pengurus)',
    ]) {
      expect(shown).toContain(text)
    }
    for (const raw of ['entityOwnersAbove25', 'differentFrom']) expect(shown).not.toContain(raw)
    expect(alerts()).toEqual([])
    expect(offered()).toEqual(['Setujui', 'Tolak'])
  })

  const byPosition = director({ beneficialOwner: { ...director().beneficialOwner!, basis: 'POSITION' } })
  test.each<[string, Approval, RegExp]>([
    ['a high risk', entityApproval({ riskLevel: 'HIGH' }), /^Tingkat risiko nasabah ini tinggi\.$/],
    ['a risk that was high', { ...entityUpdate({}, { riskLevel: 'HIGH' }), id: 41 }, /tinggi sebelum perubahan ini/],
    ['a PEP', entityApproval({ people: [director(), commissioner({ pepStatus: 'PEP' })] }), /^Ada PEP.*Komisaris Uji\. /],
    ['someone close to a PEP', entityApproval({ people: [director({ pepStatus: 'FAMILY_OR_ASSOCIATE' }), commissioner()] }), /^Ada PEP.*pihak terkait PEPDirektur Uji\. /],
    ['an entity that owns much', entityApproval({}, { after: { ...entityApproval().after, entityOwnersAbove25: ['Induk Uji'] } }), /lebih dari 25%Induk Uji\. /],
    ['a beneficial owner by position', entityApproval({ people: [byPosition] }), /berdasarkan jabatanDirektur Uji\. /],
    ['possible duplicates', entityApproval({}, { after: { ...entityApproval().after, differentFrom: ['0000000005'] } }), /^Mungkin badan usaha yang sama.*badan usaha yang berbeda dari CIF 0000000005\.$/],
  ])('warns of %s, and of nothing else', async (_, request, text) => {
    await inbox('HQ', [request])
    await openRequest()
    expect(alerts()).toHaveLength(1)
    expect(alerts()[0]).toMatch(text)
  })

  test('marks who was added, removed and changed', async () => {
    const kept = commissioner({ nik: '0001010203857004', fullName: 'Tetap Uji' })
    const before = [director(), commissioner(), kept]
    const after = [director({ management: { position: 'Direktur' } }), kept, commissioner({ nik: '0001010203857003', fullName: 'Orang Baru' })]
    await inbox('HQ', [
      entityUpdate({ people: after, owners: [owner('Direktur Uji', '0001010203857001', '100.00')] }, { people: before }),
    ])
    await openRequest()
    const table = (title: string | RegExp) => screen.getByText(title, { selector: 'strong' }).closest<HTMLElement>('.ant-table-wrapper')!
    const changed = (title: string | RegExp) =>
      within(table(title))
        .getAllByRole('row')
        .map((r) => within(r).queryAllByRole('cell').map((c) => c.textContent))
        .filter((cells) => cells[3] === 'Berubah')
        .map((cells) => cells.slice(0, 3))

    expect(table(/^Direktur Uji/)).toHaveTextContent('Orang ini berubah')
    expect(changed(/^Direktur Uji/)).toEqual([['Jabatan', 'Direktur Utama', 'Direktur']])
    expect(table(/^Tetap Uji/)).not.toHaveTextContent(/Orang (ini berubah|ditambahkan|dihapus)/)
    expect(changed(/^Tetap Uji/)).toEqual([])
    expect(table(/^Orang Baru/)).toHaveTextContent('Orang ditambahkan')
    expect(changed(/^Orang Baru/)).toContainEqual(['NIK', '—', '0001010203857003'])
    expect(table(/^Komisaris Uji/)).toHaveTextContent('Orang dihapus')
    expect(changed(/^Komisaris Uji/)).toContainEqual(['NIK', '0001010203857002', '—'])
    expect(changed('Pemilik')).toEqual([
      ['Orang', 'Direktur Uji, NIK 0001010203857001, 60,00%', 'Direktur Uji, NIK 0001010203857001, 100,00%'],
      ['Orang', 'Komisaris Uji, NIK 0001010203857002, 15,50%', '—'],
      ['Badan usaha', 'Induk Uji, NPWP 0000000000000009, 24,50%', '—'],
    ])
  })

  test('owners that are there only before are shown when the legal form has none any more', async () => {
    await inbox('HQ', [entityUpdate({ legalForm: 'KOPERASI', owners: [] })])
    await openRequest()
    expect(screen.getByText('Direktur Uji, NIK 0001010203857001, 60,00%')).toBeVisible()
  })

  test('that was rejected is corrected in the form for entities', async () => {
    const REGISTER = 'POST /api/customers/entities'
    const api = await inbox('TELLER', [entityApproval({}, { maker: 'ujia.saya', status: 'REJECTED', reason: 'Akta salah' })], {
      [REGISTER]: { status: 202, body: { approvalRequestId: 90 } },
    })
    await openRequest()
    await press('Perbaiki dan kirim ulang')
    expect(await screen.findByLabelText('Nama badan usaha')).toHaveValue('Usaha Uji')
    expect(screen.getByText('Alasan penolakan: Akta salah')).toBeVisible()
    await press('Kirim untuk disetujui')
    await shows(/Permintaan nomor 90/)
    expect(api.to(REGISTER)[0].body).toEqual({ entity: company(), differentFrom: [] })
  })
})

describe('deciding', () => {
  const APPROVE = 'POST /api/approvals/41/approve'
  const REJECT = 'POST /api/approvals/41/reject'
  const WITHDRAW = 'POST /api/approvals/41/withdraw'

  test('approving asks first, and then shows what it became', async () => {
    const done = approval({ status: 'APPROVED', decidedBy: 'ujia.saya', decidedAt: '2020-01-02T04:00:00Z' })
    const api = await inbox('SUPERVISOR', [], {
      [LIST]: [{ body: page([approval(), staffUpdate]) }, { body: page([staffUpdate]) }],
      [APPROVE]: { body: done },
    })
    await openRequest()
    await press('Setujui')
    await press('Batal')
    expect(api.to(APPROVE)).toHaveLength(0)
    await press('Setujui')
    expect(screen.getByRole('dialog')).toHaveTextContent('Pendaftaran nasabah atas nama Nasabah Uji langsung berlaku.')
    await press('Ya, setujui')
    await shows('Disetujui')
    expect(document.querySelector('main')).toHaveTextContent('Diputuskan olehujia.saya')
    expect(offered()).toEqual([])

    // The list is loaded again, because the pages have shifted.
    await press('Kembali ke daftar')
    await waitFor(() => expect(screen.queryByText('Pendaftaran nasabah')).not.toBeInTheDocument())
    expect(screen.getByText('Perubahan data staf')).toBeVisible()
    expect(api.to(LIST)).toHaveLength(2)
  })

  test('deciding the last one of the last page goes to the page before', async () => {
    const api = await inbox('SUPERVISOR', [], {
      [LIST]: [{ body: page([staffUpdate], 21) }, { body: page([approval()], 21) }, { body: page([], 20) }, { body: page([staffUpdate], 20) }],
      [APPROVE]: { body: approval({ status: 'APPROVED' }) },
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Halaman 2' }))
    await openRequest()
    await press('Setujui')
    await press('Ya, setujui')
    await shows('Disetujui')
    await press('Kembali ke daftar')
    await shows('Perubahan data staf')
    expect(api.to(LIST).map((c) => c.query.get('page'))).toEqual(['0', '1', '1', '0'])
  })

  test('looking without deciding loads nothing again', async () => {
    const api = await inbox('SUPERVISOR', [approval()])
    await openRequest()
    await press('Kembali ke daftar')
    await shows('Pendaftaran nasabah')
    expect(api.to(LIST)).toHaveLength(1)
  })

  test('two quick clicks decide once', async () => {
    const api = await inbox('SUPERVISOR', [approval()], { [APPROVE]: () => new Promise<never>(() => {}) })
    await openRequest()
    await press('Setujui')
    const confirm = screen.getByRole('button', { name: 'Ya, setujui' })
    act(() => {
      confirm.click()
      confirm.click()
    })
    await waitFor(() => expect(api.to(APPROVE)).toHaveLength(1))
    // Nor can it be left before the answer: the list would not know what became of it.
    expect(screen.getByRole('button', { name: 'Batal' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Kembali ke daftar', hidden: true })).toBeDisabled()
  })

  test('an empty page whose count has not caught up yet goes back too', async () => {
    const api = await inbox('SUPERVISOR', [], {
      [LIST]: [{ body: page([staffUpdate], 21) }, { body: page([], 21) }, { body: page([staffUpdate], 20) }],
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Halaman 2' }))
    await waitFor(() => expect(api.to(LIST).map((c) => c.query.get('page'))).toEqual(['0', '1', '0']))
  })

  test('rejecting needs a reason of 1 to 500 characters, sent as one line', async () => {
    const api = await inbox('SUPERVISOR', [approval()], {
      [REJECT]: { body: approval({ status: 'REJECTED', decidedBy: 'ujia.saya', reason: 'Nama salah. Cek KTP.' }) },
    })
    await openRequest()
    await press('Tolak')
    const confirm = screen.getByRole('button', { name: 'Ya, tolak' })
    const reason = screen.getByLabelText(/Alasan penolakan/)
    const type = async (text: string) => {
      await userEvent.clear(reason)
      await userEvent.click(reason)
      await userEvent.paste(text)
    }
    expect(confirm).toBeDisabled()
    await type('   ')
    expect(confirm).toBeDisabled()
    await type('x'.repeat(501))
    expect(confirm).toBeDisabled()
    await type('x'.repeat(500))
    expect(confirm).toBeEnabled()
    await type('x')
    expect(confirm).toBeEnabled()
    await type(' Nama salah.\nCek KTP. ')
    await userEvent.click(confirm)
    await shows('Ditolak')
    expect(api.to(REJECT)[0].body).toEqual({ reason: 'Nama salah. Cek KTP.' })
  })

  test('the maker can only withdraw, after confirming', async () => {
    const mine = approval({ maker: 'ujia.saya' })
    const api = await inbox('TELLER', [mine], { [WITHDRAW]: { body: { ...mine, status: 'WITHDRAWN' } } })
    await openRequest()
    expect(offered()).toEqual(['Tarik permintaan'])
    await press('Tarik permintaan')
    expect(api.to(WITHDRAW)).toHaveLength(0)
    await press('Ya, tarik')
    await shows('Ditarik')
    expect(offered()).toEqual(['Perbaiki dan kirim ulang'])
  })

  test.each(['APPROVED', 'REJECTED', 'WITHDRAWN', 'EXPIRED'] as const)('a request that is %s cannot be decided', async (status) => {
    await inbox('HQ', [approval({ status })])
    await openRequest()
    expect(offered()).toEqual([])
  })

  test.each([
    ['APPROVED', 'sudah disetujui', 'Disetujui'],
    ['REJECTED', 'sudah ditolak', 'Ditolak'],
    ['WITHDRAWN', 'sudah ditarik', 'Ditarik'],
    ['EXPIRED', 'sudah kedaluwarsa', 'Kedaluwarsa'],
  ])('refused because it is already %s: says so and shows that', async (requestStatus, text, label) => {
    await inbox('HQ', [approval()], { [APPROVE]: { status: 409, body: { code: 'NOT_PENDING', requestStatus, status: 409 } } })
    await openRequest()
    await press('Setujui')
    await press('Ya, setujui')
    await shows(new RegExp(text))
    expect(screen.getByText(label)).toBeVisible()
    expect(offered()).toEqual([])
  })

  test.each([
    [409, 'RECORD_CHANGED', /telah berubah sejak/],
    [409, 'NO_LONGER_VALID', /tidak memenuhi syarat/],
    [409, 'NIK_TAKEN', /NIK ini sudah dimiliki/],
    [409, 'NPWP_TAKEN', /NPWP ini sudah dimiliki/],
    [409, 'POSSIBLE_DUPLICATE', /mungkin orang yang sama/],
    [409, 'USERNAME_TAKEN', /Nama pengguna ini sudah dipakai/],
    [409, 'EMAIL_TAKEN', /Email ini sudah dipakai/],
    [409, 'BUSINESS_DATE_CHANGED', /Tanggal bisnis sudah berubah/],
    [409, 'EOD_ALREADY_RUNNING', /Tutup hari sedang berjalan/],
    [409, 'POSTINGS_IN_PROGRESS', /transaksi yang sedang dibukukan/],
    [409, 'RISK_LEVEL_CHANGED', /hanya staf kantor pusat/],
    [409, 'BALANCE_ALREADY_USED', /sudah ditarik/],
    [403, 'NOT_ALLOWED', /tidak berwenang/],
    [404, 'NOT_FOUND', /tidak ditemukan/],
    [502, 'OTHER_SYSTEM_FAILED', /Tidak ada yang berubah.*Aman untuk menyetujuinya lagi/],
  ])('%i %s has its own text, and the request stays as it is', async (status, code, text) => {
    await inbox('HQ', [approval()], { [APPROVE]: { status, body: { code, detail: 'English text' } } })
    await openRequest()
    await press('Setujui')
    await press('Ya, setujui')
    await shows(text)
    expect(document.body).not.toHaveTextContent('English text')
    expect(screen.getByText('Menunggu')).toBeVisible()
    expect(offered()).toEqual(['Setujui', 'Tolak'])
  })
})

describe('correcting', () => {
  test.each(['REJECTED', 'WITHDRAWN', 'EXPIRED'] as const)('a registration of one\'s own that was %s fills in the form', async (status) => {
    const reason = status === 'REJECTED' ? 'Nama salah' : null
    const api = await inbox('TELLER', [approval({ maker: 'ujia.saya', status, reason })], {
      'POST /api/customers': { status: 202, body: { approvalRequestId: 90 } },
    })
    await openRequest()
    await press('Perbaiki dan kirim ulang')
    expect(await screen.findByLabelText('Nama lengkap')).toHaveValue('Nasabah Uji')
    expect(screen.getByText(/Diisi dari permintaan nomor 41/)).toBeVisible()
    expect(screen.queryByText('Alasan penolakan: Nama salah') !== null).toBe(status === 'REJECTED')
    await press('Kirim untuk disetujui')
    await shows(/Permintaan nomor 90/)
    expect(api.to('POST /api/customers')[0].body).toEqual({ customer: person(), differentFrom: [] })
  })

  test.each<[string, Partial<Approval>]>([
    ['someone else\'s', { status: 'REJECTED' }],
    ['one that was approved', { maker: 'ujia.saya', status: 'APPROVED' }],
    ['a change', { ...customerUpdate(), id: 41, maker: 'ujia.saya', status: 'REJECTED' }],
  ])('is not offered for %s', async (_, changes) => {
    await inbox('TELLER', [approval(changes)])
    await openRequest()
    expect(offered()).toEqual([])
  })

  test('is not offered to someone who may no longer register customers', async () => {
    await inbox('HQ', [approval({ maker: 'ujia.saya', status: 'REJECTED' })])
    await openRequest()
    expect(offered()).toEqual([])
  })

  test('is used once: the form is empty the next time', async () => {
    await inbox('TELLER', [approval({ maker: 'ujia.saya', status: 'REJECTED' })], {
      'GET /api/customers/0000000001': { body: customer() },
    })
    await openRequest()
    await press('Perbaiki dan kirim ulang')
    await screen.findByText(/Diisi dari permintaan/)
    await userEvent.click(screen.getByRole('link', { name: 'Cari nasabah' }))
    await userEvent.click(screen.getByRole('link', { name: 'Daftarkan nasabah' }))
    expect(await screen.findByLabelText('NIK')).toHaveValue('')
  })
})
