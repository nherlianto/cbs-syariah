# Rahn emas is modelled as qardh, rahn and ijarah, with ujrah by weight

Gadai emas in a sharia bank is not a loan secured by gold. It combines three akad, following DSN-MUI fatwas 25/DSN-MUI/III/2002 (rahn) and 26/DSN-MUI/III/2002 (rahn emas):

- **Qardh:** the customer receives funds and repays exactly that amount, with no return to the bank.
- **Rahn:** the customer's gold is held as collateral (marhun) until the qardh is repaid.
- **Ijarah:** the bank charges ujrah for safekeeping the gold.

## Rules the code enforces

- Ujrah is computed from the gold's weight (and caratage) and the safekeeping period, never from the qardh amount. A product that would compute ujrah as a percentage of the qardh is rejected.
- The qardh amount is capped by the taksiran (appraised value) times a maximum financing-to-value ratio set per product and approved by the DPS.
- Repayment settles qardh first, then ujrah; neither ever becomes interest or margin.
- Extension (perpanjangan) starts a new safekeeping period with new ujrah; unpaid ujrah is not capitalised into the qardh.
- On default, the gold is sold (lelang or penjualan) after notice. Proceeds settle qardh, outstanding ujrah and actual sale costs; any surplus is returned to the customer, and any shortfall remains the customer's debt.
- Ta'zir for late payment goes to dana kebajikan, as for every other akad.
- Gold items are tracked individually (description, gross and net weight, caratage, taksiran, storage location), with the same vault controls as cash.
