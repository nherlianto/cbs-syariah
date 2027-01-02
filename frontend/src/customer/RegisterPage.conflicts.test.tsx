import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, test } from 'vitest'
import { open } from '../test/app.tsx'
import { staff } from '../test/data.ts'
import { fill, fillRequired, send, shows } from '../test/fields.ts'

const REGISTER = 'POST /api/customers'
const accepted = { status: 202, body: { approvalRequestId: 77 } }
const match = (cifNumber: string, homeBranchCode: string) => ({ cifNumber, homeBranchCode })
const conflict = (code: string, existing: unknown[] = []) => ({
  status: 409,
  body: { code, reason: code, existing, detail: 'English text' },
})
const form = (routes = {}) => open('/customers/new', staff(['TELLER']), routes)
const sent = () => screen.findByText('Pendaftaran terkirim')

describe('a person who may be a customer already', () => {
  test('a taken NIK shows number and branch, and no way on with that NIK', async () => {
    const api = await form({ [REGISTER]: [conflict('NIK_TAKEN', [match('0000000005', '001')]), accepted] })
    await fillRequired()
    await send()
    await shows(/CIF 0000000005 \(cabang 001\)/)
    expect(screen.queryByRole('checkbox', { name: /orang yang berbeda/ })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Kirim untuk disetujui' })).toBeDisabled()
    fill('Nama lengkap', 'Nama Lain')
    expect(screen.getByRole('button', { name: 'Kirim untuk disetujui' })).toBeDisabled()

    fill('NIK', '0001010203850002')
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(2)
  })

  test('every possible duplicate has to be ticked before sending again', async () => {
    const both = [match('0000000005', '001'), match('0000000006', '002')]
    const api = await form({ [REGISTER]: [conflict('POSSIBLE_DUPLICATE', both), accepted] })
    await fillRequired()
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: /CIF 0000000005 \(cabang 001\)/ }))
    expect(screen.getByRole('button', { name: 'Kirim untuk disetujui' })).toBeDisabled()
    await userEvent.click(screen.getByRole('checkbox', { name: /CIF 0000000006 \(cabang 002\)/ }))
    await send()
    await sent()
    expect(api.to(REGISTER).map((c) => (c.body as { differentFrom: string[] }).differentFrom)).toEqual([
      [],
      ['0000000005', '0000000006'],
    ])
  })

  test('a different list replaces the first, without its ticks', async () => {
    await form({
      [REGISTER]: [
        conflict('POSSIBLE_DUPLICATE', [match('0000000005', '001')]),
        conflict('POSSIBLE_DUPLICATE', [match('0000000005', '001'), match('0000000007', '001')]),
      ],
    })
    await fillRequired()
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: /0000000005/ }))
    await send()
    expect(await screen.findByRole('checkbox', { name: /0000000007/ })).not.toBeChecked()
    expect(screen.getByRole('checkbox', { name: /0000000005/ })).not.toBeChecked()
    expect(screen.getByRole('button', { name: 'Kirim untuk disetujui' })).toBeDisabled()
  })

  test.each([
    ['Nama lengkap', 'Nama Lain'],
    ['Tanggal lahir', '03/03/1985'],
    ['Nama gadis ibu kandung', 'Ibu Lain'],
  ])('changing %s clears the list', async (label, text) => {
    const api = await form({ [REGISTER]: [conflict('POSSIBLE_DUPLICATE', [match('0000000005', '001')]), accepted] })
    await fillRequired()
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: /0000000005/ }))
    fill('Pekerjaan', 'Guru')
    expect(screen.getByRole('checkbox', { name: /0000000005/ })).toBeChecked()
    fill(label, text)
    expect(screen.queryByRole('checkbox', { name: /0000000005/ })).not.toBeInTheDocument()
    await send()
    await sent()
    expect(api.to(REGISTER)[1].body).toMatchObject({ differentFrom: [] })
  })

  test('when nobody is left to name, it is sent once more without the list', async () => {
    const nobody = { status: 400, body: { code: 'INVALID', errors: { differentFrom: 'English text' } } }
    const api = await form({ [REGISTER]: [conflict('POSSIBLE_DUPLICATE', [match('0000000005', '001')]), nobody, accepted] })
    await fillRequired()
    await send()
    await userEvent.click(await screen.findByRole('checkbox', { name: /0000000005/ }))
    await send()
    await sent()
    expect(api.to(REGISTER)).toHaveLength(3)
    expect(api.to(REGISTER)[2].body).toMatchObject({ differentFrom: [] })
  })
})

describe('leaving', () => {
  const reloadIsAsked = () => {
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)
    return event.defaultPrevented
  }

  test('an untouched form does not ask', async () => {
    await form()
    expect(reloadIsAsked()).toBe(false)
    await userEvent.click(screen.getByRole('link', { name: 'Cari nasabah' }))
    expect(await screen.findByRole('heading', { name: 'Cari nasabah' })).toBeVisible()
  })

  test.each([
    ['a link', () => userEvent.click(screen.getByRole('link', { name: 'Cari nasabah' })), () => screen.findByRole('heading', { name: 'Cari nasabah' })],
    ['Keluar', () => userEvent.click(screen.getByRole('button', { name: 'Keluar' })), () => screen.findByRole('button', { name: 'Masuk' })],
  ])('unsent data is asked about, with %s', async (_, leave, arrived) => {
    await form()
    fill('NIK', '0001')
    expect(reloadIsAsked()).toBe(true)
    await leave()
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Tetap di sini' }))
    expect(screen.getByLabelText('NIK')).toHaveValue('0001')

    await leave()
    await userEvent.click(await screen.findByRole('button', { name: 'Tinggalkan' }))
    expect(await arrived()).toBeVisible()
    expect(reloadIsAsked()).toBe(false)
  })
})
