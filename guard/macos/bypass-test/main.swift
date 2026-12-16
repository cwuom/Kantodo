import Foundation

// 模拟用户在系统设置里关掉灰度，测量多久被改回来。
guard let f = Filter() else { print("接口不可用"); exit(1) }
guard f.isGray else { print("当前不是灰色，无法测试"); exit(1) }
for i in 1...5 {
    f.disableGray()
    let off = !f.isGray
    let t = clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)
    var ms = -1.0
    while ms < 3000 {
        ms = Double(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW) - t) / 1e6
        if f.isGray { break }
        usleep(5000)
    }
    print("第\(i)次 关闭成功=\(off) 恢复灰色=\(f.isGray) 用时=\(Int(ms))ms")
    usleep(700_000)
}
