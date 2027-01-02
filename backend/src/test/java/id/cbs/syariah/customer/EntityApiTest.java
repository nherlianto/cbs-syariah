package id.cbs.syariah.customer;

import static id.cbs.syariah.customer.EntityTestData.body;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** As {@link CustomerApiTest}, with the API for entities. */
abstract class EntityApiTest extends CustomerApiTest {

    ResultActions registerEntity(String token, String body) throws Exception {
        return mvc.perform(post("/api/customers/entities").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions changeEntity(String token, String cifNumber, String body) throws Exception {
        return mvc.perform(put("/api/customers/entities/{cif}", cifNumber).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Registers an entity in branch 002 of tenant A, approved; returns the request's id. */
    long registeredEntity(Map<String, Object> entity) throws Exception {
        long id = id(registerEntity(TELLER, body(entity)));
        act(HQ, id, "approve").andExpect(status().isOk());
        return id;
    }

    /** Changes an entity of branch 002 of tenant A, approved; returns the request's id. */
    long changedEntity(String cifNumber, Map<String, Object> entity) throws Exception {
        long id = id(changeEntity(TELLER, cifNumber, body(entity)));
        act(HQ, id, "approve").andExpect(status().isOk());
        return id;
    }
}
