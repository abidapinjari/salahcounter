import SwiftUI
import UIKit
import ComposeApp

@main
struct NamazCounterIOSApp: App {
    init() {
        IosStoreReviewHook.shared.register {
            StoreReviewBridge.requestReview()
        }
    }

    var body: some Scene {
        WindowGroup {
            ComposeRootView()
                .ignoresSafeArea(.all)
        }
    }
}

struct ComposeRootView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        return MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
