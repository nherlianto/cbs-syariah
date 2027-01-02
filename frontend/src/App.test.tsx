import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test } from 'vitest'
import { open } from './test/app.tsx'
import { auth } from './test/auth.ts'
import { approval, customer, DIRECTOR_NIK, entity, entityApproval, page, row, staff } from './test/data.ts'

const none = { 'GET /api/approvals': { body: page([]) } }
const menu = () => within(screen.getByRole('menu')).getAllByRole('menuitem').map((item) => item.textContent)

describe('menu and start screen', () => {
  test.each([
    [['TELLER'], ['Cari nasabah', 'Daftarkan nasabah', 'Daftarkan badan usaha', 'Persetujuan'], '/customers'],
    [['BACKOFFICE'], ['Cari nasabah', 'Daftarkan nasabah', 'Daftarkan badan usaha', 'Persetujuan'], '/customers'],
    [['SUPERVISOR'], ['Cari nasabah', 'Persetujuan'], '/customers'],
    [['HQ'], ['Cari nasabah', 'Persetujuan'], '/customers'],
    [['ACCOUNTING'], ['Persetujuan'], '/approvals'],
    [['DPS'], ['Persetujuan'], '/approvals'],
    [['HQ', 'TELLER'], ['Cari nasabah', 'Daftarkan nasabah', 'Daftarkan badan usaha', 'Persetujuan'], '/customers'],
    [[], ['Persetujuan'], '/approvals'],
  ])('%s', async (roles, items, start) => {
    await open('/', staff(roles), none)
    expect(menu()).toEqual(items)
    expect(window.location.pathname).toBe(start)
  })

  test('the header says who is logged in, where and as what', async () => {
    await open('/', staff(['HQ', 'TELLER']), none)
    const header = screen.getByRole('banner')
    expect(header).toHaveTextContent('Staf Uji · Cabang 002')
    expect(header).toHaveTextContent('kantor pusat')
    expect(header).toHaveTextContent('teller')
  })
})

describe('a screen that is not allowed', () => {
  test.each([
    ['ACCOUNTING', '/customers'],
    ['DPS', '/customers/0000000001'],
    ['SUPERVISOR', '/customers/new'],
    ['SUPERVISOR', '/customers/entities/new'],
    ['HQ', '/customers/0000000001/edit'],
  ])('%s at %s gets no access, and nothing is sent', async (role, path) => {
    const api = await open(path, staff([role]))
    expect(screen.getByText('Tidak ada akses')).toBeVisible()
    expect(api.calls.map((c) => c.path)).toEqual(['/api/me'])
  })

  test('an unknown address says so', async () => {
    await open('/lain', staff(['TELLER']))
    expect(screen.getByText('Halaman tidak ditemukan')).toBeVisible()
  })
})

test('Keluar clears the screen and logs out of Keycloak', async () => {
  await open('/customers', staff(['TELLER']))
  await userEvent.click(screen.getByRole('button', { name: 'Keluar' }))
  expect(await screen.findByRole('button', { name: 'Masuk' })).toBeVisible()
  expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  expect(auth.signoutRedirect).toHaveBeenCalledExactlyOnceWith({ post_logout_redirect_uri: 'http://localhost:3000/' })
})

/** Everything that is put in the address or the history while this runs. */
async function historyOf(run: () => Promise<void>) {
  const seen: string[] = []
  const note = (state: unknown, url: unknown) => void seen.push(JSON.stringify(state), String(url))
  const { pushState, replaceState } = window.history
  window.history.pushState = function (state, title, url) {
    note(state, url)
    pushState.call(this, state, title, url)
  }
  window.history.replaceState = function (state, title, url) {
    note(state, url)
    replaceState.call(this, state, title, url)
  }
  try {
    await run()
  } finally {
    Object.assign(window.history, { pushState, replaceState })
  }
  return seen
}

/** R26 of issue #39: addresses and the browser's history hold a CIF number at most. */
test('no customer data reaches the address or the history', async () => {
  const seen = await historyOf(async () => {
    const rejected = approval({ maker: 'ujia.saya', status: 'REJECTED', reason: 'Nama salah' })
    await open('/customers', staff(['TELLER']), {
      'POST /api/customers/search': { body: page([row('0000000001')]) },
      'GET /api/tabungan': { body: [] },
      'GET /api/customers/0000000001': { body: customer() },
      'GET /api/approvals': { body: page([rejected]) },
    })
    await userEvent.type(screen.getByLabelText('Huruf awal nama'), 'Nasabah')
    await userEvent.click(screen.getByRole('button', { name: 'Cari' }))
    await userEvent.click(await screen.findByRole('link', { name: '0000000001' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Ubah data' }))
    await screen.findByLabelText('NIK')
    await userEvent.click(screen.getByRole('link', { name: 'Persetujuan' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Buka permintaan 41' }))
    await userEvent.click(screen.getByRole('button', { name: 'Perbaiki dan kirim ulang' }))
    await waitFor(() => expect(screen.getByLabelText('NIK')).toHaveValue('0001010203850001'))
    expect(window.location.pathname).toBe('/customers/new')
  })
  expect(seen.length).toBeGreaterThan(6)
  for (const secret of ['Nasabah', '0001010203850001', 'Ibu Uji', '1985', 'Nama salah']) {
    expect(seen.join('\n')).not.toContain(secret)
  }
})

test('nor does any data of an entity or its people', async () => {
  const seen = await historyOf(async () => {
    const rejected = entityApproval({}, { maker: 'ujia.saya', status: 'REJECTED', reason: 'Nama salah' })
    await open('/customers/0000000001', staff(['TELLER']), {
      'GET /api/tabungan': { body: [] },
      'GET /api/customers/0000000001': { body: entity() },
      'GET /api/approvals': { body: page([rejected]) },
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Ubah data' }))
    await screen.findByLabelText('NPWP')
    await userEvent.click(screen.getByRole('link', { name: 'Persetujuan' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Buka permintaan 41' }))
    await userEvent.click(screen.getByRole('button', { name: 'Perbaiki dan kirim ulang' }))
    await waitFor(() => expect(screen.getByLabelText('NPWP')).toHaveValue('0000000000000001'))
    expect(window.location.pathname).toBe('/customers/entities/new')
  })
  expect(seen.length).toBeGreaterThan(4)
  for (const secret of ['Usaha Uji', '0000000000000001', DIRECTOR_NIK, 'Direktur', 'Nama salah']) {
    expect(seen.join('\n')).not.toContain(secret)
  }
})
