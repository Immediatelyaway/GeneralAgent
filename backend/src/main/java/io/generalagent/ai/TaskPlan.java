package io.generalagent.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

/** Codex plan_tool wire shape. Only execution receipts can produce completed steps. */
final class TaskPlan {
    private TaskPlan() {}

    static ArrayNode start(ObjectNode state,String current,List<String> next) {
        JsonNode previous=state.path("plan");
        var plan=state.putArray("plan");
        for (var step:previous) if ("completed".equals(step.path("status").asText())) plan.add(step);
        add(plan,current,"in_progress");
        next.forEach(label->add(plan,label,"pending"));
        return plan;
    }

    private static void add(ArrayNode plan,String label,String status) {
        plan.addObject().put("step",label).put("status",status);
    }

    static void record(ObjectNode state,boolean ok) {
        for (var step:state.path("plan")) {
            if ("in_progress".equals(step.path("status").asText()))
                ((ObjectNode)step).put("status",ok?"completed":"pending");
        }
    }
}
