package id.cbs.syariah.security;

import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/** Replaces Boot's JDBC transaction manager, which jOOQ also uses, with a tenant-scoped one. */
@Configuration(proxyBeanMethods = false)
class TenancyConfig {

    @Bean
    PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new TenantScopedTransactionManager(dataSource);
    }
}
