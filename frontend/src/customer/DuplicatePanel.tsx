import { Alert, Checkbox, Space } from 'antd'
import type { CustomerMatch } from '../api/client.ts'

const name = (match: CustomerMatch) => `CIF ${match.cifNumber} (cabang ${match.homeBranchCode})`

/** The NIK or NPWP is another customer's: nothing to choose. */
export function NumberTaken({ label, existing }: { label: string; existing: CustomerMatch[] }) {
  return (
    <Alert
      type="error"
      showIcon
      style={{ marginBottom: 16 }}
      title={`${label} ini sudah dimiliki nasabah lain`}
      description={`${existing.map(name).join(', ')}. Satu ${label} hanya boleh memiliki satu CIF, jadi data ini tidak dapat dikirim dengan ${label} tersebut.`}
    />
  )
}

/** Existing customers who may be the same one. The maker has to say of each that it is another. */
export function PossibleDuplicates({
  texts,
  existing,
  ticked,
  onTick,
}: {
  texts: { title: string; why: string; different: string }
  existing: CustomerMatch[]
  ticked: string[]
  onTick: (cifNumbers: string[]) => void
}) {
  return (
    <Alert
      type="warning"
      showIcon
      style={{ marginBottom: 16 }}
      title={texts.title}
      description={
        <>
          <p>
            {texts.why} tandai setiap nasabah di bawah ini lalu kirim lagi. Pemeriksa akan melihat pernyataan Anda.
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
                {name(match)} adalah {texts.different}
              </Checkbox>
            ))}
          </Space>
        </>
      }
    />
  )
}
