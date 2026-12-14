package io.generalagent.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import io.generalagent.task.TaskExecution;
import io.generalagent.task.TaskService;
import static io.generalagent.ai.AgentChatStore.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CodexPlannerTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void onlyAcceptCompletedFinalMessage() throws Exception {
        var planner=new CodexPlanner(json,"","","");
        String message="""
            {"type":"item.completed","item":{"type":"agent_message","phase":"final_answer","text":"final"}}
            {"type":"item.completed","item":{"type":"agent_message","phase":"commentary","text":"ignore"}}
            """;
        String complete="{\"type\":\"turn.completed\"}";
        assertThat(planner.finalMessage(new ByteArrayInputStream((message+complete).getBytes()))).isEqualTo("final");
        for (String invalid:List.of(message,message+"{\"type\":\"turn.failed\"}",complete,complete+"\n"+message))
            assertThatThrownBy(()->planner.finalMessage(new ByteArrayInputStream(invalid.getBytes()))).isInstanceOf(IOException.class);
    }

    @Test void compactOnlyPlannerViewAndVerifyPlanProgress() {
        var state=json.createObjectNode();
        TaskPlan.start(state,"提取数值",List.of("计算统计量"));
        TaskPlan.record(state,false);
        assertThat(state.at("/plan/0/status").asText()).isEqualTo("pending");
        TaskPlan.start(state,"修正参数",List.of("汇总"));
        TaskPlan.record(state,true);
        TaskPlan.start(state,"统计",List.of("导出"));
        assertThat(state.at("/plan/0/status").asText()).isEqualTo("completed");
        assertThat(state.at("/plan/1/status").asText()).isEqualTo("in_progress");
        assertThat(state.at("/plan/2/status").asText()).isEqualTo("pending");
        var rows=json.createArrayNode();
        for(int i=0;i<4;i++) rows.addObject().put("output","x".repeat(4000));
        var view=ToolSelector.compact(rows);
        assertThat(view.at("/0/compacted").asBoolean()).isTrue();
        assertThat(view.at("/0/output").asText()).hasSize(600);
        assertThat(view.at("/2/output").asText()).hasSize(4000);
        assertThat(rows.at("/0/output").asText()).hasSize(4000);
    }

    @Test void recoveryConsumesOnlyMatchingReceiptAndNeverRepeatsWrite() {
        var execution=mock(TaskExecution.class);
        var task=mock(TaskService.Task.class);
        when(task.userId()).thenReturn(1L);
        when(task.resourceId()).thenReturn(10L);
        when(execution.task()).thenReturn(task);
        when(execution.checkpoint()).thenReturn(json.createObjectNode().put("executed",true).put("callId","verified"));
        doAnswer(call->{ call.getArgument(0,Runnable.class).run();return null; }).when(execution).atomic(any());
        var store=mock(AgentChatStore.class);
        var selector=mock(ToolSelector.class);
        when(selector.available(1,true)).thenReturn(true);
        var write=mock(ChatTool.class);
        when(write.name()).thenReturn("write");
        when(write.label()).thenReturn("保存");
        when(write.modelDescription()).thenReturn("新建");
        when(write.availableTo(1)).thenReturn(true);
        var registry=new ToolRegistry(List.of(write));
        var state=json.createObjectNode().put("goal","save and check").put("codex",true)
                .put("command","write").put("argument","a.txt hello").put("more",true);
        var receipt=json.createObjectNode().put("callId","verified").put("name","write").put("stage","COMPLETE")
                .put("step",1).put("result","saved").put("followUp",true);
        var run=new Run("lease",mock(Chat.class),List.of(new History("TOOL","保存",receipt)),List.of(),state,"approve");
        when(selector.propose(eq(execution),eq(run),eq("save and check"),any(),any(),eq(true)))
                .thenReturn(new ToolSelector.Proposal("count","@previous","复核",false,List.of()));
        new ToolHarness(execution,run,store,registry,selector,json).handle("批准");
        verify(store).finish(eq(1L),eq(10L),eq("lease"),eq(List.of()),
                argThat(p->p.description().equals("/count saved")));
        receipt.put("callId","different");
        new ToolHarness(execution,run,store,registry,selector,json).handle("批准");
        verify(store).finish(eq(1L),eq(10L),eq("lease"),argThat(out->!out.isEmpty() && out.getFirst().text().contains("不会重放")),isNull());
        verify(write,never()).execute(anyLong(),any());
    }

    @Test @EnabledIfEnvironmentVariable(named="GA_TEST_CODEX",matches=".+")
    void realCliWithLoopbackResponses() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/responses",exchange->{
            exchange.getRequestBody().readAllBytes();
            String data="""
                data: {"type":"response.created","response":{"id":"resp_1"}}

                data: {"type":"response.output_item.done","item":{"type":"message","id":"msg_1","role":"assistant","phase":"final_answer","content":[{"type":"output_text","text":"checked"}]}}

                data: {"type":"response.completed","response":{"id":"resp_1","status":"completed"}}

                """;
            var bytes=data.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","text/event-stream");
            exchange.sendResponseHeaders(200,bytes.length);
            try(var out=exchange.getResponseBody()) {out.write(bytes);}
        });
        server.start();
        try {
            var planner=new CodexPlanner(json,System.getenv("GA_TEST_CODEX"),"local-test-only","");
            assertThat(planner.available(1)).isTrue();
            assertThat(planner.available(2)).isFalse();
            assertThat(planner.run("protocol test",()->{},"http://127.0.0.1:"+server.getAddress().getPort()+"/v1")).isEqualTo("checked");
        } finally { server.stop(0); }
    }
}
