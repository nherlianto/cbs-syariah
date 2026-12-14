package id.cbs.syariah.staff;

import id.cbs.syariah.security.CurrentStaff;
import id.cbs.syariah.security.StaffRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses staff without the HQ role before the request body or parameters are bound and
 * validated, so a non-HQ caller gets 403 and never sees validation details.
 */
class HqOnlyInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!CurrentStaff.find().map(staff -> staff.hasRole(StaffRole.HQ)).orElse(false)) {
            throw new AccessDeniedException("HQ role required");
        }
        return true;
    }
}
