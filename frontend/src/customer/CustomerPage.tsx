import { Alert, Button, Flex, Spin, Typography } from 'antd'
import { Link, useNavigate, useParams } from 'react-router'
import { mayMakeCustomers, useStaff } from '../auth/useStaff.ts'
import { AccountsPanel } from '../deposit/AccountsPanel.tsx'
import { ValueSections } from '../ValueSections.tsx'
import { describeEntity, entityTitle } from './entity/labels.ts'
import { describeCustomer } from './labels.ts'
import { useCustomer } from './useCustomer.ts'

export function CustomerPage() {
  const { cifNumber = '' } = useParams()
  return (
    <>
      <p>
        <Link to="/customers">Kembali ke pencarian</Link>
      </p>
      <Record key={cifNumber} cifNumber={cifNumber} />
    </>
  )
}

function Record({ cifNumber }: { cifNumber: string }) {
  const staff = useStaff()
  const navigate = useNavigate()
  const state = useCustomer(cifNumber)

  if (state.status === 'loading') return <Spin />
  if (state.status === 'error') return <Alert type="error" showIcon title={state.message} />

  const record = state.customer
  const { homeBranchCode } = record
  const [title, sections] =
    record.customerType === 'ENTITY'
      ? [entityTitle(record.entity.name, record.entity.legalForm), describeEntity({ homeBranchCode, ...record.entity })]
      : [record.customer.fullName, describeCustomer({ homeBranchCode, ...record.customer })]
  return (
    <>
      <Flex justify="space-between" align="start">
        <div>
          <Typography.Title level={3} style={{ marginTop: 0 }}>
            {title}
          </Typography.Title>
          <Typography.Paragraph type="secondary">CIF {record.cifNumber}</Typography.Paragraph>
        </div>
        {mayMakeCustomers(staff) && staff.branchCode === homeBranchCode && (
          <Button onClick={() => void navigate(`/customers/${cifNumber}/edit`)}>Ubah data</Button>
        )}
      </Flex>
      <AccountsPanel cifNumber={cifNumber} homeBranchCode={homeBranchCode} />
      <ValueSections sections={sections} />
    </>
  )
}
