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

    /// 触れている指ごとの丸（Web 版の .touch-dot と同じ見た目）
    private var dots: [ObjectIdentifier: CALayer] = [:]
    private let dotSize: CGFloat = 56

    override init(frame: CGRect) {
        super.init(frame: frame)
        isMultipleTouchEnabled = true
        backgroundColor = .clear
        clipsToBounds = true
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            let p = touch.location(in: self)
            controller?.pointerDown(id: id(of: touch), x: Float(p.x), y: Float(p.y), timeMs: ms(touch))
            showDot(for: touch, at: p)
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            let p = touch.location(in: self)
            controller?.pointerMove(id: id(of: touch), x: Float(p.x), y: Float(p.y), timeMs: ms(touch))
            moveDot(for: touch, to: p)
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            controller?.pointerUp(id: id(of: touch), timeMs: ms(touch))
            hideDot(for: touch)
        }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            controller?.pointerCancel(id: id(of: touch))
            hideDot(for: touch)
        }
    }

    private func showDot(for touch: UITouch, at point: CGPoint) {
        let dot = CALayer()
        dot.bounds = CGRect(x: 0, y: 0, width: dotSize, height: dotSize)
        dot.cornerRadius = dotSize / 2
        dot.backgroundColor = UIColor.white.withAlphaComponent(0.12).cgColor
        dot.borderColor = UIColor.white.withAlphaComponent(0.25).cgColor
        dot.borderWidth = 1
        withoutAnimation { dot.position = point }
        layer.addSublayer(dot)
        dots[ObjectIdentifier(touch)] = dot
    }

    private func moveDot(for touch: UITouch, to point: CGPoint) {
        guard let dot = dots[ObjectIdentifier(touch)] else { return }
        // 既定のアニメーションが付くと指から遅れて見えるので切る
        withoutAnimation { dot.position = point }
    }

    private func hideDot(for touch: UITouch) {
        guard let dot = dots.removeValue(forKey: ObjectIdentifier(touch)) else { return }
        CATransaction.begin()
        CATransaction.setAnimationDuration(0.15)
        CATransaction.setCompletionBlock { dot.removeFromSuperlayer() }
        dot.opacity = 0
        CATransaction.commit()
    }

    private func withoutAnimation(_ change: () -> Void) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }

    /// UITouch は指が離れるまで同じオブジェクトなので、その識別子を指の ID にする
    private func id(of touch: UITouch) -> Int64 {
        Int64(ObjectIdentifier(touch).hashValue)
    }

    private func ms(_ touch: UITouch) -> Int64 {
        Int64(touch.timestamp * 1000)
    }
}
