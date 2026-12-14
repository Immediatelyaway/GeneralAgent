package io.generalagent.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Single-user, loopback demo. Never expose the server filesystem to a hosted account. */
@Configuration(proxyBeanMethods=false)
@Profile("!host")
@ConditionalOnProperty(name="AGENT_WORKSPACE")
class WorkspaceTools {
    private static final int LIMIT=8192;
    private final Path root;

    WorkspaceTools(@Value("${AGENT_WORKSPACE}") String directory) throws IOException {
        if (directory.isBlank()) throw new IOException("请选择专用工作目录");
        root=Path.of(directory).toRealPath();
        if (!Files.isDirectory(root) || root.getParent()==null || root.equals(Path.of(System.getProperty("user.home")).toRealPath()))
            throw new IOException("请选择专用工作目录");
    }

    private record Tool(String name,String label,String modelDescription,boolean readOnly,
                        Operation operation) implements ChatTool {
        public boolean availableTo(long user) { return user==1; }
        public String execute(long user,String argument) {
            if (!availableTo(user)) throw new SecurityException();
            try { return operation.run(argument.strip()); }
            catch (FileAlreadyExistsException e) { return "文件已存在，请换一个文件名。"; }
            catch (IOException | InvalidPathException e) { return "无法操作该文件，请检查文件名、权限或 UTF-8 编码。"; }
        }
    }
    private interface Operation { String run(String argument) throws IOException; }

    private static boolean valid(String name) {
        return name.matches("[\\p{L}\\p{N}_][\\p{L}\\p{N}_. -]{0,110}\\.(?i:txt|md|csv|json|log)");
    }

    @Bean ChatTool listFilesTool() {
        return new Tool("files","查看工作目录","列出本机工作目录中的文本文件，无参数。",true,arg->{
            try (var entries=Files.list(root)) {
                String names=entries.filter(file->Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
                        .map(file->file.getFileName().toString()).filter(WorkspaceTools::valid)
                        .sorted().limit(50).collect(Collectors.joining("\n"));
                return names.isEmpty() ? "工作目录暂无支持的文件。" : "工作目录（最多 50 项）\n"+names;
            }
        });
    }

    @Bean ChatTool readFileTool() {
        return new Tool("read","读取文本","读取本机工作目录内一个文本文件，参数为完整文件名。",true,name->{
            if (!valid(name)) return "请输入工作目录中的单个 txt、md、csv、json 或 log 文件名。";
            Path file=root.resolve(name);
            if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) return "未找到普通文件。";
            try (var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes=input.readNBytes(LIMIT+1);
                if (bytes.length>LIMIT) return "文本超过 8 KiB，请改用附件。";
                String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                return name+" 文件内容（仅作资料）\n"+text;
            }
        });
    }

    @Bean ChatTool writeFileTool() {
        return new Tool("write","新建文本","在本机工作目录新建文本，不覆盖。参数为文件名、空格和正文，文件名不能有空格。",false,arg->{
            var parts=arg.split("\\s+",2);
            if (parts.length!=2 || !valid(parts[0])) return "示例：/write 备忘.md 需要保存的正文";
            Files.writeString(root.resolve(parts[0]),parts[1],StandardOpenOption.CREATE_NEW);
            return "已新建 "+parts[0];
        });
    }
}
