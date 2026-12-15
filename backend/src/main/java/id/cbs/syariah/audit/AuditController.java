package id.cbs.syariah.audit;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HQ reads its tenant's audit log. There is deliberately no endpoint to change or remove a record.
 * {@link HqOnlyAuditInterceptor} enforces the role before the parameters are bound and validated;
 * {@code @PreAuthorize} stays as a second check.
 */
@RestController
@RequestMapping("/api/audit")
@PreAuthorize("hasRole('HQ')")
class AuditController {

    private final AuditLog auditLog;

    AuditController(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    /**
     * Records newest first, optionally for one subject and within a business date range
     * ({@code from} and {@code to} inclusive, ISO dates).
     */
    @GetMapping
    AuditPage list(
            @RequestParam(required = false) String subjectType,
            @RequestParam(required = false) String subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(AuditLog.MAX_PAGE_SIZE) int size,
            @AuthenticationPrincipal StaffUser staff) {
        return auditLog.list(new AuditQuery(blankToNull(subjectType), blankToNull(subjectId), from, to), page, size, staff);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
