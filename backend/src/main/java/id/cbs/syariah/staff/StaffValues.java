package id.cbs.syariah.staff;

import java.util.LinkedHashMap;
import java.util.Map;

/** Staff directory values as the maps that audit records and Approval Requests hold, and back. They hold no secrets. */
final class StaffValues {

    private StaffValues() {}

    /** Every field of the entry. */
    static Map<String, Object> of(StaffMember member) {
        var values = new LinkedHashMap<String, Object>();
        values.put("id", member.id());
        values.put("username", member.username());
        values.put("fullName", member.fullName());
        values.put("email", member.email());
        values.put("branchCode", member.branchCode());
        values.put("status", member.status().name());
        return values;
    }

    static Map<String, Object> of(NewStaffMember member) {
        var values = new LinkedHashMap<String, Object>();
        values.put("username", member.username());
        values.put("fullName", member.fullName());
        values.put("email", member.email());
        values.put("branchCode", member.branchCode());
        return values;
    }

    static StaffMember toStaffMember(Map<String, Object> values) {
        return new StaffMember(((Number) values.get("id")).longValue(), text(values, "username"), text(values, "fullName"),
                text(values, "email"), text(values, "branchCode"), StaffStatus.valueOf(text(values, "status")));
    }

    static NewStaffMember toNewStaffMember(Map<String, Object> values) {
        return new NewStaffMember(text(values, "username"), text(values, "fullName"), text(values, "email"),
                text(values, "branchCode"));
    }

    /** What an update asks to change, out of the whole entry it asks for. */
    static StaffMemberChanges toChanges(Map<String, Object> values) {
        return new StaffMemberChanges(text(values, "username"), text(values, "fullName"), text(values, "email"),
                text(values, "branchCode"));
    }

    private static String text(Map<String, Object> values, String key) {
        return (String) values.get(key);
    }
}
