import Foundation

/// 受信アプリへの WebSocket。切れたら 1 秒後に張り直す。
@MainActor
final class Connection: ObservableObject {
    enum State { case idle, connecting, open, closed }

    @Published private(set) var state: State = .idle
    var onOpen: () -> Void = {}
    /// PC から 1 行届いたとき
    var onMessage: (String) -> Void = { _ in }

    private var task: URLSessionWebSocketTask?
    private var url: URL?

    func connect(host: String, port: Int, token: String) {
        var components = URLComponents()
        components.scheme = "ws"
        components.host = host
        components.port = port
        components.path = "/ws"
        components.queryItems = [URLQueryItem(name: "t", value: token)]
        url = components.url
        open()
    }

    func send(_ line: String) {
        guard state == .open, let task else { return }
        task.send(.string(line)) { _ in }
    }

    private func open() {
        guard let url else { return }
        state = .connecting
        let task = URLSession.shared.webSocketTask(with: url)
        self.task = task
        task.resume()
        // URLSessionWebSocketTask には「開いた」通知が無いので、最初の受信待ちと ping で確かめる
        task.sendPing { [weak self] error in
            Task { @MainActor in
                guard let self else { return }
                if error == nil {
                    self.state = .open
                    self.onOpen()
                    self.receiveLoop(task)
                } else {
                    self.reconnectLater()
                }
            }
        }
    }

    private func receiveLoop(_ task: URLSessionWebSocketTask) {
        task.receive { [weak self] result in
            Task { @MainActor in
                guard let self else { return }
                switch result {
                case .success(let message):
                    if case .string(let text) = message { self.onMessage(text) }
                    self.receiveLoop(task)
                case .failure: self.reconnectLater()
                }
            }
        }
    }

    private func reconnectLater() {
        state = .closed
        task?.cancel(with: .goingAway, reason: nil)
        task = nil
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in
            self?.open()
        }
    }
}
