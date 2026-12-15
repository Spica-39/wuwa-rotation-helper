package com.wuwa.vision.config;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import lombok.extern.slf4j.Slf4j;

/**
 * 运行环境诊断：托盘能不能注册，往往取决于"进程处于什么上下文"。
 *
 * <p>排查托盘问题时最需要对比的三件事：
 * <ul>
 *   <li><b>完整性级别</b>：Low / Medium / High。UIPI 会阻止低完整性进程
 *       向资源管理器（Medium）发送 {@code Shell_NotifyIcon} 的注册消息，
 *       返回 ERROR_ACCESS_DENIED(5)，而 JDK 不检查返回值。</li>
 *   <li><b>是否在 Job 对象里</b>：被沙箱/启动器装进 Job 的进程常常同时被降权。</li>
 *   <li><b>会话 ID</b>：跨会话（例如以服务身份启动）拿不到用户桌面上的托盘。</li>
 * </ul>
 * 这三项都只读，失败时返回 unknown，不影响主流程。
 */
@Slf4j
public final class EnvDiagnostics {

    private EnvDiagnostics() {
    }

    /**
     * JNA 5.13 的 WinNT 里没有这个常量（值来自 winnt.h：TokenIntegrityLevel = 25）。
     */
    private static final int TOKEN_INTEGRITY_LEVEL = 25;

    /**
     * JNA 5.13 的 Kernel32 接口没有映射 IsProcessInJob，自己声明一个。
     */
    private interface Kernel32Ext extends com.sun.jna.Library {
        Kernel32Ext INSTANCE = com.sun.jna.Native.load("kernel32", Kernel32Ext.class);

        boolean IsProcessInJob(WinNT.HANDLE processHandle, WinNT.HANDLE jobHandle,
                               WinDef.BOOLByReference result);
    }

    /**
     * JNA 5.13 的 GetTokenInformation 只接受 Structure，这里要裸缓冲区，另声明一个。
     */
    private interface Advapi32Ext extends com.sun.jna.Library {
        Advapi32Ext INSTANCE = com.sun.jna.Native.load("advapi32", Advapi32Ext.class);

        boolean GetTokenInformation(WinNT.HANDLE tokenHandle, int informationClass,
                                    Pointer information, int informationLength,
                                    IntByReference returnLength);
    }

    /**
     * 一句话描述当前进程的启动上下文，直接写日志。
     */
    public static String describe() {
        return "完整性级别=" + integrityLevel()
                + ", 在Job对象中=" + inJobObject()
                + ", 会话ID=" + sessionId();
    }

    /**
     * 是否处于低完整性级别（Low IL）。
     *
     * <p>低完整性进程无法向资源管理器（中完整性）的通知区域注册图标：
     * 系统返回 ERROR_ACCESS_DENIED，而 JDK 不检查返回值，表现为"日志说成功、托盘没图标"。
     */
    public static boolean isLowIntegrity() {
        return integrityLevel().startsWith("低");
    }

    /**
     * 读进程令牌的完整性级别。
     *
     * @return 中文级别名；读不到时返回 {@code unknown(错误码)}
     */
    public static String integrityLevel() {
        WinNT.HANDLEByReference token = new WinNT.HANDLEByReference();
        if (!Advapi32.INSTANCE.OpenProcessToken(Kernel32.INSTANCE.GetCurrentProcess(),
                WinNT.TOKEN_QUERY, token)) {
            return "unknown(" + Kernel32.INSTANCE.GetLastError() + ")";
        }
        try {
            IntByReference size = new IntByReference();
            // 第一次调用拿所需缓冲区大小
            Advapi32Ext.INSTANCE.GetTokenInformation(token.getValue(),
                    TOKEN_INTEGRITY_LEVEL, Pointer.NULL, 0, size);
            if (size.getValue() <= 0) {
                return "unknown(size)";
            }
            Memory buf = new Memory(size.getValue());
            if (!Advapi32Ext.INSTANCE.GetTokenInformation(token.getValue(),
                    TOKEN_INTEGRITY_LEVEL, buf, size.getValue(), size)) {
                return "unknown(" + Kernel32.INSTANCE.GetLastError() + ")";
            }
            // TOKEN_MANDATORY_LABEL { SID_AND_ATTRIBUTES { PSID Sid; DWORD Attributes; } }
            Pointer sid = buf.getPointer(0);
            int subCount = sid.getByte(1) & 0xFF;      // SID 的子授权个数
            int rid = sid.getInt(8 + (subCount - 1) * 4);  // 最后一个子授权 = 完整性 RID
            return switchRid(rid);
        } catch (Throwable t) {
            return "unknown(" + t.getClass().getSimpleName() + ")";
        } finally {
            Kernel32.INSTANCE.CloseHandle(token.getValue());
        }
    }

    private static String switchRid(int rid) {
        switch (rid) {
            case 0x1000:
                return "低(Low)";
            case 0x2000:
                return "中(Medium)";
            case 0x3000:
                return "高(High/管理员)";
            case 0x4000:
                return "系统(System)";
            case 0x5000:
                return "受保护(Protected)";
            default:
                return "0x" + Integer.toHexString(rid);
        }
    }

    /**
     * 当前进程是否被放进某个 Job 对象（沙箱、IDE 启动器、CI 常见）。
     */
    public static boolean inJobObject() {
        try {
            WinDef.BOOLByReference inJob = new WinDef.BOOLByReference();
            boolean ok = Kernel32Ext.INSTANCE.IsProcessInJob(
                    Kernel32.INSTANCE.GetCurrentProcess(), null, inJob);
            return ok && inJob.getValue().booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 当前进程所在会话 ID；读不到返回 -1。
     */
    public static int sessionId() {
        try {
            IntByReference sid = new IntByReference(-1);
            if (Kernel32.INSTANCE.ProcessIdToSessionId(
                    Kernel32.INSTANCE.GetCurrentProcessId(), sid)) {
                return sid.getValue();
            }
        } catch (Throwable ignored) {
            // 诊断信息，失败不影响主流程
        }
        return -1;
    }
}
