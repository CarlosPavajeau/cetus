package com.cantte.cetus.domain.dian;

import java.util.Objects;

/**
 * How to fix what a DIAN rule objected to, in plain words.
 *
 * @param cause what the rule checks, as the likely cause of the rejection or notification
 * @param action what to do about it
 * @param field the request field involved, such as {@code customer.email}; null when the data is not in the request
 * @param fixIn where the data to correct lives; null when the data is only in the request or there is nothing to correct
 * @param docsUrl the rule's entry in the documentation's error catalog
 */
public record FixHint(String cause, String action, String field, FixIn fixIn, String docsUrl) {

    /** The data to correct: the issuer's, its numbering range's or the customer's. */
    public enum FixIn {
        ISSUER,
        NUMBERING,
        CUSTOMER
    }

    public FixHint {
        Objects.requireNonNull(cause);
        Objects.requireNonNull(action);
        Objects.requireNonNull(docsUrl);
    }
}
