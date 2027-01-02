package id.cbs.syariah.customer;

import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.security.StaffRole;
import id.cbs.syariah.security.StaffUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses staff without a role that handles customers before the request is bound and validated, so they
 * get 403 and never see validation details. Who may ask for a change is narrower than who may look
 * (issue #35, C3); {@link CustomerController} checks both again.
 */
class CustomerRoleInterceptor implements HandlerInterceptor {

    static final Set<StaffRole> MAKERS = Set.of(StaffRole.TELLER, StaffRole.BACKOFFICE);
    static final Set<StaffRole> READERS = Set.of(StaffRole.TELLER, StaffRole.BACKOFFICE, StaffRole.SUPERVISOR, StaffRole.HQ);

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        var reads = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())
                || request.getRequestURI().endsWith("/search");
        var allowed = reads ? READERS : MAKERS;
        if (!CurrentStaff.find().map(StaffUser::roles).map(roles -> roles.stream().anyMatch(allowed::contains)).orElse(false)) {
            throw new AccessDeniedException("This role may not do this with customers");
        }
        return true;
    }
}
