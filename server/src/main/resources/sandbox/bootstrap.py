"""Skill script sandbox bootstrap (D9, script-sandbox spec).

启动方式：python -I <sandbox>/bootstrap.py <script> [args]

-I 隔离模式会忽略 PYTHONPATH / 用户 site-packages，因此无法注入 sitecustomize.py；
本文件就是替代入口：先安装审计钩子再 runpy 执行目标脚本，对脚本完全透明。

拦截范围（audit hook）：
- socket.connect        按白名单放行（SKILL_NET_ALLOWLIST，逗号分隔，支持 *.example.com）
- subprocess.Popen / os.system / os.fork / os.exec / os.spawn   一律拦截
- POSIX 下附加 resource.setrlimit(RLIMIT_AS / RLIMIT_CPU)（SKILL_MEM_LIMIT_MB / SKILL_CPU_LIMIT_SEC）

边界说明：addaudithook 可被 ctypes 直接 syscall 绕过——本沙箱定位「防误用不防恶意」，
在变更文档 Risks 中已记录。
"""

import fnmatch
import os
import runpy
import sys


def _load_allowlist():
    raw = os.environ.get("SKILL_NET_ALLOWLIST", "")
    return [h.strip() for h in raw.split(",") if h.strip()]


_NET_ALLOWLIST = _load_allowlist()

# 审计事件 → 拦截提示（进程创建类，无白名单）
_BLOCKED_EVENTS = {
    "subprocess.Popen": "子进程创建被沙箱拦截",
    "os.system": "os.system 被沙箱拦截",
    "os.fork": "进程 fork 被沙箱拦截",
    "os.exec": "进程 exec 被沙箱拦截",
    "os.spawn": "进程 spawn 被沙箱拦截",
}


def _host_allowed(host):
    if not host:
        return False
    host = str(host).strip().lower()
    for pattern in _NET_ALLOWLIST:
        p = pattern.lower()
        # 精确命中或通配符匹配（*.example.com）
        if host == p or fnmatch.fnmatch(host, p):
            return True
        # pattern 无通配符时，允许子域名（api.example.com 命中 example.com 语义由管理员
        # 显式写 *.example.com 表达；这里只做精确 + 通配，避免过度放行）
    return False


def _audit(event, args):
    # 1. 进程创建类：一律拦截
    msg = _BLOCKED_EVENTS.get(event)
    if msg:
        raise PermissionError(
            "%s：技能脚本禁止创建子进程（如需外部能力请改用工具/工作流节点）" % msg)

    # 2. 网络连接：按白名单放行
    if event == "socket.connect":
        try:
            # CPython 3.8+：args = (socket, (host, port))
            addr = args[1] if len(args) > 1 else None
            host = None
            if isinstance(addr, tuple) and addr:
                host = addr[0]
            elif isinstance(addr, str):
                host = addr
            if not _host_allowed(host):
                raise PermissionError(
                    "网络访问被沙箱拦截（目标 %s），请联系管理员将域名加入 SKILL_NET_ALLOWLIST 白名单"
                    % host)
        except PermissionError:
            raise
        except Exception:
            # 解析失败按拦截处理（fail closed）
            raise PermissionError("网络访问被沙箱拦截：无法解析目标地址")


def _apply_posix_limits():
    if os.name != "posix":
        return
    try:
        import resource
        mem_mb = int(os.environ.get("SKILL_MEM_LIMIT_MB", "0") or 0)
        if mem_mb > 0:
            # RLIMIT_AS：进程最大虚拟内存
            resource.setrlimit(resource.RLIMIT_AS, (mem_mb * 1024 * 1024,) * 2)
        cpu_sec = int(os.environ.get("SKILL_CPU_LIMIT_SEC", "0") or 0)
        if cpu_sec > 0:
            resource.setrlimit(resource.RLIMIT_CPU, (cpu_sec, cpu_sec))
    except Exception:
        # setrlimit 失败不阻断执行（容器/平台可能限制权限），资源限额退回进程级超时兜底
        pass


def _force_utf8_streams():
    # -I 隐含 -E：PYTHONIOENCODING 会被忽略，Windows 下默认编码是 locale 的 cp936/GBK，
    # 宿主 Java 侧按 UTF-8 解码会乱码 —— 这里强制把标准流切到 UTF-8。
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")
        except Exception:
            pass


def main():
    if len(sys.argv) < 2:
        sys.stderr.write("usage: python -I bootstrap.py <script> [args]\n")
        sys.exit(2)

    _force_utf8_streams()

    script = sys.argv[1]
    # 剩余参数作为目标脚本的 sys.argv 透传
    sys.argv = [script] + list(sys.argv[2:])

    sys.addaudithook(_audit)
    _apply_posix_limits()

    try:
        runpy.run_path(script, run_name="__main__")
    except PermissionError as e:
        sys.stderr.write("[sandbox] %s\n" % e)
        sys.exit(126)


if __name__ == "__main__":
    main()
