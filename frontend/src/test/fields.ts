import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect } from 'vitest'

/** Puts text in a field at once. Typing every letter of the whole form would take too long. */
export function fill(label: string, text: string, within_: HTMLElement = document.body) {
  const input = within(within_).getByLabelText(label)
  fireEvent.change(input, { target: { value: text } })
  fireEvent.blur(input)
}

export async function choose(label: string, option: string, within_: HTMLElement = document.body) {
  await userEvent.click(within(within_).getByRole('combobox', { name: label }))
  // Lists that were opened earlier stay in the page, hidden.
  const item = await waitFor(() => {
    const found = document.querySelector(`.ant-select-dropdown:not(.ant-select-dropdown-hidden) [title="${option}"]`)
    expect(found).not.toBeNull()
    return found!
  })
  await userEvent.click(item)
}

/** The card of the form with this title. */
export const section = (title: string) => screen.getByText(title).closest<HTMLElement>('.ant-card')!

/** Fills in what is required, as {@link person} without its optional values. */
export async function fillRequired() {
  fill('NIK', '0001010203850001')
  fill('Nama lengkap', '  Nasabah   Uji ')
  fill('Tempat lahir', 'Tempat Uji')
  fill('Tanggal lahir', '02/03/1985')
  await choose('Jenis kelamin', 'Laki-laki')
  await choose('Status perkawinan', 'Kawin')
  fill('Nama gadis ibu kandung', 'Ibu Uji')
  fillAddress('Alamat sesuai KTP', 'Jalan KTP 1')
  fill('Nomor HP', '080000000001')
  fill('Pekerjaan', 'Pedagang')
  await choose('Sumber dana', 'Usaha')
  fill('Penghasilan rata-rata per tahun', '60000000,5')
  await choose('Tujuan hubungan usaha', 'Menabung')
  await userEvent.click(screen.getByRole('radio', { name: 'Ya' }))
  await choose('Status PEP', 'Bukan PEP')
  await choose('Tingkat risiko', 'Rendah')
  fill('Alasan tingkat risiko', 'Usaha kecil di pasar')
}

export function fillAddress(title: string, street: string) {
  const card = section(title)
  fill('Alamat', street, card)
  fill('Kelurahan/desa', 'Kelurahan Uji', card)
  fill('Kecamatan', 'Kecamatan Uji', card)
  fill('Kota/kabupaten', 'Kota Uji', card)
  fill('Provinsi', 'Provinsi Uji', card)
  fill('Kode pos', '00000', card)
}

export const send = () => userEvent.click(screen.getByRole('button', { name: 'Kirim untuk disetujui' }))

/** Waits for a text until it can be seen: Ant Design fades messages in. */
export const shows = (text: string | RegExp, container: HTMLElement = document.body) =>
  waitFor(() => expect(within(container).getByText(text)).toBeVisible())

/** One licence or one other owner in the form of an entity. */
export const item = (name: string) => screen.getByRole('group', { name })

/** The roles are ticked by these names. */
export const tick = (name: string, container: HTMLElement) => userEvent.click(within(container).getByRole('checkbox', { name }))

/** Fills in what is required of a PT with one person, who owns all of it and has all three roles. */
export async function fillRequiredEntity() {
  await choose('Bentuk badan usaha', 'PT')
  fill('Nama badan usaha', '  Usaha   Uji ')
  fill('NPWP', '0000000000000001')
  fill('Nomor pengesahan Kementerian Hukum', 'AHU-UJI-1')
  fill('Tempat pendirian', 'Kota Pendirian')
  fill('Tanggal pendirian', '04/05/2010')
  fill('Nomor akta pendirian', 'AKTA-12')
  fill('Tanggal akta pendirian', '03/05/2010')
  await choose('Jenis izin', 'NIB')
  fill('Nomor izin', 'NIB-1')
  fill('Tanggal izin', '01/01/2011')
  fill('Bidang usaha', 'Perdagangan')
  fill('Uraian kegiatan usaha', 'Menjual bahan pokok')
  fillAddress('Alamat terdaftar', 'Jalan Usaha 1')
  fill('Nomor telepon', '0210000000')
  await choose('Sumber dana', 'Pendapatan usaha', section('Hubungan dengan bank'))
  await choose('Tujuan hubungan usaha', 'Menabung')

  const person = section('Orang 1')
  fill('Nama lengkap', 'Direktur Uji', person)
  fill('NIK', '0001010203857001', person)
  fill('Tanggal lahir', '02/03/1985', person)
  await choose('Status PEP', 'Bukan PEP', person)
  fill('Persentase kepemilikan', '100', person)
  for (const role of ['Pengurus', 'Wakil yang bertindak ke bank', 'Pemilik manfaat']) await tick(role, person)
  fill('Jabatan', 'Direktur Utama', person)
  await choose('Dasar kewenangan', 'Jabatan', person)
  fill('Nomor HP', '080000000002', person)
  await choose('Dasar sebagai pemilik manfaat', 'Kepemilikan', person)
  await choose('Tingkat risiko', 'Rendah', person)
  fill('Tempat lahir', 'Tempat Lahir Uji', person)
  await choose('Jenis kelamin', 'Perempuan', person)
  await choose('Status perkawinan', 'Cerai mati', person)
  fill('Pekerjaan', 'Pengusaha', person)
  fill('Penghasilan rata-rata per tahun', '120000000,5', person)
  await choose('Sumber dana', 'Usaha', person)
  fillAddress('Orang 1', 'Jalan KTP Direktur 3')

  fill('Tanggal pernyataan pemilik manfaat', '01/01/2020')
  await choose('Tingkat risiko', 'Rendah', section('Pernyataan dan risiko'))
  fill('Alasan tingkat risiko', 'Usaha lama')
}
