package id.cbs.syariah.customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Rules on an entity's data that involve more than one field or the business date (issue #42, R3 to R9, R14, R15). */
final class EntityRules {

    private static final LocalDate EARLIEST_DATE = LocalDate.of(1800, 1, 1);
    private static final BigDecimal OWNS_ENOUGH_ABOVE = new BigDecimal("25");
    private static final BigDecimal LEAST_TOTAL = new BigDecimal("99.90");
    private static final BigDecimal GREATEST_TOTAL = new BigDecimal("100.10");

    private EntityRules() {}

    /** The broken rules, as field to message; empty when there are none. The data has passed its field constraints. */
    static Map<String, String> violations(EntityData data, LocalDate businessDate) {
        var errors = new LinkedHashMap<String, String>();
        identity(errors, data, businessDate);
        owners(errors, data);
        people(errors, data, businessDate);
        beneficialOwners(errors, data);
        riskLevel(errors, data);
        return errors;
    }

    private static void identity(Map<String, String> errors, EntityData data, LocalDate businessDate) {
        hasLetterOrDigit(errors, "name", data.name());
        past(errors, "establishedOn", data.establishedOn(), businessDate);
        past(errors, "deedDate", data.deedDate(), businessDate);
        past(errors, "amendmentDate", data.amendmentDate(), businessDate);
        past(errors, "ownersStatedOn", data.ownersStatedOn(), businessDate);
        if (data.amendmentNumber() == null && data.amendmentDate() != null) {
            errors.put("amendmentNumber", "is required with a date");
        } else if (data.amendmentNumber() != null && data.amendmentDate() == null) {
            errors.put("amendmentDate", "is required with a number");
        }
        if (data.registrationNumber() == null && data.legalForm().needsRegistration()) {
            errors.put("registrationNumber", "is required for this legal form");
        }
        for (int i = 0; i < data.licences().size(); i++) {
            var licence = data.licences().get(i);
            var place = "licences[" + i + "].";
            CustomerRules.describedExactlyWhenOther(errors, place + "typeOther", licence.type() == LicenceType.OTHER, licence.typeOther());
            hasLetterOrDigit(errors, place + "number", licence.number());
            past(errors, place + "issuedOn", licence.issuedOn(), businessDate);
        }
        CustomerRules.describedExactlyWhenOther(errors, "sourceOfFundsOther", data.sourceOfFunds() == EntitySourceOfFunds.OTHER,
                data.sourceOfFundsOther());
        CustomerRules.describedExactlyWhenOther(errors, "purposeOther", data.purpose() == Purpose.OTHER, data.purposeOther());
    }

    private static void owners(Map<String, String> errors, EntityData data) {
        if (!data.legalForm().listsOwners()) {
            if (!data.owners().isEmpty()) {
                errors.put("owners", "are not listed for this legal form");
            }
            return;
        }
        var total = data.owners().stream().map(Owner::percentage).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(LEAST_TOTAL) < 0 || total.compareTo(GREATEST_TOTAL) > 0) {
            errors.put("owners", "must add up to 100%");
        }
        var beneficialOwners = data.people().stream().filter(p -> p.beneficialOwner() != null).map(Person::nik)
                .collect(Collectors.toSet());
        var seen = new HashSet<String>();
        for (int i = 0; i < data.owners().size(); i++) {
            var owner = data.owners().get(i);
            // Two small shares of one owner would hide a large one, also when one of them is listed as another type.
            if (!seen.add(owner.identityNumber())) {
                errors.put("owners[" + i + "].identityNumber", "is listed twice");
            } else if (isPersonWithEnough(owner) && !beneficialOwners.contains(owner.identityNumber())) {
                errors.put("owners[" + i + "].percentage", "is more than 25%, so this person must be a beneficial owner");
            }
        }
    }

    private static boolean isPersonWithEnough(Owner owner) {
        return owner.type() == OwnerType.PERSON && ownsEnough(owner);
    }

    private static boolean ownsEnough(Owner owner) {
        return owner.percentage().compareTo(OWNS_ENOUGH_ABOVE) > 0;
    }

    private static void people(Map<String, String> errors, EntityData data, LocalDate businessDate) {
        var seen = new HashSet<String>();
        for (int i = 0; i < data.people().size(); i++) {
            var person = data.people().get(i);
            var place = "people[" + i + "].";
            if (!person.hasRole()) {
                errors.put("people[" + i + "]", "must have a role");
            }
            if (!seen.add(person.nik())) {
                errors.put(place + "nik", "is listed twice");
            }
            var actsForEntity = person.management() != null || person.representative() != null;
            if (!CustomerRules.isPossibleBirthDate(person.birthDate(), businessDate)) {
                errors.put(place + "birthDate", "must be between 1900-01-01 and the business date");
            } else if (actsForEntity && CustomerRules.isTooYoung(person.birthDate(), businessDate)) {
                errors.put(place + "birthDate", "must be " + CustomerRules.MINIMUM_AGE + " or older");
            }
            if (person.representative() != null) {
                representative(errors, place + "representative.", person, businessDate);
            }
        }
        if (data.people().stream().allMatch(p -> p.management() == null)) {
            errors.put("people", "must include a member of management");
        } else if (data.people().stream().allMatch(p -> p.representative() == null)) {
            errors.put("people", "must include a representative");
        } else if (data.people().stream().allMatch(p -> p.beneficialOwner() == null)) {
            errors.put("people", "must include a beneficial owner");
        }
    }

    private static void representative(Map<String, String> errors, String place, Person person, LocalDate businessDate) {
        var representative = person.representative();
        if (representative.basis() == AuthorityBasis.POSITION) {
            if (person.management() == null) {
                errors.put(place + "basis", "POSITION is only for a member of management");
            }
            if (representative.powerNumber() != null) {
                errors.put(place + "powerNumber", "is only for POWER_OF_ATTORNEY");
            }
            if (representative.powerDate() != null) {
                errors.put(place + "powerDate", "is only for POWER_OF_ATTORNEY");
            }
            return;
        }
        if (representative.powerNumber() == null) {
            errors.put(place + "powerNumber", "is required with POWER_OF_ATTORNEY");
        }
        if (representative.powerDate() == null) {
            errors.put(place + "powerDate", "is required with POWER_OF_ATTORNEY");
        }
        past(errors, place + "powerDate", representative.powerDate(), businessDate);
    }

    private static void beneficialOwners(Map<String, String> errors, EntityData data) {
        var someoneQualifies = data.owners().stream().anyMatch(EntityRules::isPersonWithEnough)
                || data.people().stream().map(Person::beneficialOwner)
                        .anyMatch(owner -> owner != null && owner.basis() != OwnershipBasis.POSITION);
        for (int i = 0; i < data.people().size(); i++) {
            var person = data.people().get(i);
            var owner = person.beneficialOwner();
            if (owner == null) {
                continue;
            }
            var place = "people[" + i + "].beneficialOwner.";
            if (owner.basis() == OwnershipBasis.POSITION && person.management() == null) {
                errors.put(place + "basis", "POSITION is only for a member of management");
            } else if (owner.basis() == OwnershipBasis.POSITION && someoneQualifies) {
                errors.put(place + "basis", "POSITION is only when nobody qualifies by ownership or control");
            }
            if (owner.basis() == OwnershipBasis.CONTROL && owner.description() == null) {
                errors.put(place + "description", "is required with CONTROL");
            }
            CustomerRules.describedExactlyWhenOther(errors, place + "sourceOfFundsOther", owner.sourceOfFunds() == SourceOfFunds.OTHER,
                    owner.sourceOfFundsOther());
            if (person.pepStatus() != PepStatus.NONE && owner.riskLevel() != RiskLevel.HIGH) {
                errors.put(place + "riskLevel", "must be HIGH for a politically exposed person, their family or associates");
            }
        }
    }

    private static void riskLevel(Map<String, String> errors, EntityData data) {
        if (data.riskLevel() != RiskLevel.HIGH && data.strongestPepStatus() != PepStatus.NONE) {
            errors.put("riskLevel", "must be HIGH when a politically exposed person, their family or associate is recorded");
        } else if (data.people().stream().map(Person::beneficialOwner)
                .anyMatch(owner -> owner != null && owner.riskLevel().compareTo(data.riskLevel()) > 0)) {
            errors.put("riskLevel", "must not be lower than a beneficial owner's");
        }
    }

    /** Something to compare by when looking for possible duplicates, which ignore the rest. */
    private static void hasLetterOrDigit(Map<String, String> errors, String field, String value) {
        if (value.chars().noneMatch(Character::isLetterOrDigit)) {
            errors.put(field, "must contain a letter or digit");
        }
    }

    private static void past(Map<String, String> errors, String field, LocalDate date, LocalDate businessDate) {
        if (date != null && (date.isBefore(EARLIEST_DATE) || date.isAfter(businessDate))) {
            errors.put(field, "must be between " + EARLIEST_DATE + " and the business date");
        }
    }

    /** Names of owning entities with more than 25%: the checker should confirm who is behind them. */
    static List<String> entityOwnersWithEnough(EntityData data) {
        return data.owners().stream().filter(o -> o.type() == OwnerType.ENTITY && ownsEnough(o)).map(Owner::name).toList();
    }
}
