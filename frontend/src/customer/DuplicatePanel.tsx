import { Alert, Checkbox, Space } from 'antd'
import type { CustomerMatch } from '../api/client.ts'

const name = (match: CustomerMatch) => `CIF ${match.cifNumber} (cabang ${match.homeBranchCode})`

/** The NIK is another customer's: nothing to choose. */
export function NikTaken({ existing }: { existing: CustomerMatch[] }) {
  return (
    <Alert
      type="error"
      showIcon
      style={{ marginBottom: 16 }}
      title="NIK ini sudah dimiliki nasabah lain"
      description={`${existing.map(name).join(', ')}. Satu NIK hanya boleh memiliki satu CIF, jadi data ini tidak dapat dikirim dengan NIK tersebut.`}
    />
  )
}

/** Existing customers who may be the same person. The maker has to say of each that it is someone else. */
export function PossibleDuplicates({
  existing,
  ticked,
  onTick,
}: {
  existing: CustomerMatch[]
  ticked: string[]
  onTick: (cifNumbers: string[]) => void
}) {
  return (
    <Alert
      type="warning"
      showIcon
      style={{ marginBottom: 16 }}
      title="Mungkin orang ini sudah menjadi nasabah"
      description={
        <>
          <p>
            Tanggal lahirnya sama, dan nama atau nama gadis ibu kandungnya juga sama. Jika memang orang yang berbeda, tandai
            setiap nasabah di bawah ini lalu kirim lagi. Pemeriksa akan melihat pernyataan Anda.
          </p>
          <Space orientation="vertical">
            {existing.map((match) => (
              <Checkbox
                key={match.cifNumber}
                checked={ticked.includes(match.cifNumber)}
                onChange={(e) =>
                  onTick(e.target.checked ? [...ticked, match.cifNumber] : ticked.filter((cif) => cif !== match.cifNumber))
                }
              >
                {name(match)} adalah orang yang berbeda
              </Checkbox>
            ))}
          </Space>
        </>
      }
    />
  )
}
