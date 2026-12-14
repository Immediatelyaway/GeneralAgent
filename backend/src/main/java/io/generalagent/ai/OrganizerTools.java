package io.generalagent.ai;

import java.util.function.BiFunction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

/** Optional demo data. Host applications bind their own note/task stores. */
@Configuration(proxyBeanMethods=false)
@Profile("!host")
class OrganizerTools {
    private final JdbcClient db;
    OrganizerTools(JdbcClient db) { this.db=db; }

    private record PersonalTool(String name,String label,String modelDescription,String example,boolean readOnly,
                        BiFunction<Long,String,String> action) implements ChatTool {
        public String category() { return "个人助理"; }
        public boolean availableTo(long user) { return user==1; }
        public boolean matches(String text) {
            return name.equals("note") && text.matches("(?:请)?(?:把|将)?(?:刚才|上一条|上次|上一轮)的?(?:结果|回答|回复)(?:保存为|保存成|存为|保存到|存到)笔记[。！]?");
        }
        public boolean usesLastAnswer(String request) { return matches(request); }
        public boolean acceptsInput() { return name.equals("note") || name.equals("todo"); }
        public String execute(long user,String argument) {
            if (!availableTo(user)) throw new SecurityException();
            return action.apply(user,argument);
        }
    }

    @Bean ChatTool noteTool() { return new PersonalTool("note","保存笔记","把正文保存为独立笔记。","会议记录",false,
            (user,body)->add(user,"NOTE",body)); }
    @Bean ChatTool todoTool() { return new PersonalTool("todo","添加待办","新增一项待办，不会设置闹钟。","整理周报",false,
            (user,body)->add(user,"TODO",body)); }
    @Bean ChatTool notesTool() { return new PersonalTool("notes","查找笔记","关键词可选，返回最近 20 条笔记摘要。","会议",true,
            (user,query)->list(user,"NOTE",query)); }
    @Bean ChatTool todosTool() { return new PersonalTool("todos","待办清单","关键词可选，返回最近 20 项未完成任务。","",true,
            (user,query)->list(user,"TODO",query)); }

    @Bean ChatTool searchChatsTool() {
        return new PersonalTool("findchat","搜索历史聊天","查找自己聊过的关键词，返回最近的聊天标题和编号。","会议",true,(user,key)->{
            if (key.isBlank() || key.length()>100) throw new ChatTool.InputError("请输入 1 到 100 字的关键词。");
            var rows=db.sql("""
                    SELECT id,title FROM agent_chat c WHERE c.user_id=? AND c.run_token IS NULL AND
                    (LOCATE(LOWER(?),LOWER(c.title))>0 OR EXISTS (
                      SELECT 1 FROM agent_chat_message m WHERE m.chat_id=c.id
                      AND m.role IN ('USER','ASSISTANT') AND LOCATE(LOWER(?),LOWER(m.text))>0))
                    ORDER BY updated_at DESC,id DESC LIMIT 20
                    """).params(user,key,key).query((rs,i)->"#"+rs.getLong(1)+" "+rs.getString(2)).list();
            return rows.isEmpty()?"暂无匹配的聊天。":String.join("\n",rows);
        });
    }

    @Bean ChatTool doneTool() {
        return new PersonalTool("done","完成待办","参数是待办编号，必须来自用户或待办清单。","1",false,(user,value)->{
            String id=value.replaceFirst("^#","");
            if (!id.matches("[1-9][0-9]{0,17}")) throw new ChatTool.InputError("请用 /todos 查询待办编号。");
            int changed=db.sql("UPDATE agent_organizer SET completed=TRUE WHERE user_id=? AND kind='TODO' AND id=? AND completed=FALSE")
                    .params(user,Long.parseLong(id)).update();
            if (changed==0) throw new ChatTool.InputError("找不到这项未完成的待办。");
            return "已完成待办 #"+id;
        });
    }

    @Bean ChatTool lookupTool() {
        return new PersonalTool("lookup","查看笔记或待办","输入笔记或待办的编号查看完整正文。","1",true,(user,value)->{
            String id=value.replaceFirst("^#","");
            if (!id.matches("[1-9][0-9]{0,17}")) throw new ChatTool.InputError("请输入编号。");
            return db.sql("SELECT body FROM agent_organizer WHERE user_id=? AND id=?")
                    .params(user,Long.parseLong(id)).query(String.class).optional()
                    .orElseThrow(()->new ChatTool.InputError("未找到此记录。"));
        });
    }

    private String add(long user,String kind,String body) {
        if (body.isBlank() || body.length()>4000) throw new ChatTool.InputError("请输入 1 到 4000 个字符。");
        var key=new GeneratedKeyHolder();
        db.sql("INSERT INTO agent_organizer(user_id,kind,body) VALUES (?,?,?)")
                .params(user,kind,body).update(key,"id");
        return ("TODO".equals(kind)?"已添加待办":"已保存笔记")+" #"+key.getKey();
    }

    private String list(long user,String kind,String query) {
        var rows=db.sql("""
                SELECT id,LEFT(body,160) FROM agent_organizer
                WHERE user_id=? AND kind=? AND completed=FALSE AND LOCATE(LOWER(?),LOWER(body))>0
                ORDER BY id DESC LIMIT 20
                """).params(user,kind,query).query((rs,i)->"#"+rs.getLong(1)+" "+rs.getString(2)).list();
        return rows.isEmpty()?"暂无匹配项。":String.join("\n",rows);
    }
}
