package id.cbs.syariah.deposit;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * What a maker sends to ask for an account.
 *
 * @param akadConfirmed {@code true} when the customer has signed the wadiah akad and was told that a bonus is voluntary
 *     and not promised. An {@code Object}, because a {@code Boolean} would also accept the number 1
 */
record OpeningSubmission(
        @NotNull @Pattern(regexp = CIF_NUMBER, message = CIF_NUMBER_MESSAGE) String cifNumber,
        @NotNull @Pattern(regexp = ProductSubmission.CODE, message = ProductSubmission.CODE_MESSAGE) String productCode,
        Object akadConfirmed) {

    static final String CIF_NUMBER = "[0-9]{10}";
    static final String CIF_NUMBER_MESSAGE = "must be 10 digits";
}
