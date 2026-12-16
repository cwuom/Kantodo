import Foundation

/// 系统灰度滤镜。使用私有接口，符号在运行时查找，缺失时返回 nil。
final class Filter {
    private typealias SetBool = @convention(c) (Bool) -> Void
    private typealias GetBool = @convention(c) () -> Bool
    private typealias GetCategory = @convention(c) (Int32) -> Bool
    private typealias SetCategory = @convention(c) (Int32, Bool) -> Void
    private typealias GetType = @convention(c) (Int32) -> Int32
    private typealias SetType = @convention(c) (Int32, Int32) -> Void

    private static let colorCategory: Int32 = 1

    private let setGray: SetBool
    private let getGray: GetBool
    private let getCategory: GetCategory
    private let setCategory: SetCategory
    private let getType: GetType
    private let setType: SetType

    /// 锁定前的滤镜设置，到点后恢复。
    struct Snapshot: Codable, Equatable {
        var gray: Bool
        var filterEnabled: Bool
        var filterType: Int32
    }

    init?() {
        func load<T>(_ lib: String, _ name: String, _ type: T.Type) -> T? {
            guard let h = dlopen(lib, RTLD_NOW), let s = dlsym(h, name) else { return nil }
            return unsafeBitCast(s, to: type)
        }
        let ua = "/System/Library/PrivateFrameworks/UniversalAccess.framework/UniversalAccess"
        let ma = "/System/Library/Frameworks/MediaAccessibility.framework/MediaAccessibility"
        guard let a = load(ua, "UAGrayscaleSetEnabled", SetBool.self),
              let b = load(ua, "UAGrayscaleIsEnabled", GetBool.self),
              let c = load(ma, "MADisplayFilterPrefGetCategoryEnabled", GetCategory.self),
              let d = load(ma, "MADisplayFilterPrefSetCategoryEnabled", SetCategory.self),
              let e = load(ma, "MADisplayFilterPrefGetType", GetType.self),
              let f = load(ma, "MADisplayFilterPrefSetType", SetType.self)
        else { return nil }
        (setGray, getGray, getCategory, setCategory, getType, setType) = (a, b, c, d, e, f)
    }

    func snapshot() -> Snapshot {
        Snapshot(gray: getGray(),
                 filterEnabled: getCategory(Self.colorCategory),
                 filterType: getType(Self.colorCategory))
    }

    var isGray: Bool { getGray() }
    func enableGray() { setGray(true) }
    func disableGray() { setGray(false) }

    func restore(_ s: Snapshot) {
        setGray(s.gray)
        setType(Self.colorCategory, s.filterType)
        setCategory(Self.colorCategory, s.filterEnabled)
    }
}
