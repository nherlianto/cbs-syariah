package id.cbs.syariah.approval;

import id.cbs.syariah.security.StaffUser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The registered handlers by kind. Two for one kind stop the application from starting. */
@Component
class ApprovalHandlers {

    private final Map<String, ApprovalHandler> byKind;

    ApprovalHandlers(List<ApprovalHandler> handlers) {
        var map = new HashMap<String, ApprovalHandler>();
        for (var handler : handlers) {
            if (map.put(handler.kind(), handler) != null) {
                throw new IllegalStateException("Two approval handlers for the kind " + handler.kind());
            }
        }
        this.byKind = Map.copyOf(map);
    }

    ApprovalHandler require(String kind) {
        var handler = byKind.get(kind);
        if (handler == null) {
            throw new IllegalStateException("No approval handler for the kind " + kind);
        }
        return handler;
    }

    /** The kinds this staff member may check. */
    List<String> checkableBy(StaffUser staff) {
        return byKind.values().stream().filter(h -> h.mayCheck(staff)).map(ApprovalHandler::kind).sorted().toList();
    }
}
