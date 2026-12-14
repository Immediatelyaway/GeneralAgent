package io.generalagent.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(GeneralAgentTest.SaveNote.class)
class GeneralAgentTest {
    static class SaveNote implements ChatTool {
        final List<String> writes = new CopyOnWriteArrayList<>();
        volatile boolean enabled = true;
        public boolean availableTo(long userId) { return enabled && userId == 1; }
        public String name() { return "save_note"; }
        public String label() { return "新增笔记"; }
        public boolean matches(String request) { return request.startsWith("请记下"); }
        public String execute(long userId,String argument) {
            writes.add(userId + "/" + argument);
            return "已保存";
        }
    }
    @Autowired SaveNote notes;

    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path workspace;

    @Container static final MySQLContainer<?> db=new MySQLContainer<>("mysql:8.4");
    @DynamicPropertySource
    static void setup(DynamicPropertyRegistry r) {
        r.add("AGENT_WORKSPACE",workspace::toString);
        r.add("spring.datasource.url",db::getJdbcUrl);
        r.add("spring.datasource.username",db::getUsername);
        r.add("spring.datasource.password",db::getPassword);
        r.add("generalagent.model-tools", () -> "true");
        r.add("AGENT_DEMO_PASSWORD",()->UUID.randomUUID().toString());
        r.add("AI_ENCRYPTION_KEY",()->Base64.getEncoder().encodeToString(new byte[32]));
        r.add("AI_ALLOWED_PRIVATE_HOSTS",()->"127.0.0.1");
    }

    @Autowired AgentEndpoints endpoints;
    @Autowired AgentChatStore chats;
    @Autowired ProviderService providers;
    @Autowired ObjectMapper json;
    final Principal owner=()->"1";

    private AgentChatStore.Conversation done(long id) throws Exception {
        for(int i=0;i<100;i++) {
            var chat=chats.conversation(1,id);
            if(!chat.chat().busy()) return chat;
            Thread.sleep(100);
        }
        throw new AssertionError("Task did not finish");
    }

    @Test void workspaceCommands() throws Exception {
        long id=Long.parseLong(chats.create(1,json.createObjectNode().put("approval","CHANGES")).id());
        endpoints.turn(owner,id,new AgentEndpoints.Turn("/write sample.md 测试",List.of()));
        var action=done(id).pending();
        assertThat(action.tool()).isEqualTo("write");
        assertThat(workspace.resolve("sample.md")).doesNotExist();
        endpoints.resolve(owner,id,new AgentEndpoints.Decision(action.id(),"approve"));
        assertThat(done(id).messages().getLast().text()).contains("已新建");
        endpoints.turn(owner,id,new AgentEndpoints.Turn("/read sample.md",List.of()));
        assertThat(done(id).messages().getLast().text()).contains("测试");
    }

    @Test void strengthRoundTrip() throws Exception {
        var chat=chats.create(1,json.createObjectNode());
        assertThat(chat.strength()).isEqualTo("BALANCED");
        long id=Long.parseLong(chat.id());
        for (String level:List.of("FAST","LIGHT","PRECISE","DEEP","BALANCED")) {
            endpoints.save(owner,json.createObjectNode().put("agentStrength",level));
            chats.patch(1,id,json.createObjectNode().put("strength",level));
            assertThat(chats.conversation(1,id).chat().strength()).isEqualTo(level);
        }
        assertThatThrownBy(()->chats.patch(1,id,json.createObjectNode().put("strength","UNKNOWN")))
                .isInstanceOf(io.generalagent.common.ApiException.class);
    }

    @Test void toolsRequireApprovalAndRespectOwnership() throws Exception {
        var chat=chats.create(1,json.createObjectNode().put("approval","ASK"));
        long id=Long.parseLong(chat.id());
        assertThatThrownBy(()->chats.conversation(2,id)).isInstanceOf(io.generalagent.common.ApiException.class);
        endpoints.turn(owner,id,new AgentEndpoints.Turn("/time",List.of()));
        var pending=done(id).pending();
        assertThat(pending.tool()).isEqualTo("time");
        var decision=new AgentEndpoints.Decision(pending.id(),"approve");
        endpoints.resolve(owner,id,decision);
        var reply=done(id).messages().getLast();
        assertThat(reply.text()).contains("服务器时间");
        assertThatThrownBy(()->endpoints.resolve(owner,id,decision)).isInstanceOf(io.generalagent.common.ApiException.class);
        var branch=chats.branch(1,id,Long.parseLong(reply.id()));
        assertThat(branch.id()).isNotEqualTo(chat.id());
    }

    @Test void registeredWritesWaitForApprovalEvenInAutoMode() throws Exception {
        var chat = chats.create(1,json.createObjectNode().put("approval","AUTO"));
        long id = Long.parseLong(chat.id());
        endpoints.turn(owner,id,new AgentEndpoints.Turn("/save_note cancelled",List.of()));
        var first = done(id).pending();
        assertThat(first.tool()).isEqualTo("save_note");
        endpoints.resolve(owner,id,new AgentEndpoints.Decision(first.id(),"decline"));
        assertThat(done(id).pending()).isNull();
        assertThat(notes.writes).isEmpty();

        String request = "请记下明天的安排";
        endpoints.turn(owner,id,new AgentEndpoints.Turn(request,List.of()));
        var approval = new AgentEndpoints.Decision(done(id).pending().id(),"approve");
        assertThat(notes.writes).isEmpty();
        assertThatThrownBy(() -> endpoints.resolve(() -> "2",id,approval))
                .isInstanceOf(io.generalagent.common.ApiException.class);
        endpoints.resolve(owner,id,approval);
        assertThat(done(id).messages().getLast().text()).isEqualTo("已保存");
        assertThatThrownBy(() -> endpoints.resolve(owner,id,approval))
                .isInstanceOf(io.generalagent.common.ApiException.class);
        assertThat(notes.writes).containsExactly("1/" + request);
    }

    @Test void catalogAndApprovalsRecheckAccess() throws Exception {
        assertThat(endpoints.catalog(() -> "2")).extracting(ToolRegistry.Entry::name).containsExactly("time");
        assertThat(endpoints.catalog(owner)).extracting(ToolRegistry.Entry::name).contains("save_note");
        long id = Long.parseLong(chats.create(1,json.createObjectNode()).id());
        endpoints.turn(owner,id,new AgentEndpoints.Turn("/save_note private",List.of()));
        var approval = new AgentEndpoints.Decision(done(id).pending().id(),"approve");
        notes.enabled = false;
        try {
            endpoints.resolve(owner,id,approval);
            assertThat(done(id).messages().getLast().text()).doesNotContain("save_note");
            assertThat(notes.writes).doesNotContain("1/private");
        } finally { notes.enabled = true; }
    }

    @Test void registryRejectsAmbiguousNames() {
        assertThatThrownBy(() -> new ToolRegistry(List.of(notes,notes)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void providerAndAttachmentRoundTrip() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange->{
            var body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            if (body.contains("response_format")) {
                String proposal = body.contains("unknown") ? "save_note" : "time";
                var result = json.createObjectNode();
                result.putArray("choices").addObject().putObject("message").put("content",
                        json.createObjectNode().put("name",proposal).put("argument","").toString());
                byte[] bytes = json.writeValueAsBytes(result);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                try (var response = exchange.getResponseBody()) { response.write(bytes); }
                return;
            }
            if (!body.contains("unknown") && (!body.contains("/time") || !body.contains("summarize"))) {
                exchange.sendResponseHeaders(400,-1);
                exchange.close();
                return;
            }
            byte[] response="""
                data: {"choices":[{"delta":{"content":"verified"}}]}

                data: [DONE]

                """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","text/event-stream");
            exchange.sendResponseHeaders(200,response.length);
            try (var stream=exchange.getResponseBody()) {stream.write(response);}
        });
        server.start();
        try {
            var provider=providers.save(1,null,json.createObjectNode().put("name","test")
                    .put("providerType","OPENAI").put("apiProtocol","OPENAI_COMPATIBLE")
                    .put("baseUrl","http://127.0.0.1:"+server.getAddress().getPort()+"/v1")
                    .put("apiKey",UUID.randomUUID().toString()).put("enabled",true));
            var form=json.createObjectNode().put("modelIdentifier","fixture").put("displayName","Mock").put("enabled",true);
            form.putArray("capabilities").add("TEXT");
            var model=providers.saveModel(1,Long.valueOf(provider.id()),null,form);
            endpoints.save(owner,json.createObjectNode().put("agentModelId",model.id()));
            var chat=chats.create(1,json.createObjectNode().put("modelId",model.id()));
            long id=Long.parseLong(chat.id());
            endpoints.turn(owner,id,new AgentEndpoints.Turn("summarize",List.of(
                    new AgentChatStore.AttachmentInput("note.txt","/time"))));
            assertThat(done(id).messages().getLast().text()).isEqualTo("verified");
            // A model-selected read still requires an explicit decision.
            endpoints.turn(owner,id,new AgentEndpoints.Turn("tell me the current hour",List.of()));
            var pending = done(id).pending();
            assertThat(pending.tool()).isEqualTo("time");
            assertThat(pending.description()).startsWith("/time");
            endpoints.resolve(owner,id,new AgentEndpoints.Decision(pending.id(),"approve"));
            assertThat(done(id).messages().getLast().text()).contains("服务器时间");
            // Registration alone does not opt a tool into model selection.
            endpoints.turn(owner,id,new AgentEndpoints.Turn("unknown",List.of()));
            assertThat(done(id).pending()).isNull();
            assertThat(done(id).messages().getLast().text()).isEqualTo("verified");
        } finally { server.stop(0); }
    }
}
