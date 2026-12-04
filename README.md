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

V0.5: Only the calibrated Cardboard mask is used. Video always targets the same eye region, with a uniform camera crop if needed. The 60 FPS trial and the smaller angular window modes are not included.

V0.6 removes no v0.5 capture features. An optional workspace layers a stereo panel and dock over the monoscopic camera view. The camera uses a second same-aspect, low-resolution YUV stream only in workspace mode, with hand inference on a latest-frame worker. Browser uses an Android VirtualDisplay backed by a hardware texture and a persistent first-party WebView profile. The cursor is an estimated ray from hand landmarks, not measured finger-to-surface contact. Rotation-following workspace has no room anchors or positional tracking.

V0.7 shows hand landmarks, live tracker diagnostics and a light-gray workspace. Hand model inputs are rotated upright and mapped back to the calibrated image. If the second camera stream is unavailable or invalid, a throttled low-resolution readback from the visible camera texture supplies inference; this can also be chosen explicitly. Plain passthrough does not run inference or texture readback.

Xiaomi V0.8: Latch the browser on its own GLES texture unit, place the browser at 1 m and dock at 0.65 m, add a follow dead zone, and prefer matching camera preview pixels for an estimated hand-relative ray. Relative accuracy and near-corner visibility still depend on monocular landmarks.

Xiaomi V0.9: Contact-only fingertip UI at nominal 40 cm (dock 39 cm), real MotionEvent browser tap/slide, and title/corner manipulation. In workspace, Volume Up calibrates the fingertip distance using seven observations. Monocular contact is an estimate, not sensor-measured depth.

Xiaomi v0.10 adds FastDepth (STMicroelectronics conversion, Apache-2.0, pinned 224px integer model) on a separate CPU worker. A shared camera sample supplies scene stereo warping and hand-relative contact assistance. Freshness and depth-edge checks limit distortion; the view falls back to mono if depth is unavailable. Neither a depth sensor nor ARCore is used.
