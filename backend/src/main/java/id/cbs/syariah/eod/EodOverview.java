package id.cbs.syariah.eod;

import java.time.LocalDate;

/** @param latestRun {@code null} when the tenant has had none */
record EodOverview(LocalDate businessDate, EodRun latestRun) {}
