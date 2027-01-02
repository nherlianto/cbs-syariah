package id.cbs.syariah.customer;

/** What kind of organisation an entity is (issue #42, C1). */
enum LegalForm {
    PT(true, true),
    PT_PERORANGAN(true, true),
    CV(true, false),
    FIRMA(true, false),
    KOPERASI(false, true),
    YAYASAN(false, true),
    PERKUMPULAN(false, true);

    private final boolean listsOwners;
    private final boolean needsRegistration;

    LegalForm(boolean listsOwners, boolean needsRegistration) {
        this.listsOwners = listsOwners;
        this.needsRegistration = needsRegistration;
    }

    /** Whether it has owners with a percentage. */
    boolean listsOwners() {
        return listsOwners;
    }

    /** Whether the Ministry of Law must have registered it. */
    boolean needsRegistration() {
        return needsRegistration;
    }
}
