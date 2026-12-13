import SwiftUI
import UIKit
import UniformTypeIdentifiers

private let serverURLKey = "server-url"
private let keychainService = "com.sayonara.app"
private let keychainAccount = "api-token"

final class ShareViewModel: ObservableObject {
    @Published var source: String?
    @Published var status: String = ""
    @Published var busy = false
    @Published var connected: Bool = false

    init() { loadCredentials() }

    func loadCredentials() {
        connected = ShareCredentials.serverURL != nil && ShareCredentials.token != nil
    }

    func downloadNow() {
        guard let source else { return }
        guard let server = ShareCredentials.serverURL, let token = ShareCredentials.token else {
            status = "Connect the Sayonara app first."
            return
        }
        busy = true
        status = "Starting job…"
        var request = URLRequest(url: URL(string: server.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + "/api/jobs")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        let body: [String: Any] = ["source": ["type": "text", "value": source], "autoStart": true]
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        URLSession.shared.dataTask(with: request) { [weak self] data, response, error in
            DispatchQueue.main.async {
                guard let self else { return }
                self.busy = false
                if let error {
                    self.status = "Could not start: \(error.localizedDescription)"
                } else if let http = response as? HTTPURLResponse, http.statusCode >= 400 {
                    self.status = "The server said \(http.statusCode)."
                } else {
                    self.status = "Job started. Open Sayonara to watch it."
                }
            }
        }.resume()
    }

    func openInApp() {
        guard let source else { return }
        ShareURLParser.appendPending(source)
        status = "Saved. Open Sayonara to continue."
    }
}

enum ShareCredentials {
    static var serverURL: String? {
        UserDefaults(suiteName: ShareURLParser.appGroup)?.string(forKey: serverURLKey)
    }

    static var token: String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
}

final class ShareViewController: UIViewController {
    private let viewModel = ShareViewModel()

    override func viewDidLoad() {
        super.viewDidLoad()
        extractSharedText { [weak self] value in
            DispatchQueue.main.async {
                guard let self else { return }
                self.viewModel.source = value
                self.presentUI(value)
            }
        }
    }

    private func presentUI(_ value: String?) {
        let shareView = ShareView(
            viewModel: viewModel,
            onDownload: { [weak self] in
                self?.viewModel.downloadNow()
            },
            onOpen: { [weak self] in
                self?.viewModel.openInApp()
                self?.extensionContext?.completeRequest(returningItems: [], completionHandler: nil)
            },
            onCancel: { [weak self] in
                self?.extensionContext?.cancelRequest(withError: NSError(domain: "Sayonara", code: 0))
            },
            source: value,
        )
        let host = UIHostingController(rootView: shareView)
        addChild(host)
        host.view.frame = self.view.bounds
        self.view.addSubview(host.view)
        host.didMove(toParent: self)
    }

    private func extractSharedText(completion: @escaping (String?) -> Void) {
        guard let items = extensionContext?.inputItems as? [NSExtensionItem] else {
            completion(nil); return
        }
        let providers = items.flatMap { $0.attachments ?? [] }
        if let provider = providers.first(where: { $0.hasItemConformingToTypeIdentifier(UTType.url.identifier) }) {
            provider.loadItem(forTypeIdentifier: UTType.url.identifier, options: nil) { item, _ in
                let text = (item as? URL)?.absoluteString ?? (item as? String)
                completion(text.flatMap(ShareURLParser.firstURL(in:)) ?? text)
            }
            return
        }
        if let provider = providers.first(where: { $0.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) }) {
            provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) { item, _ in
                let text = item as? String
                completion(text.flatMap(ShareURLParser.firstURL(in:)) ?? text)
            }
            return
        }
        completion(nil)
    }
}

private struct ShareView: View {
    @ObservedObject var viewModel: ShareViewModel
    let onDownload: () -> Void
    let onOpen: () -> Void
    let onCancel: () -> Void
    let source: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Sayonara").font(.title2).bold()
            if let source, ShareURLParser.isSupportedSource(source) {
                Text("Resolved source").font(.caption).foregroundStyle(.secondary)
                Text(source).font(.system(.footnote, design: .monospaced)).lineLimit(2)
                Button("Download now", action: onDownload)
                    .buttonStyle(.borderedProminent)
                    .disabled(viewModel.busy || !viewModel.connected)
                if !viewModel.connected {
                    Text("Connect the Sayonara app first.").font(.caption).foregroundStyle(.secondary)
                }
                Button("Open in Sayonara", action: onOpen)
            } else {
                Text("That link isn't a supported Spotify, YouTube Music or ListenBrainz source.")
                    .font(.footnote)
            }
            if !viewModel.status.isEmpty {
                Text(viewModel.status).font(.footnote)
            }
            HStack {
                Spacer()
                Button("Cancel", action: onCancel)
            }
        }
        .padding(20)
    }
}
