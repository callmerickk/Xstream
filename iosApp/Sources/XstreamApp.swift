import SwiftUI
import UIKit
import XstreamKit

@main
struct XstreamApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeScreen().ignoresSafeArea()
        }
    }
}

/// Shows the Kotlin (Compose Multiplatform) screens from XstreamKit.
struct ComposeScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
