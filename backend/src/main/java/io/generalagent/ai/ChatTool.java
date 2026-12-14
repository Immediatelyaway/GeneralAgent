package io.generalagent.ai;

import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

/** Spring beans handle explicit /commands. Validate authorization against userId inside every implementation. */
public interface ChatTool {
    String name();
    String label();
    /** Implement authorization here and check resource ownership inside execute. */
    default boolean availableTo(long userId) { return true; }
    /** Empty by default. Opt in to model proposals by describing the tool and its argument. */
    default String modelDescription() { return ""; }
    /** Match the current user request only. Reject ambiguous input. */
    default boolean matches(String request) { return false; }
    /** For an exact natural language match explicitly referring to the previous reply. */
    default boolean usesLastAnswer(String request) { return false; }
    default boolean readOnly() { return false; }
    default String category() { return "扩展"; }
    /** A safe sample argument, never real user data. */
    default String example() { return ""; }
    /** Opt in only when untrusted text can be consumed as data, never as another command. */
    default boolean acceptsInput() { return false; }
    /** Data binding takes place only after the command structure has been validated. */
    default String bindInput(String prefix,String data) {
        if (!acceptsInput() || data.isBlank()) throw new InputError("目标工具不接收输入或上一步结果为空。");
        return prefix.isEmpty() ? data : prefix+" "+data;
    }
    /** Render a successful final result with the existing Markdown and Word download actions. */
    default boolean documentOutput() { return false; }
    /** A user-facing input error. Do not put internal error details in this message. */
    final class InputError extends RuntimeException {
        public InputError(String message) { super(message); }
    }
    String execute(long userId, String argument);
}

@Component
class ServerClock implements ChatTool {
    public String name() { return "time"; }
    public String category() { return "日期时间"; }
    public String label() { return "查询服务器时间"; }
    public String modelDescription() { return "查询服务器当前时间，无需参数。"; }
    public boolean matches(String request) {
        return request.matches("^(现在几点了?|查询服务器时间|当前时间)[？?。]?$");
    }
    public boolean readOnly() { return true; }
    public String execute(long userId,String argument) {
        return "服务器时间 " + OffsetDateTime.now().withNano(0);
    }
}
