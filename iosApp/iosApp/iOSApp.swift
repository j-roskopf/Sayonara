import BackgroundTasks
import SwiftUI
import UserNotifications
import ComposeApp

private let jobRefreshTaskIdentifier = "com.sayonara.app.job-refresh"

@main
struct iOSApp: App {
    @Environment(\.scenePhase) private var scenePhase
    private let notificationDelegate = SayonaraNotificationDelegate()

    init() {
        UNUserNotificationCenter.current().delegate = notificationDelegate
        registerBackgroundJobRefresh()
    }

    var body: some Scene {
        WindowGroup {
            ComposeContentView()
                .ignoresSafeArea(.all)
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
                        consumePendingShares()
                    } else if phase == .background {
                        if IosEntryKt.hasActiveBackgroundJobs() {
                            scheduleBackgroundJobRefresh()
                        }
                    }
                }
                .onAppear { consumePendingShares() }
        }
    }

    private func consumePendingShares() {
        for link in ShareInboxStore.consumePending() {
            IosEntryKt.publishSharedLink(text: link)
        }
    }

    private func registerBackgroundJobRefresh() {
        BGTaskScheduler.shared.register(
            forTaskWithIdentifier: jobRefreshTaskIdentifier,
            using: nil,
        ) { task in
            guard let refreshTask = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            handleBackgroundJobRefresh(task: refreshTask)
        }
    }

    private func handleBackgroundJobRefresh(task: BGAppRefreshTask) {
        var completed = false
        let finish: (Bool) -> Void = { success in
            guard !completed else { return }
            completed = true
            task.setTaskCompleted(success: success)
        }
        task.expirationHandler = {
            finish(false)
        }
        IosEntryKt.refreshActiveJobsForBackground { stillActive in
            if stillActive.boolValue {
                scheduleBackgroundJobRefresh()
            }
            finish(true)
        }
    }

    private func scheduleBackgroundJobRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: jobRefreshTaskIdentifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 60)
        try? BGTaskScheduler.shared.submit(request)
    }
}

final class SayonaraNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void,
    ) {
        let jobId = response.notification.request.content.userInfo["jobId"] as? String ?? ""
        IosEntryKt.openJobNotification(jobId: jobId)
        completionHandler()
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void,
    ) {
        // When the app is already open in the foreground, in-app live UI shows progress.
        completionHandler([])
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
