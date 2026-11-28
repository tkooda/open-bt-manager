package com.ionecho.openbtmanager.feature.battery

/** Result of one battery sample: whether to notify, and whether the alert is now spent. */
data class AlertStep(val notify: Boolean, val alerted: Boolean)

/** Margin above the threshold the level must exceed before the alert can fire again. */
const val REARM_MARGIN = 5

/**
 * One low-battery alert per discharge cycle. The alert fires when [percent] drops to
 * [threshold] or below and stays spent until the level rises above threshold + [REARM_MARGIN].
 * A threshold of 0 turns the alert off.
 */
fun lowBatteryStep(alerted: Boolean, percent: Int, threshold: Int): AlertStep = when {
    alerted -> AlertStep(notify = false, alerted = percent <= threshold + REARM_MARGIN)
    threshold > 0 && percent <= threshold -> AlertStep(notify = true, alerted = true)
    else -> AlertStep(notify = false, alerted = false)
}
