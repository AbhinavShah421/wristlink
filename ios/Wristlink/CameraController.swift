import AudioToolbox
import AVFoundation
import Photos

/// The iPhone side of the camera remote. iOS only allows the camera while the app is on screen,
/// so this runs while CameraView is shown; the watch presses the shutter.
final class CameraController: NSObject, ObservableObject {
    @Published private(set) var isRunning = false
    @Published private(set) var countdown: Int?
    @Published private(set) var message: String?
    @Published private(set) var permissionDenied = false

    let session = AVCaptureSession()

    /// Camera screen opened (true) or closed (false); main queue.
    var onStateChange: ((Bool) -> Void)?
    /// Photo saved (true) or failed (false); main queue.
    var onResult: ((Bool) -> Void)?

    private let output = AVCapturePhotoOutput()
    private let sessionQueue = DispatchQueue(label: "app.wristlink.camera")
    private var position: AVCaptureDevice.Position = .back
    private var configured = false
    private var timer: Timer?

    func start() {
        AVCaptureDevice.requestAccess(for: .video) { granted in
            DispatchQueue.main.async {
                guard granted else {
                    self.permissionDenied = true
                    return
                }
                self.sessionQueue.async {
                    self.configureIfNeeded()
                    self.session.startRunning()
                    DispatchQueue.main.async {
                        self.isRunning = true
                        self.message = nil
                        self.onStateChange?(true)
                    }
                }
            }
        }
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        countdown = nil
        if isRunning { onStateChange?(false) }
        isRunning = false
        sessionQueue.async { self.session.stopRunning() }
    }

    func switchCamera() {
        sessionQueue.async {
            guard self.configured else { return }
            let next: AVCaptureDevice.Position = self.position == .back ? .front : .back
            guard let newInput = self.makeInput(next) else { return }
            let oldInputs = self.session.inputs
            self.session.beginConfiguration()
            oldInputs.forEach { self.session.removeInput($0) }
            if self.session.canAddInput(newInput) {
                self.session.addInput(newInput)
                self.position = next
            } else {
                oldInputs.forEach { if self.session.canAddInput($0) { self.session.addInput($0) } }
            }
            self.session.commitConfiguration()
        }
    }

    /// Takes a photo now, or after a visible and audible countdown.
    func capture(after delay: Int) {
        guard isRunning, countdown == nil else { return }
        guard delay > 0 else {
            takePhoto()
            return
        }
        countdown = delay
        AudioServicesPlaySystemSound(1103)
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] t in
            guard let self else {
                t.invalidate()
                return
            }
            let next = (self.countdown ?? 1) - 1
            if next <= 0 {
                t.invalidate()
                self.timer = nil
                self.countdown = nil
                self.takePhoto()
            } else {
                self.countdown = next
                AudioServicesPlaySystemSound(1103)
            }
        }
    }

    private func takePhoto() {
        sessionQueue.async {
            guard self.configured else { return }
            self.output.capturePhoto(with: AVCapturePhotoSettings(), delegate: self)
        }
    }

    private func configureIfNeeded() {
        guard !configured else { return }
        session.beginConfiguration()
        session.sessionPreset = .photo
        if let input = makeInput(position), session.canAddInput(input) { session.addInput(input) }
        if session.canAddOutput(output) { session.addOutput(output) }
        session.commitConfiguration()
        configured = true
    }

    private func makeInput(_ position: AVCaptureDevice.Position) -> AVCaptureDeviceInput? {
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position) else {
            return nil
        }
        return try? AVCaptureDeviceInput(device: device)
    }

    private func finish(_ ok: Bool, _ text: String? = nil) {
        DispatchQueue.main.async {
            self.message = text ?? (ok ? "Photo saved" : "Photo failed")
            self.onResult?(ok)
        }
    }
}

extension CameraController: AVCapturePhotoCaptureDelegate {
    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        guard error == nil, let data = photo.fileDataRepresentation() else {
            finish(false)
            return
        }
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else {
                self.finish(false, "Allow Wristlink to add photos in Settings")
                return
            }
            PHPhotoLibrary.shared().performChanges({
                PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
            }, completionHandler: { ok, _ in
                self.finish(ok)
            })
        }
    }
}
