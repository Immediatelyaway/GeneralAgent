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
        public String category() { return "工作目录"; }
        public String example() { return switch(name) {
            case "read" -> "记录.md";
            case "write" -> "记录.md 今天完成了原型";
            case "grep" -> "待办";
            case "compare" -> "旧版.txt 新版.txt";
            default -> "";
        }; }
        public boolean acceptsInput() { return name.equals("write"); }
        public boolean availableTo(long user) { return user==1; }
        public String bindInput(String prefix,String data) {
            if (!prefix.matches("\\S+")) throw new InputError("请明确写入文件名，例如 /write 结果.md");
            return ChatTool.super.bindInput(prefix,data);
        }
        public String execute(long user,String argument) {
            if (!availableTo(user)) throw new SecurityException();
            try { return operation.run(argument.strip()); }
            catch (FileAlreadyExistsException e) { throw new ChatTool.InputError("文件已存在，请换一个文件名。"); }
            catch (IOException | InvalidPathException e) { throw new ChatTool.InputError("无法操作该文件，请检查文件名、权限或 UTF-8 编码。"); }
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
        return new Tool("read","读取文本","读取本机工作目录内一个文本文件，参数为完整文件名。",true,this::read);
    }

    private String read(String name) throws IOException {
        if (!valid(name)) throw new ChatTool.InputError("请输入工作目录中的单个 txt、md、csv、json 或 log 文件名。");
        Path file=root.resolve(name);
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw new ChatTool.InputError("未找到普通文件。");
        try (var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=input.readNBytes(LIMIT+1);
            if (bytes.length>LIMIT) throw new ChatTool.InputError("文本超过 8 KiB，请改用附件。");
            String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            return text;
        }
    }

    @Bean ChatTool searchTextTool() {
        return new Tool("grep","搜索工作目录","用关键词做纯文本查找，检查前 50 个小文件，最多显示 30 行。",true,key->{
            if (key.isBlank()) throw new ChatTool.InputError("请提供要查找的关键词。");
            var result=new StringBuilder();
            int matches=0, skipped=0;
            try (var entries=Files.list(root)) {
                var names=entries.map(path->path.getFileName().toString()).filter(WorkspaceTools::valid)
                        .sorted().limit(50).toList();
                for (var name:names) {
                    try {
                        int line=0;
                        for (String text:read(name).lines().toList()) {
                            line++;
                            if (!text.contains(key)) continue;
                            result.append(name).append(':').append(line).append(' ').append(AgentText.limit(text,180)).append('\n');
                            if (++matches==30) return result+"已显示前 30 个匹配。";
                        }
                    } catch (IOException | ChatTool.InputError unavailable) { skipped++; }
                }
                return result+"检查 "+names.size()+" 项，跳过 "+skipped+" 项，匹配 "+matches+" 行。";
            }
        });
    }

    @Bean ChatTool compareTextTool() {
        return new Tool("compare","比较两个文件","两个不含空格的文件名，依次为旧文件与新文件。",true,input->{
            var names=input.split("\\s+");
            if (names.length!=2) throw new ChatTool.InputError("示例：/compare 旧版.txt 新版.txt");
            return DataTools.diff(read(names[0]),read(names[1]));
        });
    }

    @Bean ChatTool writeFileTool() {
        return new Tool("write","新建文本","在本机工作目录新建文本，不覆盖。参数为文件名、空格和正文，文件名不能有空格。",false,arg->{
            var parts=arg.split("\\s+",2);
            if (parts.length!=2 || !valid(parts[0])) throw new ChatTool.InputError("示例：/write 备忘.md 需要保存的正文");
            if (parts[1].getBytes(StandardCharsets.UTF_8).length>LIMIT) throw new ChatTool.InputError("写入内容不能超过 8 KiB。");
            Path file=root.resolve(parts[0]);
            Files.writeString(file,parts[1],StandardOpenOption.CREATE_NEW);
            if (!read(parts[0]).equals(parts[1])) throw new ChatTool.InputError("已写入但回读不一致，请核对文件。");
            return "已新建 "+parts[0];
        });
    }
}
