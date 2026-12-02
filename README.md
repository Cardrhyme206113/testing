# Stereo Probe
Native Camera2 diagnostic for two rear camera streams. No Internet permission.
Select a physical pair within a logical camera or attempt independently exposed camera IDs. Start requests 30 fps when supported. 640x480 default; smaller common stream sizes are available. Both views are actual YUV camera streams. FPS is measured from delivered frames, not requested rate.
Match FOV applies a centered display crop to the wider lens, estimated from physical focal length and sensor width, with manual trim. This is not geometric stereo rectification or a depth map. Lens distortion, principal point, relative rotation and translation still need calibration before disparity can yield metric depth. Copy report includes camera IDs, optical data, sensor pose/intrinsics where exposed, sync type, supported concurrent sets and session errors. Approximate timestamp offset uses the most recent delivered frames, not synchronized pairing.
GitHub Actions builds a debug APK.
