package id.cbs.syariah.customer;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Apart from {@link CustomerConfig}, because tests of the web layer load every configurer, without the services. */
@Configuration(proxyBeanMethods = false)
class CustomerWebConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new CustomerRoleInterceptor()).addPathPatterns("/api/customers", "/api/customers/**");
    }
}
