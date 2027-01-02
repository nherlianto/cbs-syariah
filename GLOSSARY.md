# CBS Syariah

Multi-tenant core banking system for Indonesian sharia rural banks (BPRS): customer records, sharia savings and time deposits, murabahah financing, and the general ledger they post to, under OJK supervision and DSN-MUI fatwas.

## Language

### Institutions and governance

**BPRS** (Bank Pembiayaan Rakyat Syariah):
An OJK-licensed sharia rural bank; may take savings and time deposits and extend financing, but offers no current accounts (giro) and no foreign exchange.
_Avoid_: rural bank, BPR

**Tenant**:
One BPRS served by the shared deployment; all its data, configuration, business date and DPS approvals are separate from every other tenant's.
_Avoid_: client, customer (a customer is a CIF), organisation

**Platform Operator**:
The staff role that onboards tenants and runs the shared platform; it never reads customer data.
_Avoid_: super admin, root

**OJK** (Otoritas Jasa Keuangan):
The Indonesian financial services authority that licenses and supervises the bank and receives its regulatory reports.
_Avoid_: regulator, central bank

**DSN-MUI** (Dewan Syariah Nasional – Majelis Ulama Indonesia):
The national sharia council whose fatwas define what each sharia contract permits.

**Fatwa**:
A DSN-MUI ruling, cited by number, that a product or rule relies on for its sharia validity.

**DPS** (Dewan Pengawas Syariah):
The bank's own sharia supervisory board, which must approve each product and each sharia-relevant parameter change before it takes effect.
_Avoid_: sharia board, compliance

**Dana Kebajikan**:
A fund held apart from the bank's income that receives non-halal or charitable inflows (such as ta'zir) and is disbursed for social purposes.
_Avoid_: charity account, penalty income

### Contracts

**Akad**:
The sharia contract underlying a product or transaction; every account is bound to exactly one akad type.
_Avoid_: agreement, product type

**Wadiah**:
A safekeeping akad: the customer entrusts funds that the bank guarantees and may use, with any return given only as an unpromised bonus.
_Avoid_: current account, demand deposit

**Mudharabah**:
A profit-sharing akad in which the customer supplies capital, the bank manages it, and returns are split by nisbah; the customer bears capital loss not caused by bank negligence.
_Avoid_: interest-bearing deposit

**Murabahah**:
A sale akad in which the bank buys an asset and sells it to the customer at cost plus a margin disclosed upfront, payable in instalments.
_Avoid_: loan, credit

**Wakalah**:
An agency akad by which the bank authorises the customer to buy the murabahah asset on the bank's behalf before the murabahah itself is concluded.

**Urbun**:
A down payment by the customer toward a murabahah, recorded before the murabahah contract.
_Avoid_: deposit, DP

**Muqasah**:
A discretionary discount on the remaining margin, granted by the bank when a murabahah is settled early.
_Avoid_: early-repayment rebate, interest refund

**Ta'zir**:
A late-payment charge imposed on a capable but delinquent customer to instil discipline; it always goes to dana kebajikan, never to income.
_Avoid_: penalty interest, late fee income

**Ta'widh**:
Compensation for an actual, provable loss caused by late payment; out of scope for the MVP.

### Funding

**Funding** (Penghimpunan Dana):
Third-party funds placed with the bank: tabungan wadiah, tabungan mudharabah, and deposito mudharabah.
_Avoid_: deposits (ambiguous with deposito), liabilities

**Tabungan**:
A savings account withdrawable at any time, under either wadiah or mudharabah.
_Avoid_: savings account, current account

**Product Version**:
The terms of a product from one DPS approval until the next; an account keeps the version it was opened under.
_Avoid_: product update, product revision

**Movement** (Mutasi):
One change of a tabungan's balance, made by one journal; never changed afterwards, and corrected only by the movement of a reversal.
_Avoid_: transaction (overloaded), mutation

**Deposito**:
A mudharabah time deposit with a fixed tenor (1, 3, 6 or 12 months), optionally rolled over at maturity.
_Avoid_: time deposit, fixed deposit, term deposit

**Nisbah**:
The agreed ratio by which a mudharabah's revenue is split between customer and bank (e.g. 40:60); a deposito keeps the nisbah in force at its placement.
_Avoid_: rate, interest rate, yield

**Bagi Hasil**:
The customer's share of revenue credited to a mudharabah account, computed from the pool's revenue, the account's average daily balance, and its nisbah.
_Avoid_: interest, return, profit (alone)

**Revenue Sharing**:
The bagi hasil basis this bank uses: the split is applied to gross financing revenue, before operating costs.
_Avoid_: profit sharing, profit-and-loss sharing (a different basis)

**Bonus Wadiah**:
A discretionary gift credited to wadiah accounts, decided by management after the period ends and never promised beforehand.
_Avoid_: interest, wadiah rate

**PPh Final** (Pajak Penghasilan Final):
Final income tax withheld from bagi hasil and bonus wadiah on balances above the threshold set by tax regulation.
_Avoid_: withholding tax, WHT

### Financing

**Financing** (Pembiayaan):
Funds the bank provides to a customer under a financing akad; in the MVP, murabahah only.
_Avoid_: loan, credit, lending

**Asset Cost** (Pokok):
The portion of a murabahah receivable that repays what the bank paid for the asset.
_Avoid_: principal, loan amount

**Margin**:
The bank's agreed markup in a murabahah, fixed at contract and recognised as income over the instalments.
_Avoid_: interest, profit rate

**Deferred Margin** (Margin Murabahah Tangguhan):
Margin contracted but not yet recognised as income.
_Avoid_: unearned interest

**Kolektibilitas**:
The OJK asset-quality class of a financing, from 1 Lancar to 5 Macet, driven by days past due.
_Avoid_: NPL status, loan grade, bucket

**Performing**:
A financing at kolektibilitas 1 or 2; its margin is recognised on schedule. At 3 to 5 it is **non-performing** and margin is recognised only when paid.

**PPAP** (Penyisihan Penghapusan Aset Produktif):
The provision the bank must set aside against financing, at OJK rates per kolektibilitas.
_Avoid_: loan loss provision, CKPN, impairment

**Rahn Emas** (Gadai Emas):
Gold-backed financing made of three akad: a qardh to the customer, the customer's gold held as rahn collateral, and ijarah ujrah for its safekeeping (ADR 0010).
_Avoid_: pawn loan, gold loan, interest

**Qardh**:
A benevolent loan repaid at exactly the amount received, with no return to the bank.
_Avoid_: loan (alone), interest-free loan

**Ujrah**:
A fee for a service under an ijarah or wakalah akad; in rahn emas it is set by the gold's weight and the safekeeping period, never by the qardh amount.
_Avoid_: interest, rental rate, margin

**Marhun**:
The gold item held as collateral in a rahn emas, recorded individually with weight, caratage and taksiran.
_Avoid_: pawned item, security

**Taksiran**:
The appraised value of a marhun, which caps the qardh that can be given against it.
_Avoid_: valuation (alone), LTV base

**Lelang**:
The sale of a marhun after default; proceeds settle qardh, ujrah and sale costs, and any surplus goes back to the customer.
_Avoid_: foreclosure, auction (alone)

### Ledger and time

**Journal**:
A balanced set of debit and credit lines recording one business event; once posted it is never changed.
_Avoid_: transaction (overloaded), voucher

**Reversal**:
A new journal that exactly offsets an earlier one; the only way to correct a posted journal.
_Avoid_: void, delete, edit

**Transaction Type**:
A kind of business event that moves money, such as a cash deposit to a tabungan; together with the product it selects the journal template.
_Avoid_: transaction code, event type

**Journal Template**:
The configured rule for which GL accounts a given transaction type debits and credits.

**Chart of Accounts** (COA):
The bank's GL account structure, following PAPSI and the OJK BPRS reporting format.

**Subledger**:
A product's record of the balance of each of its customer accounts, kept by that product's module; its total must equal the product's control account.
_Avoid_: sub-account, account master

**Control Account**:
The GL account that carries the total of one product's subledger, such as all tabungan wadiah balances.
_Avoid_: summary account, mirror account

**PAPSI** (Pedoman Akuntansi Perbankan Syariah Indonesia):
The Indonesian sharia banking accounting guideline that the COA and accounting treatments follow.

**Business Date**:
The bank's accounting date, which advances only when EOD completes; distinct from the wall-clock date.
_Avoid_: system date, today

**EOD** (End of Day):
The batch that closes a business date (accruals, kolektibilitas, maturities, distributions) and opens the next.
_Avoid_: closing, night batch

**Snapshot**:
The balance of every GL account in every branch at the end of a business date, written by EOD and never changed once that date is closed.
_Avoid_: balance history, closing balance table

**System Actor**:
A process that acts for a tenant with no staff member, such as EOD, and is named in the audit log and in journals in place of one.
_Avoid_: system user, batch user

### Customers

**CIF** (Customer Information File):
The single record of a customer, individual or entity, to which all their accounts belong.
_Avoid_: client, user, account holder

**Home Branch**:
The branch a CIF belongs to, fixed when it is registered; only its staff and HQ see the customer's data.
_Avoid_: owner branch, opening branch

**NIK** (Nomor Induk Kependudukan):
The national identity number; unique per individual CIF.

**Entity** (Badan Usaha):
A customer that is an organisation with its own legal form, such as a PT, CV, koperasi or yayasan; a usaha dagang is not one, because its owner registers as an individual.
_Avoid_: company, corporate, organisation

**Beneficial Owner** (Pemilik Manfaat):
The person who in the end owns, controls or benefits from an entity; always a person, never another entity.
_Avoid_: shareholder (an owner of any share, however small), ultimate owner

**Representative** (Wakil):
A person who may act for an entity towards the bank, by position or by power of attorney.
_Avoid_: agent, signatory

**NPWP** (Nomor Pokok Wajib Pajak):
The 16-digit tax number; unique per entity CIF.

**NIB** (Nomor Induk Berusaha):
The business identification number that serves as an entity's basic business licence.

**DTTOT** (Daftar Terduga Teroris dan Organisasi Teroris):
The official list of designated terrorists and terrorist organisations that every CIF is screened against.
_Avoid_: blacklist, sanctions list

**Risk Level**:
How likely a customer is to expose the bank to money laundering or terrorism financing: low, medium or high. Every level a customer has had is kept, and HQ approves each customer at high.
_Avoid_: risk score, rating, kolektibilitas (that grades a financing)

**PEP** (Politically Exposed Person):
A person with a prominent public function, as POJK 8/2023 defines it. A PEP, their family members and close associates are always high risk.
_Avoid_: VIP, public figure

### Operations

**Branch** (Kantor):
An office of the bank, identified by a branch code (e.g. 001); staff and their data belong to one branch.
_Avoid_: outlet, site

**Staff Member**:
A bank employee recorded in the staff directory, identified by the same username they log in with; managed by HQ, with login and roles held in Keycloak.
_Avoid_: user (alone), employee, operator

**Vault** (Khasanah):
A branch's cash store, held as its own GL account.

**Till** (Kas Teller):
The cash a single teller holds during a session, drawn from and returned to the vault.
_Avoid_: drawer, cash box

**Correspondent Bank** (Bank Koresponden):
The sharia bank where a tenant holds its settlement account and through which it sends and receives interbank transfers; BSI is the first supported.
_Avoid_: partner bank, clearing bank

**ABA** (Antar Bank Aktiva):
A tenant's placement with another bank, including its settlement account at the correspondent bank.
_Avoid_: nostro (for a BPRS), due from banks

**Transfer Dana**:
An interbank transfer to or from a customer's tabungan, routed through the tenant's correspondent bank (ADR 0009).
_Avoid_: remittance, wire, SKN/RTGS (the BPRS is not a direct participant)

**RAK** (Rekening Antar Kantor):
The inter-branch account through which funds and cash move between branches.
_Avoid_: inter-office account, IBT

**Maker-Checker**:
The rule that a sensitive action entered by one staff member (the maker) takes effect only after a second, authorised staff member (the checker) approves it.
_Avoid_: dual control, four-eyes

**Approval Request**:
A sensitive action entered by a maker and waiting for a checker; it is Pending until a checker approves it or rejects it with a reason, the maker withdraws it, or it expires after a set number of business days.
_Avoid_: pending change, ticket, approval (alone)

**Audit Log**:
The append-only record of every action a staff member or System Actor takes, views and listings included, each with tenant, who acted, branch (none for a System Actor), business date, timestamp, subject, before and after values, and the Approval Request that applied it, if any.
_Avoid_: activity log, history, trail (alone)

### Reporting

**SLIK** (Sistem Layanan Informasi Keuangan):
OJK's credit information system, to which the bank reports every financing monthly.
_Avoid_: credit bureau, BI checking
