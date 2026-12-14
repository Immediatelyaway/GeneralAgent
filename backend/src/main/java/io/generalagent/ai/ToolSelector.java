package io.generalagent.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.generalagent.common.ApiException;
import io.generalagent.task.TaskExecution;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Optional, single-step proposals. A model cannot grant itself permission to execute a tool. */
@Component
final class ToolSelector {
    private final ObjectMapper json;
    private final ProviderService providers;
    private final OpenAiClient client;
    private final boolean enabled;

    ToolSelector(ObjectMapper json, ProviderService providers, OpenAiClient client,
                 @Value("${generalagent.model-tools:false}") boolean enabled) {
        this.json = json;
        this.providers = providers;
        this.client = client;
        this.enabled = enabled;
    }

    String propose(TaskExecution execution, AgentChatStore.Run run, String text, List<ChatTool> available) {
        if (!enabled || run.chat().modelId() == null || !run.attachments().isEmpty()) return null;
        var candidates = available.stream().filter(tool -> !tool.modelDescription().isBlank()).toList();
        if (candidates.isEmpty()) return null;
        var input = json.createObjectNode().put("request", text);
        var catalog = input.putArray("tools");
        candidates.forEach(tool -> catalog.addObject().put("name", tool.name())
                .put("description", tool.modelDescription()).put("readOnly", tool.readOnly()));
        long user = execution.task().userId();
        var model = providers.snapshot(user, ProviderService.numericId(run.chat().modelId()), "ASSISTANT");
        var connection = providers.checkedConnection(user, model, "ASSISTANT");
        var usage = new OpenAiClient.UsageContext(user, execution.task().id(), Long.valueOf(model.providerId()),
                model.providerName(), "ASSISTANT");
        String instruction = """
                仅根据本次用户请求，从 tools 中选择一个明确要求调用的工具。返回 JSON 对象，
                name 为工具名称，argument 为用户提供的参数字符串。不要编造参数。
                普通对话、仅询问用法、要求含糊或无法用一个工具完成时返回 {}。
                """;
        try {
            var response = client.structured(connection, model.modelIdentifier(), instruction + input,
                    List.of(), usage, execution::checkCancelled, true);
            var result = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response);
            if (result == null || !result.isObject() || result.size() != 2 ||
                    !result.path("name").isTextual() || !result.path("argument").isTextual()) return null;
            String name = result.get("name").textValue();
            String argument = result.get("argument").textValue().strip();
            if (candidates.stream().noneMatch(t -> t.name().equals(name)) ||
                    argument.codePoints().anyMatch(Character::isISOControl)) return null;
            String command = "/" + name + " " + argument;
            return command.length() <= 4000 ? command : null;
        } catch (JsonProcessingException | ApiException invalidSuggestion) {
            // Providers without JSON support still support normal chat.
            return null;
        }
    }
}
