package id.cbs.syariah.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What a maker sends to register or change an entity.
 *
 * @param differentFrom CIF numbers of possible duplicates that the maker says are other entities
 */
record EntitySubmission(
        @NotNull @Valid EntityData entity,
        @Size(max = 100) List<@NotNull @Pattern(regexp = Customer.CIF_NUMBER, message = Customer.CIF_NUMBER_MESSAGE) String> differentFrom) {

    EntitySubmission {
        // Nulls are kept for validation to report.
        differentFrom = differentFrom == null ? List.of() : differentFrom.stream().distinct().toList();
    }
}
