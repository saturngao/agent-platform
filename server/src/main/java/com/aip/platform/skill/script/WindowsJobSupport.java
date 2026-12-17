package com.aip.platform.skill.script;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Kernel32Util;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.List;

/**
 * Windows Job Object 支撑（8.4，design D9）
 *
 * <p>JNA 的 {@code Kernel32} 接口未覆盖 Job API（5.17 无 CreateJobObject 等方法），
 * 这里自定义 {@code StdCallLibrary} 绑定 + 手写结构体。为每个脚本进程创建 Job：
 * {@code JOB_OBJECT_LIMIT_PROCESS_MEMORY}（内存限额）+
 * {@code JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE}（句柄关闭即杀进程树，防孤儿）。
 * 超时终止用 {@code TerminateJobObject}，可杀掉脚本派生的全部子孙进程。</p>
 *
 * <p>仅在 Windows 且沙箱启用时由 {@link PythonScriptExecutor} 惰性加载；
 * JNA 依赖缺失时构造抛异常，调用方降级 {@code destroyForcibly} 并 WARN，不阻断执行。</p>
 */
@Slf4j
public class WindowsJobSupport {

    /** Job 限额标志（WinBase.h） */
    static final int JOB_OBJECT_LIMIT_PROCESS_MEMORY = 0x00000100;
    static final int JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000;

    /** JobObjectInformationClass：extended limits = 9 */
    private static final int JobObjectExtendedLimitInformation = 9;

    private final JobApi api;

    public WindowsJobSupport() {
        this.api = Native.load("kernel32", JobApi.class);
    }

    /** kernel32 Job API 子集（JNA Kernel32 未提供，自行绑定） */
    interface JobApi extends StdCallLibrary {
        WinNT.HANDLE CreateJobObjectW(Pointer lpJobAttributes, Pointer lpName);

        boolean SetInformationJobObject(WinNT.HANDLE hJob, int infoClass,
                                        JOBOBJECT_EXTENDED_LIMIT_INFORMATION info,
                                        WinDef.DWORD dwInfoLength);

        boolean AssignProcessToJobObject(WinNT.HANDLE hJob, WinNT.HANDLE hProcess);

        boolean TerminateJobObject(WinNT.HANDLE hJob, int exitCode);

        boolean CloseHandle(WinNT.HANDLE hObject);

        WinNT.HANDLE OpenProcess(int access, boolean inherit, int pid);

        int GetCurrentProcess();
    }

    /** IO 计数（结构体占位，Job extended limits 必需字段） */
    public static class IO_COUNTERS extends Structure {
        public long readOperationCount;
        public long writeOperationCount;
        public long otherOperationCount;
        public long readTransferCount;
        public long writeTransferCount;
        public long otherTransferCount;

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("readOperationCount", "writeOperationCount",
                    "otherOperationCount", "readTransferCount", "writeTransferCount",
                    "otherTransferCount");
        }
    }

    /**
     * Job 基本限额（x64 布局：LARGE_INTEGER=8B，DWORD=4B，SIZE_T=8B，ULONG_PTR=8B；
     * JNA Structure 按原生对齐规则自动补 padding，字段类型必须与宽度严格一致）。
     */
    public static class JOBOBJECT_BASIC_LIMIT_INFORMATION extends Structure {
        public long PerProcessUserTimeLimit;   // LARGE_INTEGER
        public long PerJobUserTimeLimit;       // LARGE_INTEGER
        public int LimitFlags;                 // DWORD
        public long MinimumWorkingSetSize;     // SIZE_T
        public long MaximumWorkingSetSize;     // SIZE_T
        public int ActiveProcessLimit;         // DWORD
        public long Affinity;                  // ULONG_PTR
        public int PriorityClass;              // DWORD
        public int SchedulingClass;            // DWORD

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("PerProcessUserTimeLimit", "PerJobUserTimeLimit",
                    "LimitFlags", "MinimumWorkingSetSize", "MaximumWorkingSetSize",
                    "ActiveProcessLimit", "Affinity", "PriorityClass", "SchedulingClass");
        }
    }

    /** Job 扩展限额（含进程内存上限） */
    public static class JOBOBJECT_EXTENDED_LIMIT_INFORMATION extends Structure {
        public JOBOBJECT_BASIC_LIMIT_INFORMATION BasicLimitInformation;
        public IO_COUNTERS IoInfo;
        public long ProcessMemoryLimit;
        public long JobMemoryLimit;
        public long PeakProcessMemoryUsed;
        public long PeakJobMemoryUsed;

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("BasicLimitInformation", "IoInfo", "ProcessMemoryLimit",
                    "JobMemoryLimit", "PeakProcessMemoryUsed", "PeakJobMemoryUsed");
        }
    }

    /**
     * 把进程纳入新 Job（限额 memLimitMb + 关句柄杀树）
     *
     * @return Job 句柄包装（进程结束后须调用 {@link #release}）
     */
    public Job assign(Process process, int memLimitMb) {
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION info = new JOBOBJECT_EXTENDED_LIMIT_INFORMATION();
        info.BasicLimitInformation = new JOBOBJECT_BASIC_LIMIT_INFORMATION();
        info.IoInfo = new IO_COUNTERS();
        if (memLimitMb > 0) {
            info.ProcessMemoryLimit = (long) memLimitMb * 1024 * 1024;
            info.BasicLimitInformation.LimitFlags =
                    JOB_OBJECT_LIMIT_PROCESS_MEMORY | JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        } else {
            info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        }
        info.write();

        WinNT.HANDLE job = api.CreateJobObjectW(null, null);
        if (job == null || WinBaseInvalid.isInvalid(job)) {
            throw new IllegalStateException("CreateJobObjectW 失败：" + Kernel32Util.getLastErrorMessage());
        }
        try {
            if (!api.SetInformationJobObject(job, JobObjectExtendedLimitInformation,
                    info, new WinDef.DWORD(info.size()))) {
                throw new IllegalStateException("SetInformationJobObject 失败：" + Kernel32Util.getLastErrorMessage());
            }
            WinNT.HANDLE proc = api.OpenProcess(0x0100 | 0x0001, false, (int) process.pid());
            if (proc == null || WinBaseInvalid.isInvalid(proc)) {
                throw new IllegalStateException("OpenProcess 失败 pid=" + process.pid()
                        + "：" + Kernel32Util.getLastErrorMessage());
            }
            try {
                if (!api.AssignProcessToJobObject(job, proc)) {
                    throw new IllegalStateException("AssignProcessToJobObject 失败："
                            + Kernel32Util.getLastErrorMessage());
                }
            } finally {
                api.CloseHandle(proc);
            }
        } catch (RuntimeException e) {
            api.CloseHandle(job);
            throw e;
        }
        return new Job(job);
    }

    /** 终止 Job 内全部进程（进程树终止） */
    public void terminate(Object job) {
        if (job instanceof Job j && j.handle != null) {
            api.TerminateJobObject(j.handle, 1);
        }
    }

    /** 释放 Job 句柄（KILL_ON_JOB_CLOSE 确保进程树随句柄销毁） */
    public void release(Object job) {
        if (job instanceof Job j && j.handle != null) {
            api.CloseHandle(j.handle);
            j.handle = null;
        }
    }

    /** 静态加载探测：JNA 可用返回 true（供测试与降级判断） */
    public static boolean available() {
        try {
            Native.load("kernel32", JobApi.class);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 句柄无效判定（INVALID_HANDLE_VALUE） */
    private static final class WinBaseInvalid {
        static boolean isInvalid(WinNT.HANDLE h) {
            return h == null || h.getPointer() == null
                    || new WinNT.HANDLE(Pointer.createConstant(-1)).equals(h);
        }
    }

    /** Job 句柄包装（不透明裸句柄 + 显式释放语义） */
    static final class Job {
        private WinNT.HANDLE handle;

        Job(WinNT.HANDLE handle) {
            this.handle = handle;
        }
    }
}
