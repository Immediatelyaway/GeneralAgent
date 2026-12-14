package io.generalagent.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.generalagent.common.ApiException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Optional local planning adapter. Stdin/JSONL follow the Codex SDK's exec transport.
 * The subprocess has a fresh home and no access to the application's environment. */
@Component
@Profile("!host")
final class CodexPlanner {
    private final ObjectMapper json;
    private final String binary, key, model;

    CodexPlanner(ObjectMapper json, @Value("${AGENT_CODEX_BIN:}") String binary,
                 @Value("${AGENT_CODEX_API_KEY:}") String key, @Value("${AGENT_CODEX_MODEL:}") String model) {
        this.json=json;
        this.binary=binary;
        this.key=key;
        this.model=model;
    }

    boolean available(long user) {
        if (user!=1 || binary.isBlank() || key.isBlank()) return false;
        var path=Path.of(binary);
        return path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path);
    }

    String decide(String request, Runnable check) {
        return run(request,check,"https://api.openai.com/v1");
    }

    // Package-private for the loopback protocol test. Never take an endpoint from a turn.
    String run(String request,Runnable check,String base) {
        var args=new ArrayList<>(List.of(binary,"exec","--json","--ephemeral","--ignore-user-config",
                "--skip-git-repo-check","--sandbox","read-only","--disable","shell_tool",
                "--disable","unified_exec","--disable","multi_agent","--disable","apps",
                "-c","web_search=\"disabled\"","-c","approval_policy=\"never\"",
                "-c","model_provider=\"generalagent\"","-c","model_providers.generalagent={name=\"GeneralAgent\","
                +"base_url=\""+base+"\",env_key=\"CODEX_API_KEY\",wire_api=\"responses\",supports_websockets=false}"));
        if (!model.isBlank()) { args.add("--model"); args.add(model); }
        args.add("-");
        Path home=null;
        check.run();
        try {
            home=Files.createTempDirectory("general-agent-codex-");
            var cwd=Files.createDirectory(home.resolve("work"));
            var pb=new ProcessBuilder(args).directory(cwd.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            var env=pb.environment();
            env.clear();
            env.put("PATH","/usr/bin:/bin");
            env.put("HOME",home.toString());
            env.put("CODEX_HOME",home.toString());
            env.put("CODEX_API_KEY",key);
            var child=pb.start();
            try {
                var reader=new FutureTask<>(()->{
                    try (var stdin=child.getOutputStream()) { stdin.write(request.getBytes(StandardCharsets.UTF_8)); }
                    try (var stdout=child.getInputStream()) { return finalMessage(stdout); }
                });
                Thread.startVirtualThread(reader);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
                while (!child.waitFor(250,TimeUnit.MILLISECONDS)) {
                    check.run();
                    if (System.nanoTime()>deadline) throw new TimeoutException();
                    if (reader.isDone()) reader.get();
                }
                check.run();
                if (child.exitValue()!=0) throw new IOException();
                return reader.get(2,TimeUnit.SECONDS);
            } finally {
                if (child.isAlive()) {
                    child.descendants().forEach(ProcessHandle::destroyForcibly);
                    child.destroyForcibly().waitFor(2,TimeUnit.SECONDS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.conflict("CODEX_STOPPED","Codex 规划已中断。");
        } catch (IOException | ExecutionException | TimeoutException e) {
            throw ApiException.conflict("CODEX_FAILURE","Codex 未返回完整结果，请检查 CLI、模型和服务凭据。");
        } finally {
            if (home!=null) try (var files=Files.walk(home)) {
                for (Path path:files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            } catch (IOException ignored) { /* Never expose temporary paths in chat. */ }
        }
    }

    String finalMessage(InputStream stdout) throws IOException {
        byte[] bytes=stdout.readNBytes(1_048_577);
        if (bytes.length>1_048_576) throw new IOException();
        String answer=null;
        boolean complete=false;
        for (String line:new String(bytes,StandardCharsets.UTF_8).lines().toList()) {
            if (line.isBlank()) continue;
            var event=json.readTree(line);
            if (complete) throw new IOException();
            switch (event.path("type").asText()) {
                case "turn.failed" -> throw new IOException();
                case "turn.completed" -> complete=true;
                case "item.completed" -> {
                    var item=event.path("item");
                    if ("agent_message".equals(item.path("type").asText()) &&
                            "final_answer".equals(item.path("phase").asText("final_answer")))
                        answer=item.path("text").asText();
                }
            }
        }
        if (!complete || answer==null || answer.isBlank()) throw new IOException();
        return answer;
    }
}
