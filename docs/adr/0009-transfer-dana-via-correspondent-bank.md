# Transfer dana goes through each tenant's correspondent bank

A BPRS is not a direct participant in SKNBI, RTGS or BI-FAST. Each tenant instead holds a settlement account at a sharia correspondent bank (BSI is the first one to support) and sends and receives interbank transfers through it. UU 4/2023 (P2SK) is the legal basis for BPRS fund-transfer activity; whether a given tenant may offer it depends on its own OJK permission, so transfer dana is switched on per tenant.

## Design

- The settlement account is a placement with another bank (**ABA**) in the tenant's GL, one per correspondent.
- **Outgoing:** debit the customer's tabungan and credit a transfer-in-transit GL account in one posting. The instruction is then sent to the correspondent. On confirmation, the in-transit balance moves against the ABA account. On rejection or timeout, the first journal is reversed and the customer is refunded.
- **Incoming:** the correspondent's notification or statement line credits the customer's tabungan against the ABA account. Lines that cannot be matched to an account go to a suspense GL account for a person to resolve.
- **Fees** are ujrah under a wakalah akad, taken through the journal template for the transfer type.
- **Reconciliation:** each business date, ABA balances and movements are matched against the correspondent's statement; differences block that tenant's EOD until they are explained.
- Every correspondent sits behind one `CorrespondentBank` port, with one adapter per bank. BSI's actual API (host-to-host or REST, message format, rail options) is not known yet, so the adapter is written once its specification is available.
- Every outgoing instruction carries an idempotency key, so a retry after a timeout never sends money twice.
