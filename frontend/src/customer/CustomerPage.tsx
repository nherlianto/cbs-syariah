import { Alert, Button, Flex, Spin, Typography } from 'antd'
import { Link, useNavigate, useParams } from 'react-router'
import { mayMakeCustomers, useStaff } from '../auth/useStaff.ts'
import { ValueSections } from '../ValueSections.tsx'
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

  const { customer, homeBranchCode } = state.customer
  return (
    <>
      <Flex justify="space-between" align="start">
        <div>
          <Typography.Title level={3} style={{ marginTop: 0 }}>
            {customer.fullName}
          </Typography.Title>
          <Typography.Paragraph type="secondary">CIF {state.customer.cifNumber}</Typography.Paragraph>
        </div>
        {mayMakeCustomers(staff) && staff.branchCode === homeBranchCode && (
          <Button onClick={() => void navigate(`/customers/${cifNumber}/edit`)}>Ubah data</Button>
        )}
      </Flex>
      <ValueSections sections={describeCustomer({ homeBranchCode, ...customer })} />
    </>
  )
}
