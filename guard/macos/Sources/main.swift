import Foundation

// 灰屏锁的 macOS 执行端
// daemon <目录>          常驻，唯一有权修改状态的进程
// lock <目录> <秒>       请求锁定，已锁定时只能延长
// status <目录>          查看剩余时间
// 没有 unlock 命令

let maxLock: Double = 12 * 3600
let tickMs: UInt32 = 250
let persistEvery: Double = 5

struct State: Codable {
    var version = 1
    var remaining: Double
    var original: Filter.Snapshot
}

/// 包含睡眠时间的单调时钟，改系统时间不影响它。
func monotonic() -> Double { Double(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)) / 1e9 }

func log(_ s: String) {
    let f = DateFormatter(); f.dateFormat = "HH:mm:ss.SSS"
    print("\(f.string(from: Date())) \(s)"); fflush(stdout)
}

/// 用 osascript 发送通知
func notify(_ title: String, _ text: String) {
    let p = Process()
    p.executableURL = URL(fileURLWithPath: "/usr/bin/osascript")
    p.arguments = ["-e", "on run a", "-e", "display notification (item 2 of a) with title (item 1 of a)",
                   "-e", "end run", title, text]
    do { try p.run() } catch { log("通知发送失败: \(error)") }
}

let args = CommandLine.arguments
guard args.count >= 3 else { print("用法: kantodo-guard daemon|lock|status <目录> [秒]"); exit(2) }
let dir = URL(fileURLWithPath: args[2], isDirectory: true)
let stateURL = dir.appendingPathComponent("state.json")
let requestURL = dir.appendingPathComponent("request")

func save(_ s: State) throws { try JSONEncoder().encode(s).write(to: stateURL, options: .atomic) }

func runDaemon() -> Never {
    guard let filter = Filter() else { log("灰度接口不可用"); exit(1) }
    var state: State?

    if FileManager.default.fileExists(atPath: stateURL.path) {
        if let d = try? Data(contentsOf: stateURL),
           let s = try? JSONDecoder().decode(State.self, from: d),
           s.version == 1, s.remaining.isFinite, s.remaining > 0 {
            state = s
            state!.remaining = min(s.remaining, maxLock)
            log("恢复锁定，剩余 \(Int(state!.remaining))s")
        } else {
            // 状态异常时宁可提前解锁
            log("状态文件无效，恢复彩色")
            filter.disableGray()
            try? FileManager.default.removeItem(at: stateURL)
        }
    }
    log("守护进程启动 pid=\(getpid())")

    var last = monotonic()
    var lastPersist = last
    while true {
        let now = monotonic()
        let delta = now - last
        last = now

        if let raw = try? String(contentsOf: requestURL, encoding: .utf8) {
            try? FileManager.default.removeItem(at: requestURL)
            if let sec = Double(raw.trimmingCharacters(in: .whitespacesAndNewlines)), sec.isFinite, sec > 0 {
                let want = min(sec, maxLock)
                let fresh = state == nil
                var s = state ?? State(remaining: 0, original: filter.snapshot())
                s.remaining = max(s.remaining, want)
                do {
                    try save(s)  // 先保存原始设置再变灰
                    state = s; lastPersist = now
                    log("锁定，剩余 \(Int(s.remaining))s，原设置 \(s.original)")
                    if fresh {
                        notify("屏幕已变灰", "该离开电脑了。约 \(Int((s.remaining / 60).rounded(.up))) 分钟后自动恢复，期间无法关闭。")
                    }
                } catch { log("状态写入失败，不锁定: \(error)") }
            } else { log("忽略无效请求") }
        } else if state != nil {
            state!.remaining -= delta
        }

        if let s = state {
            if s.remaining <= 0 {
                filter.restore(s.original)
                try? FileManager.default.removeItem(at: stateURL)
                state = nil
                log("到点恢复，当前 \(filter.snapshot())")
                notify("屏幕已恢复彩色", "这一轮坚持下来了。")
            } else {
                if !filter.isGray { filter.enableGray(); log("变灰（剩余 \(Int(s.remaining))s）") }
                if now - lastPersist >= persistEvery { try? save(s); lastPersist = now }
            }
        }
        usleep(tickMs * 1000)
    }
}

switch args[1] {
case "daemon":
    try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    runDaemon()
case "lock":
    guard args.count == 4, let s = Double(args[3]), s > 0 else { print("需要秒数"); exit(2) }
    try "\(s)".write(to: requestURL, atomically: true, encoding: .utf8)
case "status":
    if let d = try? Data(contentsOf: stateURL), let s = try? JSONDecoder().decode(State.self, from: d) {
        print("锁定中，剩余约 \(Int(s.remaining))s")
    } else { print("未锁定") }
default:
    print("未知命令"); exit(2)
}
