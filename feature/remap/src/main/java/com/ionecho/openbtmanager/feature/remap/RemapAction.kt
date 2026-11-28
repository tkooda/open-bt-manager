package com.ionecho.openbtmanager.feature.remap

/** What a button can do. [key] is stored in RemapBinding.actionType. */
enum class RemapAction(val key: String, val label: Int) {
    NOTHING("nothing", R.string.action_nothing),
    PLAY_PAUSE("media_play_pause", R.string.action_play_pause),
    NEXT("media_next", R.string.action_next),
    PREVIOUS("media_previous", R.string.action_previous),
    VOLUME_UP("volume_up", R.string.action_volume_up),
    VOLUME_DOWN("volume_down", R.string.action_volume_down),
    BACK("back", R.string.action_back),
    HOME("home", R.string.action_home),
    RECENTS("recents", R.string.action_recents),
    NOTIFICATIONS("notifications", R.string.action_notifications),
    QUICK_SETTINGS("quick_settings", R.string.action_quick_settings),
    SCREENSHOT("screenshot", R.string.action_screenshot),
    LOCK_SCREEN("lock_screen", R.string.action_lock_screen),
    SWIPE_UP("swipe_up", R.string.action_swipe_up),
    SWIPE_DOWN("swipe_down", R.string.action_swipe_down),
    SWIPE_LEFT("swipe_left", R.string.action_swipe_left),
    SWIPE_RIGHT("swipe_right", R.string.action_swipe_right),
    TAP_CENTER("tap_center", R.string.action_tap_center),

    /** actionArg is the package to launch. */
    LAUNCH_APP("launch_app", R.string.action_launch_app),
    FLASHLIGHT("toggle_flashlight", R.string.action_flashlight),

    /** actionArg is the keycode to inject. Needs the inject-keys capability. */
    SEND_KEY("send_key", R.string.action_send_key),
    ;

    companion object {
        fun ofKey(key: String): RemapAction? = entries.firstOrNull { it.key == key }
    }
}
