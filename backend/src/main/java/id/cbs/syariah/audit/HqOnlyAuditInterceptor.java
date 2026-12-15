package id.cbs.syariah.audit;

import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.security.StaffRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses staff without the HQ role before the request parameters are bound and validated, so a
 * non-HQ caller gets 403 and never sees validation details.
 */
class HqOnlyAuditInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!CurrentStaff.find().map(staff -> staff.hasRole(StaffRole.HQ)).orElse(false)) {
            throw new AccessDeniedException("HQ role required");
        }
        return true;
    }

    @Configuration
    static class Registration implements WebMvcConfigurer {

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(new HqOnlyAuditInterceptor()).addPathPatterns("/api/audit", "/api/audit/**");
        }
    }
}
