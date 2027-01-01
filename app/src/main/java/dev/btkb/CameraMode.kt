package dev.btkb

/** What the camera pad does on the PC. */
enum class CameraMode(val label: Int) {
    /** Holds right-click and moves the mouse. */
    MOUSE(R.string.pad_camera),
    SWIPE(R.string.pad_camera_swipe),
    STICK(R.string.pad_camera_stick),
}
