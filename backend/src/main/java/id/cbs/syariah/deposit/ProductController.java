package id.cbs.syariah.deposit;

import id.cbs.syariah.security.StaffUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Tabungan wadiah products. HQ asks for a new one or a new version, and the DPS approves it through {@code /api/approvals}. */
@RestController
@RequestMapping(ProductController.PATH)
class ProductController {

    static final String PATH = "/api/tabungan/products";

    private final ProductRequests requests;
    private final Products products;

    ProductController(ProductRequests requests, Products products) {
        this.requests = requests;
        this.products = products;
    }

    @PostMapping
    @PreAuthorize("hasRole('HQ')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApprovalRequested request(@Valid @RequestBody ProductSubmission submission, @AuthenticationPrincipal StaffUser staff) {
        return new ApprovalRequested(requests.request(submission, staff));
    }

    /** The version in force of each product. */
    @GetMapping
    @PreAuthorize("hasAnyRole('TELLER', 'BACKOFFICE', 'SUPERVISOR', 'HQ', 'DPS')")
    List<ProductView> list() {
        return products.inForce();
    }
}
