import SwiftUI
import HidariteShared

struct ContentView: View {
    @StateObject private var connection = Connection()
    @State private var controller: Controller?
    @AppStorage("host") private var host = "192.168.0.10"
    @AppStorage("port") private var port = 7953
    @AppStorage("token") private var token = ""
    /// 2 本指を何度回すごとに 1 回回転させるか（ClientSettings.rotateStepDeg）。UserDefaults に保存する
    @AppStorage("rotateStepDeg") private var rotateStepDeg: Double = 15
    /// 2 本指でスライドした距離の何倍だけ動かすか（ClientSettings.panSpeed）
    @AppStorage("panSpeed") private var panSpeed: Double = 1.5
    /// 2 本指の操作を疑似タッチで送るか（ClientSettings.touchGestures）
    @AppStorage("touchGestures") private var touchGestures = ClientSettings.companion.DEFAULT_TOUCH_GESTURES
    @State private var showSettings = false
    @State private var showScanner = false
    /// PC から届いたプロファイルの状態
    @State private var profiles: ServerMessageProfiles?
    /// 受信アプリとクリスタ（コンパニオンモード）のつながり方
    @State private var companionState: CompanionState?
    /// 割り当てが変わるたびに増やして、ボタンなどを作り直す
    @State private var layoutVersion = 0
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ZStack {
            LinearGradient(colors: [.indigo.opacity(0.6), .black], startPoint: .topLeading, endPoint: .bottomTrailing)
                .ignoresSafeArea()

            if let controller {
                GeometryReader { geometry in
                    // 縦向きなら操作部を上、タッチパッドを下に置く。横向きなら操作部を左に置く
                    if geometry.size.height > geometry.size.width {
                        VStack(spacing: 16) {
                            HStack(alignment: .top, spacing: 16) {
                                ButtonPanel(controller: controller, columns: 3)
                                DialRow(controller: controller)
                            }
                            .id(layoutVersion)
                            TouchPad(controller: controller)
                        }
                        .padding()
                    } else {
                        HStack(spacing: 16) {
                            VStack(spacing: 16) {
                                ButtonPanel(controller: controller, columns: 2)
                                DialRow(controller: controller)
                            }
                            .id(layoutVersion)
                            .frame(maxWidth: 360)
                            TouchPad(controller: controller)
                        }
                        .padding()
                    }
                }
            }
        }
        .safeAreaInset(edge: .top) {
            StatusBar(
                state: connection.state,
                profiles: profiles,
                onOpenSettings: { showSettings = true }
            )
        }
        .sheet(isPresented: $showScanner) {
            QRScannerView(onScan: connect(to:))
        }
        .sheet(isPresented: $showSettings) {
            SettingsView(
                state: connection.state,
                host: $host,
                port: $port,
                token: $token,
                onConnect: { connection.connect(host: host, port: port, token: token) },
                onScan: connect(to:),
                rotateStepDeg: $rotateStepDeg,
                panSpeed: $panSpeed,
                touchGestures: $touchGestures,
                profiles: profiles,
                onSelectProfile: { name in controller?.selectProfile(name: name) },
                companionState: companionState,
                onPairCompanion: { url in controller?.pairCompanion(url: url) ?? false }
            )
        }
        .onAppear {
            let controller = Controller { line in
                Task { @MainActor in connection.send(line) }
            }
            controller.settings = currentSettings
            connection.onOpen = { controller.connected() }
            connection.onMessage = { line in
                let message = ServerMessages.shared.decode(line: line)
                if let state = message as? ServerMessageProfiles {
                    // PC から今のプロファイルが届いたら、その割り当てで画面を作り直す
                    if state.current.layout != controller.layout {
                        controller.applyLayout(next: state.current.layout)
                        layoutVersion += 1
                    }
                    profiles = state
                } else if let status = message as? ServerMessageCompanionStatus {
                    companionState = status.state
                }
            }
            self.controller = controller
            if token.isEmpty {
                // まだ一度もつないでいないなら、まず QR コードを読んでもらう
                showScanner = true
            } else {
                connection.connect(host: host, port: port, token: token)
            }
        }
        .onChange(of: rotateStepDeg) { _, _ in controller?.settings = currentSettings }
        .onChange(of: panSpeed) { _, _ in controller?.settings = currentSettings }
        .onChange(of: touchGestures) { _, _ in controller?.settings = currentSettings }
        .onChange(of: scenePhase, initial: true) { _, phase in
            // 開いている間は画面をスリープさせない
            UIApplication.shared.isIdleTimerDisabled = phase == .active
            // 裏に回ったら押しっぱなしのキーを全部離す
            if phase != .active { controller?.releaseAll() }
        }
    }

    private var currentSettings: ClientSettings {
        ClientSettings(rotateStepDeg: Float(rotateStepDeg), panSpeed: Float(panSpeed), touchGestures: touchGestures)
    }
}

/// ボタン群。押している間を取りたいので Button ではなくジェスチャーで作る。
extension ContentView {
    /// QR コードから読んだ接続先を覚えて、つなぐ
    fileprivate func connect(to endpoint: Endpoint) {
        host = endpoint.host
        port = Int(endpoint.port)
        token = endpoint.token
        connection.connect(host: host, port: port, token: token)
    }
}

/// 2 本指の操作を受けるタッチパッド。
private struct TouchPad: View {
    let controller: Controller

    var body: some View {
        TouchSurface(controller: controller)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))
            // Web 版と同じ操作の案内
            .overlay(alignment: .bottom) {
                Text("2本指: 拡大縮小・回転・移動 ／ 2本指タップ: 取り消し ／ 3本指タップ: やり直し")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .padding(.bottom, 16)
                    .allowsHitTesting(false)
            }
    }
}

/// つまみとなぞる帯を横に並べる。
private struct DialRow: View {
    let controller: Controller

    var body: some View {
        HStack(alignment: .bottom, spacing: 16) {
            let knobs = controller.knobs
            ForEach(Array(knobs.enumerated()), id: \.offset) { index, knob in
                // つまみが 2 つなら小さくして横に並べる
                KnobView(controller: controller, index: Int32(index), label: knob.label, size: knobs.count > 1 ? 128 : 180)
            }
            if let strip = controller.strip {
                StripView(controller: controller, label: strip.label)
            }
        }
    }
}

private struct ButtonPanel: View {
    let controller: Controller
    /// 横に並べる数。縦向きの画面では横に広いので増やす
    let columns: Int

    var body: some View {
        let buttons = controller.buttons
        GlassEffectContainer(spacing: 10) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: columns), spacing: 10) {
                ForEach(Array(buttons.enumerated()), id: \.offset) { index, spec in
                    KeyButton(label: spec.label, isHold: spec.mode == .hold) { pressed in
                        if pressed {
                            controller.buttonDown(index: Int32(index))
                        } else {
                            controller.buttonUp(index: Int32(index))
                        }
                    }
                }
            }
        }
    }
}

private struct KeyButton: View {
    let label: String
    let isHold: Bool
    let onChange: (Bool) -> Void
    @State private var pressed = false

    var body: some View {
        Text(label)
            .font(.headline)
            .frame(maxWidth: .infinity, minHeight: 72)
            .glassEffect(.regular.interactive(), in: .rect(cornerRadius: 22))
            .scaleEffect(pressed ? 0.96 : 1)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !pressed {
                            pressed = true
                            onChange(true)
                        }
                    }
                    .onEnded { _ in
                        pressed = false
                        onChange(false)
                    }
            )
    }
}

/// つまみ。回した角度の計算とキーへの変換は Kotlin の Controller に任せる。
/// 縦になぞる帯。スクロールホイールのように、溝の模様が指についてくる。
private struct StripView: View {
    let controller: Controller
    let label: String
    @State private var offset: Double = 0
    @State private var touching = false

    private let width: CGFloat = 64
    private let height: CGFloat = 180
    /// 溝の間隔
    private let spacing: Double = 24

    var body: some View {
        VStack(spacing: 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 22)
                    .fill(.clear)
                    .glassEffect(.regular.interactive(), in: .rect(cornerRadius: 22))
                Canvas { context, size in
                    // 模様は 1 周期ごとに同じなので、ずれを 0〜1 周期に収めて描く
                    let shift = offset.truncatingRemainder(dividingBy: spacing)
                    var y = (shift < 0 ? shift + spacing : shift) - spacing
                    while y < size.height {
                        context.fill(
                            Path(CGRect(x: 12, y: y, width: size.width - 24, height: 2)),
                            with: .color(.white.opacity(0.35))
                        )
                        y += spacing
                    }
                }
                // 上下の端を薄くして、円筒が奥へ回り込んでいるように見せる
                .mask(
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: 0),
                            .init(color: .black, location: 0.25),
                            .init(color: .black, location: 0.75),
                            .init(color: .clear, location: 1),
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                )
                .allowsHitTesting(false)
            }
            .frame(width: width, height: height)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .local)
                    .onChanged { value in
                        let y = Float(value.location.y)
                        if !touching {
                            touching = true
                            controller.stripBegin(y: y)
                        } else {
                            controller.stripMove(y: y)
                            offset = Double(controller.stripOffset)
                        }
                    }
                    .onEnded { _ in
                        touching = false
                        controller.stripEnd()
                    }
            )
            Text(label)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }
}

private struct KnobView: View {
    let controller: Controller
    /// Controller.knobs の何番目か
    let index: Int32
    let label: String
    let size: CGFloat
    @State private var angle: Double = 0
    @State private var touching = false

    var body: some View {
        VStack(spacing: 6) {
            ZStack {
                Circle()
                    .fill(.clear)
                    .glassEffect(.regular.interactive(), in: .circle)
                Capsule()
                    .fill(.primary)
                    .frame(width: 6, height: size * 0.13)
                    .offset(y: -size * 0.28)
                    .rotationEffect(.degrees(angle))
            }
            .frame(width: size, height: size)
            .contentShape(Circle())
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .local)
                    .onChanged { value in
                        // 中心からの相対位置にして Controller に渡す
                        let x = Float(value.location.x - size / 2)
                        let y = Float(value.location.y - size / 2)
                        if !touching {
                            touching = true
                            controller.knobBegin(index: index, x: x, y: y)
                        } else {
                            controller.knobMove(index: index, x: x, y: y)
                            angle = Double(controller.knobAngleDeg(index: index))
                        }
                    }
                    .onEnded { _ in
                        touching = false
                        controller.knobEnd(index: index)
                    }
            )
            Text(label)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }
}

private struct StatusBar: View {
    let state: Connection.State
    let profiles: ServerMessageProfiles?
    let onOpenSettings: () -> Void

    var body: some View {
        HStack {
            ConnectionLamp(state: state)
            Spacer()
            if let profiles {
                // 今のプロファイル。選ぶのは設定画面から（Kotlin の auto は C の予約語なので、Swift からは auto_ に見える）
                Text(profiles.auto_ ? profiles.current.name : "\(profiles.current.name)（固定）")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Button("設定", systemImage: "gearshape", action: onOpenSettings)
                .buttonStyle(.glass)
        }
        .padding(.horizontal)
    }
}

/// 接続の状態を色付きの丸と文字で出す
private struct ConnectionLamp: View {
    let state: Connection.State

    var body: some View {
        HStack(spacing: 6) {
            Circle()
                .fill(state == .open ? .green : (state == .closed ? .red : .gray))
                .frame(width: 10, height: 10)
            Text(label)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }

    private var label: String {
        switch state {
        case .idle: "未接続"
        case .connecting: "接続中…"
        case .open: "接続済み"
        case .closed: "切断（つなぎ直し中）"
        }
    }
}

/// 設定画面。値は呼び出し側の @AppStorage（UserDefaults）に保存される。
private struct SettingsView: View {
    let state: Connection.State
    @Binding var host: String
    @Binding var port: Int
    @Binding var token: String
    let onConnect: () -> Void
    let onScan: (Endpoint) -> Void
    @Binding var rotateStepDeg: Double
    @Binding var panSpeed: Double
    @Binding var touchGestures: Bool
    let profiles: ServerMessageProfiles?
    let onSelectProfile: (String?) -> Void
    let companionState: CompanionState?
    /// クリスタの QR コードの URL を受信アプリに渡す。クリスタの URL でなければ false
    let onPairCompanion: (String) -> Bool
    @Environment(\.dismiss) private var dismiss
    @State private var showScanner = false
    @State private var showCompanionScanner = false

    private var companionLabel: String {
        guard let companionState else { return "PC につながると分かります" }
        switch companionState {
        case .connected: return "接続済み"
        case .connecting: return "接続中…"
        case .retrying: return "つなぎ直し中"
        case .expired: return "QR コードを読み直してください"
        default: return "未接続"
        }
    }

    private let rotateRange = Double(ClientSettings.companion.MIN_ROTATE_STEP_DEG)...Double(ClientSettings.companion.MAX_ROTATE_STEP_DEG)
    private let panRange = Double(ClientSettings.companion.MIN_PAN_SPEED)...Double(ClientSettings.companion.MAX_PAN_SPEED)

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("状態") { ConnectionLamp(state: state) }
                    Button("QR コードで接続", systemImage: "qrcode.viewfinder") { showScanner = true }
                    TextField("PC の IP アドレス", text: $host)
                        .keyboardType(.numbersAndPunctuation)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("ポート", value: $port, format: .number.grouping(.never))
                        .keyboardType(.numberPad)
                    SecureField("トークン", text: $token)
                    Button("この内容で接続", action: onConnect)
                } header: {
                    Text("接続")
                } footer: {
                    Text("受信アプリを起動すると、PC のブラウザに接続用の QR コードが出ます。QR コードを使わないときは、その URL の IP アドレス・ポート・「t=」のあとのトークンを入れてください。")
                }
                Section {
                    if let profiles {
                        // 先頭の「自動」は、前面のアプリに合わせて切り替える
                        Picker(
                            "プロファイル",
                            selection: Binding(
                                get: { profiles.auto_ ? "" : profiles.current.name },
                                set: { onSelectProfile($0.isEmpty ? nil : $0) }
                            )
                        ) {
                            Text("自動（\(profiles.current.name)）").tag("")
                            ForEach(profiles.names, id: \.self) { name in
                                Text(name).tag(name)
                            }
                        }
                        .pickerStyle(.menu)
                    } else {
                        LabeledContent("プロファイル", value: "PC につながると選べます")
                    }
                } footer: {
                    Text("「自動」は前面のアプリに合わせて切り替えます。名前を選ぶと、そのプロファイルに固定します。")
                }
                Section {
                    LabeledContent("状態", value: companionLabel)
                    Button("QR コードでクリスタと接続", systemImage: "qrcode.viewfinder") { showCompanionScanner = true }
                        .sheet(isPresented: $showCompanionScanner) {
                            QRScannerView(
                                title: "クリスタと接続",
                                prompt: "クリスタに出ている QR コードを写してください",
                                rejection: "クリスタの QR コードではありません",
                                accept: onPairCompanion
                            )
                        }
                } header: {
                    Text("クリスタ（コンパニオンモード）")
                } footer: {
                    Text("クリスタのコマンドバーか「ファイル」メニューの「スマートフォンと接続」で出る QR コードを読むと、受信アプリがクリスタに直接つなぎます。一度つなげば自動でつなぎ直しますが、クリスタで「スマートフォンと接続」を開き直したときは読み直してください。")
                }
                Section {
                    Toggle("2 本指の操作を疑似タッチで送る", isOn: $touchGestures)
                } footer: {
                    Text("オンにすると、2 本指の操作をショートカットではなく PC の画面へのタッチとして送ります。拡大縮小・回転・移動が同時に効き、回転も刻みません。クリスタでは「環境設定」→「タッチジェスチャー」で CLIP STUDIO のジェスチャーを選び、「タブレット」のタブレットサービスを Wintab にしておいてください。オフにするとショートカットで送ります。")
                }
                Section {
                    LabeledContent("回転の刻み", value: "\(Int(rotateStepDeg))°")
                    Slider(value: $rotateStepDeg, in: rotateRange, step: 1)
                } footer: {
                    Text("2 本指をこの角度だけ回すごとに、キャンバスを 1 回回転させます。小さいほど少し回しただけで回ります。疑似タッチのときは使いません。")
                }
                // 疑似タッチでは回転を刻まない
                .disabled(touchGestures)
                Section {
                    LabeledContent("移動の速さ", value: String(format: "×%.1f", panSpeed))
                    Slider(value: $panSpeed, in: panRange, step: 0.1)
                } footer: {
                    Text("2 本指でスライドした距離の何倍だけキャンバスを動かすかです。")
                }
                Section {
                    Button("初期値に戻す") {
                        rotateStepDeg = Double(ClientSettings.companion.DEFAULT_ROTATE_STEP_DEG)
                        panSpeed = Double(ClientSettings.companion.DEFAULT_PAN_SPEED)
                        touchGestures = ClientSettings.companion.DEFAULT_TOUCH_GESTURES
                    }
                }
            }
            .navigationTitle("設定")
            .sheet(isPresented: $showScanner) {
                QRScannerView(onScan: onScan)
            }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("閉じる") { dismiss() }
                }
            }
        }
    }
}
