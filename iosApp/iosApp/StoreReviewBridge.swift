import StoreKit
import UIKit

/// Native StoreKit 2 bridge using `AppStore.requestReview(in:)` on iOS 16+ (avoiding deprecated
/// `SKStoreReviewController` APIs), with graceful `SKStoreReviewController.requestReview(in:)`
/// fallback for iOS 15 deployments.
enum StoreReviewBridge {
    static func requestReview() {
        Task { @MainActor in
            guard let windowScene = activeForegroundWindowScene() else { return }
            if #available(iOS 16.0, *) {
                AppStore.requestReview(in: windowScene)
            } else {
                SKStoreReviewController.requestReview(in: windowScene)
            }
        }
    }

    @MainActor
    private static func activeForegroundWindowScene() -> UIWindowScene? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
    }
}
