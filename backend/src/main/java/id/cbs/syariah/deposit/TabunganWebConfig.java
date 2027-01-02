package id.cbs.syariah.deposit;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Apart from {@link TabunganConfig}, because tests of the web layer load every configurer, without the services. */
@Configuration(proxyBeanMethods = false)
class TabunganWebConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new TabunganRoleInterceptor()).addPathPatterns("/api/tabungan", "/api/tabungan/**");
    }
}
