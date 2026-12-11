import SwiftUI
import VisionKit
import HidariteShared

/// 受信アプリの QR コードを読み取る画面。hidarite の URL を読めたら onScan を 1 回だけ呼ぶ。
struct QRScannerView: View {
    let onScan: (Endpoint) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var message = "PC に出ている QR コードを写してください"

    var body: some View {
        NavigationStack {
            Group {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    ScannerRepresentable { payload in
                        if let endpoint = Endpoint.companion.parse(text: payload) {
                            onScan(endpoint)
                            dismiss()
                            return true
                        }
                        message = "hidarite の QR コードではありません"
                        return false
                    }
                    .ignoresSafeArea()
                    .overlay(alignment: .bottom) {
                        Text(message)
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
            .navigationTitle("QR コードで接続")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("閉じる") { dismiss() }
                }
            }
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
