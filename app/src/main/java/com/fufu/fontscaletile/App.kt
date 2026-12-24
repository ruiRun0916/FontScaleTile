package com.fufu.fontscaletile

import android.app.Application
import android.util.Log
import com.topjohnwu.superuser.Shell

/**
 * ============================================================
 * 8. App.kt —— Application 级初始化（libsu 默认 Shell.Builder）
 * ============================================================
 *
 * 在进程启动最早时机设置 libsu 的默认 Shell.Builder：
 *   · setTimeout(20L)                 —— su 命令超时（单位：秒，刻意对齐 libsu 库默认值 20s），
 *                                        避免首启 Root 授权弹窗等待过久导致 getShell 静默失败；
 *   · setFlags(FLAG_REDIRECT_STDERR) —— 把子进程 stderr 重定向进 Result.err，
 *                                        su / settings 报错时能在日志里看到真实原因，便于排障。
 *
 * 【不要用 FLAG_MOUNT_MASTER】该标志已被 libsu 标记为废弃，本工程不使用。
 *
 * 以下真实签名已用 javap 校验（core-5.2.2 的 classes.jar），非猜测：
 *   public static void Shell.setDefaultBuilder(Shell$Builder)
 *   public static Shell$Builder Shell$Builder.create()
 *   public abstract Shell$Builder Shell$Builder.setTimeout(long)
 *   public abstract Shell$Builder Shell$Builder.setFlags(int)
 *   public static final int Shell.FLAG_REDIRECT_STDERR
 */
class App : Application() {

    companion object {
        private const val TAG = "App"

        /**
         * su 命令超时时间，单位：秒。
         *
         * 取值 20 是**刻意对齐 libsu 的内部默认值**（javap 反编译 core-5.2.2 的
         * BuilderImpl 确认其默认 timeout = 20L），不无依据地偏离库默认；libsu 的
         * ShellImpl 用 `future.get(BuilderImpl.timeout, TimeUnit.SECONDS)` 等待
         * shell 就绪，超时抛 NoShellException("Unable to create a shell!") 且
         * 该异常只记日志、不触发回调（静默失败）。
         * 同时 20s 兼顾了「首次启动时 Root 管理器（KernelSU / Magisk）弹窗需用户
         * 手动点允许」的响应时间：设得过短（例如 10s）会让用户在弹窗上停留超时后
         * getShell 静默失败，用户点了按钮却看不到任何「Root 已就绪 / 未获得」提示。
         */
        private const val SHELL_TIMEOUT_SECONDS = 20L
    }

    override fun onCreate() {
        super.onCreate()

        // 全局默认 Builder：所有 Shell.cmd(...) 在未显式指定时都会走这个配置
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setTimeout(SHELL_TIMEOUT_SECONDS)
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
        )

        Log.d(TAG, "libsu 默认 Shell.Builder 已初始化 (timeout=${SHELL_TIMEOUT_SECONDS}s, redirectStderr)")
    }
}
