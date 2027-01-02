package id.cbs.syariah.deposit;

import id.cbs.syariah.approval.ApprovalHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers a handler for each {@link TabunganKind}. */
@Configuration(proxyBeanMethods = false)
class TabunganConfig {

    @Bean
    static ApprovalHandler tabunganProductHandler(Products products) {
        return new TabunganApprovalHandler(TabunganKind.TABUNGAN_PRODUCT, products::activate);
    }

    @Bean
    static ApprovalHandler tabunganOpenHandler(AccountOpening opening) {
        return new TabunganApprovalHandler(TabunganKind.TABUNGAN_OPEN, opening::open);
    }

    @Bean
    static ApprovalHandler tabunganOpenHighRiskHandler(AccountOpening opening) {
        return new TabunganApprovalHandler(TabunganKind.TABUNGAN_OPEN_HIGH_RISK, opening::open);
    }
}
