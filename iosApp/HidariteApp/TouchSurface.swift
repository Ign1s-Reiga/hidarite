// 下書き: Mac の Xcode でまだビルドしていない
import SwiftUI
import UIKit
import HidariteShared

/// 生のタッチ点をそのまま Kotlin の Controller に渡す面。
/// SwiftUI 標準のジェスチャーは複数の指の座標を扱いにくいので、UIKit で受ける。
struct TouchSurface: UIViewRepresentable {
    let controller: Controller

    func makeUIView(context: Context) -> TouchSurfaceView {
        let view = TouchSurfaceView()
        view.controller = controller
        return view
    }

    func updateUIView(_ uiView: TouchSurfaceView, context: Context) {
        uiView.controller = controller
    }
}

final class TouchSurfaceView: UIView {
    var controller: Controller?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isMultipleTouchEnabled = true
        backgroundColor = .clear
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            let p = touch.location(in: self)
            controller?.pointerDown(id: id(of: touch), x: Float(p.x), y: Float(p.y), timeMs: ms(touch))
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            let p = touch.location(in: self)
            controller?.pointerMove(id: id(of: touch), x: Float(p.x), y: Float(p.y), timeMs: ms(touch))
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            controller?.pointerUp(id: id(of: touch), timeMs: ms(touch))
        }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            controller?.pointerCancel(id: id(of: touch))
        }
    }

    /// UITouch は指が離れるまで同じオブジェクトなので、その識別子を指の ID にする
    private func id(of touch: UITouch) -> Int64 {
        Int64(ObjectIdentifier(touch).hashValue)
    }

    private func ms(_ touch: UITouch) -> Int64 {
        Int64(touch.timestamp * 1000)
    }
}
