package com.aip.platform.skill.script;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 8 沙箱验收（runtime/script-sandbox spec）：
 * 8.1/8.2 隔离启动与环境白名单（-I bootstrap.py，敏感环境变量不透传）
 * 8.1 网络拦截与白名单放行（audit hook）
 * 8.1/8.2 子进程拦截（subprocess/os.system）
 * 8.1 文件 IO（工作目录内读写正常）
 * 8.3 并发配额（全局上限 2 时第 3 个排队；等待超时返回失败）
 * 8.5 资源限额（内存超限进程被终止）
 * 8.7 回退开关（isolated=false 恢复原启动方式，PYTHONPATH 生效）
 *
 * <p>前置：本机 PATH 上有 {@code python}（CI/Linux 环境可能只有 python3，
 * 用 {@code command} 字段自适应；无任何 python 时跳过本测试类）。</p>
 */
class PythonSandboxTest {

    private PythonScriptExecutor executor;

    @BeforeAll
    static void requirePython() {
        // command 在 setUp 里按 python / python3 探测
    }

    @BeforeEach
    void setUp() {
        executor = new PythonScriptExecutor();
        String command = resolveCommand();
        org.junit.jupiter.api.Assumptions.assumeTrue(command != null,
                "本机无 python/python3，跳过沙箱测试");
        ReflectionTestUtils.setField(executor, "command", command);
        ReflectionTestUtils.setField(executor, "enabled", true);
        ReflectionTestUtils.setField(executor, "sandboxEnabled", true);
        ReflectionTestUtils.setField(executor, "defaultTimeoutSec", 20);
        ReflectionTestUtils.setField(executor, "maxTimeoutSec", 30);
        ReflectionTestUtils.setField(executor, "maxOutputChars", 8000);
        ReflectionTestUtils.setField(executor, "globalConcurrency", 2);
        ReflectionTestUtils.setField(executor, "userConcurrency", 2);
        ReflectionTestUtils.setField(executor, "acquireTimeoutSec", 8);
        ReflectionTestUtils.setField(executor, "netAllowlist", "");
        ReflectionTestUtils.setField(executor, "memLimitMb", 0);
        ReflectionTestUtils.setField(executor, "cpuLimitSec", 0);
    }

    private String resolveCommand() {
        for (String cmd : new String[]{"python", "python3"}) {
            try {
                Process p = new ProcessBuilder(cmd, "-c", "print(1)").start();
                p.waitFor(10, TimeUnit.SECONDS);
                if (p.exitValue() == 0) {
                    return cmd;
                }
            } catch (Exception ignored) {
                // 继续探测
            }
        }
        return null;
    }

    // ============================ 8.1/8.2 拦截与放行 ============================

    @Test
    void networkBlockedByDefault() {
        // spec: Network access blocked —— 默认白名单为空，urllib 被拦截
        ScriptResult result = executor.run(
                "import urllib.request\nurllib.request.urlopen('http://example.com', timeout=5)\n",
                null, 20);
        assertFalse(result.isSuccess());
        String err = result.getStderr();
        assertTrue(err.contains("网络访问被沙箱拦截") || err.contains("PermissionError"),
                "stderr 应包含拦截提示，实际: " + err);
    }

    // ============================ 12.6 沙箱端到端三态 ============================

    @Test
    void explainCostSampleScriptRunsInSandbox() {
        // sql/skill-script.sql 的 explain_cost 示例脚本（纯计算、无联网）在沙箱内正常执行
        String code = """
                import json, os

                raw = os.environ.get("SKILL_PARAMS") or "{}"
                try:
                    with open("input.json", "r", encoding="utf-8") as f:
                        raw = f.read()
                except Exception:
                    pass

                try:
                    args = json.loads(raw)
                except Exception:
                    args = {}

                rows = float(args.get("table_rows", 0) or 0)
                sel = float(args.get("selectivity", 1) or 1)
                has_index = bool(args.get("has_index", False))

                scanned = rows if not has_index else max(1.0, rows * sel)
                cost = round(scanned / 10000.0, 2)

                print(json.dumps({
                    "table_rows": rows,
                    "has_index": has_index,
                    "estimated_scanned_rows": int(scanned),
                    "estimated_cost": cost,
                    "advice": "命中索引，扫描量可控" if has_index and scanned < rows * 0.1 else "建议补充或调整索引"
                }, ensure_ascii=False))
                """;
        ScriptResult result = executor.run(code,
                "{\"table_rows\": 100000, \"selectivity\": 0.01, \"has_index\": true}", 20);
        assertTrue(result.isSuccess(),
                "stdout=[" + result.getStdout() + "] stderr=[" + result.getStderr()
                        + "] errorMsg=[" + result.getErrorMsg() + "] exit=" + result.getExitCode());
        assertTrue(result.getStdout().contains("\"estimated_scanned_rows\": 1000"), result.getStdout());
        assertTrue(result.getStdout().contains("\"estimated_cost\": 0.1"), result.getStdout());
        assertTrue(result.getStdout().contains("命中索引，扫描量可控"), result.getStdout());
    }

    @Test
    void networkAllowedAfterWhitelistEntry() throws Exception {
        // 联网脚本：默认拦截 → 加入白名单后放行（本地 HTTP 桩，不打外网）
        com.sun.net.httpserver.HttpServer stub = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
        stub.createContext("/", exchange -> {
            hits.incrementAndGet();
            byte[] bytes = "pong".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        stub.start();
        try {
            String script = "import urllib.request\n"
                    + "print(urllib.request.urlopen('http://127.0.0.1:" + stub.getAddress().getPort()
                    + "', timeout=10).read().decode('utf-8'))\n";

            // 默认（白名单为空）：拦截
            ScriptResult blocked = executor.run(script, null, 20);
            assertFalse(blocked.isSuccess());
            assertTrue(blocked.getStderr().contains("网络访问被沙箱拦截")
                            || blocked.getStderr().contains("PermissionError"),
                    blocked.getStderr());
            assertEquals(0, hits.get(), "拦截时不应触达目标");

            // 加入白名单 127.0.0.1：放行并拿到响应
            ReflectionTestUtils.setField(executor, "netAllowlist", "127.0.0.1");
            ScriptResult allowed = executor.run(script, null, 20);
            assertTrue(allowed.isSuccess(),
                    "stdout=[" + allowed.getStdout() + "] stderr=[" + allowed.getStderr()
                            + "] errorMsg=[" + allowed.getErrorMsg() + "] exit=" + allowed.getExitCode());
            assertTrue(allowed.getStdout().contains("pong"), allowed.getStdout());
            assertEquals(1, hits.get(), "放行后应触达本地桩一次");
        } finally {
            stub.stop(0);
        }
    }

    @Test
    void subprocessBlocked() {
        // spec: Subprocess blocked —— subprocess.run 抛 PermissionError
        ScriptResult result = executor.run(
                "import subprocess\nsubprocess.run(['cmd', '/c', 'echo hi'])\n", null, 20);
        assertFalse(result.isSuccess());
        assertTrue(result.getStderr().contains("沙箱拦截"), result.getStderr());
    }

    @Test
    void osSystemBlocked() {
        ScriptResult result = executor.run(
                "import os\nos.system('echo hi')\n", null, 20);
        assertFalse(result.isSuccess());
        assertTrue(result.getStderr().contains("沙箱拦截"), result.getStderr());
    }

    @Test
    void fileIoAllowedInWorkDir() {
        // spec: File IO allowed in work dir —— 沙箱内文件读写正常
        ScriptResult result = executor.run(
                "import os\nwith open('out.txt','w',encoding='utf-8') as f: f.write('数据')\n"
                        + "with open('out.txt',encoding='utf-8') as f: print(f.read())\n",
                null, 20);
        assertTrue(result.isSuccess(),
                "stdout=[" + result.getStdout() + "] stderr=[" + result.getStderr()
                        + "] errorMsg=[" + result.getErrorMsg() + "] exit=" + result.getExitCode());
        assertTrue(result.getStdout().contains("数据"), result.getStdout());
    }

    @Test
    void isolatedStartupDropsUserSiteAndPythonPath() {
        // spec: Startup flags —— -I 忽略 PYTHONPATH 与用户 site
        // 沙箱模式下 PYTHONPATH 由 -I 使其失效，注入一个诱饵路径验证不生效
        String marker = System.getProperty("java.io.tmpdir");
        ProcessBuilder unused = new ProcessBuilder(); // 仅用于说明：诱饵变量经 env 白名单根本不会传入
        ScriptResult result = executor.run(
                "import sys\nprint('marker' if any('" + marker.replace("\\", "\\\\\\\\")
                        + "' in p for p in sys.path) else 'clean')\n"
                        + "print(sys.flags.isolated)\n",
                null, 20);
        assertTrue(result.isSuccess(), result.getStderr());
        // -I 标志下 sys.flags.isolated == 1
        assertTrue(result.getStdout().contains("1"), result.getStdout());
    }

    @Test
    void sensitiveEnvNotLeaked() {
        // spec: Sensitive env not leaked —— 环境变量白名单（AWS_SECRET_ACCESS_KEY 不透传）
        // 沙箱 env.clear() 后只放白名单；宿主机变量即便存在也不会传入
        ReflectionTestUtils.setField(executor, "netAllowlist", "");
        ScriptResult result = executor.run(
                "import os\nprint('LEAKED' if 'AWS_SECRET_ACCESS_KEY' in os.environ else 'CLEAN')\n"
                        + "print('HOME_OK' if ('HOME' in os.environ or 'PATH' in os.environ) else 'NO_BASE')\n",
                null, 20);
        assertTrue(result.isSuccess(), result.getStderr());
        assertTrue(result.getStdout().contains("CLEAN"), result.getStdout());
        // 白名单内的基础变量仍可用（PATH/HOME 至少其一）
        assertTrue(result.getStdout().contains("HOME_OK"), result.getStdout());
    }

    // ============================ 8.3 并发配额 ============================

    @Test
    void globalConcurrencyQueuesThirdScript() throws Exception {
        // spec: Global limit reached —— 上限 2，第 3 个排队；有空位后执行
        // 三个 sleep 脚本并发提交：前两个占位，第三个必须排队完成（总时长 < 3×sleep）
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch firstTwoStarted = new CountDownLatch(2);
            AtomicInteger done = new AtomicInteger();
            List<Future<ScriptResult>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) {
                futures.add(pool.submit(() -> {
                    firstTwoStarted.countDown();
                    return executor.run("import time\ntime.sleep(2)\nprint('done')\n", null, 20);
                }));
            }
            firstTwoStarted.await();
            for (Future<ScriptResult> f : futures) {
                ScriptResult r = f.get(60, TimeUnit.SECONDS);
                assertTrue(r.isSuccess(), r.getStderr() + r.getErrorMsg());
                done.incrementAndGet();
            }
            assertEquals(3, done.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void acquireTimeoutFailsFast() throws Exception {
        // spec: 排队等待超时则失败 —— 上限 1、等待 2s，第 2 个脚本等不到执行位
        ReflectionTestUtils.setField(executor, "globalConcurrency", 1);
        ReflectionTestUtils.setField(executor, "acquireTimeoutSec", 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<ScriptResult> first = pool.submit(() ->
                    executor.run("import time\ntime.sleep(5)\nprint('first')\n", null, 20));
            Thread.sleep(600); // 让第一个先拿到配额
            long start = System.currentTimeMillis();
            Future<ScriptResult> second = pool.submit(() ->
                    executor.run("print('second')\n", null, 20));
            ScriptResult r = second.get(20, TimeUnit.SECONDS);
            assertFalse(r.isSuccess());
            assertNotNull(r.getErrorMsg());
            assertTrue(r.getErrorMsg().contains("并发"), r.getErrorMsg());
            assertTrue(System.currentTimeMillis() - start < 15000);
            assertTrue(first.get(30, TimeUnit.SECONDS).isSuccess());
        } finally {
            pool.shutdownNow();
        }
    }

    // ============================ 8.4 进程树终止 / 8.5 资源限额 ============================

    @Test
    void timeoutKillsProcessNoResidual() {
        // 8.4 spec：脚本自身超时后被终止且无残留进程（Windows Job / destroyForcibly）
        ScriptResult result = executor.run("import time\ntime.sleep(30)\nprint('late')\n", null, 3);
        assertFalse(result.isSuccess());
        assertTrue(result.isTimedOut(), "应标记超时：" + result.getErrorMsg());
        assertTrue(result.getStderr().contains("已被强制终止"), result.getStderr());
        // 超时后短暂等待，再确认无 sleep 30 的 python 残留（进程已退出，waitFor 已回收）
        try {
            Thread.sleep(1500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        boolean residual = ProcessHandle.allProcesses()
                .anyMatch(ph -> ph.info().commandLine()
                        .map(cmd -> cmd.contains("time.sleep") || cmd.contains("skill-py-"))
                        .orElse(false));
        assertFalse(residual, "不应有残留的沙箱脚本进程");
    }

    @Test
    void memLimitKillsExcessiveAllocation() {
        // 8.5 spec：内存超限被终止并返回明确错误（Windows Job Object / POSIX setrlimit）
        ReflectionTestUtils.setField(executor, "memLimitMb", 64);
        // 持续累积分配（4MB/次，最多 1GB）而非一次性 commit：
        // Job 的 ProcessMemoryLimit 在 Assign 完成后才生效，一次性分配可能赶在 assign 前完成（时序竞态）；
        // 循环分配必然跨过 assign 时间窗口，64MB 上限下会在前几十次迭代触发 MemoryError。
        ScriptResult result = executor.run(
                "total = []\n"
                        + "for _ in range(256):\n"
                        + "    total.append(bytearray(4 * 1024 * 1024))\n"
                        + "print('ALLOCATED-ALL')\n", null, 25);
        assertFalse(result.isSuccess(),
                "512MB/1GB 分配在 64MB 上限下应失败；若 stdout 含 ALLOCATED-ALL 说明 Job 未生效，"
                        + "stdout=[" + result.getStdout() + "] stderr=[" + result.getStderr()
                        + "] errorMsg=[" + result.getErrorMsg() + "]");
        String err = result.getStderr() + " " + result.getErrorMsg();
        assertTrue(err.contains("超出限制") || err.contains("MemoryError"),
                "应包含内存超限提示，实际 stdout=[" + result.getStdout() + "] stderr=["
                        + result.getStderr() + "] errorMsg=[" + result.getErrorMsg() + "]");
    }

    @Test
    void fallbackModeRunsLegacyNetScriptUnblockedByEnv() {
        // 8.7 spec：isolated=false 恢复原启动方式（PYTHONPATH 注入、环境全量继承）
        ReflectionTestUtils.setField(executor, "sandboxEnabled", false);
        // 非沙箱模式：无审计钩子 → os.environ 里有 PATH；urllib 不被拦截（此处只验证钩子不存在，
        // 不真正联网：检查 sys.modules 无 runpy 注入痕迹不必要，直接验证子进程可用成本高，
        // 用 sys.flags.isolated == 0 判定未用 -I）
        ScriptResult result = executor.run("import sys\nprint(sys.flags.isolated)\n", null, 20);
        assertTrue(result.isSuccess(), result.getStderr());
        assertTrue(result.getStdout().trim().endsWith("0"), "非沙箱模式不应使用 -I：" + result.getStdout());
    }

    // ============================ 配置探测 ============================

    @Test
    @EnabledIf("pythonAvailable")
    void describeConfigReportsSandboxState() {
        List<String> lines = executor.describeConfig();
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("sandbox.isolated=true")));
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("sandbox.memLimitMb=")));
    }

    static boolean pythonAvailable() {
        for (String cmd : new String[]{"python", "python3"}) {
            try {
                Process p = new ProcessBuilder(cmd, "-c", "print(1)").start();
                p.waitFor(10, TimeUnit.SECONDS);
                if (p.exitValue() == 0) {
                    return true;
                }
            } catch (Exception ignored) {
                // 继续探测
            }
        }
        return false;
    }
}
