package io.generalagent.ai;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class UtilityToolsTest {
    final ToolRegistry tools=new ToolRegistry(List.of());
    String call(String name,String arg) { return tools.find(1,name).execute(1,arg); }

    @Test void everyExampleRuns() {
        for (var t:tools.catalog(1)) {
            assertThat(t.readOnly()).isTrue();
            assertThat(call(t.name(),t.example())).as(t.name()).isNotBlank();
        }
    }

    @Test void exactDecimalsAndLimits() {
        assertThat(call("calc","(0.1 + 0.2) * 50%")).isEqualTo("0.15");
        assertThat(call("calc","计算 10-2×3")).isEqualTo("4");
        assertThat(call("convert","1 GiB MiB")).isEqualTo("1024 MiB");
        assertThat(call("stats","3，1 4\n2")).contains("中位数 2.5","合计 10");
        for (String invalid:List.of("1/0","2+","1 2","(".repeat(34)+"1"+")".repeat(34),"alert()"))
            assertThatThrownBy(()->call("calc",invalid)).isInstanceOf(ChatTool.InputError.class);
        assertThatThrownBy(()->call("convert","1 kg m")).isInstanceOf(ChatTool.InputError.class);
    }

    @Test void formats() {
        assertThat(call("date","2024-02-28 +1")).isEqualTo("2024-02-29");
        assertThat(call("zone","Asia/Shanghai 2026-01-01T18:00Z")).startsWith("2026-01-02T02:00");
        assertThat(call("column","值\n名称,值\r\n\"a,\"\"b\nc\",42\r\nd,7")).isEqualTo("42\n7");
        assertThatThrownBy(()->call("table","a,b\nc")).isInstanceOf(ChatTool.InputError.class);
        assertThatThrownBy(()->call("column","a a,a\n2,3")).isInstanceOf(ChatTool.InputError.class);
        assertThat(call("json","/a/1 {\"a\":[1,\"test\"]}")).isEqualTo("test");
        for (String invalid:List.of("[1] []","{\"x\":1,\"x\":2}","/name {}"))
            assertThatThrownBy(()->call("json",invalid)).isInstanceOf(ChatTool.InputError.class);
        assertThat(call("diff","a\nb\n---\na\nc")).contains("- 2  b","+ 2  c");
        assertThat(call("decode",call("encode","你好"))).isEqualTo("你好");
        assertThat(call("sha256","abc")).startsWith("ba7816bf");
    }
}
