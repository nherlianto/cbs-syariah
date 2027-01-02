package id.cbs.syariah.customer;

import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entity data as the maps that Approval Requests and audit records hold, and back. Dates and amounts are
 * text, as in the API, so that none changes on its way through JSON.
 */
final class EntityValues {

    static final String ENTITY_OWNERS_ABOVE_25 = "entityOwnersAbove25";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> VALUES = new TypeReference<>() {};

    private EntityValues() {}

    static Map<String, Object> of(EntityData data, String homeBranchCode) {
        var values = new LinkedHashMap<String, Object>();
        values.put(CustomerValues.HOME_BRANCH_CODE, homeBranchCode);
        values.putAll(JSON.readValue(JSON.writeValueAsString(data), VALUES));
        return values;
    }

    /** What is asked for, with what the checker should know about it. */
    static Map<String, Object> asked(EntitySubmission submission, String homeBranchCode) {
        var values = of(submission.entity(), homeBranchCode);
        values.put(ENTITY_OWNERS_ABOVE_25, EntityRules.entityOwnersWithEnough(submission.entity()));
        values.put(CustomerValues.DIFFERENT_FROM, submission.differentFrom());
        return values;
    }

    /** What is not part of the data, such as the home branch, is left out. */
    static EntityData toData(Map<String, Object> values) {
        return JSON.readValue(JSON.writeValueAsString(values), EntityData.class);
    }
}
