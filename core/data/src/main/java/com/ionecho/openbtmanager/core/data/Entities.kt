package com.ionecho.openbtmanager.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class Transport { LE, CLASSIC, DUAL }

enum class ReconnectMode { AUTO, NOTIFY, OFF }

enum class InputKind { KEY, MOTION }

enum class PressType { SHORT, LONG, DOUBLE }

/** A device the user has chosen to manage. Rows are kept when [managed] is false. */
@Entity(tableName = "managed_device")
data class ManagedDevice(
    @PrimaryKey val address: String,
    val displayName: String,
    val transport: Transport,
    val managed: Boolean = true,
    val reconnectMode: ReconnectMode = ReconnectMode.NOTIFY,
    /** Keep-alive interval in minutes; 0 means Off. */
    val keepAlive: Int = 0,
    /** Low battery alert threshold in percent; 0 means Off. */
    val batteryAlertPct: Int = 0,
    val cdmAssociationId: Int? = null,
    val inputDeviceName: String? = null,
    val vendorId: Int? = null,
    val productId: Int? = null,
    /** Epoch millis of the last manual disconnect, or null. Reconnect holds off for a while after it. */
    @ColumnInfo(defaultValue = "NULL") val manualDisconnectAt: Long? = null,
)

/** [code] is a keycode for [InputKind.KEY], or a motion axis/button id for [InputKind.MOTION]. */
@Entity(tableName = "remap_binding", indices = [Index("deviceAddress")])
data class RemapBinding(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceAddress: String,
    val inputKind: InputKind,
    val code: Int,
    val pressType: PressType,
    val appPackage: String? = null,
    val actionType: String,
    val actionArg: String? = null,
    val enabled: Boolean = true,
)

@Entity(tableName = "battery_sample", primaryKeys = ["deviceAddress", "timestamp"])
data class BatterySample(
    val deviceAddress: String,
    val timestamp: Long,
    val percent: Int,
    val source: String,
)

@Entity(tableName = "event_entry", indices = [Index("deviceAddress")])
data class EventEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val deviceAddress: String? = null,
    val category: String,
    val type: String,
    val detail: String,
    val tier: Int = 0,
)

@Entity(tableName = "capability_probe", primaryKeys = ["capability", "buildFingerprint"])
data class CapabilityProbe(
    val capability: String,
    val buildFingerprint: String,
    val result: Boolean,
    val probedAt: Long,
)
