package io.generalagent.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.generalagent.common.ApiException;
import io.generalagent.task.TaskExecution;
import java.util.*;
import static io.generalagent.ai.AgentChatStore.*;
import static io.generalagent.ai.ChatTool.InputError;

/** One instance per task lease. Only server-created pending state can resume an action. */
final class ToolHarness {
    private static final int LIMIT=6;
    private final TaskExecution execution;
    private final Run run;
    private final AgentChatStore store;
    private final ToolRegistry tools;
    private final ToolSelector selector;
    private final ObjectMapper json;
    private final long user, chat;
    private final ObjectNode state;
    private final ArrayNode evidence;

    ToolHarness(TaskExecution execution, Run run, AgentChatStore store, ToolRegistry tools,
                ToolSelector selector,ObjectMapper json) {
        this.execution=execution;
        this.run=run;
        this.store=store;
        this.tools=tools;
        this.selector=selector;
        this.json=json;
        user=execution.task().userId();
        chat=execution.task().resourceId();
        state=run.payload() instanceof ObjectNode node ? node.deepCopy() : json.createObjectNode();
        evidence=state.withArray("observations");
    }

    /** false delegates ordinary conversation and documents to the streaming responder. */
    boolean handle(String text) {
        try {
            if (execution.checkpoint().path("executed").asBoolean()) {
                finish("任务中断，已执行的步骤不会重放。请展开工具记录核对结果。");
            } else if (run.decision()!=null) {
                resume();
            } else if (text.equals("/doc") || text.startsWith("/doc ")) {
                return false;
            } else if (text.startsWith("/")) {
                commands(text);
            } else {
                var matches=tools.forUser(user).stream().filter(t->t.matches(text)).toList();
                if (matches.size()>1) finish("匹配到多个工具，请用 / 加工具名指定一个。");
                else if (matches.size()==1) {
                    var tool=matches.getFirst();
                    dispatch(tool.name(),tool.usesLastAnswer(text)?tool.bindInput("",store.lastAnswer(user,chat)):text,false);
                } else {
                    state.put("goal",text).put("model",run.chat().modelId());
                    return plan();
                }
            }
        } catch (InputError invalid) { finish(invalid.getMessage()); }
        return true;
    }

    private boolean planning() { return state.has("goal"); }

    private void resume() {
        if (run.decision().equals("decline")) {
            finish(state.path("step").asInt()==0?"已取消操作。":"已停止后续步骤。已完成的操作仍然保留。");
            return;
        }
        if (planning() && (!selector.enabled() || !Objects.equals(run.chat().modelId(),state.path("model").asText()))) {
            finish("模型或工具配置已更改，请重新发起任务。");
            return;
        }
        if (state.has("question")) {
            evidence.addObject().put("question",state.remove("question").asText()).put("answer",run.decision());
            plan();
        } else if (run.decision().equals("approve")) {
            dispatch(state.path("command").asText(),state.path("argument").asText(),true);
        } else finish("未批准操作。");
    }

    private boolean plan() {
        if (evidence.size()>=LIMIT) {
            finish("已达 "+LIMIT+" 步上限，停止后续操作。\n"+lastResult());
            return true;
        }
        ToolSelector.Decision decision;
        try {
            decision=selector.propose(execution,run,state.path("goal").asText(),evidence,tools.forUser(user));
        } catch (ApiException failure) {
            if (evidence.isEmpty()) throw failure;
            finish("未能继续规划。上一步结果：\n"+lastResult());
            return true;
        }
        if (decision instanceof ToolSelector.Question q) {
            if (evidence.size()+1>=LIMIT || repeated("question",q.text())) {
                finish("缺少必要信息，请补充后重新发起任务。\n"+lastResult());
            } else {
                state.remove("purpose");
                state.put("question",q.text());
                pause("QUESTION","","需要补充信息",q.text(),List.of());
            }
        } else if (decision instanceof ToolSelector.Proposal p) {
            String arg=p.argument();
            if (arg.equals("@previous") || arg.endsWith(" @previous")) {
                var prev=evidence.path(evidence.size()-1);
                if (!prev.path("ok").asBoolean() || prev.path("truncated").asBoolean())
                    throw new InputError("上一步没有完整可用的结果，已停止。");
                arg=require(p.name()).bindInput(arg.substring(0,arg.length()-9).strip(),prev.path("output").asText());
            } else arg=previousAnswer(p.name(),arg);
            String command="/"+p.name()+" "+arg;
            if (repeated("call",command)) {
                finish("检测到重复步骤，已停止。\n"+lastResult());
                return true;
            }
            state.put("fileInput",p.usesFile());
            state.put("more",p.more()).put("purpose",p.purpose());
            dispatch(p.name(),arg,false);
        } else if (decision instanceof ToolSelector.Answer answer) {
            finish(answer.text());
        } else if (evidence.isEmpty()) return false;
        else finish("没有获得有效的下一步，已停止。\n"+lastResult());
        return true;
    }

    private boolean repeated(String key,String value) {
        for (var item:evidence) if (value.equals(item.path(key).asText())) return true;
        return false;
    }

    private String lastResult() {
        return evidence.path(evidence.size()-1).path("output").asText("尚无工具结果。");
    }

    private ChatTool require(String name) {
        var tool=tools.find(user,name);
        if (tool==null || planning() && tool.modelDescription().isBlank())
            throw new InputError("工具不可用或无权限，请在工具箱中选择其他工具。");
        return tool;
    }

    private void commands(String text) {
        boolean chain=text.equals("/flow") || text.startsWith("/flow ");
        String[] calls=chain ? text.substring(5).strip().split("(?<=\\s)\\|>(?=\\s)",-1) : new String[]{text};
        if (chain && (calls.length<2 || calls.length>LIMIT))
            throw new InputError("组合命令支持 2 至 6 步，示例：/flow /unique @file |> /sort");
        // Parse the user-authored workflow before substituting any file or tool output.
        var queue=state.putArray("queue");
        for (int i=0;i<calls.length;i++) {
            String[] parts=calls[i].strip().split("\\s+",2);
            if (!parts[0].startsWith("/")) throw new InputError("每一步都要以 /工具名 开始。");
            var tool=require(parts[0].substring(1));
            if (i+1<calls.length && !tool.readOnly()) throw new InputError("写操作只能放在组合命令的最后一步。");
            if (i>0 && !tool.acceptsInput()) throw new InputError(tool.label()+" 不支持接收前一步结果。");
            queue.addObject().put("name",tool.name()).put("prefix",parts.length==2?parts[1]:"");
        }
        var first=queue.remove(0);
        var name=first.path("name").asText();
        String arg=first.path("prefix").asText();
        if (arg.equals("@file") || arg.endsWith(" @file")) {
            arg=bindFile(require(name),arg);
        } else arg=previousAnswer(name,arg);
        dispatch(name,arg,false);
    }

    private String bindFile(ChatTool tool,String arg) {
        if (run.attachments().size()!=1) throw new InputError("请添加一个文本、DOCX 或已提取文字的 PDF 附件。");
        String file=AgentDocuments.attachmentText(run.attachments().getFirst());
        if (file.isBlank()) throw new InputError("附件未提取到文字。");
        if (file.startsWith("\uFEFF")) file=file.substring(1);
        return tool.bindInput(arg.substring(0,arg.length()-5).strip(),file.strip());
    }

    private String previousAnswer(String name,String arg) {
        if (!arg.equals("@last") && !arg.endsWith(" @last")) return arg;
        return require(name).bindInput(arg.substring(0,arg.length()-5).strip(),store.lastAnswer(user,chat));
    }

    private void dispatch(String name,String arg,boolean approved) {
        execution.checkCancelled();
        var tool=require(name);
        String command="/"+name+" "+arg;
        var queue=state.withArray("queue");
        if (!queue.isEmpty() && !tool.readOnly()) throw new InputError("中间步骤不再是只读工具，已停止。");
        boolean confirm=planning() || !tool.readOnly() || "ASK".equals(run.chat().approval());
        int maxLength=confirm || !tool.acceptsInput()?4000:60000;
        if (command.length()>maxLength)
            throw new InputError(confirm?"完整审批命令不能超过 4000 字符，请缩短内容。":"输入过长，请拆分后再试。");
        boolean fromFile=planning() && state.path("fileInput").asBoolean();
        if (fromFile && (!tool.readOnly() || !tool.acceptsInput() || run.attachments().size()!=1))
            throw new InputError("工具或附件不可用，已停止。");
        if (!approved && confirm) {
            state.put("command",name).put("argument",arg);
            String title=planning()?"第 "+(evidence.size()+1)+" 步 · "+tool.label() : tool.label();
            String preview=fromFile ? command+"\n附件 "+run.attachments().getFirst().name() : command;
            if (preview.length()>4000) throw new InputError("操作预览过长，请缩短命令。");
            pause("APPROVAL",name,AgentText.limit(title,120),preview,
                    List.of(new Option("decline","取消"),new Option("approve","批准")));
            return;
        }

        String input=fromFile ? bindFile(tool,arg) : arg;
        if (fromFile && input.length()+name.length()+2>60000) throw new InputError("附件内容过长，请拆分后再试。");
        var result=json.createObjectNode();
        execution.atomic(()->{
            var current=require(name);
            if (!current.readOnly() && (!approved || fromFile)) throw new InputError("操作权限发生变化，请重新确认。");
            long start=System.nanoTime();
            String output;
            try {
                output=current.execute(user,input);
                result.put("ok",true);
            } catch (InputError invalid) {
                output=invalid.getMessage();
                result.put("ok",false);
            }
            if (output==null || output.isBlank()) {
                output="（结果为空）";
                result.put("ok",false);
            }
            result.put("output",output);
            var meta=json.createObjectNode().put("name",name).put("readOnly",current.readOnly())
                    .put("stage",result.path("ok").asBoolean()?"COMPLETE":"FAILED")
                    .put("step",state.path("step").asInt()+1).put("elapsedMs",(System.nanoTime()-start)/1_000_000)
                    .put("result",AgentText.limit(output,4000)).put("truncated",output.length()>4000);
            store.append(user,chat,run.token(),new Output("TOOL",current.label(),meta));
            execution.note("AGENT_CHAT_CHANGED",json.createObjectNode().put("step",meta.path("step").asInt()));
            execution.checkpoint(json.createObjectNode().put("executed",true));
        });
        String output=result.path("output").asText();
        boolean ok=result.path("ok").asBoolean();
        state.put("step",state.path("step").asInt()+1);
        if (planning() && (!ok || !tool.documentOutput() && state.path("more").asBoolean())) {
            evidence.addObject().put("call",command).put("ok",ok).put("output",AgentText.limit(output,4000))
                    .put("truncated",output.length()>4000);
            plan();
        } else if (ok && !queue.isEmpty()) {
            var next=queue.remove(0);
            var nextName=next.path("name").asText();
            dispatch(nextName,require(nextName).bindInput(next.path("prefix").asText(),output),false);
        } else if (ok && tool.documentOutput()) {
            var details=json.createObjectNode();
            details.putObject("document").put("title",run.chat().title()).put("markdown",output);
            var reply=new Output("ASSISTANT","文档已生成。",details);
            execution.atomic(()->store.finish(user,chat,run.token(),List.of(reply),null));
        } else finish(output);
    }

    private void pause(String kind,String tool,String title,String description,List<Option> options) {
        var next=new PendingInput(kind,tool,title,description,options,state);
        execution.atomic(()->store.finish(user,chat,run.token(),List.of(),next));
    }

    private void finish(String text) {
        execution.atomic(()->store.finish(user,chat,run.token(),List.of(new Output("ASSISTANT",text,null)),null));
    }
}
