package id.cbs.syariah.customer;

import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Invented people, as request bodies. Their NIKs start with region code 00, which is not issued. */
final class CustomerTestData {

    static final JsonMapper JSON = JsonMapper.builder().build();

    private CustomerTestData() {}

    /** A NIK for a man born on 2 March 1985, which is the birth date of {@link #person}. */
    static String nik(int sequence) {
        return "000101020385%04d".formatted(sequence);
    }

    /**
     * A complete, valid, low-risk customer. Different sequences give different NIKs, names and mothers,
     * but the same birth date, so they are not possible duplicates of each other.
     */
    static Map<String, Object> person(int sequence) {
        var p = new LinkedHashMap<String, Object>();
        p.put("nik", nik(sequence));
        p.put("fullName", "Nasabah Uji " + sequence);
        p.put("alias", "Alias Uji");
        p.put("birthDate", "1985-03-02");
        p.put("birthPlace", "Kota Uji");
        p.put("gender", "MALE");
        p.put("maritalStatus", "MARRIED");
        p.put("nationality", "ID");
        p.put("motherMaidenName", "Ibu Uji " + sequence);
        p.put("address", address("Jalan Uji 1"));
        p.put("currentAddress", address("Jalan Lain 2"));
        p.put("mobileNumber", "080000000001");
        p.put("email", "nasabah@contoh.test");
        p.put("occupation", "Pedagang");
        p.put("employer", new LinkedHashMap<>(Map.of("name", "Toko Uji", "address", "Pasar Uji", "phone", "0210000000")));
        p.put("sourceOfFunds", "OTHER");
        p.put("sourceOfFundsOther", "Sewa rumah");
        p.put("yearlyIncome", "60000000.50");
        p.put("netWorth", "250000000");
        p.put("purpose", "OTHER");
        p.put("purposeOther", "Biaya umrah");
        p.put("actsForSelf", true);
        p.put("pepStatus", "NONE");
        p.put("riskLevel", "LOW");
        p.put("riskReason", "Usaha kecil di pasar");
        return p;
    }

    static Map<String, Object> address(String street) {
        return new LinkedHashMap<>(Map.of("street", street, "kelurahan", "Kelurahan Uji", "kecamatan", "Kecamatan Uji",
                "city", "Kota Uji", "province", "Provinsi Uji", "postalCode", "00000"));
    }

    static Map<String, Object> with(Map<String, Object> person, Object... changes) {
        var changed = new LinkedHashMap<>(person);
        for (int i = 0; i < changes.length; i += 2) {
            changed.put((String) changes[i], changes[i + 1]);
        }
        return changed;
    }

    static String body(Map<String, Object> person, String... differentFrom) {
        return JSON.writeValueAsString(Map.of("customer", person, "differentFrom", differentFrom));
    }

    static CustomerData data(Map<String, Object> person) {
        return JSON.convertValue(person, CustomerData.class);
    }
}
