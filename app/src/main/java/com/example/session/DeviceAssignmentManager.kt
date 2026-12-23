package com.example.session

import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition

/**
 * Guarantees unique, complete vertical screen position assignment for 2, 3, or 4 devices.
 * Host can occupy any valid position; Receivers automatically fill remaining open slots.
 */
class DeviceAssignmentManager(
    initialScreenCount: Int = 2,
    initialHostPosition: ScreenPosition = ScreenPosition.TOP
) {
    private val lock = Any()
    private var screenCount: Int = initialScreenCount.coerceIn(2, 4)
    private var hostPosition: ScreenPosition = validateOrFallback(initialHostPosition, screenCount)
    private val devices = LinkedHashMap<String, ConnectedDevice>()

    private fun validateOrFallback(pos: ScreenPosition, count: Int): ScreenPosition {
        val allowed = ScreenPosition.positionsForCount(count)
        return if (pos in allowed) pos else allowed.first()
    }

    fun configure(
        newScreenCount: Int,
        newHostPosition: ScreenPosition,
        hostDeviceId: String,
        hostDeviceName: String,
        hostIp: String
    ): List<ConnectedDevice> = synchronized(lock) {
        screenCount = newScreenCount.coerceIn(2, 4)
        hostPosition = validateOrFallback(newHostPosition, screenCount)

        val existingHost = devices[hostDeviceId]
        devices[hostDeviceId] = (existingHost ?: ConnectedDevice(
            deviceId = hostDeviceId,
            deviceName = hostDeviceName,
            isHost = true,
            assignedPosition = hostPosition,
            screenIndex = ScreenPosition.indexOf(hostPosition, screenCount),
            ipAddress = hostIp,
            isAuthenticated = true
        )).copy(
            deviceName = hostDeviceName,
            ipAddress = hostIp,
            isHost = true,
            isAuthenticated = true
        )

        reassignAllLocked(hostDeviceId)
        return snapshotLocked()
    }

    fun setHostPosition(newPosition: ScreenPosition, hostDeviceId: String): List<ConnectedDevice> = synchronized(lock) {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        if (newPosition !in allowed) return snapshotLocked()
        val previousHostPos = hostPosition
        val occupant = devices.values.firstOrNull { !it.isHost && it.assignedPosition == newPosition }

        hostPosition = newPosition
        devices[hostDeviceId]?.let { host ->
            devices[hostDeviceId] = host.copy(
                assignedPosition = newPosition,
                screenIndex = ScreenPosition.indexOf(newPosition, screenCount)
            )
        }
        // Swap occupant cleanly to Host's previous slot to prevent duplicates
        if (occupant != null) {
            devices[occupant.deviceId] = occupant.copy(
                assignedPosition = previousHostPos,
                screenIndex = ScreenPosition.indexOf(previousHostPos, screenCount)
            )
        }
        return snapshotLocked()
    }

    fun registerReceiver(device: ConnectedDevice): Pair<ConnectedDevice, List<ConnectedDevice>> = synchronized(lock) {
        val existing = devices[device.deviceId]
        val assignedPos = if (existing?.assignedPosition != null &&
            existing.assignedPosition in ScreenPosition.positionsForCount(screenCount) &&
            existing.assignedPosition != hostPosition
        ) {
            existing.assignedPosition
        } else {
            findFirstOpenPositionLocked()
        }
        val assignedIdx = assignedPos?.let { ScreenPosition.indexOf(it, screenCount) }
        val registered = device.copy(
            isHost = false,
            assignedPosition = assignedPos,
            screenIndex = assignedIdx
        )
        devices[device.deviceId] = registered
        return registered to snapshotLocked()
    }

    fun reassignDevice(deviceId: String, targetPosition: ScreenPosition): List<ConnectedDevice> = synchronized(lock) {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        if (targetPosition !in allowed) return snapshotLocked()
        val targetDevice = devices[deviceId] ?: return snapshotLocked()
        val oldPos = targetDevice.assignedPosition
        val currentOccupant = devices.values.firstOrNull { it.deviceId != deviceId && it.assignedPosition == targetPosition }

        devices[deviceId] = targetDevice.copy(
            assignedPosition = targetPosition,
            screenIndex = ScreenPosition.indexOf(targetPosition, screenCount)
        )
        if (targetDevice.isHost) {
            hostPosition = targetPosition
        }
        if (currentOccupant != null) {
            val swappedIdx = oldPos?.let { ScreenPosition.indexOf(it, screenCount) }
            devices[currentOccupant.deviceId] = currentOccupant.copy(
                assignedPosition = oldPos,
                screenIndex = swappedIdx
            )
            if (currentOccupant.isHost && oldPos != null) {
                hostPosition = oldPos
            }
        }
        return snapshotLocked()
    }

    fun updateDevice(deviceId: String, transform: (ConnectedDevice) -> ConnectedDevice): List<ConnectedDevice> =
        synchronized(lock) {
            devices[deviceId]?.let { devices[deviceId] = transform(it) }
            return snapshotLocked()
        }

    fun removeDevice(deviceId: String): List<ConnectedDevice> = synchronized(lock) {
        val existing = devices[deviceId]
        if (existing != null && !existing.isHost) {
            devices.remove(deviceId)
        }
        return snapshotLocked()
    }

    fun getDevice(deviceId: String): ConnectedDevice? = synchronized(lock) { devices[deviceId] }

    fun getMissingPositions(): List<ScreenPosition> = synchronized(lock) {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        val assigned = devices.values.mapNotNull { it.assignedPosition }.toSet()
        allowed.filter { it !in assigned }
    }

    fun hasDuplicates(): Boolean = synchronized(lock) {
        val positions = devices.values.mapNotNull { it.assignedPosition }
        positions.size != positions.toSet().size
    }

    fun isCompleteForPlayback(): Boolean = synchronized(lock) {
        val missing = getMissingPositions()
        missing.isEmpty() && !hasDuplicates()
    }

    fun getScreenCount(): Int = synchronized(lock) { screenCount }
    fun getHostPosition(): ScreenPosition = synchronized(lock) { hostPosition }

    fun snapshot(): List<ConnectedDevice> = synchronized(lock) { snapshotLocked() }

    private fun findFirstOpenPositionLocked(): ScreenPosition? {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        val occupied = devices.values.mapNotNull { it.assignedPosition }.toSet()
        return allowed.firstOrNull { it !in occupied }
    }

    private fun reassignAllLocked(hostDeviceId: String) {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        val hostIdx = ScreenPosition.indexOf(hostPosition, screenCount)
        devices[hostDeviceId]?.let { host ->
            devices[hostDeviceId] = host.copy(assignedPosition = hostPosition, screenIndex = hostIdx)
        }
        val remainingSlots = ArrayDeque(allowed.filter { it != hostPosition })
        val receivers = devices.values.filter { !it.isHost }
        for (receiver in receivers) {
            val next = if (remainingSlots.isNotEmpty()) remainingSlots.removeFirst() else null
            devices[receiver.deviceId] = receiver.copy(
                assignedPosition = next,
                screenIndex = next?.let { ScreenPosition.indexOf(it, screenCount) }
            )
        }
    }

    private fun snapshotLocked(): List<ConnectedDevice> {
        return devices.values.sortedWith(
            compareBy<ConnectedDevice> { it.screenIndex ?: Int.MAX_VALUE }
                .thenBy { !it.isHost }
                .thenBy { it.deviceName }
        )
    }

    fun clear() = synchronized(lock) {
        devices.clear()
    }
}
