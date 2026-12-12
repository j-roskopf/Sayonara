import SwiftUI
import ComposeApp

@main
struct iOSApp: App {
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ComposeContentView()
                .ignoresSafeArea(.all)
                .onChange(of: scenePhase) { phase in
                    if phase == .active { consumePendingShares() }
                }
                .onAppear { consumePendingShares() }
        }
    }

    private func consumePendingShares() {
        for link in ShareInboxStore.consumePending() {
            IosEntryKt.publishSharedLink(text: link)
        }
    }
}

struct ComposeContentView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}


enum ShareInboxStore {
    static func consumePending() -> [String] {
        guard let container = FileManager.default.containerURL(
            forSecurityApplicationGroupIdentifier: "group.com.sayonara.app",
        ) else { return [] }
        let file = container.appendingPathComponent("pending-shares.json")
        guard let data = try? Data(contentsOf: file),
              let values = try? JSONSerialization.jsonObject(with: data) as? [String] else {
            return []
        }
        try? FileManager.default.removeItem(at: file)
        return values
    }
}
