package id.cbs.syariah.deposit;

import id.cbs.syariah.shariagovernance.DpsApproval;

/** A product version as staff see it. Amounts are text, so that a screen loses no digit. */
record ProductView(String code, int version, String name, String akad, String minimumFirstDeposit, String minimumBalance, String fatwa) {

    static ProductView of(ProductVersion product, DpsApproval approval) {
        return new ProductView(product.code(), product.version(), product.name(), "WADIAH",
                product.minimumFirstDeposit().amount().toPlainString(), product.minimumBalance().amount().toPlainString(), approval.fatwa());
    }
}
