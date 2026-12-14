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
    default boolean readOnly() { return false; }
    String execute(long userId, String argument);
}

@Component
class ServerClock implements ChatTool {
    public String name() { return "time"; }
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
