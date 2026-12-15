import SwiftUI

struct ContentView: View {
    @ObservedObject var app: AppDelegate
    @ObservedObject var link: WatchLink
    @ObservedObject var ringer: PhoneRinger
    @ObservedObject var health: HealthSync
    @ObservedObject var contacts: ContactsSync
    @ObservedObject var artwork: ArtworkProvider
    @State private var showCamera = false
    @Environment(\.scenePhase) private var scenePhase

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
                    if health.isAuthorized {
                        HStack {
                            Text(health.isSyncing ? "Syncing…" : "Last sync")
                            Spacer()
                            Text(health.lastSync.map { Self.relative.localizedString(for: $0, relativeTo: Date()) } ?? "Never")
                                .foregroundColor(.secondary)
                        }
                        HStack {
                            Text("Readings saved")
                            Spacer()
                            Text("\(health.savedTotal)").foregroundColor(.secondary)
                        }
                        Button("Sync now") { health.syncNow() }
                            .disabled(!link.isConnected || health.isSyncing)
                    } else {
                        Button("Connect Apple Health") { health.requestAuthorization() }
                    }
                    if let error = health.lastError {
                        Text(error).font(.footnote).foregroundColor(.red)
                    }
                } header: {
                    Text("Apple Health")
                } footer: {
                    Text("Heart rate, steps and distance from the watch. Allow health sync on the watch too. If the iPhone also counts steps, choose which source Health prefers under Health › Steps › Data Sources & Access.")
                }

                Section {
                    Toggle("Sync contacts to watch", isOn: $contacts.isEnabled)
                    if !contacts.status.isEmpty {
                        Text(contacts.status).font(.footnote).foregroundColor(.secondary)
                    }
                } header: {
                    Text("Contacts")
                } footer: {
                    Text("Names and phone numbers only. Turning this off removes them from the watch.")
                }

                Section {
                    Toggle("Album art on watch", isOn: $artwork.isEnabled)
                } header: {
                    Text("Music")
                } footer: {
                    Text("Looks up the cover of what's playing in Apple's iTunes catalogue, by song, artist and album name. Those names are sent to Apple; podcasts and some songs may show no art or the wrong art.")
                }

                Section {
                    Button("Camera remote") { showCamera = true }
                } footer: {
                    Text("Opens the camera here; press the shutter on the watch. Photos are saved to your library.")
                }

                Section {
                    Button("Forget watch", role: .destructive) { link.forget() }
                } footer: {
                    Text("Notifications and music controls work without this app; it adds Find my watch / Find my iPhone, Apple Health sync, contacts and a camera remote.")
                }
            }
            .navigationTitle("Wristlink")
        }
        .navigationViewStyle(.stack)
        .fullScreenCover(isPresented: $showCamera) {
            CameraView(camera: app.camera)
        }
        .onChange(of: scenePhase) { phase in
            guard phase == .active else { return }
            health.refreshAuthorization()
            health.syncNow()
        }
    }

    private static let relative: RelativeDateTimeFormatter = {
        let f = RelativeDateTimeFormatter()
        f.unitsStyle = .short
        return f
    }()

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
