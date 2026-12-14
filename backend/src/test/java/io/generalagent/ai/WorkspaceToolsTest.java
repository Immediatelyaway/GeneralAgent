package io.generalagent.ai;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class WorkspaceToolsTest {
    @Test void restrictToNewFilesAndRegularText(@TempDir Path dir) throws Exception {
        var tools=new WorkspaceTools(dir.toString());
        var write=tools.writeFileTool();
        assertThat(write.readOnly()).isFalse();
        assertThatThrownBy(()->write.execute(2,"test.md wrong")).isInstanceOf(SecurityException.class);
        assertThat(write.execute(1,"test.md 第一行\n第二行")).contains("已新建");
        assertThatThrownBy(()->write.execute(1,"test.md wrong")).isInstanceOf(ChatTool.InputError.class).hasMessageContaining("已存在");
        assertThat(tools.readFileTool().execute(1,"test.md")).contains("第一行\n第二行");
        assertThatThrownBy(()->tools.readFileTool().execute(1,"../test.md")).isInstanceOf(ChatTool.InputError.class).hasMessageContaining("请输入");
        Files.createSymbolicLink(dir.resolve("link.txt"),dir.resolve("test.md"));
        assertThatThrownBy(()->tools.readFileTool().execute(1,"link.txt")).isInstanceOf(ChatTool.InputError.class).hasMessageContaining("未找到");
        assertThat(tools.listFilesTool().execute(1,"")).contains("test.md").doesNotContain("link.txt");
    }
}
