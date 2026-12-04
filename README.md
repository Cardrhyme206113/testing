# Cardboard Passthrough

Experimental viewer for a phone mounted in a Cardboard-compatible viewer. No browser, hand tracking, depth estimation, or AR dependencies.

- One Camera2 OES stream; prefers sub-1x logical zoom when exposed, with the active physical lens reported in diagnostics if available.
- The same optical view is drawn to both eyes (no camera-baseline stereo).
- Projective rotation-only reprojection uses timestamped game-rotation-vector history and the latest gyro prediction. Android camera and inertial sensor clocks must share the REALTIME domain; otherwise rotation reprojection remains disabled.
- Cardboard DeviceParams viewer QR links or images accepted. The direct screen-to-ray radial polynomial follows the Google Cardboard public DeviceParams format. Generic geometry is a starting point, not calibration for a particular viewer.
- The angular mask preserves projection scale while leaving camera overscan. Exposure, readout, display and translation latency remain.
- Use seated. Tap, volume-down, or Back to exit and see latest camera/render rates and reprojection diagnostics.

Google Cardboard format and conventions: https://github.com/googlevr/cardboard/blob/master/proto/cardboard_device.proto (Apache-2.0).

V0.2: Full eye views by default, with a uniform crop, original optical boundaries, and no additional inner mask. Camera2 rotation/crop is requested off when supported, and Volume Up cycles a saved orientation correction. Narrower angular windows remain available for more rotation reserve.

V0.3: Xiaomi 14T Pro ultrawide starts with a counterclockwise quarter-turn; orientation overrides are stored per lens.

V0.4: Optional regular-session 60 FPS probe via public Camera2 and record template. Measures sensor timestamp frequency, stream delivery, and rendering separately. A rejected request, sustained sensor rate below 49 FPS, or wrong lens on the trial triggers a single 30 FPS restart. Keep the 60 FPS probe off if the vendor HAL is unstable.
