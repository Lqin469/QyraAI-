package com.qyra.ai.terminal

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 真实本地 shell（不需要 root）。
 *
 * 不是 PTY：用 App 自己的 uid 起 `/system/bin/sh -c "<命令>"`，没有 termios、
 * 没有窗口大小，所以 vi/top 这类全屏程序跑不起来。换来的是零依赖、不越权：
 * 进程能碰到的文件就是 App 自己有权碰的。
 *
 * 线程纪律：快照只在主线程写（IO 线程一律 post 回来），这样 UI 永远看到
 * 自洽的一份数据，不用为并发读加锁。
 */
class QyraTerminal(
    rootDir: File,
    /** 单条命令的超时（秒）。可在运行中改：设置页改了立刻对下一条命令生效。 */
    initialTimeoutSeconds: Long = DEFAULT_TIMEOUT,
) {

    fun interface Listener {
        fun onChanged(snapshot: QyraTermSnapshot)
    }

    private val handler = Handler(Looper.getMainLooper())

    /**
     * root 必须 canonical 化。
     *
     * `Context.filesDir` 给的是 `/data/user/0/<pkg>/files`，而 `canonicalFile` 会解成
     * `/data/data/<pkg>/files` —— 同一个目录的两条路径。cd 走的是 canonical 路径，
     * 若 root 留着非 canonical 的那条，`renderCwd` 的前缀匹配就永远失败，
     * 表现是「cd .. 之后顶栏显示一长串绝对路径而不是 ~」。
     */
    private val root: File = runCatching { rootDir.canonicalFile }.getOrDefault(rootDir)
    private val workspace: File = File(root, WORKSPACE_DIR)
    private val shell = File(SHELL_PATH)
    private val ids = AtomicLong(0)
    private val running = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "qyra-term-worker").apply { isDaemon = true }
    }

    /** 超时可改：重建整个实例会丢掉终端历史与 cwd，改一个数不该付这个代价。 */
    @Volatile
    var timeoutSeconds: Long = initialTimeoutSeconds.coerceIn(MIN_TIMEOUT, MAX_TIMEOUT)

    @Volatile
    private var disposed = false

    @Volatile
    private var process: Process? = null

    /** 被 interrupt() 主动杀掉的命令，退出码按 -1 记账而不是 137。 */
    @Volatile
    private var interrupted = false

    /**
     * 「刚点了停止，但子进程还没起来」。
     *
     * execute 一返回 running 就是 true，而 `pb.start()` 在 worker 线程上稍后才发生。
     * 这个窗口里 [process] 还是 null，直接 destroy 无从下手，那一下点击就等于没按。
     */
    @Volatile
    private var pendingInterrupt = false

    @Volatile
    private var cwd: File = workspace

    @Volatile
    private var state: QyraTermSnapshot

    /** 只在主线程读写，不需要 volatile。 */
    private var listener: Listener? = null

    /** 任何线程可读；读的是整份不可变快照，不存在读到半截的情况。 */
    val snapshot: QyraTermSnapshot
        get() = state

    init {
        root.mkdirs()
        workspace.mkdirs()
        val ready = shell.canExecute()
        state = QyraTermSnapshot(
            cwdLabel = QyraTermPaths.renderCwd(root.path, workspace.path),
            running = false,
            lastExit = null,
            lines = listOf(
                line(QyraTermKind.Meta, "本机 shell · App 私有目录（无需 root）"),
                line(QyraTermKind.Meta, "可用：ls / cat / echo / grep / find / df / ps / mkdir / rm / cp / mv / date / id"),
                line(QyraTermKind.Meta, "不可用：vi、apt/apk、需要 root 的命令；没有 PTY，交互式命令会挂在输入上"),
            ),
            ready = ready,
            unavailableReason = if (ready) null else "本机 /system/bin/sh 不可执行",
        )
    }

    /** 主线程调用。传 null 取消订阅。 */
    fun setListener(listener: Listener?) {
        if (disposed) return
        this.listener = listener
        listener?.onChanged(state)
    }

    /** 主线程调用。执行一条命令（内部串行化，不会并发跑两条）。 */
    fun execute(command: String) {
        if (disposed) return
        val cmd = command.trim()
        if (cmd.isEmpty()) return
        // 不排队：排队会让用户以为命令丢了，明确拒绝更容易理解。
        if (running.get()) {
            append(QyraTermKind.Meta, "上一条命令还在执行，按停止或等它结束")
            publish()
            return
        }
        if (!state.ready) {
            append(QyraTermKind.Command, cmd)
            append(QyraTermKind.Error, state.unavailableReason ?: "shell 不可用")
            publish()
            return
        }
        append(QyraTermKind.Command, cmd)
        if (runBuiltin(cmd)) {
            publish()
            return
        }
        running.set(true)
        update(running = true)
        publish()
        worker.execute { runProcess(cmd) }
    }

    /** 中断正在跑的命令。没有在跑则无副作用。 */
    fun interrupt() {
        if (disposed) return
        if (!running.get()) return
        interrupted = true
        val target = process
        if (target == null) {
            // worker 还没 start 出子进程，交给 runProcess 起来后自己处理。
            pendingInterrupt = true
            return
        }
        target.destroyForcibly()
    }

    /** 清屏，保留 cwd 与 lastExit。 */
    fun clear() {
        if (disposed) return
        state = state.copy(lines = emptyList())
        publish()
    }

    /** 清屏 + cwd 回到 rootDir。 */
    fun reset() {
        if (disposed) return
        cwd = workspace
        state = state.copy(
            cwdLabel = QyraTermPaths.renderCwd(root.path, workspace.path),
            lines = emptyList(),
        )
        publish()
    }

    /** 杀进程、清监听、关线程池。Activity 销毁时调用。 */
    fun dispose() {
        if (disposed) return
        disposed = true
        listener = null
        interrupted = true
        process?.destroyForcibly()
        process = null
        running.set(false)
        worker.shutdownNow()
    }

    // ---- 内建命令 ----

    /** 返回 true 表示已经处理完，不 exec 子进程。 */
    private fun runBuiltin(cmd: String): Boolean {
        // 命令名按第一个空白切，用户用 Tab 或连续空格都能落到同一个分支。
        val head = cmd.takeWhile { !it.isWhitespace() }
        val arg = cmd.drop(head.length).trim()
        when (head) {
            "clear", "cls" -> {
                // 只清屏、不调 clear()：那会把刚写进去的这条 Command 也抹掉，
                // 用户会看不到自己敲了什么。
                val keep = state.lines.lastOrNull()?.takeIf { it.kind == QyraTermKind.Command }
                state = state.copy(lines = listOfNotNull(keep), lastExit = 0)
                return true
            }
            "cd" -> {
                val target = QyraTermPaths.resolveCd(root.path, cwd.path, arg)
                if (target == null) {
                    append(QyraTermKind.Error, "cd: 没有这个目录: $arg")
                    update(lastExit = 1)
                } else {
                    cwd = File(target)
                    append(QyraTermKind.Meta, "→ " + QyraTermPaths.renderCwd(root.path, target))
                    update(cwdLabel = QyraTermPaths.renderCwd(root.path, target), lastExit = 0)
                }
                return true
            }
            "exit", "logout" -> {
                append(QyraTermKind.Meta, "终端是常驻的，没有可退出的会话")
                update(lastExit = 0)
                return true
            }
        }
        return false
    }

    // ---- 子进程 ----

    private fun runProcess(cmd: String) {
        val cwdAtStart = cwd
        var exit = 1
        var timedOut = false
        // 提到 try 外：finally 里拼文案要用它。
        var limit = timeoutSeconds
        var killed = false
        var failure: String? = null
        try {
            val pb = ProcessBuilder(SHELL_PATH, "-c", cmd)
                .directory(cwdAtStart)
                .redirectErrorStream(true)
            val env = pb.environment()
            env["HOME"] = root.path
            env["PWD"] = cwdAtStart.path
            // TMPDIR 指到 App 的 cache：root 是 <data>/files/terminal，
            // 往上两跳才是 <data>，它下面的 cache 才是系统认的那个临时目录。
            // 少了这一步，`tar`、部分 coreutils 会因为找不到 /tmp 直接失败。
            val tmp = root.parentFile?.parentFile?.let { File(it, "cache") }
            if (tmp != null && tmp.isDirectory) env["TMPDIR"] = tmp.path
            // PATH 必须显式给：进程环境被裁剪过时，连 ls 都会找不到。
            env["PATH"] = SHELL_PATH_DIRS
            env["TERM"] = "dumb"
            env["LANG"] = "en_US.UTF-8"
            env["LC_ALL"] = "en_US.UTF-8"

            val proc = pb.start()
            process = proc
            // 用户在上面的空窗里点过停止：进程一落地就杀掉。
            if (pendingInterrupt) {
                pendingInterrupt = false
                proc.destroyForcibly()
            }
            // 立刻关掉 stdin：多数从 stdin 读数据的命令会因此直接 EOF 返回，
            // 不必等到 20 秒超时。真正挂住的才交给超时兜底。
            runCatching { proc.outputStream.close() }

            val splitter = QyraLineSplitter()
            val reader = Thread({ pump(proc.inputStream, splitter) }, "qyra-term-reader")
            reader.isDaemon = true
            reader.start()

            // 判断与 finally 里的文案必须用同一个值，否则用户会看到「超时 30 秒」
            // 而实际是 20 秒被杀。所以 limit 在 try 之外只读一次快照。
            if (!proc.waitFor(limit, TimeUnit.SECONDS)) {
                timedOut = true
                proc.destroyForcibly()
                runCatching { proc.waitFor(2, TimeUnit.SECONDS) }
            }
            // 等读流线程把尾巴吐完，保证「退出码」那一行排在输出之后。
            reader.join(2000)
            killed = interrupted
            exit = if (timedOut || killed) -1 else runCatching { proc.exitValue() }.getOrDefault(-1)
        } catch (t: Throwable) {
            // 这里还在 IO 线程，不能直接改快照，攒到 finally 里统一 post。
            failure = t.message ?: t.javaClass.simpleName
            exit = 1
        } finally {
            process = null
            post {
                when {
                    failure != null -> append(QyraTermKind.Error, "执行失败: $failure")
                    timedOut -> append(
                        QyraTermKind.Error,
                        "超时 $limit 秒，已终止（可能是一条挂住的命令，或 `sleep` / `cat` 在等输入）",
                    )
                    killed -> append(QyraTermKind.Error, "已中断（退出码 -1）")
                    exit != 0 -> append(QyraTermKind.Error, "退出码 $exit")
                }
                interrupted = false
                pendingInterrupt = false
                running.set(false)
                state = state.copy(running = false, lastExit = exit)
                publish()
            }
        }
    }

    /** 读流：按 60ms 或 40 行攒批再回主线程，避免 `find /` 把主线程刷爆。 */
    private fun pump(stream: InputStream, splitter: QyraLineSplitter) {
        val batch = ArrayList<String>(BATCH_LINES)
        // 初值取 0 而不是当前时间：`echo hi; sleep 30` 这种「先吐一行再挂住」的命令，
        // 第一块数据读回来时若距 lastFlush 不到 60ms，就会一直攒在 batch 里，
        // 直到进程结束或超时才显示 —— 用户看到的是「命令像没反应」。
        var lastFlush = 0L
        try {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                val buf = CharArray(4096)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    batch.addAll(splitter.push(String(buf, 0, n)))
                    val now = System.currentTimeMillis()
                    if (batch.size >= BATCH_LINES || (batch.isNotEmpty() && now - lastFlush >= BATCH_MILLIS)) {
                        flushBatch(batch)
                        lastFlush = now
                    }
                }
            }
            splitter.flush()?.let { batch.add(it) }
            flushBatch(batch)
        } catch (_: Throwable) {
            // 进程被 destroyForcibly 时流会直接断，输出已读到的部分已经够了。
        }
    }

    private fun flushBatch(batch: MutableList<String>) {
        if (batch.isEmpty()) return
        val lines = ArrayList(batch)
        batch.clear()
        post {
            for (text in lines) append(QyraTermKind.Output, text)
            publish()
        }
    }

    // ---- 状态写入（只在主线程执行）----

    private fun append(kind: QyraTermKind, text: String) {
        val lines = (state.lines + line(kind, text)).takeLast(QyraTermSnapshot.MAX_LINES)
        state = state.copy(lines = lines)
    }

    private fun update(
        cwdLabel: String = state.cwdLabel,
        running: Boolean = state.running,
        lastExit: Int? = state.lastExit,
    ) {
        state = state.copy(cwdLabel = cwdLabel, running = running, lastExit = lastExit)
    }

    private fun line(kind: QyraTermKind, text: String): QyraTermLine =
        QyraTermLine(ids.incrementAndGet(), kind, sanitizeTermText(text))

    private fun publish() {
        if (disposed) return
        listener?.onChanged(state)
    }

    private fun post(block: () -> Unit) {
        if (disposed) return
        handler.post {
            if (!disposed) block()
        }
    }

    private companion object {
        const val SHELL_PATH = "/system/bin/sh"
        const val SHELL_PATH_DIRS = "/system/bin:/system/xbin:/product/bin:/vendor/bin"
        const val WORKSPACE_DIR = "workspace"
        const val DEFAULT_TIMEOUT = 20L
        const val MIN_TIMEOUT = 5L
        const val MAX_TIMEOUT = 600L
        const val BATCH_LINES = 40
        const val BATCH_MILLIS = 60L
    }
}
