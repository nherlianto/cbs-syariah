package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.CustomerTestData.JSON;
import static id.cbs.syariah.customer.CustomerTestData.address;
import static id.cbs.syariah.customer.CustomerTestData.nik;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Invented entities, as request bodies. */
final class EntityTestData {

    /** The NIKs of the people of every {@link #entity}. */
    static final String DIRECTOR = nik(7001);
    static final String COMMISSIONER = nik(7002);

    private EntityTestData() {}

    static String npwp(int sequence) {
        return "000000000000%04d".formatted(sequence);
    }

    /**
     * A complete, valid, low-risk PT: a director who owns 80%, represents it and is its beneficial owner,
     * and a commissioner who owns 20%. Different sequences give different NPWPs, names and licences.
     */
    static Map<String, Object> entity(int sequence) {
        var e = new LinkedHashMap<String, Object>();
        e.put("name", "Usaha Uji " + sequence);
        e.put("legalForm", "PT");
        e.put("npwp", npwp(sequence));
        e.put("establishedIn", "Kota Uji");
        e.put("establishedOn", "2010-05-04");
        e.put("deedNumber", "12");
        e.put("deedDate", "2010-05-03");
        e.put("amendmentNumber", "34");
        e.put("amendmentDate", "2015-06-07");
        e.put("registrationNumber", "AHU-UJI-1");
        e.put("licences", List.of(licence("IZIN-" + sequence)));
        e.put("lineOfBusiness", "Perdagangan");
        e.put("activities", "Menjual bahan pokok");
        e.put("address", address("Jalan Usaha 1"));
        e.put("businessAddress", address("Jalan Gudang 2"));
        e.put("phone", "0210000000");
        e.put("email", "usaha@contoh.test");
        e.put("sourceOfFunds", "OTHER");
        e.put("sourceOfFundsOther", "Sewa gedung");
        e.put("purpose", "OTHER");
        e.put("purposeOther", "Gaji karyawan");
        e.put("owners", List.of(owner("PERSON", DIRECTOR, "80.00"), owner("PERSON", COMMISSIONER, "20.00")));
        e.put("ownersStatedOn", "2020-01-01");
        e.put("people", List.of(director(), commissioner()));
        e.put("riskLevel", "LOW");
        e.put("riskReason", "Usaha lama");
        return e;
    }

    static Map<String, Object> licence(String number) {
        return map("type", "OTHER", "typeOther", "Izin usaha", "number", number, "issuedOn", "2011-01-01");
    }

    static Map<String, Object> owner(String type, String identityNumber, String percentage) {
        return map("type", type, "name", "Pemilik " + identityNumber.substring(12), "identityNumber", identityNumber, "percentage", percentage);
    }

    static Map<String, Object> director() {
        return map("fullName", "Direktur Uji", "nik", DIRECTOR, "birthDate", "1985-03-02", "pepStatus", "NONE",
                "management", map("position", "Direktur Utama"),
                "representative", map("basis", "POSITION", "powerNumber", null, "powerDate", null, "mobileNumber", "080000000002"),
                "beneficialOwner", beneficialOwner());
    }

    static Map<String, Object> commissioner() {
        return map("fullName", "Komisaris Uji", "nik", COMMISSIONER, "birthDate", "1985-03-02", "pepStatus", "NONE",
                "management", map("position", "Komisaris"), "representative", null, "beneficialOwner", null);
    }

    static Map<String, Object> beneficialOwner() {
        return map("basis", "OWNERSHIP", "description", "Pemegang saham utama", "riskLevel", "LOW", "alias", "Alias Uji",
                "birthPlace", "Kota Uji", "gender", "MALE", "maritalStatus", "MARRIED", "address", address("Jalan Uji 1"),
                "currentAddress", address("Jalan Lain 2"), "occupation", "Direktur",
                "employer", map("name", "Usaha Uji", "address", "Jalan Usaha 1", "phone", "0210000000"),
                "sourceOfFunds", "OTHER", "sourceOfFundsOther", "Dividen", "yearlyIncome", "120000000.50");
    }

    static Map<String, Object> map(Object... entries) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return map;
    }

    /**
     * A copy with one value changed, at a path such as {@code people[0].management.position}. {@code null}
     * sets it to null.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> at(Map<String, Object> entity, String path, Object value) {
        var copy = (Map<String, Object>) copyOf(entity);
        var steps = path.replace("[", ".").replace("]", "").split("\\.");
        Object place = copy;
        for (int i = 0; i < steps.length - 1; i++) {
            place = place instanceof List<?> list ? list.get(Integer.parseInt(steps[i])) : ((Map<String, Object>) place).get(steps[i]);
        }
        var last = steps[steps.length - 1];
        if (place instanceof List<?> list) {
            ((List<Object>) list).set(Integer.parseInt(last), value);
        } else {
            ((Map<String, Object>) place).put(last, value);
        }
        return copy;
    }

    private static Object copyOf(Object value) {
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            map.forEach((key, inner) -> copy.put((String) key, copyOf(inner)));
            return copy;
        }
        if (value instanceof List<?> list) {
            var copy = new ArrayList<>();
            list.forEach(inner -> copy.add(copyOf(inner)));
            return copy;
        }
        return value;
    }

    /** Several changes, as path and value in turn. */
    static Map<String, Object> changing(Map<String, Object> entity, Object... changes) {
        for (int i = 0; i < changes.length; i += 2) {
            entity = at(entity, (String) changes[i], changes[i + 1]);
        }
        return entity;
    }

    static String body(Map<String, Object> entity, String... differentFrom) {
        return JSON.writeValueAsString(Map.of("entity", entity, "differentFrom", differentFrom));
    }

    static EntityData data(Map<String, Object> entity) {
        return JSON.convertValue(entity, EntityData.class);
    }
}
