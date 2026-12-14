package io.generalagent.ai;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.stream.Collectors;
import static io.generalagent.ai.ChatTool.InputError;

final class DataTools {
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(64).maxNumberLength(256).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    static String json(String text) {
        String pointer="";
        if (text.startsWith("/")) {
            var parts=text.split("\\s+",2);
            if (parts.length!=2) throw new InputError("请在 JSON 指针后提供 JSON 数据。");
            pointer=parts[0];
            text=parts[1];
        }
        try {
            var result=JSON.readTree(text).at(pointer);
            if (result.isMissingNode()) throw new InputError("找不到对应的字段。");
            return result.isTextual() && !pointer.isEmpty() ? result.asText() :
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(result);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new InputError("JSON 无效、键名重复或嵌套过深。");
        }
    }

    // Strict comma-delimited rows, including multiline fields and doubled quotes.
    static List<List<String>> rows(String data) {
        var rows=new ArrayList<List<String>>();
        var row=new ArrayList<String>();
        var field=new StringBuilder();
        boolean quoted=false,closed=false;
        String input=data.replace("\r\n","\n").replace('\r','\n').stripTrailing();
        for(int i=0;i<=input.length();i++) {
            char c=i<input.length()?input.charAt(i):'\n';
            if (quoted) {
                if (c!='"') field.append(c);
                else if (i+1<input.length() && input.charAt(i+1)=='"') { field.append('"'); i++; }
                else { quoted=false; closed=true; }
            } else if (c==',' || c=='\n') {
                row.add(field.toString());
                if (row.size()>100 || rows.size()>=2001) throw new InputError("CSV 最多支持 100 列、2000 行数据。");
                closed=false;
                field.setLength(0);
                if (c=='\n') {
                    if (!rows.isEmpty() && row.size()!=rows.getFirst().size())
                        throw new InputError("第 "+(rows.size()+1)+" 行列数与表头不一致。");
                    rows.add(row);
                    row=new ArrayList<>();
                }
            } else if (closed || (c=='"' && !field.isEmpty())) throw new InputError("请检查 CSV 引号。");
            else if (c=='"') quoted=true;
            else field.append(c);
        }
        if (quoted) throw new InputError("CSV 引号未闭合。");
        return rows;
    }

    static String column(String text) {
        var parts=text.split("\\s+",2);
        if (parts.length!=2) throw new InputError("请提供列名和 CSV 表格。");
        var data=rows(parts[1]);
        var header=data.getFirst();
        int col=header.indexOf(parts[0]);
        if (col<0 || col!=header.lastIndexOf(parts[0])) throw new InputError("列名不存在或重复。");
        return data.stream().skip(1).map(row->row.get(col)).collect(Collectors.joining("\n"));
    }

    static String table(String text) {
        var data=rows(text);
        var lines=new ArrayList<String>();
        for (var row:data) {
            lines.add(row.stream().map(s->s.replace("\\","\\\\").replace("|","\\|").replace("\n"," "))
                    .collect(Collectors.joining(" | ","| "," |")));
            if (lines.size()==1) lines.add("|"+" --- |".repeat(row.size()));
        }
        return String.join("\n",lines);
    }

    static String counts(String text) {
        Map<String,Integer> counts=new LinkedHashMap<>();
        text.lines().map(String::strip).filter(s->!s.isEmpty()).forEach(s->counts.merge(s,1,Integer::sum));
        return counts.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
                .limit(100).map(e->e.getValue()+" × "+e.getKey()).collect(Collectors.joining("\n"));
    }

    static String diff(String input) {
        var parts=input.replace("\r\n","\n").split("\n---\n",2);
        if (parts.length!=2) throw new InputError("请用单独一行 --- 分开两段文字。");
        return diff(parts[0],parts[1]);
    }

    static String diff(String before,String after) {
        var a=before.lines().toList();
        var b=after.lines().toList();
        if (a.size()>600 || b.size()>600) throw new InputError("每段最多 600 行。");
        int[][] length=new int[a.size()+1][b.size()+1];
        for (int i=a.size()-1;i>=0;i--) for (int j=b.size()-1;j>=0;j--)
            length[i][j]=a.get(i).equals(b.get(j)) ? 1+length[i+1][j+1] : Math.max(length[i+1][j],length[i][j+1]);
        StringBuilder out=new StringBuilder();
        int i=0,j=0;
        while(i<a.size() || j<b.size()) {
            if (i<a.size() && j<b.size() && a.get(i).equals(b.get(j))) { i++; j++; }
            else if (j==b.size() || (i<a.size() && length[i+1][j]>=length[i][j+1]))
                out.append("- ").append(i+1).append("  ").append(a.get(i++)).append('\n');
            else out.append("+ ").append(j+1).append("  ").append(b.get(j++)).append('\n');
        }
        return out.isEmpty() ? "两段内容一致。" : out.toString().stripTrailing();
    }
}
