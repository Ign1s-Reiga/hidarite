import SwiftUI
import VisionKit
import HidariteShared

/// QR コードを読み取る画面。accept が true を返したら（受け付けたら）閉じる。
struct QRScannerView: View {
    let title: String
    /// 読み取る前に出す案内
    let prompt: String
    /// 受け付けない QR コードを読んだときに出す文
    let rejection: String
    let accept: (String) -> Bool
    @Environment(\.dismiss) private var dismiss
    @State private var message: String?

    var body: some View {
        NavigationStack {
            Group {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    ScannerRepresentable { payload in
                        if accept(payload) {
                            dismiss()
                            return true
                        }
                        message = rejection
                        return false
                    }
                    .ignoresSafeArea()
                    .overlay(alignment: .bottom) {
                        Text(message ?? prompt)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .glassEffect()
                            .padding(.bottom, 32)
                    }
                } else {
                    ContentUnavailableView(
                        "カメラが使えません",
                        systemImage: "camera",
                        description: Text("「設定」で hidarite にカメラの使用を許可してください。")
                    )
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("閉じる") { dismiss() }
                }
            }
        }
    }
}

extension QRScannerView {
    /// 受信アプリの QR コードを読む。hidarite の URL を読めたら onScan を 1 回だけ呼ぶ。
    init(onScan: @escaping (Endpoint) -> Void) {
        self.init(title: "QR コードで接続", prompt: "PC に出ている QR コードを写してください", rejection: "hidarite の QR コードではありません") { payload in
            guard let endpoint = Endpoint.companion.parse(text: payload) else { return false }
            onScan(endpoint)
            return true
        }
    }
}

/// VisionKit の DataScannerViewController を SwiftUI で使うための包み。
private struct ScannerRepresentable: UIViewControllerRepresentable {
    /// 読み取った文字列を渡す。true を返すと、それ以降は読み取っても知らせない。
    let onPayload: (String) -> Bool

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])],
            qualityLevel: .balanced,
            recognizesMultipleItems: false,
            isHighFrameRateTrackingEnabled: false,
            isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        context.coordinator.onPayload = onPayload
        // 画面に出たあとでないと読み取りを始められないので、ここで始める
        if !scanner.isScanning {
            try? scanner.startScanning()
        }
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(onPayload: onPayload)
    }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var onPayload: (String) -> Bool
        private var done = false

        init(onPayload: @escaping (String) -> Bool) {
            self.onPayload = onPayload
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            handle(addedItems)
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didTapOn item: RecognizedItem) {
            handle([item])
        }

        private func handle(_ items: [RecognizedItem]) {
            guard !done else { return }
            for item in items {
                guard case .barcode(let barcode) = item, let payload = barcode.payloadStringValue else { continue }
                if onPayload(payload) {
                    done = true
                    return
                }
            }
        }
    }
}
