package io.generalagent.ai;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import static java.nio.charset.StandardCharsets.UTF_8;

final class UtilityTools {
    private interface Action { String apply(String input) throws Exception; }
    private record Utility(String category, String name, String label, String modelDescription, String example,
                           Action action) implements ChatTool {
        public boolean readOnly() { return true; }
        public boolean documentOutput() { return name.equals("export"); }
        public boolean acceptsInput() { return true; }
        public boolean matches(String request) {
            return name.equals("calc") && request.matches("(?s)(?:计算|算一下|帮我算一下)[:： ]*[0-9()+*/÷×%. -]{1,1000}");
        }
        public String execute(long user,String argument) {
            if (argument.isBlank()) throw new InputError("示例：/"+name+" "+example);
            try {
                return action.apply(argument);
            } catch (InputError failure) { throw failure; }
            catch (Exception invalid) { throw new InputError("输入格式无效，示例：/"+name+" "+example); }
        }
    }

    static List<ChatTool> all() {
        return List.of(
            new Utility("文本","export","导出文档","把正文转为可下载的 Word 和 Markdown 文档，作为最后一步。","@last",s->s),
            new Utility("计算","calc","计算器","四则运算、括号、百分数。","(128 + 72) * 85%",
                    s->Numbers.calc(s.replaceFirst("^(?:计算|算一下|帮我算一下)[:： ]*",""))),
            new Utility("计算","stats","数字统计","给出合计、均值、中位数和范围，输入数字列表。","12, 23, 40",Numbers::stats),
            new Utility("计算","convert","单位换算","长度、重量、时间或存储换算，参数为数值 原单位 目标单位。","3.5 km m",Numbers::convert),
            new Utility("日期时间","date","日期推算","输入日期和有符号天数，或两个日期计算相隔天数。","2026-10-01 +30",UtilityTools::date),
            new Utility("日期时间","zone","时区换算","输入目标时区，可跟带偏移的 ISO 时间，默认现在。","Asia/Shanghai 2026-05-01T10:00Z",
                    s->{ var p=s.split("\\s+",2); return (p.length==1 ? Instant.now() : OffsetDateTime.parse(p[1]).toInstant()).atZone(ZoneId.of(p[0])).toString(); }),
            new Utility("日期时间","epoch","时间戳转换","Unix 秒和带偏移 ISO 时间双向转换。","1700000000",
                    s->s.matches("-?\\d+") ? Instant.ofEpochSecond(Long.parseLong(s)).toString() : Long.toString(OffsetDateTime.parse(s).toEpochSecond())),
            new Utility("文本","count","字数统计","统计字符、汉字、行数和 UTF-8 字节。","Hello 世界",
                    s->"字符 "+s.codePointCount(0,s.length())+" · 汉字 "+s.codePoints().filter(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN).count()
                            +" · 行数 "+s.lines().count()+" · 字节 "+s.getBytes(UTF_8).length),
            new Utility("文本","clean","清理空行","逐行去掉首尾空白并删除空行。","第一段\n\n  第二段",
                    s->s.lines().map(String::strip).filter(line->!line.isEmpty()).collect(Collectors.joining("\n"))),
            new Utility("文本","unique","按行去重","保留首次出现的行。","苹果\n梨\n苹果",s->s.lines().distinct().collect(Collectors.joining("\n"))),
            new Utility("文本","sort","行排序","按 Unicode 字符顺序升序排列各行。","Zebra\nApple",s->s.lines().sorted().collect(Collectors.joining("\n"))),
            new Utility("文本","frequency","频次统计","按行计数并列出前 100 项。","蓝\n绿\n蓝",DataTools::counts),
            new Utility("文本","diff","比较文本","按行比较两段文字，使用单独一行 --- 分隔。","旧版\n---\n新版",DataTools::diff),
            new Utility("文本","links","提取链接","从文本提取并去重 HTTP 链接，不联网。","主页 https://example.org",
                    s->Pattern.compile("(?i)https?://[^\\s<>\"，。；）)]+").matcher(s).results().map(m->m.group()).distinct().collect(Collectors.joining("\n"))),
            new Utility("数据","json","JSON 格式化与取值","输入 JSON，可在前面加 JSON 指针和空格。","/item/0 {\"item\":[42]}",DataTools::json),
            new Utility("数据","table","CSV 转表格","将带表头的 CSV 转为 Markdown 表格。","项目,金额\n书,45\n笔,5",DataTools::table),
            new Utility("数据","column","提取 CSV 列","列名后跟带表头的 CSV。","金额\n项目,金额\n书,45\n笔,5",DataTools::column),
            new Utility("数据","sha256","文本校验值","计算 UTF-8 文本的 SHA-256。","abc",
                    s->HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(UTF_8)))),
            new Utility("数据","encode","Base64 编码","将 UTF-8 文字转为 Base64。","你好",s->Base64.getEncoder().encodeToString(s.getBytes(UTF_8))),
            new Utility("数据","decode","Base64 解码","将 Base64 转为 UTF-8 文字。","5L2g5aW9",
                    s->UTF_8.newDecoder().decode(ByteBuffer.wrap(Base64.getDecoder().decode(s))).toString()),
            new Utility("数据","urlencode","URL 参数编码","编码表单参数值。","你好 world",s->URLEncoder.encode(s,UTF_8)),
            new Utility("数据","urldecode","URL 参数解码","解码表单参数值。","a%2Fb",s->URLDecoder.decode(s,UTF_8))
        );
    }

    private static String date(String s) {
        var p=s.split("\\s+");
        if (p.length!=2) throw new ChatTool.InputError("请输入两个日期或日期与相隔天数。");
        var start=LocalDate.parse(p[0]);
        if (p[1].matches("[-+]?\\d{1,8}")) return start.plusDays(Long.parseLong(p[1])).toString();
        return ChronoUnit.DAYS.between(start,LocalDate.parse(p[1]))+" 天";
    }
}
