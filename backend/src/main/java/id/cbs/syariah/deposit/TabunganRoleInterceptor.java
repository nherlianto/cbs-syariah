package id.cbs.syariah.deposit;

import static id.cbs.syariah.security.StaffRole.BACKOFFICE;
import static id.cbs.syariah.security.StaffRole.DPS;
import static id.cbs.syariah.security.StaffRole.HQ;
import static id.cbs.syariah.security.StaffRole.SUPERVISOR;
import static id.cbs.syariah.security.StaffRole.TELLER;

import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.security.StaffRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses staff without the role before the request is bound and validated, so that they get 403 and never see
 * validation details. The controllers check the roles again.
 */
class TabunganRoleInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        boolean products = handler instanceof HandlerMethod method && method.getBeanType() == ProductController.class;
        boolean reads = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
        var allowed = allowed(products, reads);
        if (!CurrentStaff.find().map(staff -> allowed.stream().anyMatch(staff::hasRole)).orElse(false)) {
            throw new AccessDeniedException("This role may not do this with tabungan");
        }
        return true;
    }

    private static Set<StaffRole> allowed(boolean products, boolean reads) {
        if (products) {
            return reads ? Set.of(TELLER, BACKOFFICE, SUPERVISOR, HQ, DPS) : Set.of(HQ);
        }
        return reads ? Set.of(TELLER, BACKOFFICE, SUPERVISOR, HQ) : Set.of(TELLER, BACKOFFICE);
    }
}
