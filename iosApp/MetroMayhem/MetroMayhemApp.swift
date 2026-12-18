import SwiftUI
import MetroMayhem

struct SharedScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        PlatformKt.MainViewController()
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct MetroMayhemApp: App {
    var body: some Scene {
        WindowGroup { SharedScreen().ignoresSafeArea() }
    }
}
