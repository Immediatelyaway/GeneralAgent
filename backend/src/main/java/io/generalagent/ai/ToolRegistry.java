package io.generalagent.ai;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/** The catalog, explicit commands, natural language routing and approvals share one access policy. */
@Component
final class ToolRegistry {
    record Entry(String name, String label, boolean readOnly, String category, String description,
                 String example, boolean acceptsInput) {}
    private final Map<String, ChatTool> tools = new TreeMap<>();

    ToolRegistry(List<ChatTool> registrations) {
        for (var tool : java.util.stream.Stream.concat(registrations.stream(), UtilityTools.all().stream()).toList()) {
            String name = tool.name();
            if (!name.matches("[a-z][a-z0-9_]{0,39}") || java.util.Set.of("doc","flow","codex").contains(name)
                    || tool.label().isBlank() || tool.label().length() > 120) {
                throw new IllegalArgumentException("Invalid tool registration: " + name);
            }
            if (tools.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("Duplicate tool: " + name);
            }
        }
    }

    ChatTool find(long user, String name) {
        ChatTool tool = tools.get(name);
        return tool != null && tool.availableTo(user) ? tool : null;
    }

    List<ChatTool> forUser(long user) {
        return tools.values().stream().filter(t -> t.availableTo(user)).toList();
    }

    List<Entry> catalog(long user) {
        return forUser(user).stream().map(t -> new Entry(t.name(), t.label(), t.readOnly(), t.category(),
                t.modelDescription(), t.example(), t.acceptsInput())).toList();
    }
}
