package com.aip.platform.skill.script;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Python 脚本执行器
 *
 * <p>两种执行形态：</p>
 * <ul>
 *   <li>{@link #runFile(Path, String, String, Integer)}：执行技能目录下的脚本文件，
 *       进程工作目录就是技能目录，因此脚本可以相对路径读取资源文件（references/、assets/），
 *       也可以 import 同目录或子目录里的其它 .py 模块，这是推荐形态；</li>
 *   <li>{@link #run(String, String, Integer)}：执行一段源码字符串，写入临时目录后执行，
 *       用于在线调试与兼容早期把源码存数据库的脚本。</li>
 * </ul>
 *
 * <p>基础防护：</p>
 * <ul>
 *   <li>总开关：platform.skill.python.enabled 关闭后拒绝任何执行</li>
 *   <li>超时中断：超时后强制杀进程</li>
 *   <li>输出截断：stdout / stderr 按字符数截断，避免撑爆模型上下文</li>
 * </ul>
 *
 * <p>沙箱（D9，8.1-8.3，{@code platform.skill.python.sandbox.isolated=true} 时启用）：</p>
 * <ul>
 *   <li>启动：{@code python -I <sandbox>/bootstrap.py <script>}，-I 隔离模式忽略
 *       用户 site-packages 与 PYTHON* 环境变量；</li>
 *   <li>环境：子进程环境变量 clear 后只放白名单（系统必需项 + SKILL_* 注入项），
 *       防止宿主机密钥泄漏进脚本；</li>
 *   <li>代码：bootstrap.py 安装审计钩子（网络白名单 / 子进程拦截 / POSIX 资源限额）；
 *       Windows 资源限额与进程树终止由 Job Object 承担（8.4）。</li>
 *   <li>并发：全局 + 每用户 Semaphore 配额（8.3）。</li>
 * </ul>
 *
 * <p>入参传递约定：入参 JSON 会写入独立临时目录的 input.json，同时通过环境变量
 * SKILL_PARAMS 传入同样的字符串、通过 SKILL_INPUT_FILE 传入 input.json 的绝对路径，
 * 脚本三选一读取即可。</p>
 */
@Slf4j
@Component
public class PythonScriptExecutor {

    /** 总开关，关闭后所有脚本执行直接拒绝 */
    @Value("${platform.skill.python.enabled:true}")
    private boolean enabled;

    /** python 命令，默认 python3，可配置为绝对路径或虚拟环境解释器 */
    @Value("${platform.skill.python.command:python3}")
    private String command;

    /** 脚本可申请的最大超时秒数，超出该值一律按此上限执行 */
    @Value("${platform.skill.python.max-timeout-sec:120}")
    private int maxTimeoutSec;

    /** 未指定超时时的默认值 */
    @Value("${platform.skill.python.default-timeout-sec:30}")
    private int defaultTimeoutSec;

    /** 单个流的输出字符上限 */
    @Value("${platform.skill.python.max-output-chars:8000}")
    private int maxOutputChars;

    /** 临时目录根，留空则使用系统临时目录 */
    @Value("${platform.skill.python.work-dir:}")
    private String workDir;

    /** 沙箱总开关：关闭后恢复原启动方式（8.7 回退） */
    @Value("${platform.skill.python.sandbox.isolated:true}")
    private boolean sandboxEnabled;

    /** 网络白名单（逗号分隔，支持 *.example.com） */
    @Value("${platform.skill.python.sandbox.net-allowlist:}")
    private String netAllowlist;

    /** 内存上限 MB（POSIX rlimit / Windows Job Object；0 = 不限） */
    @Value("${platform.skill.python.sandbox.mem-limit-mb:512}")
    private int memLimitMb;

    /** CPU 时间上限秒（POSIX rlimit；0 = 不限，Windows 由进程超时兜底） */
    @Value("${platform.skill.python.sandbox.cpu-limit-sec:0}")
    private int cpuLimitSec;

    /** 全局并发上限（8.3） */
    @Value("${platform.skill.python.sandbox.global-concurrency:4}")
    private int globalConcurrency;

    /** 每用户并发上限 */
    @Value("${platform.skill.python.sandbox.user-concurrency:2}")
    private int userConcurrency;

    /** 并发等待超时秒（排队等不到配额则失败） */
    @Value("${platform.skill.python.sandbox.acquire-timeout-sec:30}")
    private int acquireTimeoutSec;

    /** 环境变量白名单：系统必需项（其余一律不透传给沙箱内脚本） */
    private static final List<String> ENV_ALLOWLIST = List.of(
            "PATH", "SystemRoot", "WINDIR", "TEMP", "TMP", "HOME", "LANG", "LC_ALL", "USERNAME");

    /** 读流线程的兜底等待秒数 */
    private static final int DRAIN_WAIT_SEC = 10;

    /** 沙箱配额释放失败错误码 */
    private static final int EXIT_SANDBOX_BLOCKED = 126;

    private final ExecutorService gobblerPool = Executors.newCachedThreadPool();

    /** 全局并发配额（懒初始化） */
    private volatile Semaphore globalPermits;

    /** 每用户并发配额 */
    private final Map<String, Semaphore> userPermits = new ConcurrentHashMap<>();

    /** Windows Job Object 支撑（8.4，懒加载，POSIX 为 null） */
    private volatile WindowsJobSupport jobSupport;

    public boolean isEnabled() {
        return enabled;
    }

    // ====================== 执行入口 ======================

    /**
     * 执行技能目录下的脚本文件
     *
     * @param skillDir  技能目录（进程工作目录，脚本内可用相对路径访问该目录下的资源）
     * @param relScript 脚本相对技能目录的路径，如 scripts/cost.py
     * @param paramsJson 入参 JSON 字符串，可为 null
     * @param timeoutSec 期望超时秒数
     * @return 执行结果
     */
    public ScriptResult runFile(Path skillDir, String relScript, String paramsJson, Integer timeoutSec) {
        if (!enabled) {
            return ScriptResult.fail("脚本执行功能已关闭，请在服务端配置 platform.skill.python.enabled=true 后重试");
        }
        if (skillDir == null || !Files.isDirectory(skillDir)) {
            return ScriptResult.fail("技能目录不存在：" + skillDir);
        }
        if (relScript == null || relScript.trim().isEmpty()) {
            return ScriptResult.fail("脚本路径为空");
        }
        String rel = relScript.replace('\\', '/').trim();
        Path script = skillDir.resolve(rel).normalize();
        if (!script.startsWith(skillDir.normalize())) {
            return ScriptResult.fail("非法的脚本路径：" + relScript);
        }
        if (!Files.isRegularFile(script)) {
            return ScriptResult.fail("脚本文件不存在：" + rel + "，请确认文件已上传或重新扫描技能目录");
        }

        int timeout = resolveTimeout(timeoutSec);
        String params = (paramsJson == null || paramsJson.trim().isEmpty()) ? "{}" : paramsJson.trim();
        Path inputDir = null;
        try {
            inputDir = createWorkDir();
            Path inputFile = inputDir.resolve("input.json");
            Files.writeString(inputFile, params, StandardCharsets.UTF_8);

            List<String> argv = buildArgv(skillDir, rel);

            return execute(skillDir, argv, params, inputFile.toString(), timeout);
        } catch (Exception e) {
            log.warn("执行脚本文件失败 {}: {}", rel, e.getMessage());
            return ScriptResult.fail("执行脚本失败：" + e.getMessage());
        } finally {
            deleteQuietly(inputDir);
        }
    }

    /**
     * 执行一段源码字符串（在线调试 / 兼容旧数据）
     *
     * @param code       脚本源码
     * @param paramsJson 入参 JSON 字符串，可为 null
     * @param timeoutSec 期望超时秒数
     * @return 执行结果
     */
    public ScriptResult run(String code, String paramsJson, Integer timeoutSec) {
        if (!enabled) {
            return ScriptResult.fail("脚本执行功能已关闭，请在服务端配置 platform.skill.python.enabled=true 后重试");
        }
        if (code == null || code.trim().isEmpty()) {
            return ScriptResult.fail("脚本内容为空");
        }
        int timeout = resolveTimeout(timeoutSec);
        String params = (paramsJson == null || paramsJson.trim().isEmpty()) ? "{}" : paramsJson.trim();

        Path dir = null;
        try {
            dir = createWorkDir();
            Files.writeString(dir.resolve("main.py"), code, StandardCharsets.UTF_8);
            Path inputFile = dir.resolve("input.json");
            Files.writeString(inputFile, params, StandardCharsets.UTF_8);

            List<String> argv = buildArgv(dir, "main.py");

            return execute(dir, argv, params, inputFile.toString(), timeout);
        } catch (Exception e) {
            log.warn("执行 Python 脚本失败: {}", e.getMessage());
            return ScriptResult.fail("执行脚本失败：" + e.getMessage());
        } finally {
            deleteQuietly(dir);
        }
    }

    // ====================== 沙箱装配 ======================

    /**
     * 组装启动命令（沙箱开/关两种形态）：
     * 开：python -I <sandboxBootstrap> <script>；关：python <script>（兼容 8.7 回退）
     */
    private List<String> buildArgv(Path cwd, String scriptArg) throws Exception {
        List<String> argv = new ArrayList<>();
        argv.add(command);
        if (sandboxEnabled) {
            argv.add("-I");
            argv.add(bootstrapPath().toAbsolutePath().toString());
        }
        argv.add(scriptArg);
        return argv;
    }

    /** 提取 sandbox/bootstrap.py 到临时目录（resources 不可被进程直接访问）。
     *  每个 JVM 提取一份随机命名文件且不再覆写：规避并发写同一目标文件的共享冲突，
     *  也避免 tmpdir 中旧版本缓存导致升级后 bootstrap 不更新。 */
    /** bootstrap 提取锁（进程内单例，防并发提取） */
    private static final Object BOOTSTRAP_LOCK = new Object();

    private static final java.util.concurrent.atomic.AtomicReference<Path> EXTRACTED_BOOTSTRAP =
            new java.util.concurrent.atomic.AtomicReference<>();

    private Path bootstrapPath() throws Exception {
        Path cached = EXTRACTED_BOOTSTRAP.get();
        if (cached != null && Files.isRegularFile(cached)) {
            return cached;
        }
        synchronized (BOOTSTRAP_LOCK) {
            cached = EXTRACTED_BOOTSTRAP.get();
            if (cached != null && Files.isRegularFile(cached)) {
                return cached;
            }
            Path target = Files.createTempFile("skill-sandbox-bootstrap-", ".py");
            try (InputStream in = new ClassPathResource("sandbox/bootstrap.py").getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            EXTRACTED_BOOTSTRAP.set(target);
            return target;
        }
    }

    /** 并发配额获取（8.3）：全局 + 每用户，等待超时返回失败信息 */
    private Object[] acquirePermits() {
        String user = com.aip.platform.common.SecurityUtils.getUsername();
        Semaphore global = globalPermits();
        Semaphore userSem = userPermits.computeIfAbsent(
                user == null ? "anonymous" : user,
                k -> new Semaphore(Math.max(1, userConcurrency)));
        long deadline = System.currentTimeMillis() + acquireTimeoutSec * 1000L;
        boolean globalAcquired = false;
        try {
            globalAcquired = global.tryAcquire(acquireTimeoutSec, TimeUnit.SECONDS);
            if (!globalAcquired) {
                return new Object[]{null, "全局并发已达上限（" + globalConcurrency + "），排队等待 "
                        + acquireTimeoutSec + " 秒未获得执行位"};
            }
            long remain = Math.max(1, deadline - System.currentTimeMillis());
            boolean userAcquired = userSem.tryAcquire(remain, TimeUnit.MILLISECONDS);
            if (!userAcquired) {
                return new Object[]{null, "该用户并发脚本数已达上限（" + userConcurrency + "），请稍后再试"};
            }
            return new Object[]{new Semaphore[]{global, userSem}, null};
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (globalAcquired) {
                global.release();
            }
            return new Object[]{null, "等待执行位时被中断"};
        }
    }

    private Semaphore globalPermits() {
        Semaphore s = globalPermits;
        if (s == null) {
            synchronized (this) {
                if (globalPermits == null) {
                    globalPermits = new Semaphore(Math.max(1, globalConcurrency));
                }
                s = globalPermits;
            }
        }
        return s;
    }

    private void releasePermits(Object permits) {
        if (permits instanceof Semaphore[] pair) {
            pair[0].release();
            pair[1].release();
        }
    }

    /** 沙箱环境变量：白名单继承 + SKILL_* 注入（8.2） */
    private void applySandboxEnv(ProcessBuilder pb, String params, String inputFile, Path cwd) {
        Map<String, String> env = pb.environment();
        if (!sandboxEnabled) {
            // 非沙箱模式：沿用原有全量继承 + SKILL_* 注入
            pb.environment().put("SKILL_PARAMS", params);
            pb.environment().put("SKILL_INPUT_FILE", inputFile);
            pb.environment().put("SKILL_DIR", cwd.toAbsolutePath().toString());
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            String existingPath = pb.environment().get("PYTHONPATH");
            pb.environment().put("PYTHONPATH",
                    (existingPath == null || existingPath.isEmpty())
                            ? cwd.toAbsolutePath().toString()
                            : cwd.toAbsolutePath() + File.pathSeparator + existingPath);
            return;
        }
        // 沙箱模式：清空后按白名单放行（-I 会忽略 PYTHON* 变量，这里无需也无法设置 PYTHONPATH）
        Map<String, String> host = System.getenv();
        env.clear();
        for (String key : ENV_ALLOWLIST) {
            String value = host.get(key);
            if (value != null) {
                env.put(key, value);
            }
        }
        env.put("PYTHONIOENCODING", "utf-8");
        env.put("PYTHONUNBUFFERED", "1");
        env.put("PYTHONDONTWRITEBYTECODE", "1");
        env.put("SKILL_PARAMS", params);
        env.put("SKILL_INPUT_FILE", inputFile);
        env.put("SKILL_DIR", cwd.toAbsolutePath().toString());
        if (netAllowlist != null && !netAllowlist.isBlank()) {
            env.put("SKILL_NET_ALLOWLIST", netAllowlist.trim());
        }
        if (memLimitMb > 0) {
            env.put("SKILL_MEM_LIMIT_MB", String.valueOf(memLimitMb));
        }
        if (cpuLimitSec > 0) {
            env.put("SKILL_CPU_LIMIT_SEC", String.valueOf(cpuLimitSec));
        }
    }

    // ====================== 核心执行 ======================

    private ScriptResult execute(Path cwd, List<String> argv, String params, String inputFile, int timeout) {
        long start = System.currentTimeMillis();
        Process process = null;
        Object permits = null;
        try {
            // 并发配额（8.3，沙箱开/关都生效）
            Object[] quota = acquirePermits();
            permits = quota[0];
            if (permits == null) {
                return ScriptResult.builder()
                        .success(false).exitCode(-1).stdout("").stderr("")
                        .costMs((int) (System.currentTimeMillis() - start))
                        .timedOut(false).errorMsg(String.valueOf(quota[1])).truncated(false)
                        .build();
            }

            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.directory(cwd.toFile());
            pb.redirectErrorStream(false);
            applySandboxEnv(pb, params, inputFile, cwd);

            final Process proc = pb.start();
            process = proc;

            // Windows Job Object：限额 + 进程树终止（8.4）
            Object job = attachJobObject(proc);

            // 必须并发排空 stdout/stderr，否则管道打满会导致进程阻塞
            Future<String> outFuture = gobblerPool.submit(() -> drain(proc.getInputStream()));
            Future<String> errFuture = gobblerPool.submit(() -> drain(proc.getErrorStream()));

            boolean finished = proc.waitFor(timeout, TimeUnit.SECONDS);
            boolean timedOut = !finished;
            if (timedOut) {
                terminateTree(job, proc);
            }

            String stdout = safeGet(outFuture);
            String stderr = safeGet(errFuture);
            int exitCode = proc.exitValue();
            int cost = (int) (System.currentTimeMillis() - start);
            releaseJob(job);

            boolean truncated = false;
            String out = stdout == null ? "" : stdout;
            String err = stderr == null ? "" : stderr;
            // maxOutputChars <= 0 视为不限制（纯单测无 Spring 注入时字段默认 0，不应急剧截空）
            if (maxOutputChars > 0 && out.length() > maxOutputChars) {
                out = out.substring(0, maxOutputChars);
                truncated = true;
            }
            if (maxOutputChars > 0 && err.length() > maxOutputChars) {
                err = err.substring(0, maxOutputChars);
                truncated = true;
            }
            boolean blocked = sandboxEnabled && exitCode == EXIT_SANDBOX_BLOCKED;
            // blocked：退出码 126 = 审计钩子拦截（网络/子进程），此时 stderr 已带 [sandbox] 提示，仅兜底
            if (timedOut) {
                err = (err.isEmpty() ? "" : err + "\n") + "脚本执行超过 " + timeout + " 秒，已被强制终止";
            }
            if (memLimitMb > 0 && err.contains("MemoryError")) {
                // 8.5：Job Object（Windows）/ setrlimit（POSIX）触发 python MemoryError 时补充明确提示
                err = (err.isEmpty() ? "" : err + "\n") + "脚本内存使用超出限制（上限 " + memLimitMb + " MB），分配失败已终止";
            }

            return ScriptResult.builder()
                    .success(!timedOut && exitCode == 0)
                    .exitCode(exitCode)
                    .stdout(out)
                    .stderr(err)
                    .costMs(cost)
                    .timedOut(timedOut)
                    .errorMsg(timedOut ? "执行超时" : null)
                    .truncated(truncated)
                    .build();

        } catch (Exception e) {
            int cost = (int) (System.currentTimeMillis() - start);
            log.warn("启动 Python 进程失败: {}", e.toString());
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            if (e instanceof java.io.IOException) {
                // Windows FileSystemException 的 message 只有裸路径，补上异常类型才可诊断
                msg = e.getClass().getSimpleName() + ": " + msg;
                if (msg.contains("No such file") || msg.contains("cannot run program")
                        || msg.contains("CreateProcess")) {
                    msg = "无法启动 Python 进程，请检查服务端 python 命令配置（platform.skill.python.command，当前为 "
                            + command + "）。原始错误：" + msg;
                }
            }
            return ScriptResult.builder()
                    .success(false)
                    .exitCode(-1)
                    .stdout("")
                    .stderr("")
                    .costMs(cost)
                    .timedOut(false)
                    .errorMsg(msg)
                    .truncated(false)
                    .build();
        } finally {
            releasePermits(permits);
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /** Windows Job Object 绑定（8.4）：非 Windows / 未启用沙箱 / JNA 不可用时返回 null */
    private Object attachJobObject(Process proc) {
        if (!sandboxEnabled || !isWindows() || memLimitMb <= 0) {
            return null;
        }
        try {
            WindowsJobSupport support = jobSupport();
            if (support == null) {
                return null;
            }
            return support.assign(proc, memLimitMb);
        } catch (Throwable t) {
            // JNA 加载失败等：降级 destroyForcibly 并 WARN（design：不阻断脚本执行）
            log.warn("Job Object 绑定失败，降级为 destroyForcibly：{}", t.getMessage());
            return null;
        }
    }

    /** 进程树终止（8.4）：优先 Job TerminateJobObject，降级 destroyForcibly */
    private void terminateTree(Object job, Process proc) {
        try {
            if (job != null && jobSupport != null) {
                jobSupport.terminate(job);
            }
        } catch (Throwable ignored) {
            // 降级路径
        }
        proc.destroyForcibly();
        try {
            proc.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 释放 Job 句柄（KILL_ON_JOB_CLOSE 确保进程树随句柄销毁，防孤儿进程） */
    private void releaseJob(Object job) {
        if (job != null && jobSupport != null) {
            try {
                jobSupport.release(job);
            } catch (Throwable ignored) {
                // 释放失败不影响结果返回
            }
        }
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("windows");
    }

    private WindowsJobSupport jobSupport() {
        WindowsJobSupport support = jobSupport;
        if (support == null && isWindows() && sandboxEnabled) {
            synchronized (this) {
                if (jobSupport == null) {
                    try {
                        jobSupport = new WindowsJobSupport();
                    } catch (Throwable t) {
                        // jna-platform 缺失：降级（design：加载失败 WARN 不阻断）
                        log.warn("JNA 不可用，Windows 进程树终止降级为 destroyForcibly：{}", t.getMessage());
                        jobSupport = null;
                        return null;
                    }
                }
                support = jobSupport;
            }
        }
        return support;
    }

    private int resolveTimeout(Integer timeoutSec) {
        int max = maxTimeoutSec > 0 ? maxTimeoutSec : 120;
        int def = defaultTimeoutSec > 0 ? defaultTimeoutSec : 30;
        if (timeoutSec == null || timeoutSec <= 0) {
            return Math.min(def, max);
        }
        return Math.min(timeoutSec, max);
    }

    private Path createWorkDir() throws Exception {
        if (workDir != null && !workDir.trim().isEmpty()) {
            Path base = Paths.get(workDir.trim());
            Files.createDirectories(base);
            return Files.createTempDirectory(base, "skill-py-");
        }
        return Files.createTempDirectory("skill-py-");
    }

    /** 排空一个流并返回文本内容 */
    private String drain(InputStream in) {
        try (InputStream stream = in) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("gobbler 读取输出失败: {}", e.toString());
            return "";
        }
    }

    private String safeGet(Future<String> future) {
        try {
            return future.get(DRAIN_WAIT_SEC, TimeUnit.SECONDS);
        } catch (Exception e) {
            future.cancel(true);
            return "";
        }
    }

    /** 递归删除临时目录，失败不影响主流程 */
    private void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (Exception ignored) {
                            // 忽略删除失败，交给系统临时目录回收
                        }
                    });
        } catch (Exception ignored) {
            // ignore
        }
    }

    /** 供运维排查：返回当前生效的执行配置 */
    public List<String> describeConfig() {
        List<String> lines = new ArrayList<>();
        lines.add("enabled=" + enabled);
        lines.add("command=" + command);
        lines.add("defaultTimeoutSec=" + defaultTimeoutSec);
        lines.add("maxTimeoutSec=" + maxTimeoutSec);
        lines.add("maxOutputChars=" + maxOutputChars);
        lines.add("workDir=" + (workDir == null || workDir.isEmpty() ? "(system tmp)" : workDir));
        lines.add("sandbox.isolated=" + sandboxEnabled);
        lines.add("sandbox.netAllowlist=" + netAllowlist);
        lines.add("sandbox.memLimitMb=" + memLimitMb);
        lines.add("sandbox.cpuLimitSec=" + cpuLimitSec);
        lines.add("sandbox.globalConcurrency=" + globalConcurrency);
        lines.add("sandbox.userConcurrency=" + userConcurrency);
        File probe = new File(command);
        lines.add("commandResolvable=" + (probe.isAbsolute() ? probe.exists() : resolveInPath(command)));
        return lines;
    }

    private boolean resolveInPath(String cmd) {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String part : path.split(File.pathSeparator)) {
            File f = new File(part, cmd);
            if (f.exists() && f.canExecute()) {
                return true;
            }
        }
        return false;
    }
}
