import SwiftUI

struct ContentView: View {
    @ObservedObject var app: AppDelegate
    @ObservedObject var link: WatchLink
    @ObservedObject var ringer: PhoneRinger

    var body: some View {
        NavigationView {
            List {
                Section {
                    HStack {
                        Image(systemName: statusIcon)
                            .foregroundColor(link.isConnected ? .green : .secondary)
                        Text(statusText)
                    }
                    if let battery = link.batteryPercent {
                        HStack {
                            Image(systemName: link.charging ? "battery.100.bolt" : "battery.75")
                            Text("Watch battery: \(battery)%")
                        }
                    }
                } header: {
                    Text("Watch")
                } footer: {
                    Text(helpText)
                }

                if ringer.isRinging {
                    Section {
                        Button("Found it — stop ringing") { app.stopRinging() }
                            .foregroundColor(.red)
                    }
                }

                Section {
                    Button(app.findingWatch ? "Stop ringing watch" : "Find my watch") {
                        app.setFindingWatch(!app.findingWatch)
                    }
                    .disabled(!link.isConnected)
                }

                Section {
                    Button("Forget watch", role: .destructive) { link.forget() }
                } footer: {
                    Text("Notifications and music controls work without this app; it adds Find my watch / Find my iPhone and, later, health sync.")
                }
            }
            .navigationTitle("Wristlink")
        }
        .navigationViewStyle(.stack)
    }

    private var statusIcon: String {
        link.isConnected ? "applewatch.radiowaves.left.and.right" : "applewatch.slash"
    }

    private var statusText: String {
        switch link.state {
        case .bluetoothOff: return "Bluetooth is off"
        case .unauthorized: return "Bluetooth permission needed"
        case .searching: return "Looking for your watch…"
        case .connecting: return "Connecting…"
        case let .connected(name): return "Connected to \(name)"
        }
    }

    private var helpText: String {
        switch link.state {
        case .unauthorized:
            return "Allow Bluetooth for Wristlink in Settings › Privacy & Security › Bluetooth."
        case .searching, .connecting:
            return "Pair the watch first (Settings › Bluetooth), then open Wristlink on the watch and keep it nearby."
        default:
            return ""
        }
    }
}
