package id.cbs.syariah.deposit;

import id.cbs.syariah.shared.Money;

/** The terms of a tabungan wadiah product from one DPS approval until the next. */
record ProductVersion(String code, int version, String name, Money minimumFirstDeposit, Money minimumBalance, long dpsApprovalId) {}
