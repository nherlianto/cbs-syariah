import { ApiError } from './client.ts'

const BY_CODE: Record<string, string> = {
  NOT_FOUND: 'Data tidak ditemukan, atau berada di cabang lain.',
  NOT_ALLOWED: 'Anda tidak berwenang memutuskan permintaan ini.',
  PENDING_REQUEST_EXISTS: 'Masih ada permintaan untuk nasabah ini yang menunggu persetujuan. Tunggu sampai permintaan itu diputuskan.',
  RECORD_CHANGED: 'Data telah berubah sejak permintaan ini dibuat, sehingga tidak dapat disetujui. Tolak permintaan ini agar dapat dibuat ulang.',
  NO_LONGER_VALID: 'Data yang diminta sudah tidak memenuhi syarat, sehingga tidak dapat disetujui. Tolak permintaan ini.',
  NIK_TAKEN: 'NIK ini sudah dimiliki nasabah lain, sehingga permintaan tidak dapat disetujui. Tolak permintaan ini.',
  NPWP_TAKEN: 'NPWP ini sudah dimiliki nasabah lain, sehingga permintaan tidak dapat disetujui. Tolak permintaan ini.',
  POSSIBLE_DUPLICATE:
    'Sejak permintaan ini dibuat, muncul nasabah lain yang mungkin orang yang sama atau badan usaha yang sama. Tolak permintaan ini agar pembuatnya dapat memeriksa.',
  USERNAME_TAKEN: 'Nama pengguna ini sudah dipakai, sehingga permintaan tidak dapat disetujui. Tolak permintaan ini.',
  EMAIL_TAKEN: 'Email ini sudah dipakai staf lain, sehingga permintaan tidak dapat disetujui. Tolak permintaan ini.',
  BUSINESS_DATE_CHANGED:
    'Tanggal bisnis sudah berubah sejak permintaan ini dibuat, sehingga tutup hari ini tidak dapat disetujui. Tolak permintaan ini.',
  EOD_ALREADY_RUNNING: 'Tutup hari sedang berjalan. Tunggu sampai selesai.',
  POSTINGS_IN_PROGRESS: 'Masih ada transaksi yang sedang dibukukan, sehingga tutup hari belum dapat dimulai. Coba setujui lagi sebentar lagi.',
  ALREADY_REVERSED: 'Jurnal ini sudah dibalik, sehingga tidak dapat dibalik lagi.',
  IS_A_REVERSAL: 'Jurnal ini adalah jurnal pembalik, sehingga tidak dapat dibalik. Bukukan kembali transaksi yang benar.',
  RISK_LEVEL_CHANGED:
    'Tingkat risiko nasabah ini sekarang tinggi, sehingga hanya staf kantor pusat yang dapat menyetujuinya. Permintaan masih menunggu.',
  BALANCE_ALREADY_USED:
    'Uang dari setoran ini sudah ditarik, sehingga pembalikan akan membuat saldo nasabah kurang dari nol. Selesaikan dulu dengan nasabah. Permintaan masih menunggu.',
  POSTINGS_HELD: 'Tutup hari sedang berjalan, sehingga belum ada yang dapat dibukukan. Coba setujui lagi setelah tutup hari selesai.',
  OTHER_SYSTEM_FAILED:
    'Sistem lain sedang gagal. Tidak ada yang berubah dan permintaan masih menunggu. Aman untuk menyetujuinya lagi nanti.',
}

/** What to tell the staff member, in our own words and never the server's. */
export function messageFor(error: unknown): string {
  if (!(error instanceof ApiError)) return 'Terjadi kesalahan di layar ini. Silakan coba lagi.'
  if (error.status === 0) return 'Server tidak dapat dihubungi. Periksa koneksi, lalu coba lagi.'
  const known = error.code && BY_CODE[error.code]
  if (known) return known
  if (error.status === 403) return 'Anda tidak memiliki akses untuk tindakan ini.'
  if (error.status === 400) return 'Permintaan ini ditolak karena isinya tidak sesuai. Periksa isian, lalu coba lagi.'
  return 'Server sedang bermasalah. Silakan coba lagi.'
}
