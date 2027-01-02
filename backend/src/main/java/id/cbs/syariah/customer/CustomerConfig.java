package id.cbs.syariah.customer;

import id.cbs.syariah.approval.ApprovalHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class CustomerConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new CustomerRoleInterceptor()).addPathPatterns("/api/customers", "/api/customers/**");
    }

    @Bean
    static ApprovalHandler customerCreateHandler(CustomerRegister register) {
        return new CustomerApprovalHandler(CustomerKind.CUSTOMER_CREATE, register);
    }

    @Bean
    static ApprovalHandler customerCreateHighRiskHandler(CustomerRegister register) {
        return new CustomerApprovalHandler(CustomerKind.CUSTOMER_CREATE_HIGH_RISK, register);
    }

    @Bean
    static ApprovalHandler customerUpdateHandler(CustomerRegister register) {
        return new CustomerApprovalHandler(CustomerKind.CUSTOMER_UPDATE, register);
    }

    @Bean
    static ApprovalHandler customerUpdateHighRiskHandler(CustomerRegister register) {
        return new CustomerApprovalHandler(CustomerKind.CUSTOMER_UPDATE_HIGH_RISK, register);
    }
}
